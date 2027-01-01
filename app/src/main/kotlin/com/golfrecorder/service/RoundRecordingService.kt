package com.golfrecorder.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.golfrecorder.MainActivity
import com.golfrecorder.R
import com.golfrecorder.di.AppContainer
import com.golfrecorder.domain.model.LocationSource
import com.golfrecorder.domain.model.ShotPhase
import com.golfrecorder.domain.model.StrokeCalculator
import com.golfrecorder.domain.model.WatchRoundSummaryCalculator
import com.golfrecorder.domain.model.isStaleWatchAction
import com.golfrecorder.domain.model.isWatchActionFromBeforeRound
import com.golfrecorder.location.LatLng as AppLatLng
import com.golfrecorder.location.LocationCapture
import com.golfrecorder.location.LocationTracker
import com.golfrecorder.wearsync.WearSync
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataItemBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

class RoundRecordingService : Service() {

    private lateinit var container: AppContainer
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // 아래 값들은 메인 스레드(onStartCommand)와 serviceScope의 여러 스레드가 함께 읽고 쓴다 — 다른 스레드가 쓴 값을
    // 바로 보도록 @Volatile로 둔다.
    @Volatile private var roundId: Long = -1
    @Volatile private var courseId: Long = -1
    // 워치에서 누른 버튼이 GPS를 못 잡아 기록되지 않았을 때, 그 시각을 남겨뒀다가
    // pushState()에서 워치로 실어 보낸다(워치는 이 값이 바뀌면 진동으로 알려준다).
    @Volatile private var lastFailedAt: Long = 0L
    // 폰이 지금까지 처리한 워치 액션 중 가장 큰 큐 시퀀스 — pushState()에서 워치로 실어 보내, 워치가 "이 상태에는
    // 그 액션들이 이미 반영됐다"고 알게 한다(워치의 낙관적 표시와 겹쳐 이중으로 보이는 걸 막는다).
    @Volatile private var lastProcessedSeq: Long = 0L
    // 큐에 쌓인 DataItem들을 시퀀스(경로 접미사) 순서대로, 반드시 하나씩 순서대로
    // 처리하기 위한 잠금 — onDataChanged가 여러 번 겹쳐 호출돼도 increment/decrement가
    // 뒤섞여 적용되지 않도록 한다.
    private val actionQueueMutex = Mutex()
    // 이미 적용한 큐 시퀀스 — 같은 아이템이 "변경 이벤트"와 "시작할 때 밀린 것 훑기"([drainQueuedActions]) 양쪽으로
    // 들어와도 타수가 두 번 올라가지 않게 한다. actionQueueMutex를 잡은 상태에서만 읽고 쓴다.
    private val processedSeqs = mutableSetOf<Long>()

    /** 워치가 큐에 넣은 액션 하나. DataItem 버퍼는 release()하면 못 읽으므로 필요한 값만 미리 꺼내 둔다. */
    private data class QueuedAction(
        val seq: Long,
        val uri: android.net.Uri,
        val action: String?,
        val watchLocation: AppLatLng?,
        val queuedHole: Int?,
    )

