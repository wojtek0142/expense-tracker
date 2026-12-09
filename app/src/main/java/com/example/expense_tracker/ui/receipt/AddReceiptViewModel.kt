package com.example.expense_tracker.ui.receipt

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.local.datastore.AuthStore
import com.example.expense_tracker.data.local.datastore.SessionManager
import com.example.expense_tracker.data.receipt.ParsedReceipt
import com.example.expense_tracker.data.receipt.ParsedReceiptItem
import com.example.expense_tracker.data.receipt.ReceiptDraft
import com.example.expense_tracker.data.receipt.ReceiptDraftHolder
import com.example.expense_tracker.data.receipt.ReceiptParser
import com.example.expense_tracker.data.receipt.ReceiptTextRecognizer
import com.example.expense_tracker.data.remote.AiItemIn
import com.example.expense_tracker.data.remote.ApiClient
import com.example.expense_tracker.data.remote.ApiException
import com.example.expense_tracker.data.repository.CategoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddReceiptUiState(
    val selectedImageUri: Uri? = null,
    val isProcessing: Boolean = false,
    val processingText: String = "Odczytuję paragon…",
    val message: String = "Zrób zdjęcie aparatem lub wybierz z galerii.",
    val error: String? = null,
    val navigateToReview: Boolean = false,  // jednorazowe zdarzenie: odczyt gotowy
    // AI – dostępne tylko dla zalogowanych
    val isLoggedIn: Boolean = false,
    val aiEnabled: Boolean = true
) {
    val willUseAi: Boolean get() = isLoggedIn && aiEnabled
}

@HiltViewModel
class AddReceiptViewModel @Inject constructor(
    private val textRecognizer: ReceiptTextRecognizer,
    private val draftHolder: ReceiptDraftHolder,
    private val api: ApiClient,
    private val authStore: AuthStore,
    private val categoryRepository: CategoryRepository,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddReceiptUiState())
    val uiState: StateFlow<AddReceiptUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(authStore.accountFlow, authStore.aiEnabledFlow) { account, ai -> (account != null) to ai }
                .collect { (loggedIn, ai) -> _uiState.update { it.copy(isLoggedIn = loggedIn, aiEnabled = ai) } }
        }
    }

    fun onImageCaptured(uri: Uri?) {
        if (uri == null) return
        _uiState.update {
            it.copy(
                selectedImageUri = uri,
                message = "Sprawdź, czy paragon jest czytelny, i zatwierdź odczyt.",
                error = null
            )
        }
    }

    fun clearSelectedImage() {
        _uiState.update {
            it.copy(
                selectedImageUri = null,
                isProcessing = false,
                message = "Zrób zdjęcie aparatem lub wybierz z galerii.",
                error = null
            )
        }
    }

    fun onAiEnabledChange(enabled: Boolean) {
        viewModelScope.launch { authStore.setAiEnabled(enabled) }
    }

    /** "Odczytaj paragon": OCR -> parser -> (opcjonalnie AI) -> ekran weryfikacji listy. */
    fun processReceipt() {
        val uri = _uiState.value.selectedImageUri ?: return
        if (_uiState.value.isProcessing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, processingText = "Odczytuję paragon…", error = null) }
            try {
                val lines = textRecognizer.recognizeLines(uri)
                if (lines.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            error = "Nie znaleziono tekstu na zdjęciu. Zrób wyraźniejsze zdjęcie paragonu."
                        )
                    }
                    return@launch
                }

                val local = ReceiptParser.parse(lines)
                var receipt = local
                var aiNote: String? = null

                if (_uiState.value.willUseAi) {
                    _uiState.update { it.copy(processingText = "Poprawiam nazwy przez AI…") }
                    try {
                        receipt = enhanceWithAi(local)
                    } catch (e: ApiException) {
                        // AI niedostępne -> zostaje wynik lokalnego parsera, użytkownik dostaje informację
                        aiNote = when (e.code) {
                            0 -> "Brak połączenia z serwerem – użyto odczytu lokalnego."
                            401 -> "Sesja wygasła – zaloguj się ponownie, aby używać AI. Użyto odczytu lokalnego."
                            429 -> "${e.message}. Użyto odczytu lokalnego."
                            503 -> "AI nie jest skonfigurowane na serwerze (brak klucza API). Użyto odczytu lokalnego."
                            else -> "AI nie odpowiedziało poprawnie (${e.message}). Użyto odczytu lokalnego."
                        }
                    }
                }

                draftHolder.set(ReceiptDraft(imageUri = uri, receipt = receipt, aiNote = aiNote))
                // Nawet bez rozpoznanych pozycji przechodzimy dalej – użytkownik może dodać je ręcznie
                _uiState.update { it.copy(isProcessing = false, navigateToReview = true) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, error = "Nie udało się odczytać paragonu: ${e.message}")
                }
            }
        }
    }

    /**
     * Wysyła na serwer tylko TEKST paragonu (nie zdjęcie), wstępną listę z parsera
     * i nazwy kategorii użytkownika. Zwraca listę z poprawionymi nazwami.
     */
    private suspend fun enhanceWithAi(local: ParsedReceipt): ParsedReceipt {
        val categories = sessionManager.getUserId()?.let { userId ->
            categoryRepository.observeCategoriesOrderedByUsage(userId).first().map { it.name }
        }.orEmpty()

        val result = api.enhanceReceipt(
            lines = local.rawLines,
            items = local.items.map { AiItemIn(it.name, it.quantity, it.totalPrice) },
            categories = categories
        )

        // AI nic nie znalazło, a parser coś miał -> zostaw wynik parsera
        if (result.items.isEmpty() && local.items.isNotEmpty()) {
            throw ApiException(-1, "pusta lista pozycji")
        }

        return local.copy(
            storeName = result.storeName ?: local.storeName,
            total = local.total ?: result.total, // "SUMA PLN" z parsera jest pewniejsza niż odczyt AI
            items = result.items.map { item ->
                ParsedReceiptItem(
                    name = item.name,
                    quantity = item.quantity,
                    unitPrice = if (item.quantity > 0) item.totalPrice / item.quantity else null,
                    totalPrice = item.totalPrice,
                    rawName = item.rawName.takeIf { it.isNotBlank() },
                    suggestedCategory = item.category
                )
            },
            aiModel = result.model
        )
    }

    fun onNavigatedToReview() {
        _uiState.update { it.copy(navigateToReview = false) }
    }
}