package com.example.expense_tracker.ui.receipt

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.receipt.ReceiptDraft
import com.example.expense_tracker.data.receipt.ReceiptDraftHolder
import com.example.expense_tracker.data.receipt.ReceiptParser
import com.example.expense_tracker.data.receipt.ReceiptTextRecognizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddReceiptUiState(
    val selectedImageUri: Uri? = null,
    val isProcessing: Boolean = false,
    val message: String = "Zrób zdjęcie aparatem lub wybierz z galerii.",
    val error: String? = null,
    val navigateToReview: Boolean = false   // jednorazowe zdarzenie: odczyt gotowy
)

@HiltViewModel
class AddReceiptViewModel @Inject constructor(
    private val textRecognizer: ReceiptTextRecognizer,
    private val draftHolder: ReceiptDraftHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddReceiptUiState())
    val uiState: StateFlow<AddReceiptUiState> = _uiState.asStateFlow()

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

    /** "Odczytaj paragon": OCR → parser → ekran weryfikacji listy. */
    fun processReceipt() {
        val uri = _uiState.value.selectedImageUri ?: return
        if (_uiState.value.isProcessing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, error = null) }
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

                val receipt = ReceiptParser.parse(lines)
                draftHolder.set(ReceiptDraft(imageUri = uri, receipt = receipt))

                // Nawet bez rozpoznanych pozycji przechodzimy dalej – użytkownik może dodać je ręcznie
                _uiState.update { it.copy(isProcessing = false, navigateToReview = true) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, error = "Nie udało się odczytać paragonu: ${e.message}")
                }
            }
        }
    }

    fun onNavigatedToReview() {
        _uiState.update { it.copy(navigateToReview = false) }
    }
}