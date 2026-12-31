
package com.ytdsedutech.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.FreePdfItem
import com.ytdsedutech.app.domain.model.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FreePdfViewModel(
    private val repository: AuthRepository
) : ViewModel() {

    private val _pdfs =
        MutableStateFlow<List<FreePdfItem>>(emptyList())

    val pdfs: StateFlow<List<FreePdfItem>> =
        _pdfs.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun fetchFreePdfs() {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null

            try {
                when (val result = repository.getFreePdfs()) {

                    is ApiResult.Success -> {
                        _pdfs.value =
                            result.data.data ?: emptyList()
                    }

                    is ApiResult.Error -> {
                        _error.value = result.message
                    }
                }

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {
                _error.value =
                    "Network error: ${e.message}"

            } finally {
                _loading.value = false
            }
        }
    }
}
