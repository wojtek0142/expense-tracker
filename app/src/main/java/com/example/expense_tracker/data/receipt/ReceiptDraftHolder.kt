package com.example.expense_tracker.data.receipt

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Odczytany paragon + zdjęcie, z którego pochodzi. */
data class ReceiptDraft(
    val imageUri: Uri,
    val receipt: ParsedReceipt,
    /** Informacja dla użytkownika, np. dlaczego AI nie zostało użyte. */
    val aiNote: String? = null
)

/**
 * Przekazuje wynik odczytu z ekranu skanera do ekranu weryfikacji.
 * Lista pozycji bywa długa, więc nie przesyłamy jej argumentem nawigacji,
 * tylko trzymamy w pamięci do czasu zapisu lub anulowania.
 */
@Singleton
class ReceiptDraftHolder @Inject constructor() {
    private val _draft = MutableStateFlow<ReceiptDraft?>(null)
    val draft: StateFlow<ReceiptDraft?> = _draft.asStateFlow()

    fun set(draft: ReceiptDraft) {
        _draft.value = draft
    }

    fun clear() {
        _draft.value = null
    }
}