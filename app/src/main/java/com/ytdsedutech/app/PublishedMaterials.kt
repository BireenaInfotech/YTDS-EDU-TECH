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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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
    val title: String,
    val fileName: String,
    val mimeType: String,
    val path: String,
)

private object MaterialsApi {
    suspend fun list(category: String): List<PublishedMaterial> = withContext(Dispatchers.IO) {
        get("/api/materials") { input ->
            val bytes = java.io.ByteArrayOutputStream()
            input.copyLimitedTo(bytes, 4 * 1024 * 1024)
            val entries = JSONArray(bytes.toString("UTF-8"))
            buildList {
                for (index in 0 until entries.length()) {
                    val item = entries.getJSONObject(index)
                    if (!item.optBoolean("published") || item.optString("category") != category) continue
                    val id = UUID.fromString(item.getString("id")).toString()
                    val file = item.getJSONObject("file")
                    val path = "/api/materials/$id/file"
                    if (file.getString("url") != path) continue
                    add(PublishedMaterial(item.getString("title"), file.getString("name"), file.getString("type"), path))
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
    var message by remember(category) { mutableStateOf("Loading study materials…") }
    var loading by remember(category) { mutableStateOf(true) }
    var refresh by remember(category) { mutableIntStateOf(0) }
    var opened by remember(category) { mutableStateOf<PublishedMaterial?>(null) }

    LaunchedEffect(category, refresh) {
        loading = true
        materials = emptyList()
        message = "Loading study materials…"
        try {
            materials = MaterialsApi.list(category)
            message = if (materials.isEmpty()) "No published materials in this category yet." else ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "Couldn't load materials. Check your connection and refresh."
        } finally {
            loading = false
        }
    }

    TextButton(onClick = { refresh++ }, enabled = !loading) { Text("Refresh materials") }
    if (message.isNotEmpty()) Text(message)
    materials.forEach { material ->
        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(material.title, style = MaterialTheme.typography.titleMedium)
                Text(material.fileName, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { opened = material }) { Text("Open " + material.title) }
            }
        }
    }
    opened?.let { MaterialFileDialog(it) { opened = null } }
}

@Composable
private fun MaterialFileDialog(material: PublishedMaterial, onDismiss: () -> Unit) {
    val cache = LocalContext.current.cacheDir
    var file by remember(material) { mutableStateOf<File?>(null) }
    var message by remember(material) { mutableStateOf("Opening file…") }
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
            message = "This material is no longer published. Close the preview and refresh."
        } catch (_: Exception) {
            message = "Couldn't open the file. Close the preview and try again."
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
                if (openedFile == null) Text(message) else FilePreview(openedFile, material)
                TextButton(onClick = onDismiss) { Text("Close file") }
            }
        }
    }
}

private data class FileContent(val bitmap: Bitmap? = null, val text: String? = null, val pages: Int = 0)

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
                        FileContent(text = if (file.length() > TEXT_PREVIEW_BYTES) "$text\n\nPreview truncated." else text)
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
        failed -> Text("This file couldn't be displayed.")
        current == null -> Text("Loading preview…")
        current.bitmap != null -> Image(
            bitmap = current.bitmap.asImageBitmap(),
            contentDescription = if (current.pages > 0) "PDF page " + (page + 1) else material.title,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
        )
        current.text != null -> Text(
            current.text,
            modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
        )
    }
    if (current != null && current.pages > 1) {
        Text("Page " + (page + 1) + " of " + current.pages)
        Row {
            TextButton(onClick = { page-- }, enabled = page > 0) { Text("Previous") }
            TextButton(onClick = { page++ }, enabled = page + 1 < current.pages) { Text("Next") }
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

private fun decodeImage(file: File): Bitmap {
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
