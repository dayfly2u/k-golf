package com.golfrecorder.ui.course

import com.golfrecorder.ui.common.dragContainer
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.golfrecorder.R
import com.golfrecorder.data.local.entity.CourseEntity
import com.golfrecorder.data.local.entity.CourseYoutubeLinkEntity
import com.golfrecorder.data.repository.CourseRepository
import com.golfrecorder.data.repository.CourseYoutubeLinkRepository
import com.golfrecorder.domain.model.CourseSortMode
import com.golfrecorder.ui.common.CourseRatingRow
import com.golfrecorder.ui.common.GolfCard
import com.golfrecorder.ui.common.MoreBelowIndicator
import com.golfrecorder.ui.common.PrimaryCtaButton
import com.golfrecorder.ui.common.SortToggle
import com.golfrecorder.ui.common.dragElevation
import com.golfrecorder.ui.common.dragHandle
import com.golfrecorder.ui.common.VideoThumbnail
import com.golfrecorder.ui.common.rememberDragDropListState
import com.golfrecorder.ui.theme.GolfTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CourseManageViewModel(
    private val courseRepository: CourseRepository,
    private val courseYoutubeLinkRepository: CourseYoutubeLinkRepository,
) : ViewModel() {
    val courses: StateFlow<List<CourseEntity>> = courseRepository.getCourses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 코스 정렬 방식(내가 정한 순서 / 별점순) — 마지막으로 고른 값이 남고 홈의 코스순도 이걸 따른다. */
    val sortMode: StateFlow<CourseSortMode> = courseRepository.sortMode

    fun setSortMode(mode: CourseSortMode) = courseRepository.setSortMode(mode)

    fun reorder(orderedCourses: List<CourseEntity>) {
        viewModelScope.launch { courseRepository.reorder(orderedCourses) }
    }

    fun getYoutubeLinks(courseId: Long): Flow<List<CourseYoutubeLinkEntity>> =
        courseYoutubeLinkRepository.getLinks(courseId)
}

class CourseManageViewModelFactory(
    private val courseRepository: CourseRepository,
    private val courseYoutubeLinkRepository: CourseYoutubeLinkRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        CourseManageViewModel(courseRepository, courseYoutubeLinkRepository) as T
}

