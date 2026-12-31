package com.ytdsedutech.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.roundToInt

private const val MAX_FILE_BYTES = 25 * 1024 * 1024
private const val TEXT_PREVIEW_BYTES = 128 * 1024

private data class PublishedMaterial(
    val id: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val path: String,
)

internal fun publishedFilePath(id: String, path: String): String? {
    val canonicalId = try {
        UUID.fromString(id).toString()
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (id != canonicalId) return null
    return path.takeIf { it == "/api/materials/$canonicalId/file" }
}

private object MaterialsApi {
    suspend fun list(category: String): List<PublishedMaterial> = withContext(Dispatchers.IO) {
        get("/api/materials") { input ->
            val bytes = java.io.ByteArrayOutputStream()
            input.copyLimitedTo(bytes, 4 * 1024 * 1024)
            val entries = JSONArray(bytes.toString("UTF-8"))
            buildList {
                for (index in 0 until entries.length()) {
                    val item = entries.optJSONObject(index) ?: continue
                    if (!item.optBoolean("published") || item.optString("category") != category) continue
                    val file = item.optJSONObject("file") ?: continue
                    val path = publishedFilePath(item.optString("id"), file.optString("url")) ?: continue
                    val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                    add(PublishedMaterial(item.optString("id"), title, file.optString("name"), file.optString("type"), path))
                }
            }
        }
    }

    suspend fun download(material: PublishedMaterial, destination: File) =
        withContext(Dispatchers.IO) {
            get(material.path) { input ->
                destination.outputStream().use { input.copyLimitedTo(it, MAX_FILE_BYTES) }
            }
        }

    private fun <T> get(path: String, read: (InputStream) -> T): T {
        val baseUrl = BuildConfig.MATERIALS_API_URL
        if (baseUrl.isBlank()) throw IOException("The materials server is not configured.")
        val connection = URI.create(baseUrl + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) throw MaterialUnavailable()
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Request failed.")
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.copyLimitedTo(output: OutputStream, limit: Int) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) return
            total += count
            if (total > limit) throw IOException("The response is too large.")
            output.write(buffer, 0, count)
        }
    }
}

private class MaterialUnavailable : IOException()

