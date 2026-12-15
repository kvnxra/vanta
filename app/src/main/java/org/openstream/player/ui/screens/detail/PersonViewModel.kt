package org.openstream.player.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.PersonDetails
import org.openstream.player.data.repository.MediaRepository

data class PersonUiState(
    val isLoading: Boolean = true,
    val person: PersonDetails? = null,
    val errorMessage: String? = null
)

sealed interface PersonEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : PersonEffect
}

class PersonViewModel(
    private val personId: String,
    private val repository: MediaRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PersonUiState())
    val uiState: StateFlow<PersonUiState> = _uiState.asStateFlow()

    private val _effects = Channel<PersonEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.getPerson(personId).fold(
                onSuccess = { p -> _uiState.update { it.copy(isLoading = false, person = p) } },
                onFailure = { e -> _uiState.update { it.copy(isLoading = false, errorMessage = e.message) } }
            )
        }
    }

    fun onCreditClick(item: CatalogItem) {
        viewModelScope.launch {
            _effects.send(PersonEffect.OpenMovie(item.id, item.mediaType.apiValue))
        }
    }
}