@Composable
private fun ReviewSection(label: String, content: String) {
    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    Text(content, style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseManageScreen(
    viewModel: CourseManageViewModel,
    onAddCourse: () -> Unit,
    onEditCourse: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val sortMode by viewModel.sortMode.collectAsStateWithLifecycle()
    // 순서를 직접 끌어 바꾸는 건 '내가 정한 순서'일 때만 — 별점순에서는 화면 순서가 별점으로 정해지므로 끌어도
    // 저장할 게 없고, 저장하면 사용자가 정해 둔 순서(sortOrder)를 별점 순서로 덮어쓰게 된다.
    val manualOrder = sortMode == CourseSortMode.MANUAL
    var expandedCourseIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val context = LocalContext.current

    var displayCourses by remember { mutableStateOf(courses) }
    val listState = rememberLazyListState()
    val dragState = rememberDragDropListState(
        listState = listState,
        itemCount = { displayCourses.size },
        onMove = { from, to ->
            displayCourses = displayCourses.toMutableList().apply { add(to, removeAt(from)) }
        },
        onReorderFinished = { viewModel.reorder(displayCourses) },
    )
    LaunchedEffect(courses) {
        if (dragState.draggingItemIndex == null) displayCourses = courses
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.courses_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    Text(
                        pluralStringResource(R.plurals.course_count, displayCourses.size, displayCourses.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = GolfTokens.TextSecondary,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
        },
    ) { padding ->
        if (displayCourses.isEmpty()) {
            Column(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
                Text(stringResource(R.string.course_list_empty), color = GolfTokens.TextPrimary)
                Spacer(Modifier.height(16.dp))
                PrimaryCtaButton(
                    text = stringResource(R.string.course_add_new),
                    onClick = onAddCourse,
                    modifier = Modifier.height(GolfTokens.PrimaryButtonHeight),
                )
            }
            return@Scaffold
        }
        Box(modifier = Modifier.padding(padding).fillMaxSize().background(GolfTokens.Background)) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.course_sort), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = GolfTokens.TextPrimary)
                    SortToggle(
                        options = listOf(CourseSortMode.MANUAL to stringResource(R.string.course_sort_manual), CourseSortMode.RATING to stringResource(R.string.course_sort_rating)),
                        selected = sortMode,
                        onSelect = viewModel::setSortMode,
                    )
                }
                Text(
                    if (manualOrder) {
                        stringResource(R.string.course_hint_manual)
                    } else {
                        stringResource(R.string.course_hint_rating)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = GolfTokens.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().dragContainer(dragState),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = GolfTokens.PrimaryButtonHeight + 32.dp,
                        ),
                    ) {
                        itemsIndexed(displayCourses, key = { _, course -> course.id }) { index, course ->
                            val expanded = course.id in expandedCourseIds
                            GolfCard(
                                modifier = Modifier.dragElevation(index, dragState).padding(bottom = 10.dp),
                                onClick = {
                                    expandedCourseIds = if (expanded) {
                                        expandedCourseIds - course.id
                                    } else {
                                        expandedCourseIds + course.id
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(modifier = Modifier.weight(1f)) {
                                        if (manualOrder) {
                                            Icon(
                                                Icons.Filled.Menu,
                                                contentDescription = stringResource(R.string.drag_to_reorder),
                                                // 뒤에 붙은 padding까지 터치 영역이다 — 아이콘(24dp)만으로는 잡기 어려워 위아래로 넓혔다.
                                                modifier = Modifier.dragHandle(index, dragState).padding(top = 10.dp, bottom = 10.dp, end = 12.dp),
                                                tint = GolfTokens.TextSecondary,
                                            )
                                        }
                                        Column {
                                            Text(course.name, fontWeight = FontWeight.Bold, color = GolfTokens.TextPrimary)
                                            CourseRatingRow(rating = course.rating, difficulty = course.difficulty)
                                            val infoLine = listOfNotNull(
                                                course.region?.takeIf { it.isNotBlank() },
                                                course.distance?.takeIf { it.isNotBlank() },
                                                course.travelTime?.takeIf { it.isNotBlank() },
                                            ).joinToString(" | ")
                                            if (infoLine.isNotBlank()) {
                                                Text(infoLine, style = MaterialTheme.typography.bodySmall, color = GolfTokens.TextSecondary)
                                            }
                                            if (!course.oneLineReview.isNullOrBlank()) {
                                                // 한국어는 30자마다 줄을 바꾸고, 영어는 단어 중간이 잘리지 않게 자동 줄바꿈에 맡긴다.
                                                val koreanText = stringResource(R.string.resource_locale) == "ko"
                                                Text(
                                                    if (koreanText) course.oneLineReview.chunked(30).joinToString("\n") else course.oneLineReview,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = GolfTokens.TextSecondary,
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = stringResource(R.string.course_edit),
                                        tint = GolfTokens.TextSecondary,
                                        modifier = Modifier
                                            .clickable { onEditCourse(course.id) }
                                            .padding(4.dp),
                                    )
                                }
                                if (expanded) {
                                    Column(modifier = Modifier.padding(top = 12.dp)) {
                                        val hasDetail = !course.transportInfo.isNullOrBlank() ||
                                            !course.clubhouseInfo.isNullOrBlank() ||
                                            !course.courseInfo.isNullOrBlank()
                                        if (!hasDetail) {
                                            Text(
                                                stringResource(R.string.course_no_detail),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = GolfTokens.TextSecondary,
                                            )
                                        } else {
                                            course.transportInfo?.takeIf { it.isNotBlank() }?.let {
                                                ReviewSection(stringResource(R.string.section_transport), it)
                                                Spacer(Modifier.height(8.dp))
                                            }
                                            course.clubhouseInfo?.takeIf { it.isNotBlank() }?.let {
                                                ReviewSection(stringResource(R.string.section_clubhouse), it)
                                                Spacer(Modifier.height(8.dp))
                                            }
                                            course.courseInfo?.takeIf { it.isNotBlank() }?.let {
                                                ReviewSection(stringResource(R.string.section_course), it)
                                            }
                                        }

                                        val youtubeLinksFlow = remember(course.id) { viewModel.getYoutubeLinks(course.id) }
                                        val youtubeLinks by youtubeLinksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                                        if (youtubeLinks.isNotEmpty()) {
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                stringResource(R.string.youtube_links),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = GolfTokens.FieldGreen,
                                            )
                                            // 시안: 회색 둥근 카드 안에 64x36 썸네일(없으면 진녹색 자리 + 재생 아이콘) + 제목.
                                            youtubeLinks.forEach { link ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth()
                                                        .padding(top = 6.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GolfTokens.Background)
                                                        .clickable {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                                                        }
                                                        .padding(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier.size(width = 64.dp, height = 36.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(GolfTokens.FieldGreenDark),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (link.thumbnailUrl != null) {
                                                            VideoThumbnail(link.thumbnailUrl, width = 64.dp, height = 36.dp)
                                                        } else {
                                                            Icon(
                                                                Icons.Filled.PlayArrow,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(16.dp),
                                                                tint = GolfTokens.CardBackground,
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        link.title ?: link.url,
                                                        modifier = Modifier.weight(1f),
                                                        fontSize = 12.sp,
                                                        lineHeight = 17.sp,
                                                        color = GolfTokens.TextPrimary,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    MoreBelowIndicator(
                        listState = listState,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp),
                    )
                }
            }
            PrimaryCtaButton(
                text = stringResource(R.string.course_add_new),
                onClick = onAddCourse,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .height(GolfTokens.PrimaryButtonHeight),
            )
        }
    }
}
