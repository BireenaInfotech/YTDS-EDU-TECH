package com.ytdsedutech.app

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val Panel = RoundedCornerShape(14.dp)
private val Success = Color(0xFF10B981)
private val Amber = Color(0xFFFFA51B)

internal fun nextQuestion(answers: IntArray, index: Int): Int {
    if (index < answers.lastIndex) return index + 1
    return answers.indexOf(-1)
}

private fun duration(seconds: Long) = "%02d:%02d".format(seconds / 60, seconds % 60)

@Composable
internal fun PracticeSession(
    title: String,
    questions: List<Pair<String, List<String>>>,
    back: () -> Unit,
    record: (Int) -> Unit
) {
    val count = questions.size
    val colors = MaterialTheme.colorScheme
    var answers by rememberSaveable { mutableStateOf(IntArray(count) { -1 }) }
    var flags by rememberSaveable { mutableStateOf(BooleanArray(count)) }
    var current by rememberSaveable { mutableIntStateOf(0) }
    var started by rememberSaveable { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var finished by rememberSaveable { mutableLongStateOf(-1L) }
    var review by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val submitted = finished >= 0
    val exit: () -> Unit = {
        when {
            review -> review = false
            !submitted && (answers.any { it >= 0 } || flags.any { it }) -> leaving = true
            else -> back()
        }
    }
    BackHandler(onBack = exit)
    if (confirm || leaving) {
        val dismiss = { confirm = false; leaving = false }
        AlertDialog(onDismissRequest = dismiss,
            title = { Text(stringResource(if (leaving) R.string.series_leave else R.string.series_confirm)) },
            text = { Text(if (leaving) stringResource(R.string.series_discard)
                else stringResource(R.string.series_marked, flags.count { it })) },
            dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.series_return)) } },
            confirmButton = {
                Button(onClick = {
                    if (leaving) back() else {
                        finished = SystemClock.elapsedRealtime()
                        record(answers.count { it == 0 })
                        confirm = false
                    }
                }) { Text(stringResource(if (leaving) R.string.series_exit else R.string.quiz_submit)) }
            })
    }
    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().background(colors.background).statusBarsPadding().background(Brush.horizontalGradient(
                listOf(Color(0xFF193BB0), Color(0xFF2563EB)))).padding(end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(exit) {
                    Icon(painterResource(R.drawable.ic_profile_back), stringResource(R.string.profile_back), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(when {
                        review -> R.string.series_answers
                        submitted -> R.string.series_result
                        else -> R.string.feature_practice_test
                    }), color = Color.White, fontSize = 13.sp)
                }
                if (!submitted) SessionClock(started)
            }
        },
        bottomBar = {
            if (!submitted) Surface(shadowElevation = 6.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ answers = answers.copyOf().apply { this[current] = -1 } },
                        enabled = answers[current] != -1, shape = Panel) { Text(stringResource(R.string.series_clear)) }
                    val next = nextQuestion(answers, current)
                    Button({ if (next == -1) confirm = true else current = next },
                        Modifier.weight(1f).heightIn(min = 48.dp), shape = Panel,
                        enabled = next != current) {
                        Text(stringResource(if (next == -1) R.string.quiz_submit else R.string.series_next))
                        Icon(painterResource(R.drawable.ic_profile_next), null, Modifier.size(18.dp))
                    }
                }
            }
        }
    ) { padding ->
        key(current, submitted, review) {
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (submitted) {
                    Performance(questions, answers, (finished - started) / 1000, review, { review = !review }) {
                        answers = IntArray(count) { -1 }
                        flags = BooleanArray(count)
                        current = 0
                        started = SystemClock.elapsedRealtime()
                        finished = -1
                    }
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.series_question, current + 1, count),
                        Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    val flagged = stringResource(R.string.series_flag)
                    repeat(count) { i ->
                        val bg = when {
                            flags[i] -> Amber
                            current == i -> colors.primary
                            answers[i] >= 0 -> colors.primaryContainer
                            else -> colors.surface
                        }
                        Surface(selected = current == i, onClick = { current = i },
                            modifier = Modifier.size(48.dp).semantics { if (flags[i]) stateDescription = flagged }.padding(5.dp), shape = CircleShape,
                            border = if (current == i) BorderStroke(2.dp, colors.primary) else null,
                            color = bg, contentColor = if (flags[i]) Color.Black else contentColorFor(bg)) {
                            Box(contentAlignment = Alignment.Center) { Text((i + 1).toString()) }
                        }
                    }
                }
                val (question, options) = questions[current]
                Surface(shape = Panel, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Text(question, Modifier.padding(18.dp), fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                }
                options.forEachIndexed { i, option ->
                    val checked = answers[current] == i
                    Surface(selected = checked, onClick = { answers = answers.copyOf().apply { this[current] = i } },
                        shape = Panel, color = if (checked) colors.primaryContainer else colors.surface,
                        border = BorderStroke(1.dp, if (checked) colors.primary else colors.outlineVariant)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(30.dp).background(if (checked) colors.primary else colors.surfaceContainer, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text(('A' + i).toString(), color = if (checked) colors.onPrimary else colors.onSurface)
                            }
                            Text(option, Modifier.weight(1f))
                            if (checked) Text("✓", fontWeight = FontWeight.Black, color = colors.primary)
                        }
                    }
                }
                TextButton({ flags = flags.copyOf().apply { this[current] = !this[current] } },
                    Modifier.align(Alignment.End)) {
                    Checkbox(flags[current], null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.series_review))
                }
                Text(stringResource(R.string.quiz_summary, count), color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SessionClock(start: Long) {
    val seconds by produceState(0L, start) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - start) / 1000
            delay(1000)
        }
    }
    Text(duration(seconds), Modifier.background(Color(0xFFB53224), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        color = Color.White, fontWeight = FontWeight.Bold)
}

