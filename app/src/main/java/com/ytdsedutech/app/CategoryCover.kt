package com.ytdsedutech.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class CardTone(start: Long, end: Long) {
    Orange(0xFFFFB51B, 0xFFEF6306),
    Blue(0xFF3B82FF, 0xFF163FBA),
    Green(0xFF10BE91, 0xFF026748),
    Purple(0xFFAC6DEE, 0xFF6722B0);

    val gradient = Brush.linearGradient(listOf(Color(start), Color(end)))
}

private fun toneFor(id: String) = when (id) {
    "Science", "English", "Daily Quiz", "Test Pass", "NCERT Test", "Free PDFs" -> CardTone.Orange
    "Mathematics", "Hindi", "Exam Test", "Mock Test", "Study Notes" -> CardTone.Blue
    "General Knowledge", "Computer Knowledge", "Book Test", "Previous Year Papers" -> CardTone.Green
    else -> CardTone.Purple
}

@Composable
internal fun CategoryCover(entry: LearningCategory, modifier: Modifier, open: () -> Unit) {
    val icon = when (entry.id) {
        "Mathematics" -> R.drawable.ic_card_math
        "Previous Year Papers" -> R.drawable.series_book
        "Mock Test" -> R.drawable.ic_profile_document
        else -> entry.icon
    }
    Surface(onClick = open, modifier = modifier, shape = RoundedCornerShape(15.dp), shadowElevation = 3.dp) {
        Box(Modifier.background(toneFor(entry.id).gradient)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x3D180519))))) {
            Icon(painterResource(icon), null,
                Modifier.align(Alignment.TopEnd).offset(9.dp, (-12).dp).rotate(10f).size(78.dp),
                tint = Color.White.copy(alpha = .17f))
            Column(Modifier.fillMaxWidth().heightIn(min = 126.dp)
                .padding(15.dp)) {
                Icon(painterResource(icon), null, Modifier.size(31.dp), tint = Color.White)
                Spacer(Modifier.height(15.dp))
                Text(stringResource(entry.title), color = Color.White,
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(entry.description), style = MaterialTheme.typography.bodySmall,
                    color = Color.White, lineHeight = 16.sp)
            }
        }
    }
}
