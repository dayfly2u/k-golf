package com.golfrecorder

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.golfrecorder.data.repository.extractYoutubeUrl
import com.golfrecorder.di.AppContainer
import com.golfrecorder.ui.course.ShareLinkScreen
import com.golfrecorder.ui.course.ShareLinkViewModel
import com.golfrecorder.ui.course.ShareLinkViewModelFactory
import com.golfrecorder.ui.theme.GolfTheme

/** 유튜브 앱의 "공유"로 받은 영상을 코스에 추가하는 화면. store 매니페스트에만 등록돼 있다. 공유한 글은 어떤 앱이든
 * 보낼 수 있으므로 유튜브 영상 주소만 꺼내 쓴다. */
class ShareLinkActivity : ComponentActivity() {

    private val viewModel: ShareLinkViewModel by viewModels {
        val container = AppContainer.getInstance(applicationContext)
        ShareLinkViewModelFactory(container.courseRepository, container.courseYoutubeLinkRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = extractYoutubeUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (url == null) {
            Toast.makeText(this, getString(R.string.share_only_youtube), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContent {
            GolfTheme {
                ShareLinkScreen(
                    viewModel = viewModel,
                    url = url,
                    onAdded = { courseName ->
                        Toast.makeText(this, getString(R.string.share_added, courseName), Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    onOpenApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        )
                        finish()
                    },
                    onBack = { finish() },
                )
            }
        }
    }
}
