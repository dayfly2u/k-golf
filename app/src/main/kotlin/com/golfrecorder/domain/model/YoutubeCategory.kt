package com.golfrecorder.domain.model

import androidx.annotation.StringRes
import com.golfrecorder.R

enum class YoutubeCategory(@param:StringRes val labelRes: Int) {
    ROUND(R.string.category_round),
    COURSE(R.string.category_course),
}
