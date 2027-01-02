package com.ytdsedutech.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.repository.DownloadFolder
import com.ytdsedutech.app.domain.model.ApiResult
import com.ytdsedutech.app.domain.model.DownloadItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class DownloadsUiState(
    val loading: Boolean = true,
    /** Files on this phone, newest first. They open without internet. */
    val saved: List<DownloadItem> = emptyList(),
    /** Downloaded before (server history), but not on this phone. */
    val notOnPhone: List<DownloadItem> = emptyList(),
    /** Files the server allows to be downloaded, by id. */
    val available: Map<String, DownloadItem> = emptyMap(),
    /** Downloads that are running: id -> 0..100, or null while the size is unknown. */
    val running: Map<String, Int?> = emptyMap(),
    /** The server list could not be loaded; [saved] is still complete. */
    val offline: Boolean = false,
    val error: DownloadError? = null
)

/** [message] is the server's reason; null if the file could not be received or saved. */
data class DownloadError(val message: String?)

/** Download buttons of the study materials, and the My Downloads screen. */
class DownloadsViewModel(
    private val api: ApiService,
    private val auth: AuthRepository,
    /** Holds one folder per student, so students sharing a phone don't see each other's files. */
    private val root: File
) : ViewModel() {

    private val _state = MutableStateFlow(DownloadsUiState())
    val state: StateFlow<DownloadsUiState> = _state.asStateFlow()

    /** The student [_state] belongs to. */
    private var shownStudent: String? = null

    /** My Downloads: files on the phone first, then the ones only the server knows about. */
    fun loadMine() {
        viewModelScope.launch {
            val student = showCurrentStudent() ?: return@launch
            val result = auth.withAuth { api.getDownloadHistory(it) }
            if (student != shownStudent) return@launch
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> {
                        val savedIds = s.saved.map { it.id }.toSet()
                        s.copy(
                            loading = false,
                            offline = false,
                            notOnPhone = result.data
                                .map { DownloadItem(it.material_id, it.title, it.category, it.file_name) }
                                .filter { it.id !in savedIds }
                        )
                    }
                    is ApiResult.Error -> s.copy(loading = false, offline = true)
                }
            }
        }
    }

    /** Which study materials get a download button. Without an answer there are none. */
    fun loadAvailable() {
        viewModelScope.launch {
            val student = showCurrentStudent() ?: return@launch
            val result = auth.withAuth { api.getDownloadableFiles(it) }
            if (result is ApiResult.Success && student == shownStudent) {
                _state.update { s -> s.copy(available = result.data.associateBy { it.id }) }
            }
        }
    }

    fun download(item: DownloadItem) {
        if (item.id in _state.value.running) return
        _state.update { it.copy(running = it.running + (item.id to null), error = null) }
        viewModelScope.launch {
            val student = currentStudent()
            val error = if (student == null) DownloadError("Please login again.") else fetch(item, student)
            _state.update { it.copy(running = it.running - item.id, error = error ?: it.error) }
            if (error == null) showCurrentStudent()
        }
    }

    fun remove(item: DownloadItem) {
        viewModelScope.launch {
            val student = currentStudent() ?: return@launch
            withContext(Dispatchers.IO) { folderOf(student).remove(item.id) }
            showCurrentStudent()
            _state.update { s -> s.copy(notOnPhone = listOf(item) + s.notOnPhone.filter { it.id != item.id }) }
        }
    }

    /** The saved file, or null if it is no longer on the phone. */
    fun fileOf(item: DownloadItem): File? =
        shownStudent?.let { folderOf(it).fileOf(item.id) }?.takeIf { it.isFile }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Null when the file was saved. */
    private suspend fun fetch(item: DownloadItem, student: String): DownloadError? =
        when (val result = auth.withAuth { api.downloadFile(it, item.id) }) {
            is ApiResult.Error -> DownloadError(result.message)
            is ApiResult.Success -> withContext(Dispatchers.IO) {
                try {
                    result.data.use { body ->
                        val size = body.contentLength()
                        var shown = -1
                        folderOf(student).save(item, body.byteStream()) { received ->
                            val percent = if (size > 0) (received * 100 / size).toInt() else -1
                            if (percent != shown) {
                                shown = percent
                                _state.update { it.copy(running = it.running + (item.id to percent.takeIf { p -> p >= 0 })) }
                            }
                        }
                    }
                    null
                } catch (_: IOException) {
                    DownloadError(null) // connection lost, or no space left on the phone
                }
            }
        }

    /** Show the files of the student who is logged in now. Null when nobody is. */
    private suspend fun showCurrentStudent(): String? {
        val student = currentStudent()
        if (student != shownStudent) {
            shownStudent = student
            _state.update { DownloadsUiState(running = it.running) }
        }
        if (student == null) {
            _state.update { it.copy(loading = false) }
            return null
        }
        val saved = withContext(Dispatchers.IO) { folderOf(student).list() }
        if (student != shownStudent) return null
        val savedIds = saved.map { it.id }.toSet()
        _state.update { s -> s.copy(saved = saved, notOnPhone = s.notOnPhone.filter { it.id !in savedIds }) }
        return student
    }

    /** The account id is a UUID; anything else must not become a folder name. */
    private suspend fun currentStudent(): String? =
        auth.getUserId().first()?.takeIf { USER_ID.matches(it) }

    private fun folderOf(student: String) = DownloadFolder(File(root, student))

    private companion object {
        val USER_ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
