package com.golfrecorder.ui.course

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.golfrecorder.R
import com.golfrecorder.data.local.entity.CourseEntity
import com.golfrecorder.data.repository.CourseRepository
import com.golfrecorder.data.repository.CourseYoutubeLinkRepository
import com.golfrecorder.domain.model.YoutubeCategory
import com.golfrecorder.ui.common.CourseRatingRow
import com.golfrecorder.ui.common.MoreBelowIndicator
import com.golfrecorder.ui.common.PrimaryCtaButton
import com.golfrecorder.ui.theme.GolfTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ShareLinkViewModel(
    courseRepository: CourseRepository,
    private val courseYoutubeLinkRepository: CourseYoutubeLinkRepository,
) : ViewModel() {
    /** null이면 아직 읽는 중. 순서는 코스 관리·코스 선택과 같다. */
    val courses: StateFlow<List<CourseEntity>?> =
        courseRepository.getCourses().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _isAdding = MutableStateFlow(false)
    val isAdding: StateFlow<Boolean> = _isAdding.asStateFlow()

    private val _added = MutableStateFlow(false)
    val added: StateFlow<Boolean> = _added.asStateFlow()

    /** 제목·썸네일은 저장하면서 oEmbed로 받아 온다 — 실패해도 링크는 저장된다. */
    fun addLink(courseId: Long, url: String, category: YoutubeCategory) {
        if (_isAdding.value || _added.value) return
        _isAdding.value = true
        viewModelScope.launch {
            courseYoutubeLinkRepository.addLink(courseId = courseId, url = url, category = category)
            _added.value = true
        }
    }
}

class ShareLinkViewModelFactory(
    private val courseRepository: CourseRepository,
    private val courseYoutubeLinkRepository: CourseYoutubeLinkRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        ShareLinkViewModel(courseRepository, courseYoutubeLinkRepository) as T
}

/** 유튜브에서 공유한 영상([url])을 넣을 코스를 고르는 화면 — 코스를 누르면 분류를 고르는 확인 창이 뜬다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareLinkScreen(
    viewModel: ShareLinkViewModel,
    url: String,
    onAdded: (courseName: String) -> Unit,
    onOpenApp: () -> Unit,
    onBack: () -> Unit,
) {
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val isAdding by viewModel.isAdding.collectAsStateWithLifecycle()
    val added by viewModel.added.collectAsStateWithLifecycle()
    var selectedCourse by remember { mutableStateOf<CourseEntity?>(null) }

    val courseFallbackName = stringResource(R.string.section_course)
    LaunchedEffect(added) {
        if (added) onAdded(selectedCourse?.name ?: courseFallbackName)
    }

    selectedCourse?.takeIf { !isAdding }?.let { course ->
        AddYoutubeLinkDialog(
            title = stringResource(R.string.share_add_to, course.name),
            initialQuery = course.name,
            initialUrl = url,
            searchEnabled = false,
            onDismiss = { selectedCourse = null },
            onConfirm = { confirmedUrl, category, _ -> viewModel.addLink(course.id, confirmedUrl, category) },
        )
    }

    Scaffold(
        containerColor = GolfTokens.Background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_choose_course), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val list = courses ?: return@Scaffold
        when {
            isAdding -> Text(
                stringResource(R.string.share_adding),
                color = GolfTokens.TextPrimary,
                modifier = Modifier.padding(padding).padding(16.dp),
            )
            list.isEmpty() -> Column(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
                Text(
                    stringResource(R.string.share_no_courses),
                    color = GolfTokens.TextPrimary,
                )
                Spacer(Modifier.height(16.dp))
                PrimaryCtaButton(text = stringResource(R.string.open_app), onClick = onOpenApp)
            }
            else -> Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                val listState = rememberLazyListState()
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { course ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = GolfTokens.MinTouchTarget)
                                .clickable { selectedCourse = course }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                course.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = GolfTokens.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            CourseRatingRow(rating = course.rating, difficulty = course.difficulty)
                        }
                        HorizontalDivider()
                    }
                }
                MoreBelowIndicator(listState = listState, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}