    private val dataListener = DataClient.OnDataChangedListener { events ->
        val pending = mutableListOf<QueuedAction>()
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val uri = event.dataItem.uri
            val path = uri.path.orEmpty()
            // 워치 배터리 상태 — 10%/5% 미만 경고를 폰 알림으로 보여준다(WatchBatteryNotifier 참고).
            if (path == WearSync.BATTERY_PATH) {
                val batteryMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                WatchBatteryNotifier.onReport(
                    this@RoundRecordingService,
                    level = batteryMap.getInt(WearSync.KEY_BATTERY_LEVEL, 0),
                    warning = batteryMap.getInt(WearSync.KEY_BATTERY_WARNING, WearSync.BATTERY_WARNING_NONE),
                )
                continue
            }
            toQueuedActionOrNull(event.dataItem)?.let(pending::add)
        }
        events.release()
        if (pending.isEmpty()) return@OnDataChangedListener
        serviceScope.launch { processQueuedActions(pending) }
    }

    /** 큐 경로의 DataItem이면 [QueuedAction]으로 바꾸고, 아니면(상태·배터리 등) null. */
    private fun toQueuedActionOrNull(item: DataItem): QueuedAction? {
        val path = item.uri.path.orEmpty()
        if (!path.startsWith(WearSync.ACTION_QUEUE_PATH_PREFIX)) return null
        val seq = path.substringAfterLast('/').toLongOrNull() ?: return null
        val map = DataMapItem.fromDataItem(item).dataMap
        val hasLat = map.containsKey(WearSync.KEY_QUEUED_LAT)
        val hasLng = map.containsKey(WearSync.KEY_QUEUED_LNG)
        return QueuedAction(
            seq = seq,
            uri = item.uri,
            action = map.getString(WearSync.KEY_QUEUED_ACTION),
            watchLocation = if (hasLat && hasLng) {
                AppLatLng(map.getDouble(WearSync.KEY_QUEUED_LAT), map.getDouble(WearSync.KEY_QUEUED_LNG))
            } else {
                null
            },
            queuedHole = if (map.containsKey(WearSync.KEY_QUEUED_HOLE)) map.getInt(WearSync.KEY_QUEUED_HOLE) else null,
        )
    }

    /**
     * 큐 아이템들을 시퀀스 순서대로 하나씩 적용하고 지운다.
     *
     * [roundStartedAt]을 주면(서비스 시작 때 밀린 것을 훑는 경우) 그 시각보다 먼저 눌린 아이템은 적용하지 않고
     * 지우기만 한다 — 지난 라운드에서 처리되지 못하고 남은 입력이 새 라운드의 같은 번호 홀에 들어가는 걸 막는다.
     */
    private suspend fun processQueuedActions(items: List<QueuedAction>, roundStartedAt: Long? = null) {
        if (items.isEmpty()) return
        actionQueueMutex.withLock {
            // 아직 어느 라운드인지 모르면(onStartCommand 전) 손대지 않는다. 예전에는 여기서 적용도 못 한 채 지워져
            // 입력이 사라졌다 — 그대로 두면 라운드 정보가 들어온 뒤 drainQueuedActions()가 가져간다.
            if (roundId <= 0 || courseId <= 0) return
            for (item in items.sortedBy { it.seq }) {
                if (roundStartedAt != null && isWatchActionFromBeforeRound(item.seq, roundStartedAt)) {
                    Log.w(TAG, "drop watch action from before this round seq=${item.seq} action=${item.action}")
                } else if (item.action != null && processedSeqs.add(item.seq)) {
                    handleAction(item.action, item.watchLocation, item.queuedHole, item.seq)
                }
                try {
                    Wearable.getDataClient(this@RoundRecordingService).deleteDataItems(item.uri).await()
                } catch (e: Exception) {
                    Log.e(TAG, "deleteDataItems FAILED uri=${item.uri}", e)
                }
            }
        }
    }

    /**
     * 서비스가 없던 사이 워치에서 눌러 쌓인 액션을 한 번 훑어서 처리한다.
     *
     * 리스너는 등록된 뒤에 "바뀐" 아이템만 알려준다. 폰 앱 프로세스가 죽어 있던 동안(메모리 부족, 강제 종료 등)
     * 워치에서 누른 입력은 이미 동기화돼 폰에 와 있어도 변경 이벤트가 다시 나지 않아서, 라운드 화면을 다시 열어
     * 서비스가 살아나도 영영 처리되지 않았다(워치 화면에는 반영된 것처럼 보이는데 폰에는 기록이 없는 상태).
     */
    private suspend fun drainQueuedActions() {
        if (roundId <= 0) return
        val roundStartedAt = container.roundRepository.getRoundWithHoleRecords(roundId).first()?.round?.playedAt
            ?: return
        val queued = mutableListOf<QueuedAction>()
        var items: DataItemBuffer? = null
        try {
            items = Wearable.getDataClient(this).dataItems.await()
            for (item in items) {
                toQueuedActionOrNull(item)?.let(queued::add)
            }
        } catch (e: Exception) {
            Log.e(TAG, "drainQueuedActions FAILED", e)
            return
        } finally {
            items?.release()
        }
        if (queued.isEmpty()) return
        Log.d(TAG, "drainQueuedActions found=${queued.size}")
        processQueuedActions(queued, roundStartedAt)
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        container = AppContainer.getInstance(applicationContext)
        Wearable.getDataClient(this).addListener(dataListener)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action} roundId=${intent?.getLongExtra(EXTRA_ROUND_ID, -1)} courseId=${intent?.getLongExtra(EXTRA_COURSE_ID, -1)}")
        // 라운드 정보 없이 갱신 요청(ACTION_REFRESH)만 받아 새로 만들어진 서비스는 할 일이 없다 — 그대로 두면 "라운딩
        // 기록 중" 알림만 띄우고 GPS를 계속 폴링하는 좀비가 된다. refreshState()가 서비스가 없으면 요청을 보내지 않지만
        // (끝난 라운드 리뷰에서 ◀▶를 누르면 실제로 이렇게 만들어졌었다) 그래도 들어오면 바로 끝낸다.
        if (intent?.action == ACTION_REFRESH && roundId <= 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        // ACTION_REFRESH는 폰에서 타수/홀이 바뀔 때마다 오므로, 위치 구독이 실패했더라도 여기서 매번
        // 재시도해두면 다시 살아난다. 이미 구독 중이면 start()가 즉시 리턴하므로 반복 호출해도 안전하다.
        LocationTracker.start(applicationContext)
        if (intent?.action == ACTION_REFRESH) {
            serviceScope.launch { pushState() }
            // START_STICKY를 쓰면 시스템이 메모리 부족으로 프로세스를 죽였다가 나중에
            // intent 없이 재시작시키는데, 그 경우 roundId/courseId를 알 방법이 없어
            // -1로 남는다 — 그러면 handleAction/pushState가 전부 조용히 no-op되면서도
            // GPS는 계속 폴링하는 "좀비" 서비스가 된다(불필요한 배터리 소모). 라운드
            // 화면을 다시 열면 RoundPlayScreen이 유효한 값으로 다시 start()를 호출해
            // 정상 복구되므로, 자동 재시작에 의존하지 않는 게 더 안전하다.
            return START_NOT_STICKY
        }
        roundId = intent?.getLongExtra(EXTRA_ROUND_ID, -1) ?: -1
        courseId = intent?.getLongExtra(EXTRA_COURSE_ID, -1) ?: -1
        serviceScope.launch {
            pushState()
            // 서비스가 없던 사이 워치에서 눌러 쌓인 입력이 있으면 지금 처리한다.
            drainQueuedActions()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        Wearable.getDataClient(this).removeListener(dataListener)
        WatchBatteryNotifier.clear(this)
        LocationTracker.stop(applicationContext)
        // 스코프를 취소하기 전에 "라운드 종료" 상태가 실제로 전송 완료(혹은 타임아웃)되도록
        // 기다린다 — serviceScope.launch { ... }로 던지고 바로 cancel()하면 코루틴이
        // 실행되기 전에 취소돼 워치에 마지막 상태가 전달되지 않는 경우가 있었다.
        runBlocking {
            withTimeoutOrNull(2000) {
                pushState(roundActive = false)
            }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    /** [seq]는 이 액션의 큐 시퀀스 — 적용을 마친(또는 낡아서 버린) 뒤 상태를 보내기 직전에 [lastProcessedSeq]로
     * 올려서, 워치가 그 액션이 이 상태에 반영됐다는 걸 상태와 함께 알게 한다. */
    private suspend fun handleAction(action: String, watchLocation: AppLatLng?, queuedHole: Int?, seq: Long) {
        if (roundId <= 0 || courseId <= 0) return
        val holeNumber = container.roundRepository.getCurrentHoleNumber(roundId) ?: return
        // 워치가 누른 때 보던 홀이 지금 홀과 다르면 낡은 입력(워치가 꺼져 있다가 늦게 재연결된 경우 등)이라
        // 버린다 — 이전 홀의 워치 GPS 좌표가 다른 홀 샷으로 들어가거나 홀이 또 넘어가는 걸 막는다. 호출한 쪽이
        // 큐 아이템은 지우므로 여기서는 처리 완료만 알리고 워치 화면을 현재 상태로 맞춰준다.
        if (isStaleWatchAction(queuedHole, holeNumber)) {
            Log.w(TAG, "drop stale watch action=$action queuedHole=$queuedHole currentHole=$holeNumber")
            lastProcessedSeq = maxOf(lastProcessedSeq, seq)
            pushState()
            return
        }
        when (action) {
            WearSync.ACTION_INCREMENT_TO_GREEN -> incrementStroke(holeNumber, ShotPhase.TO_GREEN, watchLocation)
            WearSync.ACTION_DECREMENT_TO_GREEN -> decrementStroke(holeNumber, ShotPhase.TO_GREEN)
            WearSync.ACTION_INCREMENT_SHORT_GAME -> incrementStroke(holeNumber, ShotPhase.SHORT_GAME, watchLocation)
            WearSync.ACTION_DECREMENT_SHORT_GAME -> decrementStroke(holeNumber, ShotPhase.SHORT_GAME)
            WearSync.ACTION_INCREMENT_PUTT -> incrementStroke(holeNumber, ShotPhase.PUTT, watchLocation)
            WearSync.ACTION_DECREMENT_PUTT -> decrementStroke(holeNumber, ShotPhase.PUTT)
            WearSync.ACTION_NEXT_HOLE -> changeHole(holeNumber + 1)
            WearSync.ACTION_PREV_HOLE -> changeHole(holeNumber - 1)
        }
        // 타수가 바뀐 홀, 또는 방금 들어간 홀의 hole_records를 맞춘다(홀을 못 넘겼으면 지금 홀 그대로).
        syncHoleRecord(container.roundRepository.getCurrentHoleNumber(roundId) ?: holeNumber)
        lastProcessedSeq = maxOf(lastProcessedSeq, seq)
        pushState()
    }

    /**
     * [holeNumber]의 타수를 샷·벌타 기록에서 다시 구해 hole_records에 저장한다.
     *
     * 결과(요약)·기록 화면의 홀별 타수와 합계는 hole_records를 읽는데, 그 표는 폰의 라운드 화면
     * (RoundPlayViewModel)이 열려 있을 때만 쓰였다. 라운드 화면에서 뒤로 나온 채(이 서비스는 계속 산다) 워치로만
     * 치면 샷은 저장되는데 hole_records에는 그 홀이 없거나 옛 값으로 남아, 결과 화면에서 홀이 빠지거나 타수가
     * 틀리게 보였다. 그래서 워치 입력을 처리할 때마다 여기서도 같은 계산(RoundPlayViewModel.loadHole과 동일)으로
     * 써 둔다. 폰 화면이 열려 있으면 양쪽이 같은 값을 쓰게 되고, 저장은 타수 컬럼만 갱신하는 방식이라 해가 없다.
     *
     * 읽기와 쓰기를 한 트랜잭션으로 묶는 이유: 그 사이에 폰에서 타수를 바꾸면 여기서 읽은 옛 값이 폰이 쓴 새 값을
     * 덮어쓸 수 있다.
     */
    private suspend fun syncHoleRecord(holeNumber: Int) {
        try {
            val par = container.courseRepository.getCourseWithHoles(courseId).first()
                ?.holes?.find { it.holeNumber == holeNumber }?.par ?: 4
            container.database.withTransaction {
                // 그 사이 라운드가 지워졌으면 쓰지 않는다 — 없는 라운드에 쓰면 FK 위반으로 죽는다.
                if (container.roundRepository.getCurrentHoleNumber(roundId) == null) return@withTransaction
                val shots = container.shotRepository.getShotsOnce(roundId, holeNumber)
                val penalties = container.penaltyRepository.getPenaltiesOnce(roundId, holeNumber)
                val toGreen = StrokeCalculator.currentTotal(shots, penalties, ShotPhase.TO_GREEN)
                val shortGame = StrokeCalculator.currentTotal(shots, penalties, ShotPhase.SHORT_GAME)
                val putt = StrokeCalculator.currentTotal(shots, penalties, ShotPhase.PUTT)
                container.roundRepository.saveHoleRecord(roundId, holeNumber, par, toGreen, shortGame + putt, putt)
            }
        } catch (e: Exception) {
            Log.e(TAG, "syncHoleRecord FAILED hole=$holeNumber", e)
        }
    }

    private suspend fun incrementStroke(holeNumber: Int, phase: ShotPhase, watchLocation: AppLatLng?) {
        val shots = container.shotRepository.getShots(roundId, holeNumber).first()
        val penalties = container.penaltyRepository.getPenalties(roundId, holeNumber).first()
        val newValue = StrokeCalculator.currentTotal(shots, penalties, phase) + 1
        // 이 라운드가 워치 기준이면 워치가 그 순간 실어 보낸 좌표를 그대로 쓰고(못
        // 받았으면 실패로 처리 — 카트에 남겨둔 폰 위치로 조용히 대체하면 위치가
        // 부정확한 채로 기록되는 게 더 나쁘다), 폰 기준이면 기존처럼 폰이 계속
        // 추적해온 위치를 쓴다.
        val locationSource = container.roundRepository.getLocationSource(roundId)
        val loc = if (locationSource == LocationSource.WATCH.name) {
            watchLocation
        } else if (LocationCapture.hasPermission(this)) {
            LocationTracker.latestLocation(this)
        } else {
            null
        }
        if (loc != null) {
            container.shotRepository.recordShot(roundId, holeNumber, phase, newValue, loc.lat, loc.lng)
        } else {
            // 폰 쪽(RoundPlayScreen)은 이 경우 Toast로 바로 알려주지만, 워치는 텍스트를
            // 띄우기 부담스러운 화면이라 대신 이 시각을 다음 pushState()에 실어 보내
            // 진동으로 알려준다.
            lastFailedAt = System.currentTimeMillis()
        }
    }

    private suspend fun decrementStroke(holeNumber: Int, phase: ShotPhase) {
        val shots = container.shotRepository.getShots(roundId, holeNumber).first()
        val penalties = container.penaltyRepository.getPenalties(roundId, holeNumber).first()
        val currentTotal = StrokeCalculator.currentTotal(shots, penalties, phase)
        if (currentTotal <= 0) return
        // 마지막 이벤트가 실제 샷일 때만 지울 게 있다 — 벌타였다면(shots에 없음) 조용히 무시한다.
        val hasMatchingShot = shots.any { it.phase == phase.name && it.shotIndex == currentTotal }
        if (hasMatchingShot) {
            container.shotRepository.removeShot(roundId, holeNumber, phase, currentTotal)
        }
    }

    private suspend fun changeHole(newHoleNumber: Int) {
        val course = container.courseRepository.getCourseWithHoles(courseId).first() ?: return
        val holeCount = course.holes.size
        if (newHoleNumber < 1 || (holeCount > 0 && newHoleNumber > holeCount)) return
        container.roundRepository.updateCurrentHoleNumber(roundId, newHoleNumber)
    }

    private suspend fun pushState(roundActive: Boolean = true) {
        if (roundId <= 0) return
        val dataMapRequest = PutDataMapRequest.create(WearSync.STATE_PATH).apply {
            dataMap.putBoolean(WearSync.KEY_ROUND_ACTIVE, roundActive)
            dataMap.putLong(WearSync.KEY_UPDATED_AT, System.currentTimeMillis())
            dataMap.putLong(WearSync.KEY_LAST_FAILED_AT, lastFailedAt)
            dataMap.putLong(WearSync.KEY_LAST_PROCESSED_SEQ, lastProcessedSeq)
            if (roundActive && courseId > 0) {
                val holeNumber = container.roundRepository.getCurrentHoleNumber(roundId) ?: 1
                val course = container.courseRepository.getCourseWithHoles(courseId).first()
                val hole = course?.holes?.find { it.holeNumber == holeNumber }
                val holeCount = course?.holes?.size ?: 18
                val parByHole = course?.holes.orEmpty().associate { it.holeNumber to it.par }
                val shots = container.shotRepository.getShots(roundId, holeNumber).first()
                val penalties = container.penaltyRepository.getPenalties(roundId, holeNumber).first()
                dataMap.putInt(WearSync.KEY_HOLE_NUMBER, holeNumber)
                dataMap.putInt(WearSync.KEY_PAR, hole?.par ?: 4)
                dataMap.putInt(WearSync.KEY_HOLE_COUNT, holeCount)
                // 홀별 파 — 워치가 홀 이동을 폰 확인 전에 먼저 보여줄 때 그 홀의 파를 알 수 있게(코스에 없는 홀은 4).
                dataMap.putIntegerArrayList(WearSync.KEY_HOLE_PARS, ArrayList((1..holeCount).map { parByHole[it] ?: 4 }))
                dataMap.putInt(
                    WearSync.KEY_STROKES_TO_GREEN,
                    StrokeCalculator.currentTotal(shots, penalties, ShotPhase.TO_GREEN),
                )
                // 워치는 그린까지/숏게임/퍼팅 세 줄을 따로 보여준다(구버전 워치는 퍼팅 줄만 읽는다).
                dataMap.putInt(
                    WearSync.KEY_STROKES_SHORT_GAME,
                    StrokeCalculator.currentTotal(shots, penalties, ShotPhase.SHORT_GAME),
                )
                dataMap.putInt(
                    WearSync.KEY_STROKES_PUTT,
                    StrokeCalculator.currentTotal(shots, penalties, ShotPhase.PUTT),
                )
                // 워치 "합계"와 "홀 이동" 화면용 — hole_records가 아니라 샷·벌타에서 구한다
                // (WatchRoundSummaryCalculator 참고). 파는 위에서 읽은 코스 홀의 파.
                val roundShots = container.shotRepository.getShotsForRound(roundId).first()
                val roundPenalties = container.penaltyRepository.getPenaltiesForRound(roundId).first()
                val summary = WatchRoundSummaryCalculator.calculate(
                    currentHoleNumber = holeNumber,
                    parByHole = parByHole,
                    shots = roundShots,
                    penalties = roundPenalties,
                )
                dataMap.putInt(WearSync.KEY_SCORE_BEFORE, summary.scoreBefore)
                summary.previousHole?.let { previous ->
                    dataMap.putInt(WearSync.KEY_PREV_HOLE_STROKES, previous.strokes)
                    dataMap.putInt(WearSync.KEY_PREV_HOLE_PAR, previous.par)
                }
                val locationSource = container.roundRepository.getLocationSource(roundId)
                dataMap.putBoolean(WearSync.KEY_USE_WATCH_LOCATION, locationSource == LocationSource.WATCH.name)
            }
        }.setUrgent()
        try {
            val result = Wearable.getDataClient(this).putDataItem(dataMapRequest.asPutDataRequest()).await()
            Log.d(TAG, "pushState success uri=${result.uri} roundActive=$roundActive")
        } catch (e: Exception) {
            Log.e(TAG, "pushState FAILED roundActive=$roundActive", e)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_recording),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.recording_title))
            .setContentText(getString(R.string.recording_text))
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .build()
    }

    companion object {
        private const val TAG = "RoundRecordingService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "round_recording"
        private const val EXTRA_ROUND_ID = "extra_round_id"
        private const val EXTRA_COURSE_ID = "extra_course_id"
        private const val ACTION_REFRESH = "com.golfrecorder.service.ACTION_REFRESH"

        /** 위치 권한이 없으면 시작하지 않는다 — Android 14+는 권한 없이 위치 타입 포그라운드 서비스를 띄우면
         * startForeground()에서 SecurityException으로 앱이 죽는다. 권한을 받은 뒤 다시 부르면 된다. */
        fun start(context: Context, roundId: Long, courseId: Long) {
            if (!LocationCapture.hasPermission(context)) {
                Log.w(TAG, "start skipped: no location permission")
                return
            }
            val intent = Intent(context, RoundRecordingService::class.java)
                .putExtra(EXTRA_ROUND_ID, roundId)
                .putExtra(EXTRA_COURSE_ID, courseId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RoundRecordingService::class.java))
        }

        /** 서비스가 떠 있을 때만 상태 갱신을 요청한다. 서비스가 없는데 startService로 부르면 새로 만들어져서(라운드
         * 정보 없이) "라운딩 기록 중" 알림을 띄우고 GPS를 폴링하는 좀비가 된다 — 끝난 라운드를 리뷰하며 ◀▶를 누를
         * 때마다 그랬다. 앱 프로세스 하나에서만 도는 서비스라 같은 프로세스의 플래그로 판단한다. */
        fun refreshState(context: Context) {
            if (!running) return
            val intent = Intent(context, RoundRecordingService::class.java).setAction(ACTION_REFRESH)
            context.startService(intent)
        }

        @Volatile
        private var running = false
    }
}
