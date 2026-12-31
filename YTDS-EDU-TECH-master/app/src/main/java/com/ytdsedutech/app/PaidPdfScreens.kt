package com.ytdsedutech.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.PaidPdfItem
import com.ytdsedutech.app.ui.viewmodel.PaidPdfViewModel

private val Navy = Color(0xFF07133D)
private val RoyalBlue = Color(0xFF287BFF)
private val Cyan = Color(0xFF27D9FF)
private val White = Color.White
private val SoftBlue = Color(0xFFB8CEFF)

@Composable
fun PaidPdfListScreen(
    onBack: () -> Unit,
    onPreviewPdf: (PaidPdfItem) -> Unit
) {
    val context = LocalContext.current
    val viewModel = remember {
        PaidPdfViewModel(AuthRepository(RetrofitClient.apiService, context))
    }

    val pdfs by viewModel.pdfs.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val error by viewModel.error.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.fetchPaidPdfs()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Navy)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(16.dp)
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
                    "Paid PDFs Library",
                    color = White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(12.dp))

            when {
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Cyan)
                    }
                }
                error != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Failed to load PDFs", color = Color.Red, fontSize = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(error ?: "", color = SoftBlue, fontSize = 12.sp)
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { viewModel.fetchPaidPdfs() },
                                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                            ) {
                                Text("Retry", color = White)
                            }
                        }
                    }
                }
                pdfs.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("💎", fontSize = 48.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("No Paid PDFs Available", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text("Premium PDFs will appear here.", color = SoftBlue, fontSize = 13.sp)
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(pdfs) { pdf ->
                            PaidPdfCard(pdf = pdf, onViewClick = {
                                onPreviewPdf(pdf)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PaidPdfCard(pdf: PaidPdfItem, onViewClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF132257))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Cyan.copy(alpha = 0.2f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🔒", fontSize = 22.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        pdf.title,
                        color = White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!pdf.category.isNullOrBlank()) {
                        Text(
                            pdf.category,
                            color = Cyan,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (!pdf.description.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    pdf.description,
                    color = SoftBlue,
                    fontSize = 13.sp
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Price: ₹${pdf.price}", color = Color(0xFFFFB74D), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (!pdf.fileSize.isNullOrBlank()) {
                        Text("Size: ${pdf.fileSize}", color = SoftBlue.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }

                Button(
                    onClick = onViewClick,
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("View Details", color = White, fontSize = 13.sp)
                }
            }
        }
    }
}
