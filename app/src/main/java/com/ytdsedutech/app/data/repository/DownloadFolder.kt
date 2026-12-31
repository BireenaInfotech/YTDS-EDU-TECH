package com.ytdsedutech.app.data.repository

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.ytdsedutech.app.domain.model.DownloadItem
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The files one student saved on this phone: `<id>.file` is the file itself
 * and `<id>.json` its title and category, so the list also works offline.
 */
class DownloadFolder(private val dir: File) {

    /** Saved files, newest first. */
    fun list(): List<DownloadItem> =
        dir.listFiles { file -> file.name.endsWith(".json") }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .mapNotNull { info ->
                val item = try {
                    gson.fromJson(info.readText(), DownloadItem::class.java)
                } catch (_: IOException) {
                    null
                } catch (_: JsonParseException) {
                    null
                }
                item?.takeIf { info.name == "${it.id}.json" && fileOf(it.id).isFile }
            }

    fun fileOf(id: String): File {
        // The id becomes a file name, so it must not be able to leave the folder.
        require(SAFE_ID.matches(id)) { "Unexpected material id" }
        return File(dir, "$id.file")
    }

    /** Save the whole of [input], or nothing: a broken download never replaces a good file. */
    @Throws(IOException::class)
    fun save(item: DownloadItem, input: InputStream, onBytes: (Long) -> Unit = {}) {
        val target = fileOf(item.id)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create the downloads folder")
        val part = File(dir, "${item.id}.part")
        try {
            part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                    onBytes(total)
                }
            }
            target.delete()
            if (!part.renameTo(target)) throw IOException("Could not save the file")
            infoOf(item.id).writeText(gson.toJson(item))
        } finally {
            part.delete()
        }
    }

    fun remove(id: String) {
        fileOf(id).delete()
        infoOf(id).delete()
    }

    private fun infoOf(id: String) = File(dir, "$id.json")

    private companion object {
        val gson = Gson()
        val SAFE_ID = Regex("[A-Za-z0-9_-]{1,100}")
    }
}
