package com.example.expense_tracker.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.local.datastore.AuthStore
import com.example.expense_tracker.data.remote.ApiException
import com.example.expense_tracker.data.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val isRegister: Boolean = false,
    val email: String = "",
    val password: String = "",
    val displayName: String = "",
    val serverUrl: String = AuthStore.DEFAULT_SERVER_URL,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** Zdarzenie: zalogowano. userChanged = zmienił się lokalny użytkownik (restart ekranów). */
    val loggedIn: Boolean = false,
    val userChanged: Boolean = false
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val authStore: AuthStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val url = authStore.serverUrlFlow.first()
            _uiState.update { it.copy(serverUrl = url) }
        }
    }

    fun onEmailChange(v: String) = _uiState.update { it.copy(email = v, errorMessage = null) }
    fun onPasswordChange(v: String) = _uiState.update { it.copy(password = v, errorMessage = null) }
    fun onDisplayNameChange(v: String) = _uiState.update { it.copy(displayName = v) }
    fun onServerUrlChange(v: String) = _uiState.update { it.copy(serverUrl = v, errorMessage = null) }

    fun toggleMode() = _uiState.update { it.copy(isRegister = !it.isRegister, errorMessage = null) }

    /** Wypełnia formularz danymi konta testowego (prezentacja). */
    fun fillTestAccount() = _uiState.update {
        it.copy(isRegister = false, email = TEST_EMAIL, password = TEST_PASSWORD, errorMessage = null)
    }

    fun submit() {
        val state = _uiState.value
        val url = state.serverUrl.trim()
        when {
            !url.startsWith("http://") && !url.startsWith("https://") ->
                return fail("Adres serwera musi zaczynać się od http:// lub https://")
            state.email.isBlank() -> return fail("Podaj e-mail.")
            state.password.isBlank() -> return fail("Podaj hasło.")
            state.isRegister && state.password.length < 6 -> return fail("Hasło musi mieć co najmniej 6 znaków.")
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                authStore.setServerUrl(url)
                val changed = if (state.isRegister) {
                    authRepository.register(state.email, state.password, state.displayName)
                } else {
                    authRepository.login(state.email, state.password)
                }
                _uiState.update { it.copy(isLoading = false, loggedIn = true, userChanged = changed) }
            } catch (e: ApiException) {
                fail(
                    when {
                        e.code == 0 -> "${e.message}\nSprawdź, czy serwer działa i czy adres jest poprawny."
                        else -> e.message ?: "Błąd logowania"
                    }
                )
            }
        }
    }

    private fun fail(message: String) =
        _uiState.update { it.copy(isLoading = false, errorMessage = message) }

    companion object {
        const val TEST_EMAIL = "admin@local"
        const val TEST_PASSWORD = "admin123"
    }
}