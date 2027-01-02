package com.ytdsedutech.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.ApiResult
import com.ytdsedutech.app.domain.model.PastAttempt
import com.ytdsedutech.app.domain.model.StudentProgress
import com.ytdsedutech.app.ui.viewmodel.PracticeKind
import kotlin.math.roundToInt

/** My Progress of one connected category: only that category's tests, from the server. */
@Composable
internal fun ProgressScreen(
    kind: PracticeKind,
    categoryId: String,
    /** Translated name. */
    category: String,
    onPractice: () -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    var result by remember(kind) { mutableStateOf<ApiResult<StudentProgress>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(kind, reload) {
        result = null
        val api = RetrofitClient.apiService
        result = AuthRepository(api, context).withAuth { token ->
            if (kind.isAi) api.getBookProgress(token, kind.section) else api.getExamProgress(token, kind.section)
        }
    }

    AppBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.practice_back, category)) }
            StudyBanner(categoryId, stringResource(R.string.feature_progress))
            Spacer(Modifier.height(16.dp))
            when (val r = result) {
                null -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator() }
                is ApiResult.Error -> {
                    Text(r.message, color = errorColor)
                    Spacer(Modifier.height(12.dp))
                    if (r.code == 401) PremiumButton(stringResource(R.string.auth_login), onLogin)
                    else PremiumButton(stringResource(R.string.practice_try_again), { reload++ })
                }
                is ApiResult.Success -> ProgressContent(r.data, onPractice)
            }
        }
    }
}

private val PanelShape = RoundedCornerShape(22.dp)

@Composable
private fun ProgressContent(progress: StudentProgress, onPractice: () -> Unit) {
    val hasTests = progress.tests_taken > 0
    Column(
        Modifier.fillMaxWidth().clip(PanelShape)
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, cardColor)))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ScoreRing(progress.average_percent, 148.dp, 13.dp) {
            Text("${progress.average_percent}%", color = textColor, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            Text(stringResource(R.string.progress_average), color = mutedColor, fontSize = 13.sp)
        }
        Spacer(Modifier.height(18.dp))
        if (hasTests) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("${progress.tests_taken}", stringResource(R.string.progress_tests))
                Stat("${progress.best_percent}%", stringResource(R.string.progress_best))
            }
        } else {
            Text(stringResource(R.string.progress_empty), color = textColor, textAlign = TextAlign.Center)
        }
    }
    Spacer(Modifier.height(16.dp))
    PremiumButton(stringResource(if (hasTests) R.string.progress_practice_more else R.string.progress_first_test), onPractice)
    if (hasTests) {
        Text(
            stringResource(R.string.progress_recent), color = textColor, fontSize = 19.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 24.dp, bottom = 6.dp)
        )
        progress.recent.forEach { AttemptCard(it) }
    }
}

/** Fills up to [percent] when it appears. The text inside carries the value for screen readers. */
@Composable
private fun ScoreRing(percent: Int, size: Dp, stroke: Dp, content: @Composable ColumnScope.() -> Unit) {
    val fill = remember { Animatable(0f) }
    LaunchedEffect(percent) { fill.animateTo(percent.coerceIn(0, 100) / 100f, tween(800)) }
    val color = accentColor
    val track = color.copy(alpha = 0.18f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            val topLeft = Offset(width / 2, width / 2)
            val arc = Size(this.size.width - width, this.size.height - width)
            drawArc(track, 0f, 360f, false, topLeft, arc, style = Stroke(width))
            if (fill.value > 0f) {
                drawArc(color, -90f, 360f * fill.value, false, topLeft, arc, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

@Composable
private fun RowScope.Stat(value: String, label: String) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = 0.45f))
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = accentColor, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = mutedColor, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AttemptCard(attempt: PastAttempt) {
    val percent = if (attempt.total_questions == 0) 0 else (attempt.score * 100f / attempt.total_questions).roundToInt()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(cardColor).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScoreRing(percent, 56.dp, 5.dp) {
            Text("$percent%", color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(attempt.title, color = textColor, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatDate(attempt.submitted_on), color = mutedColor, fontSize = 12.sp)
            if (attempt.status == "timed_out") {
                Text(stringResource(R.string.progress_timed_out), color = warningColor, fontSize = 12.sp)
            }
        }
        Text(
            stringResource(R.string.progress_score_fraction, attempt.score, attempt.total_questions),
            color = accentColor, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold
        )
    }
}
