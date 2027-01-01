package com.golfrecorder

import android.content.Context
import com.golfrecorder.kdrive.KDriveBackup

/** mine 빌드(내 폰용) 전용 기능 연결 — 매달 1일 k-drive 백업. store 빌드에는 같은 이름의 빈 구현이 있다. */
object FlavorFeatures {
    fun onAppCreate(context: Context) {
        KDriveBackup.ensureScheduled(context)
    }
}
