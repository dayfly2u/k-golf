package com.golfrecorder

import android.content.Context

/** store 빌드(Google Play용) — 내 k-drive로 올리는 백업은 넣지 않는다. */
object FlavorFeatures {
    fun onAppCreate(context: Context) = Unit
}
