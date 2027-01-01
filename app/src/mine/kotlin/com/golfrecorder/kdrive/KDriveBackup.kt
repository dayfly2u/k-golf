package com.golfrecorder.kdrive

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.golfrecorder.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * 매달 1일 00:10(한국 시간)에 지난달까지의 기록을 집 PC의 k-drive(File Browser)에 한 번 올린다 — 월간 활동 리포트용.
 * 올라가는 곳: app-backups/<지난달 YYYY-MM>/k-golf/
 * 주소와 계정은 커밋하지 않는 local.properties(kdrive.backup.*)에서만 읽고, 비어 있으면 아무것도 하지 않는다.
 * 일곱 앱이 같은 코드를 쓴다(kdrive-monthly-backup skill) — 고칠 때는 skill의 원본도 같이 고친다.
 */
object KDriveBackup {
    private const val APP = "k-golf"
    internal const val KEY_RUN_DATE = "run_date"
    internal val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

    /** 앱 시작 때 호출. 다음 1일 예약이 이미 있으면 그대로 둔다(KEEP). */
    fun ensureScheduled(context: Context) = scheduleAfter(context, ZonedDateTime.now(ZONE))

    /**
     * [after] 다음에 오는 1일 00:10 작업을 건다. 작업 이름에 날짜가 들어가므로, 지난 1일 작업이 아직 재시도 중이어도
     * 서로 밀어내지 않는다.
     */
    internal fun scheduleAfter(context: Context, after: ZonedDateTime) {
        if (BuildConfig.KDRIVE_BACKUP_URL.isBlank()) return
        val runAt = nextRunAt(after)
        val delay = Duration.between(ZonedDateTime.now(ZONE), runAt).toMillis().coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<KDriveBackupWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_RUN_DATE to runAt.toLocalDate().toString()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("kdrive_backup_${runAt.toLocalDate()}", ExistingWorkPolicy.KEEP, request)
    }

    internal fun nextRunAt(now: ZonedDateTime): ZonedDateTime {
        val thisMonth = now.withDayOfMonth(1).withHour(0).withMinute(10).withSecond(0).withNano(0)
        return if (thisMonth.isAfter(now)) thisMonth else thisMonth.plusMonths(1)
    }

    /** 1일에 올리는 것은 지난달 기록이다. 재시도로 며칠 늦어져도 폴더가 바뀌지 않게 예약 날짜로 정한다. */
    internal fun monthFolder(runDate: LocalDate): String = runDate.minusMonths(1).toString().take(7)

    internal fun upload(context: Context, runDate: LocalDate) {
        val workDir = File(context.cacheDir, "kdrive_backup").apply { deleteRecursively(); mkdirs() }
        try {
            val files = prepareFiles(context, workDir)
            val token = request("login", null, "application/json") { connection ->
                val body = """{"username":"${BuildConfig.KDRIVE_BACKUP_USER}","password":"${BuildConfig.KDRIVE_BACKUP_PASSWORD}"}"""
                    .toByteArray()
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            files.forEach { file ->
                val path = "resources/${monthFolder(runDate)}/$APP/${file.name}?override=true"
                request(path, token, "application/octet-stream") { connection ->
                    connection.setFixedLengthStreamingMode(file.length())
                    connection.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
                }
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    /** 앱이 켜져 있어도 안전한 DB 한 파일짜리 사본(-wal/-shm 없음). */
    private fun prepareFiles(context: Context, workDir: File): List<File> {
        val copy = File(workDir, "golf_recorder.db")
        SQLiteDatabase.openDatabase(
            context.getDatabasePath(copy.name).path,
            null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
        ).use { it.execSQL("VACUUM INTO '${copy.path}'") }
        return listOf(copy)
    }

    private fun request(path: String, token: String?, contentType: String, send: (HttpURLConnection) -> Unit): String {
        val connection = URL("${BuildConfig.KDRIVE_BACKUP_URL.trimEnd('/')}/api/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", contentType)
            if (token != null) connection.setRequestProperty("X-Auth", token)
            send(connection)
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("k-drive 응답 $code")
            return connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }
}

class KDriveBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val runDate = inputData.getString(KDriveBackup.KEY_RUN_DATE)?.let(LocalDate::parse) ?: return@withContext Result.failure()
        // 이번 업로드가 어떻게 되든 다음 달 예약은 끊기지 않게 먼저 건다.
        KDriveBackup.scheduleAfter(applicationContext, runDate.plusDays(1).atStartOfDay(KDriveBackup.ZONE))
        try {
            KDriveBackup.upload(applicationContext, runDate)
            Log.i(TAG, "업로드 완료 $runDate")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "업로드 실패 (${runAttemptCount + 1}번째)", e)
            // PC나 Tailscale이 꺼져 있을 수 있다 — 15분부터 간격을 늘려 이틀쯤 다시 해 본다.
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val TAG = "KDriveBackup"
        const val MAX_RETRIES = 12
    }
}
