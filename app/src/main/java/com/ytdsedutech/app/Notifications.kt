package com.ytdsedutech.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.repository.NotificationSettings
import com.ytdsedutech.app.domain.model.AppNotification
import com.ytdsedutech.app.ui.viewmodel.NotificationsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One instance for the bell on Home and for the list. */
@Composable
internal fun notificationsViewModel(): NotificationsViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        NotificationsViewModel(
            RetrofitClient.apiService,
            AuthRepository(RetrofitClient.apiService, context),
            NotificationSettings(context)
        )
    }
}

internal fun formatMoment(milliseconds: Long): String =
    SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(milliseconds))

/** The phone notification switch: its value, and what to do when it is changed. */
@Composable
internal fun notificationSwitch(): Pair<Boolean, (Boolean) -> Unit> {
    val activity = LocalActivity.current
    val context = LocalContext.current.applicationContext
    val settings = remember { NotificationSettings(context) }
    var active by remember { mutableStateOf(settings.active) }
    fun refresh() {
        active = settings.active
        NotificationWorker.update(context)
    }
    // Also after coming back from Android's own settings.
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    fun canAskAgain() = activity != null && Build.VERSION.SDK_INT >= 33 &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
    fun openPhoneSettings() {
        val intent = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
        activity?.startActivity(intent)
    }
    var couldAskBefore by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refresh()
        // Android no longer shows its question after two refusals: only its settings help then.
        if (!granted && !couldAskBefore && !canAskAgain()) openPhoneSettings()
    }
    return active to { on ->
        settings.wanted = on
        refresh()
        if (on && !settings.active) {
            if (Build.VERSION.SDK_INT >= 33) {
                couldAskBefore = canAskAgain()
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else openPhoneSettings()
        }
    }
}

@Composable
fun NotificationsScreen(onOpenCategory: (String) -> Unit, onOpenSupport: () -> Unit, onBack: () -> Unit) {
    val vm = notificationsViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val (onPhone, setOnPhone) = notificationSwitch()
    LaunchedEffect(Unit) {
        vm.load(reading = true)
        NotificationWorker.clear(context)
    }
    val colors = MaterialTheme.colorScheme

    AppBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = colors.primary) }
            Text(stringResource(R.string.notifications_title), color = colors.onSurface, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            if (!onPhone) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.notifications_phone_off), Modifier.weight(1f), color = colors.onSurfaceVariant)
                    TextButton(onClick = { setOnPhone(true) }) { Text(stringResource(R.string.notifications_turn_on)) }
                }
                Spacer(Modifier.height(8.dp))
            }
            state.error?.let {
                Text(it, color = colors.error)
                TextButton(onClick = { vm.load(reading = true) }) { Text(stringResource(R.string.downloads_retry)) }
            }
            if (state.items.isEmpty() && state.error == null) {
                if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
                else Text(stringResource(R.string.notifications_empty), color = colors.onSurfaceVariant)
            }
            state.items.forEach { item ->
                val action = when {
                    item.kind == "reply" -> onOpenSupport
                    item.kind == "material" && learningCategories.any { it.id == item.category } -> {
                        { onOpenCategory(item.category.orEmpty()) }
                    }
                    else -> null
                }
                NotificationCard(item, isNew = item.id in state.newIds, onClick = action)
            }
        }
    }
}

@Composable
private fun NotificationCard(item: AppNotification, isNew: Boolean, onClick: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val (title, text) = notificationText(LocalContext.current, item)
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHigh
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row {
                Text(title, Modifier.weight(1f), color = colors.onSurface, fontWeight = FontWeight.Bold)
                if (isNew) Badge { Text(stringResource(R.string.notifications_new)) }
            }
            if (text.isNotBlank()) Text(text, color = colors.onSurface)
            Text(formatMoment(item.created_ms), color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}