@Composable
internal fun PublishedMaterials(category: String) {
    var materials by remember(category) { mutableStateOf<List<PublishedMaterial>>(emptyList()) }
    var message by remember(category) { mutableStateOf<Int?>(R.string.api_materials_loading) }
    var loading by remember(category) { mutableStateOf(true) }
    var refresh by remember(category) { mutableIntStateOf(0) }
    var opened by remember(category) { mutableStateOf<PublishedMaterial?>(null) }
    val downloads = downloadsViewModel()
    val downloadState by downloads.state.collectAsStateWithLifecycle()
    LaunchedEffect(category) { downloads.clearError() }
    LaunchedEffect(category, refresh) { downloads.loadAvailable() }

    LaunchedEffect(category, refresh) {
        loading = true
        materials = emptyList()
        message = R.string.api_materials_loading
        try {
            materials = MaterialsApi.list(category)
            message = if (materials.isEmpty()) R.string.api_materials_empty else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = R.string.api_materials_error
        } finally {
            loading = false
        }
    }

    val pdfOnly = category == "Free PDFs" || category == "Paid PDFs"
    val paid = category == "Paid PDFs"
    var filter by remember(category) { mutableIntStateOf(0) }
    Spacer(Modifier.height(12.dp))
    if (!pdfOnly) StudyFilters(listOf(R.string.study_all, R.string.study_pdf, R.string.study_images, R.string.study_notes), filter) { filter = it }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(stringResource(R.string.study_latest), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface)
        TextButton(onClick = { refresh++ }, enabled = !loading) { Text(stringResource(R.string.api_materials_refresh)) }
    }
    val visible = materials.filter {
        when (if (pdfOnly) 1 else filter) {
            1 -> it.mimeType == "application/pdf"
            2 -> it.mimeType.startsWith("image/")
            3 -> it.mimeType.startsWith("text/")
            else -> true
        }
    }
    if (visible.isEmpty()) Text(stringResource(message ?: R.string.study_no_files), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (paid && visible.isNotEmpty()) Text(stringResource(R.string.paid_pdf_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
    downloadState.error?.let { DownloadErrorText(it) }
    visible.forEach { material ->
        Surface(onClick = { opened = material }, enabled = !paid, color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val icon = when {
                    material.mimeType.startsWith("image/") -> 11
                    material.mimeType.startsWith("text/") -> 9
                    else -> 2
                }
                Surface(shape = MaterialTheme.shapes.medium, color = androidx.compose.ui.graphics.Color.White) {
                    StudyArt(icon, Modifier.size(46.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(material.title, style = MaterialTheme.typography.titleMedium)
                    Text(material.fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!paid) Text(stringResource(R.string.api_materials_open), color = MaterialTheme.colorScheme.primary)
            }
        }
        // The server decides which files may be downloaded (not Paid PDFs or tests).
        downloadState.available[material.id]?.let { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DownloadButton(item, downloadState) { downloads.download(item) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    opened?.let { MaterialFileDialog(it) { opened = null } }
}

@Composable
private fun MaterialFileDialog(material: PublishedMaterial, onDismiss: () -> Unit) {
    val cache = LocalContext.current.cacheDir
    var file by remember(material) { mutableStateOf<File?>(null) }
    var message by remember(material) { mutableIntStateOf(R.string.api_materials_opening) }
    LaunchedEffect(material) {
        var temporary: File? = null
        try {
            val destination = File.createTempFile("study-material-", ".preview", cache)
            temporary = destination
            MaterialsApi.download(material, destination)
            file = destination
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: MaterialUnavailable) {
            message = R.string.api_materials_unavailable
        } catch (_: Exception) {
            message = R.string.api_materials_open_error
        } finally {
            temporary?.delete()
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text(material.title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                val openedFile = file
                if (openedFile == null) Text(stringResource(message)) else FilePreview(openedFile, material)
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.api_materials_close)) }
            }
        }
    }
}

private data class FileContent(
    val bitmap: Bitmap? = null,
    val text: String? = null,
    val pages: Int = 0,
    val truncated: Boolean = false,
)

@Composable
private fun FilePreview(file: File, material: PublishedMaterial) {
    var page by remember(file) { mutableIntStateOf(0) }
    var content by remember(file, page) { mutableStateOf<FileContent?>(null) }
    var failed by remember(file, page) { mutableStateOf(false) }
    LaunchedEffect(file, page) {
        try {
            content = withContext(Dispatchers.IO) {
                when {
                    material.mimeType == "application/pdf" -> renderPdf(file, page)
                    material.mimeType.startsWith("image/") -> FileContent(bitmap = decodeImage(file))
                    material.mimeType.startsWith("text/") -> {
                        val buffer = ByteArray(minOf(file.length(), TEXT_PREVIEW_BYTES.toLong()).toInt())
                        java.io.DataInputStream(file.inputStream()).use { it.readFully(buffer) }
                        val text = buffer.toString(Charsets.UTF_8)
                        FileContent(text = text, truncated = file.length() > TEXT_PREVIEW_BYTES)
                    }
                    else -> throw IOException("Unsupported preview.")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val current = content
    when {
        failed -> Text(stringResource(R.string.api_materials_preview_error))
        current == null -> Text(stringResource(R.string.api_materials_preview_loading))
        current.bitmap != null -> Image(
            bitmap = current.bitmap.asImageBitmap(),
            contentDescription = if (current.pages > 0) stringResource(R.string.api_materials_pdf_page, page + 1) else material.title,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
        )
        current.text != null -> Text(
            current.text,
            modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
        )
    }
    if (current?.truncated == true) Text(stringResource(R.string.api_materials_truncated))
    if (current != null && current.pages > 1) {
        Text(stringResource(R.string.api_materials_page, page + 1, current.pages))
        Row {
            TextButton(onClick = { page-- }, enabled = page > 0) { Text(stringResource(R.string.api_materials_previous)) }
            TextButton(onClick = { page++ }, enabled = page + 1 < current.pages) { Text(stringResource(R.string.api_materials_next)) }
        }
    }
}

private fun renderPdf(file: File, pageIndex: Int): FileContent {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try {
        PdfRenderer(descriptor)
    } catch (failure: Exception) {
        descriptor.close()
        throw failure
    }
    return renderer.use { pdf ->
        pdf.openPage(pageIndex).use { page ->
            val scale = minOf(2f, 1600f / maxOf(page.width, page.height))
            val bitmap = Bitmap.createBitmap(
                (page.width * scale).roundToInt().coerceAtLeast(1),
                (page.height * scale).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            FileContent(bitmap = bitmap, pages = pdf.pageCount)
        }
    }
}

internal fun decodeImage(file: File): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    if (options.outWidth < 1 || options.outHeight < 1) throw IOException("Invalid image.")
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeFile(file.path, options) ?: throw IOException("Invalid image.")
}
