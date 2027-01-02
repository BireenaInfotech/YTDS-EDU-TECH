package com.ytdsedutech.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ProfileBlue = Color(0xFF1E40AF)
private val PanelShape = RoundedCornerShape(20.dp)

@Composable
private fun ProfilePage(
    @StringRes title: Int,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // The main tab already receives its insets from the navigation scaffold.
    val insets = if (onBack == null) Modifier else Modifier.safeDrawingPadding().imePadding()
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(insets),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 580.dp).fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_profile_back),
                            stringResource(R.string.profile_back), tint = MaterialTheme.colorScheme.onBackground)
                    }
                }
                Text(stringResource(title), color = MaterialTheme.colorScheme.onBackground, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun ProfilePanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(MaterialTheme.colorScheme.surface), content = content)
}

@Composable
private fun ProfileSection(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Text(
        stringResource(title), color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
    ProfilePanel(content)
}

@Composable
fun ProfileScreen(
    studentName: String,
    studentEmail: String,
    onOpenProfilePage: (String) -> Unit,
    onSettings: () -> Unit,
    onNotifications: () -> Unit,
    onDisable: () -> Unit,
    onLogout: () -> Unit
) {
    ProfilePage(R.string.profile_title) {
        Row(
            Modifier.fillMaxWidth().clip(PanelShape)
                .background(Brush.linearGradient(listOf(Color(0xFF142C78), Color(0xFF2563EB))))
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProfilePhoto(studentEmail)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(studentName, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(studentEmail, color = Color(0xFFE0F4F1), fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onOpenProfilePage("EditProfile") },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = ProfileBlue),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_profile_edit), null, Modifier.size(16.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.profile_edit))
                }
            }
        }
        ProfileSection(R.string.profile_account) {
            ProfileMenuItem(R.string.profile_personal_details, R.drawable.ic_profile_person) {
                onOpenProfilePage("PersonalDetails")
            }
            ProfileMenuItem(R.string.profile_downloads, R.drawable.ic_profile_download) {
                onOpenProfilePage("Downloads")
            }
            ProfileMenuItem(R.string.profile_notifications, R.drawable.ic_profile_bell, onClick = onNotifications)
            ProfileMenuItem(R.string.profile_settings, R.drawable.ic_profile_preferences, last = true, onClick = onSettings)
        }
        ProfileSection(R.string.profile_help_policies) {
            ProfileMenuItem(R.string.profile_help_support, R.drawable.ic_profile_help) {
                onOpenProfilePage("HelpSupport")
            }
            ProfileMenuItem(R.string.profile_privacy_policy, R.drawable.ic_profile_shield) {
                onOpenProfilePage("PrivacyPolicy")
            }
            ProfileMenuItem(R.string.profile_terms_conditions, R.drawable.ic_profile_document, last = true) {
                onOpenProfilePage("TermsConditions")
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Icon(painterResource(R.drawable.ic_profile_logout), null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.profile_logout))
        }
        TextButton(onClick = onDisable, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.profile_disable_account), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
internal fun ProfileMenuItem(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    last: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text(stringResource(title), modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Icon(painterResource(R.drawable.ic_profile_next), null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun InfoLine(@StringRes label: Int, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Text(value.ifBlank { stringResource(R.string.profile_value_missing) },
            color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProfileButton(@StringRes title: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Spacer(Modifier.height(18.dp))
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Text(stringResource(title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PersonalDetailsScreen(
    name: String, email: String, mobile: String, district: String, state: String,
    onBack: () -> Unit, onEdit: () -> Unit
) {
    ProfilePage(R.string.profile_personal_details, onBack) {
        ProfilePanel {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                InfoLine(R.string.field_full_name, name)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoLine(R.string.field_email, email)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoLine(R.string.field_mobile, mobile)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoLine(R.string.field_district, district)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoLine(R.string.field_state, state)
            }
        }
        ProfileButton(R.string.profile_edit, onClick = onEdit)
        Text(stringResource(R.string.profile_device), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp))
    }
}

@Composable
fun EditProfileScreen(
    initialName: String,
    email: String,
    initialMobile: String,
    initialDistrict: String,
    initialState: String,
    onBack: () -> Unit,
    saving: Boolean,
    serverError: String?,
    onSave: (String, String, String, String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var mobile by rememberSaveable { mutableStateOf(initialMobile) }
    var district by rememberSaveable { mutableStateOf(initialDistrict) }
    var stateValue by rememberSaveable { mutableStateOf(initialState) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    val hasChanges = name != initialName || mobile != initialMobile ||
        district != initialDistrict || stateValue != initialState
    val invalidName = name.isBlank()
    val invalidMobile = mobile.trim().length != 10 || !mobile.trim().all(Char::isDigit)

    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(onBack = requestBack)

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.profile_discard_title)) },
            text = { Text(stringResource(R.string.profile_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onBack()
                }) { Text(stringResource(R.string.profile_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.profile_keep_editing))
                }
            }
        )
    }

    ProfilePage(R.string.profile_edit, requestBack) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfilePhoto(email, size = 96.dp, background = ProfileBlue)
            Text(stringResource(R.string.profile_photo_hint), color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp)
        }
        ProfilePanel {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileInput(R.string.field_full_name, name, error = if (submitted && invalidName) R.string.profile_name_required else null) {
                    name = it
                }
                // The email is the login identity, so it cannot be changed here.
                ProfileInput(R.string.field_email, email, KeyboardType.Email, enabled = false) {}
                ProfileInput(R.string.field_mobile, mobile, KeyboardType.Phone,
                    error = if (submitted && invalidMobile) R.string.profile_mobile_invalid else null) {
                    mobile = it
                }
                ProfileInput(R.string.field_district, district) { district = it }
                ProfileInput(R.string.field_state, stateValue) { stateValue = it }
            }
        }
        if (serverError != null) {
            Text(serverError, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
        ProfileButton(R.string.profile_save, enabled = !saving) {
            submitted = true
            if (!invalidName && !invalidMobile) {
                onSave(name.trim(), mobile.trim(), district.trim(), stateValue.trim())
            }
        }
    }
}

@Composable
private fun ProfileInput(
    @StringRes label: Int,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    @StringRes error: Int? = null,
    enabled: Boolean = true,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        isError = error != null,
        supportingText = if (error != null) { { Text(stringResource(error)) } } else null
    )
}
