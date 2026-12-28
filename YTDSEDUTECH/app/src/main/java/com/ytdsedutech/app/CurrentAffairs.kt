package com.ytdsedutech.app

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytdsedutech.app.domain.model.ExamTestSummary
import com.ytdsedutech.app.ui.viewmodel.ExamViewModel
import com.ytdsedutech.app.ui.viewmodel.coverKey
import java.io.Closeable
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PAGE_WIDTH_PX = 1400

/** Files grouped under their date, newest first (the server sorts them). */
@Composable
internal fun CurrentAffairsList(
    items: List<ExamTestSummary>,
    covers: Map<String, ImageBitmap>,
    starting: Pair<String, String>?,
    message: String?,
    onRead: (ExamTestSummary) -> Unit,
    onTest: (ExamTestSummary, String) -> Unit
) {
    Text("Tap an item to read it or take a test.", color = ExSoftBlue)
    message?.let { Text(it, color = ExAmber, modifier = Modifier.padding(vertical = 6.dp)) }
    if (items.isEmpty()) {
        Text(
            "No current affairs yet. Files published from the Admin Panel will appear here.",
            color = ExSoftBlue,
            modifier = Modifier.padding(vertical = 16.dp)
        )
    }
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    items.forEachIndexed { index, item ->
        val canTest = item.can_test != false
        if (index == 0 || items[index - 1].published_on != item.published_on) {
            Text(
                formatDate(item.published_on),
                color = ExCyan,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Show options") { openedId = if (openedId == item.id) null else item.id }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookPoster(covers[coverKey(item)])
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    item.title,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (canTest) "Read • ${item.question_count} MCQs • ${(item.time_limit_seconds + 59) / 60} min" else "Read only",
                    color = ExSoftBlue,
                    fontSize = 12.sp
                )
            }
        }
        if (starting?.first == item.id) {
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = ExCyan, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                Text(
                    if (starting.second == ExamViewModel.READ) "  Opening…"
                    else "  Generating questions… this can take up to a minute.",
                    color = ExCyan,
                    fontSize = 13.sp
                )
            }
        } else if (openedId == item.id) {
            PremiumButton("READ", { onRead(item) }, enabled = starting == null)
            if (canTest) {
                Spacer(Modifier.height(8.dp))
                PremiumButton("TEST IN HINDI", { onTest(item, "hi") }, enabled = starting == null)
                Spacer(Modifier.height(8.dp))
                PremiumButton("TEST IN ENGLISH", { onTest(item, "en") }, enabled = starting == null)
            }
            Spacer(Modifier.height(12.dp))
        }
        HorizontalDivider(color = ExCard)
    }
}

/** "2026-12-29" -> "29 December 2026". */
private fun formatDate(iso: String?): String {
    if (iso == null) return ""
    return try {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso) ?: return iso
        SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(date)
    } catch (_: ParseException) {
        iso
    }
}

private sealed interface Document {
    class Pdf(val pages: PdfPages) : Document
    class Plain(val paragraphs: String) : Document
    data object Broken : Document
}

/** Full-screen reader for a downloaded PDF or text file. */
@Composable
internal fun FileReader(title: String, file: File, onBack: () -> Unit) {
    var document by remember(file) { mutableStateOf<Document?>(null) }
    var zoomed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(file) { document = withContext(Dispatchers.IO) { openDocument(file) } }
    val opened = document
    DisposableEffect(opened) { onDispose { (opened as? Document.Pdf)?.pages?.close() } }

    AppBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("← Back", color = ExCyan) }
                Text(
                    title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (opened is Document.Pdf) {
                    TextButton(onClick = { zoomed = !zoomed }) { Text(if (zoomed) "Zoom out" else "Zoom in", color = ExCyan) }
                }
            }
            when (opened) {
                null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = ExCyan) }
                Document.Broken -> Text("This file cannot be shown.", color = ExRed, modifier = Modifier.padding(20.dp))
                is Document.Plain -> SelectionContainer(Modifier.weight(1f)) {
                    Text(
                        opened.paragraphs,
                        color = Color.White,
                        fontSize = if (zoomed) 20.sp else 16.sp,
                        lineHeight = 26.sp,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
                    )
                }
                is Document.Pdf -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val pageWidth = if (zoomed) maxWidth * 2 else maxWidth
                    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                        LazyColumn(Modifier.width(pageWidth).fillMaxHeight()) {
                            items(opened.pages.count) { PdfPage(opened.pages, it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPage(pages: PdfPages, index: Int) {
    var image by remember(pages, index) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pages, index) { image = withContext(Dispatchers.IO) { pages.render(index)?.asImageBitmap() } }
    val current = image
    if (current == null) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.707f).padding(bottom = 6.dp).background(Color.White))
    } else {
        Image(
            current,
            contentDescription = "Page ${index + 1} of ${pages.count}",
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            contentScale = ContentScale.FillWidth
        )
    }
}

private fun openDocument(file: File): Document = try {
    val head = ByteArray(5)
    val read = file.inputStream().use { it.read(head) }
    if (read == 5 && head.decodeToString() == "%PDF-") Document.Pdf(PdfPages(file))
    else Document.Plain(file.readText().removePrefix("\uFEFF"))
} catch (_: Exception) {
    // PdfRenderer throws several unrelated types for damaged or locked files.
    Document.Broken
}

/** PdfRenderer allows one open page at a time and must not be closed during a render. */
private class PdfPages(file: File) : Closeable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }
    private var closed = false
    val count = renderer.pageCount

    @Synchronized
    fun render(index: Int): Bitmap? {
        if (closed) return null
        return try {
            renderer.openPage(index).use { page ->
                val height = (PAGE_WIDTH_PX.toLong() * page.height / page.width).toInt().coerceIn(1, PAGE_WIDTH_PX * 4)
                Bitmap.createBitmap(PAGE_WIDTH_PX, height, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(android.graphics.Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            renderer.close() // also closes the descriptor
        }
    }
}
