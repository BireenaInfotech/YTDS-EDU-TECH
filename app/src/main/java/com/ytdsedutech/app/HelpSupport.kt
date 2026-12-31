package com.ytdsedutech.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.SupportMessage
import com.ytdsedutech.app.ui.viewmodel.SupportViewModel

/** The same limits as the backend (support/store.py). */
private const val MAX_SUBJECT = 120
private const val MAX_MESSAGE = 2000

@Composable
fun HelpSupportScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: SupportViewModel = viewModel {
        SupportViewModel(RetrofitClient.apiService, AuthRepository(RetrofitClient.apiService, context))
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var subject by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.open() }
    val colors = MaterialTheme.colorScheme

    AppBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = colors.primary) }
            Text(stringResource(R.string.profile_help_support), color = colors.onSurface, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(15.dp))
            Text(stringResource(R.string.support_send_message), color = colors.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            PremiumField(subject, { subject = it.take(MAX_SUBJECT) }, stringResource(R.string.support_subject))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = message,
                onValueChange = { message = it.take(MAX_MESSAGE) },
                label = { Text(stringResource(R.string.support_message)) },
                supportingText = { Text("${message.length} / $MAX_MESSAGE") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 10,
                shape = RoundedCornerShape(15.dp)
            )
            state.error?.let { Text(it, color = colors.error, modifier = Modifier.padding(vertical = 6.dp)) }
            if (state.sent) Text(stringResource(R.string.support_sent), color = colors.primary, modifier = Modifier.padding(vertical = 6.dp))
            Spacer(Modifier.height(6.dp))
            PremiumButton(
                stringResource(if (state.sending) R.string.support_sending else R.string.support_submit),
                {
                    vm.send(subject, message) {
                        subject = ""
                        message = ""
                    }
                },
                enabled = !state.sending && subject.isNotBlank() && message.isNotBlank()
            )
            if (state.messages.isNotEmpty()) {
                SectionTitle(R.string.support_my_messages)
                state.messages.forEach { SupportMessageCard(it) }
            }
            SectionTitle(R.string.support_faq)
            listOf(
                R.string.support_learning_question to R.string.support_learning_answer,
                R.string.support_test_question to R.string.support_test_answer,
                R.string.support_download_question to R.string.support_download_answer,
                R.string.support_sync_question to R.string.support_sync_answer
            ).forEach { (question, answer) ->
                SupportCard {
                    Text(stringResource(question), color = colors.onSurface, fontWeight = FontWeight.Bold)
                    Text(stringResource(answer), color = colors.onSurfaceVariant, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SectionTitle(title: Int) = Text(
    stringResource(title),
    Modifier.padding(top = 22.dp, bottom = 4.dp),
    color = MaterialTheme.colorScheme.primary,
    fontSize = 18.sp,
    fontWeight = FontWeight.Bold
)

@Composable
private fun SupportCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
    }
}

@Composable
private fun SupportMessageCard(item: SupportMessage) {
    val colors = MaterialTheme.colorScheme
    SupportCard {
        Text(item.subject, color = colors.onSurface, fontWeight = FontWeight.Bold)
        Text(item.message, color = colors.onSurface)
        Text(formatMoment(item.created_ms), color = colors.onSurfaceVariant, fontSize = 12.sp)
        if (item.reply == null) {
            Text(stringResource(R.string.support_waiting), color = colors.onSurfaceVariant, fontSize = 13.sp)
        } else {
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
            Text(stringResource(R.string.support_reply), color = colors.primary, fontWeight = FontWeight.Bold)
            Text(item.reply, color = colors.onSurface)
        }
    }
}
