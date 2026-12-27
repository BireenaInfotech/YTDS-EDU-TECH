package com.ytdsedutech.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
internal fun HomeScreen(
    onOpenCategory: (String) -> Unit,
    onNotifications: () -> Unit,
    onSeeAll: () -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    val query = search.trim()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val categories = if (query.isEmpty()) {
        learningCategories.take(8)
    } else {
        learningCategories.filter {
            stringResource(it.title).contains(query, ignoreCase = true) ||
                stringResource(it.description).contains(query, ignoreCase = true) ||
                it.id.contains(query, ignoreCase = true)
        }
    }

    Box(
        Modifier.fillMaxSize().background(colors.background).imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.app_name),
                        style = typography.labelLarge, color = colors.primary
                    )
                    Text(
                        stringResource(R.string.home_greeting),
                        style = typography.headlineMedium, color = colors.onBackground,
                        fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() }
                    )
                }
                FilledTonalIconButton(onClick = onNotifications, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_profile_bell),
                        stringResource(R.string.profile_notifications)
                    )
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.home_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_home_search), null) },
                trailingIcon = if (search.isNotEmpty()) {
                    {
                        IconButton(onClick = { search = "" }) {
                            Icon(
                                painterResource(R.drawable.ic_home_clear),
                                stringResource(R.string.home_search_clear)
                            )
                        }
                    }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface
                )
            )

            if (query.isEmpty()) {
                HomeFeature(onSeeAll)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (query.isEmpty()) R.string.home_popular_categories else R.string.home_search_results),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = typography.titleLarge, color = colors.onBackground, fontWeight = FontWeight.Bold
                )
                if (query.isEmpty()) {
                    TextButton(onClick = onSeeAll) {
                        Text(stringResource(R.string.home_see_all))
                        Icon(painterResource(R.drawable.ic_profile_next), null, Modifier.size(18.dp))
                    }
                }
            }
            if (categories.isEmpty()) {
                Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainer) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(stringResource(R.string.home_search_empty), style = typography.titleMedium)
                        Text(stringResource(R.string.home_search_hint), color = colors.onSurfaceVariant)
                    }
                }
            }
            categories.chunked(2).forEach { pair ->
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { category ->
                        CategoryCard(category, Modifier.weight(1f).fillMaxHeight()) {
                            focus.clearFocus()
                            onOpenCategory(category.id)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HomeFeature(onExplore: () -> Unit) {
    val typography = MaterialTheme.typography
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF102454))
    ) {
        Image(
            painterResource(R.drawable.home_study_banner), null,
            Modifier.matchParentSize(), contentScale = ContentScale.Crop,
            alignment = Alignment.CenterEnd
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    0f to Color(0xFF102454),
                    0.52f to Color(0xF5102454),
                    0.69f to Color(0xB5102454),
                    1f to Color(0x18102454)
                )
            )
        )
        Column(
            Modifier.fillMaxWidth(0.73f).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                stringResource(R.string.home_banner_start),
                style = typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White
            )
            Text(
                stringResource(R.string.home_discover),
                style = typography.bodyMedium, color = Color(0xFFE1EAFF)
            )
            Button(
                onClick = onExplore,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF163680)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(stringResource(R.string.categories_title))
                Spacer(Modifier.width(4.dp))
                Icon(painterResource(R.drawable.ic_profile_next), null, Modifier.size(18.dp))
            }
        }
    }
}
