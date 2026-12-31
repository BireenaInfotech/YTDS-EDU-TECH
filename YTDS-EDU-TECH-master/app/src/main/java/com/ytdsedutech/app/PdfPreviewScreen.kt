package com.ytdsedutech.app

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Navy = Color(0xFF07133D)
private val RoyalBlue = Color(0xFF287BFF)
private val Cyan = Color(0xFF27D9FF)
private val White = Color.White
private val SoftBlue = Color(0xFFB8CEFF)
private val DarkCard = Color(0xFF132257)

@Composable
fun PdfPreviewScreen(
    title: String,
    description: String?,
    category: String?,
    fileSize: String?,
    uploadDate: String?,
    price: Double? = null, // null means Free
    isUnlocked: Boolean = false,
    onBack: () -> Unit,
    onOpenFullViewer: () -> Unit,
    onPurchaseClick: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Navy)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(onClick = onBack) {
                    Text("← Back", color = Cyan, fontSize = 16.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "PDF Details",
                    color = White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(16.dp))

            // Thumbnail / First Page Placeholder
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📄", fontSize = 64.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (price == null || isUnlocked) "Page 1 Preview" else "Document Preview (Locked)",
                            color = SoftBlue,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Information Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        title,
                        color = White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )

                    if (!category.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = Cyan.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                category,
                                color = Cyan,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (!description.isNullOrBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Description",
                            color = White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            description,
                            color = SoftBlue,
                            fontSize = 14.sp
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Divider(color = Color.White.copy(alpha = 0.1f))
                    Spacer(Modifier.height(16.dp))

                    // Meta Info
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("File Size", color = SoftBlue.copy(alpha = 0.7f), fontSize = 12.sp)
                            Text(fileSize ?: "Unknown", color = White, fontSize = 14.sp)
                        }
                        Column {
                            Text("Upload Date", color = SoftBlue.copy(alpha = 0.7f), fontSize = 12.sp)
                            Text(uploadDate ?: "N/A", color = White, fontSize = 14.sp)
                        }
                        Column {
                            Text("Access", color = SoftBlue.copy(alpha = 0.7f), fontSize = 12.sp)
                            Text(
                                if (price == null) "Free" else "₹$price",
                                color = if (price == null) Cyan else Color(0xFFFFB74D),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            // Action Button
            if (price == null || isUnlocked) {
                Button(
                    onClick = onOpenFullViewer,
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("Read Full PDF", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onPurchaseClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9800)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("Unlock PDF for ₹$price", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    "Purchasing functionality will be available in an upcoming update. Access is currently locked.",
                    color = SoftBlue.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}
