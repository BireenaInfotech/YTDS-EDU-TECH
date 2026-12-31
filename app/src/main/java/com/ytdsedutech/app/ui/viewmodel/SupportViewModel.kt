package com.ytdsedutech.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.ApiResult
import com.ytdsedutech.app.domain.model.SupportMessage
import com.ytdsedutech.app.domain.model.SupportMessageRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SupportUiState(
    val messages: List<SupportMessage> = emptyList(),
    val sending: Boolean = false,
    val sent: Boolean = false,
    val error: String? = null
)

class SupportViewModel(private val api: ApiService, private val auth: AuthRepository) : ViewModel() {

    private val _state = MutableStateFlow(SupportUiState())
    val state: StateFlow<SupportUiState> = _state.asStateFlow()
    private var shownStudent: String? = null

    /** Called when the screen opens. */
    fun open() {
        viewModelScope.launch {
            val student = auth.getUserId().first()
            // Never show the messages of the student who was logged in before.
            _state.value = if (student == shownStudent) _state.value.copy(sent = false, error = null) else SupportUiState()
            shownStudent = student
            val result = auth.withAuth { api.getSupportMessages(it) }
            if (student != shownStudent) return@launch
            _state.update {
                when (result) {
                    is ApiResult.Success -> it.copy(messages = result.data)
                    is ApiResult.Error -> it.copy(error = result.message)
                }
            }
        }
    }

    fun send(subject: String, message: String, onSent: () -> Unit) {
        if (_state.value.sending) return
        _state.update { it.copy(sending = true, sent = false, error = null) }
        viewModelScope.launch {
            val request = SupportMessageRequest(subject.trim(), message.trim())
            when (val result = auth.withAuth { api.sendSupportMessage(it, request) }) {
                is ApiResult.Success -> {
                    _state.update { it.copy(sending = false, sent = true, messages = listOf(result.data) + it.messages) }
                    onSent()
                }
                // The text stays in the form, so the student can try again.
                is ApiResult.Error -> _state.update { it.copy(sending = false, error = result.message) }
            }
        }
    }
}
