
package com.ytdsedutech.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.domain.model.FreePdfItem
import com.ytdsedutech.app.ui.viewmodel.FreePdfViewModel

private val Navy = Color(0xFF07133D)
private val CardBlue = Color(0xFF132257)
private val RoyalBlue = Color(0xFF287BFF)
private val Cyan = Color(0xFF27D9FF)
private val White = Color.White
private val SoftBlue = Color(0xFFB8CEFF)
private val MutedBlue = Color(0xFF8298C9)

@Composable
fun FreePdfListScreen(
    onBack: () -> Unit,
    onPreviewPdf: (FreePdfItem) -> Unit
) {
    val context = LocalContext.current

    val viewModel = remember {
        FreePdfViewModel(
            AuthRepository(RetrofitClient.apiService, context)
        )
    }

    val pdfs by viewModel.pdfs.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val error by viewModel.error.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    LaunchedEffect(Unit) {
        viewModel.fetchFreePdfs()
    }

    val categories = remember(pdfs) {
        listOf("All") + pdfs
            .mapNotNull { it.category?.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()
    }

    val filteredPdfs = remember(pdfs, searchQuery, selectedCategory) {
        pdfs.filter { pdf ->
            val matchesSearch =
                pdf.title.contains(searchQuery, ignoreCase = true) ||
                        (pdf.description?.contains(searchQuery, ignoreCase = true) == true) ||
                        (pdf.category?.contains(searchQuery, ignoreCase = true) == true)

            val matchesCategory =
                selectedCategory == "All" ||
                        pdf.category.equals(selectedCategory, ignoreCase = true)

            matchesSearch && matchesCategory
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Navy)
    ) {
        // Top navigation
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("← Back", color = Cyan, fontSize = 15.sp)
            }

            Spacer(Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Free Library",
                    color = White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Learn more. Pay nothing.",
                    color = SoftBlue,
                    fontSize = 12.sp
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RoyalBlue.copy(alpha = 0.18f)
            ) {
                Text(
                    "FREE",
                    modifier = Modifier.padding(
                        horizontal = 12.dp,
                        vertical = 7.dp
                    ),
                    color = Cyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Search field
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .background(CardBlue, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("⌕", color = Cyan, fontSize = 23.sp)

            Spacer(Modifier.width(10.dp))

            BasicTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = White,
                    fontSize = 14.sp
                ),
                decorationBox = { innerTextField ->
                    Box {
                        if (searchQuery.isEmpty()) {
                            Text(
                                "Search PDFs, subjects or topics...",
                                color = MutedBlue,
                                fontSize = 13.sp
                            )
                        }
                        innerTextField()
                    }
                }
            )

            if (searchQuery.isNotEmpty()) {
                TextButton(
                    onClick = { searchQuery = "" },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Clear", color = Cyan, fontSize = 12.sp)
                }
            }
        }

        // Category filters
        if (!loading && error == null && pdfs.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                items(categories) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = {
                            Text(
                                category,
                                fontSize = 12.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RoyalBlue,
                            selectedLabelColor = White,
                            containerColor = CardBlue,
                            labelColor = SoftBlue
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selectedCategory == category,
                            borderColor = MutedBlue.copy(alpha = 0.3f),
                            selectedBorderColor = RoyalBlue
                        )
                    )
                }
            }
        }

        // Content
        when {
            loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Cyan)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Loading your library...",
                            color = SoftBlue,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            error != null -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text("Something went wrong", color = White, fontSize = 18.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            error ?: "Unable to load PDFs.",
                            color = SoftBlue,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { viewModel.fetchFreePdfs() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RoyalBlue
                            )
                        ) {
                            Text("Try Again", color = White)
                        }
                    }
                }
            }

            pdfs.isEmpty() -> {
                EmptyPdfState(
                    title = "Library is empty",
                    message = "Free PDFs uploaded by the admin will appear here."
                )
            }

            filteredPdfs.isEmpty() -> {
                EmptyPdfState(
                    title = "No results found",
                    message = "Try another search term or category."
                )
            }

            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Available documents",
                            color = White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            "${filteredPdfs.size} PDFs",
                            color = Cyan,
                            fontSize = 12.sp
                        )
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = filteredPdfs,
                            key = { it.id }
                        ) { pdf ->
                            PdfCard(
                                pdf = pdf,
                                onViewClick = { onPreviewPdf(pdf) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPdfState(
    title: String,
    message: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("📚", fontSize = 48.sp)
            Spacer(Modifier.height(16.dp))
            Text(
                title,
                color = White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                color = SoftBlue,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun PdfCard(
    pdf: FreePdfItem,
    onViewClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = CardBlue
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                // Thumbnail
                Box(
                    modifier = Modifier
                        .size(width = 88.dp, height = 112.dp)
                        .background(
                            Color(0xFF20366D),
                            RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!pdf.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = pdf.thumbnailUrl,
                            contentDescription = "${pdf.title} cover",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("PDF", color = Cyan, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Text("DOCUMENT", color = SoftBlue, fontSize = 8.sp)
                        }
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    if (!pdf.category.isNullOrBlank()) {
                        Text(
                            pdf.category.uppercase(),
                            color = Cyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(5.dp))
                    }

                    Text(
                        pdf.title,
                        color = White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 21.sp
                    )

                    if (!pdf.description.isNullOrBlank()) {
                        Spacer(Modifier.height(7.dp))
                        Text(
                            pdf.description,
                            color = SoftBlue,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 3
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            HorizontalDivider(
                color = MutedBlue.copy(alpha = 0.2f)
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!pdf.fileSize.isNullOrBlank()) {
                        Text(
                            "Size: ${pdf.fileSize}",
                            color = SoftBlue,
                            fontSize = 11.sp
                        )
                    }

                    if (!pdf.uploadDate.isNullOrBlank()) {
                        Text(
                            "Uploaded: ${pdf.uploadDate}",
                            color = MutedBlue,
                            fontSize = 10.sp
                        )
                    }
                }

                Button(
                    onClick = onViewClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalBlue
                    ),
                    contentPadding = PaddingValues(
                        horizontal = 18.dp,
                        vertical = 10.dp
                    )
                ) {
                    Text(
                        "Read PDF →",
                        color = White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun PdfViewerScreen(
    pdfUrl: String,
    pdfTitle: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Navy)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("← Back", color = Cyan)
            }

            Spacer(Modifier.width(8.dp))

            Text(
                pdfTitle,
                color = White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(16.dp))

        Card(
            modifier = Modifier
                .fillMaxSize(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = CardBlue
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("📖", fontSize = 58.sp)

                Spacer(Modifier.height(20.dp))

                Text(
                    pdfTitle,
                    color = White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    "Your document is ready to open.",
                    color = SoftBlue,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(24.dp))

                Button(
                    onClick = {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(
                                    Uri.parse(pdfUrl),
                                    "application/pdf"
                                )
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                            errorMessage = null
                        } catch (e: Exception) {
                            errorMessage =
                                "Unable to open PDF. Please install a PDF viewer."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalBlue
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        "Open PDF",
                        color = White,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (errorMessage != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        errorMessage ?: "",
                        color = Color.Red,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
