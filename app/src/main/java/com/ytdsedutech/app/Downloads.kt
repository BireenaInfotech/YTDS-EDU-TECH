package com.ytdsedutech.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.DownloadItem
import com.ytdsedutech.app.ui.viewmodel.DownloadError
import com.ytdsedutech.app.ui.viewmodel.DownloadsUiState
import com.ytdsedutech.app.ui.viewmodel.DownloadsViewModel
import java.io.File

/** One instance for the whole app, so a download goes on when the student changes the screen. */
@Composable
internal fun downloadsViewModel(): DownloadsViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        DownloadsViewModel(
            RetrofitClient.apiService,
            AuthRepository(RetrofitClient.apiService, context),
            // Private to the app and not copied to cloud backups.
            File(context.noBackupFilesDir, "downloads")
        )
    }
}

/** Download button, progress, or "Saved" for one study material. */
@Composable
internal fun DownloadButton(item: DownloadItem, state: DownloadsUiState, onDownload: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    when {
        item.id in state.running -> Row(
            Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            val percent = state.running[item.id]
            if (percent != null) {
                Text(stringResource(R.string.downloads_percent, percent), color = colors.primary)
            }
        }
        state.saved.any { it.id == item.id } -> Text(
            stringResource(R.string.downloads_saved),
            Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            color = colors.onSurfaceVariant
        )
        else -> TextButton(onClick = onDownload) {
            Icon(painterResource(R.drawable.ic_profile_download), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.downloads_download))
        }
    }
}

@Composable
internal fun DownloadErrorText(error: DownloadError) {
    Text(
        error.message ?: stringResource(R.string.downloads_failed),
        Modifier.padding(vertical = 6.dp),
        color = MaterialTheme.colorScheme.error
    )
}

@Composable
fun DownloadsScreen(onBrowse: () -> Unit) {
    val vm = downloadsViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<Pair<String, File>?>(null) }
    LaunchedEffect(Unit) {
        vm.clearError()
        vm.loadMine()
    }

    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 580.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(stringResource(R.string.profile_downloads), style = type.headlineLarge,
                fontWeight = FontWeight.ExtraBold, color = colors.onBackground)
            Text(stringResource(R.string.downloads_subtitle), color = colors.onSurfaceVariant)
            state.error?.let { DownloadErrorText(it) }
            if (state.offline) {
                Text(stringResource(R.string.downloads_offline), color = colors.onSurfaceVariant)
                TextButton(onClick = vm::loadMine) { Text(stringResource(R.string.downloads_retry)) }
            }
            state.saved.forEach { item ->
                DownloadCard(item, onClick = { vm.fileOf(item)?.let { opened = item.title to it } ?: vm.loadMine() }) {
                    TextButton(onClick = { vm.remove(item) }) { Text(stringResource(R.string.downloads_remove)) }
                }
            }
            if (state.notOnPhone.isNotEmpty()) {
                Text(stringResource(R.string.downloads_not_on_phone), style = type.titleMedium, color = colors.onBackground)
                state.notOnPhone.forEach { item ->
                    DownloadCard(item, onClick = null) { DownloadButton(item, state) { vm.download(item) } }
                }
            }
            if (state.saved.isEmpty() && state.notOnPhone.isEmpty()) {
                if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                else NoDownloads(onBrowse)
            }
        }
    }
    opened?.let { (title, file) ->
        Dialog(onDismissRequest = { opened = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            FileReader(title, file, onBack = { opened = null })
        }
    }
}

@Composable
private fun DownloadCard(item: DownloadItem, onClick: (() -> Unit)?, action: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick ?: {}, enabled = onClick != null, shape = RoundedCornerShape(16.dp), color = colors.surface) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_profile_document), null, tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(localizedCategoryTitle(item.category), color = colors.onSurfaceVariant)
            }
            action()
        }
    }
}

@Composable
private fun NoDownloads(onBrowse: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFFFFE9C8)) {
                StudyArt(2, Modifier.size(100.dp).padding(10.dp))
            }
            Text(stringResource(R.string.downloads_empty_title), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Button(onClick = onBrowse) { Text(stringResource(R.string.categories_title)) }
        }
    }
}