@Composable
private fun Performance(
    questions: List<Pair<String, List<String>>>, answers: IntArray, seconds: Long,
    review: Boolean, showAnswers: () -> Unit, retry: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val score = answers.count { it == 0 }
    val total = answers.size
    if (review) {
        questions.forEachIndexed { i, (question, options) ->
            Surface(shape = Panel, shadowElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.quiz_question_number, i + 1, question), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.series_yours, options[answers[i]]),
                        color = if (answers[i] == 0) colors.primary else colors.error)
                    if (answers[i] != 0) Text(stringResource(R.string.series_key, options.first()))
                }
            }
        }
        Button(showAnswers) { Text(stringResource(R.string.series_result)) }
        return
    }
    Surface(shape = Panel, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$score / $total", fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text(stringResource(R.string.series_time) + "  " + duration(seconds), color = colors.onSurfaceVariant)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Metric(score.toFloat() / total, Success, R.string.series_accuracy)
        Metric(answers.count { it >= 0 }.toFloat() / total, Amber, R.string.series_complete)
    }
    Surface(shape = Panel, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Triple(R.string.series_correct, score, Success), Triple(R.string.series_wrong, total - score, colors.error))
                .forEach { (label, amount, color) ->
                    Row {
                        Text(stringResource(label), Modifier.weight(1f))
                        Text(amount.toString(), fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = { amount.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().height(8.dp), color = color,
                        trackColor = colors.surfaceContainer, drawStopIndicator = {})
                }
        }
    }
    Button(showAnswers, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = Panel) {
        Text(stringResource(R.string.series_answers))
    }
    OutlinedButton(retry, Modifier.fillMaxWidth(), shape = Panel) { Text(stringResource(R.string.quiz_retry)) }
}

@Composable
private fun RowScope.Metric(value: Float, color: Color, label: Int) {
    Surface(Modifier.weight(1f), shape = Panel, shadowElevation = 2.dp) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { value }, modifier = Modifier.size(90.dp), color = color,
                    strokeWidth = 7.dp, trackColor = MaterialTheme.colorScheme.surfaceContainer)
                Text("${(value * 100).roundToInt()}%", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

// Sample questions use the first option as the answer key.
@Composable
internal fun sampleQuestions() = listOf(
    stringResource(R.string.quiz_improve_question) to listOf(
        stringResource(R.string.quiz_regular_study),
        stringResource(R.string.quiz_avoid_revision),
        stringResource(R.string.quiz_skip_tests),
        stringResource(R.string.quiz_study_once)
    ),
    stringResource(R.string.quiz_after_test_question) to listOf(
        stringResource(R.string.quiz_review_mistakes),
        stringResource(R.string.quiz_ignore_result),
        stringResource(R.string.quiz_close_app),
        stringResource(R.string.quiz_skip_topics)
    ),
    stringResource(R.string.quiz_habit_question) to listOf(
        stringResource(R.string.quiz_daily_revision),
        stringResource(R.string.quiz_no_planning),
        stringResource(R.string.quiz_avoid_questions),
        stringResource(R.string.quiz_last_minute)
    )
)
