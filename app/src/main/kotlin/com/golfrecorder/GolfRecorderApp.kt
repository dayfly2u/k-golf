package com.golfrecorder

import android.app.Application
import com.kakao.vectormap.KakaoMapSdk

class GolfRecorderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        KakaoMapSdk.init(this, BuildConfig.KAKAO_NATIVE_APP_KEY)
        FlavorFeatures.onAppCreate(this) // mine 빌드: 월간 k-drive 백업 예약, store 빌드: 없음
    }
}
