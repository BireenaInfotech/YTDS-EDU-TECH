package com.ytdsedutech.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.repository.NotificationSettings
import com.ytdsedutech.app.domain.model.ApiResult
import com.ytdsedutech.app.domain.model.AppNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotificationsUiState(
    val loading: Boolean = true,
    val items: List<AppNotification> = emptyList(),
    /** Ids shown as new. */
    val newIds: Set<String> = emptySet(),
    /** Number on the bell. */
    val unread: Int = 0,
    val error: String? = null
)

class NotificationsViewModel(
    private val api: ApiService,
    private val auth: AuthRepository,
    private val settings: NotificationSettings
) : ViewModel() {

    private val _state = MutableStateFlow(NotificationsUiState())
    val state: StateFlow<NotificationsUiState> = _state.asStateFlow()

    /** The student [_state] belongs to. */
    private var shownStudent: String? = null

    /** [reading]: the list is on the screen, so everything in it counts as seen. */
    fun load(reading: Boolean) {
        viewModelScope.launch {
            val student = auth.getUserId().first()
            if (student != shownStudent) {
                shownStudent = student
                _state.value = NotificationsUiState()
            }
            if (student == null) return@launch
            _state.update { it.copy(loading = true, error = null) }
            val result = auth.withAuth { api.getNotifications(it) }
            if (student != shownStudent) return@launch
            when (result) {
                is ApiResult.Error -> _state.update { it.copy(loading = false, error = result.message) }
                is ApiResult.Success -> {
                    val seen = settings.seenUpTo(student) ?: 0
                    val newIds = result.data.filter { it.created_ms > seen }.map { it.id }.toSet()
                    if (reading) result.data.maxOfOrNull { it.created_ms }?.let { settings.setSeenUpTo(student, maxOf(it, seen)) }
                    _state.value = NotificationsUiState(
                        loading = false,
                        items = result.data,
                        newIds = newIds,
                        unread = if (reading) 0 else newIds.size
                    )
                }
            }
        }
    }
}
