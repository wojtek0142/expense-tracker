package com.example.expense_tracker.ui.receipt

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.local.datastore.SessionManager
import com.example.expense_tracker.data.receipt.ParsedReceiptItem
import com.example.expense_tracker.data.receipt.ReceiptDraftHolder
import com.example.expense_tracker.data.repository.CategoryRepository
import com.example.expense_tracker.data.repository.ExpenseRepository
import com.example.expense_tracker.data.repository.ProductRepository
import com.example.expense_tracker.domain.model.Category
import com.example.expense_tracker.domain.model.CategoryOption
import com.example.expense_tracker.domain.model.Expense
import com.example.expense_tracker.domain.model.Product
import com.example.expense_tracker.domain.model.startOfDay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/** Edytowalna pozycja z paragonu. Pola liczbowe jako tekst – tak jak w polach formularza. */
data class ReceiptItemDraft(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val quantity: String = "1",
    val amount: String = "",                 // kwota ŁĄCZNA pozycji, np. "6,98"
    val categoryId: String? = null,
    val categoryName: String = "",
    val categoryFromHistory: Boolean = false, // kategoria podpowiedziana z wcześniejszych zakupów
    val categoryFromAi: Boolean = false,      // kategoria podpowiedziana przez AI
    val rawName: String? = null               // oryginalny tekst z paragonu (gdy nazwę poprawiło AI)
) {
    val amountValue: Double? get() = amount.replace(',', '.').toDoubleOrNull()
    val quantityValue: Double? get() = quantity.replace(',', '.').toDoubleOrNull()

    val isValid: Boolean
        get() = name.isNotBlank() &&
                (amountValue ?: 0.0) > 0.0 &&
                (quantityValue ?: 0.0) > 0.0
}

data class ReceiptReviewUiState(
    val imageUri: Uri? = null,
    val storeName: String = "",
    val date: Long = startOfDay(),
    val items: List<ReceiptItemDraft> = emptyList(),
    val categories: List<CategoryOption> = emptyList(),
    val receiptTotal: Double? = null,       // "SUMA PLN" odczytana z paragonu
    val rawText: List<String> = emptyList(),
    val aiModel: String? = null,            // != null -> listę poprawiło AI
    val aiNote: String? = null,             // np. "AI niedostępne – użyto odczytu lokalnego"
    val showInvalid: Boolean = false,       // po próbie zapisu podświetl błędne pozycje
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val hasDraft: Boolean = true,
    val errorMessage: String? = null,

    // Agregacja: cały paragon jako JEDEN wydatek
    val aggregate: Boolean = false,
    val aggregateName: String = DEFAULT_AGGREGATE_NAME,
    val aggregateAmount: String = "",
    val aggregateCategoryId: String? = null,
    val aggregateCategoryName: String = ""
) {
    val itemsTotal: Double get() = items.sumOf { it.amountValue ?: 0.0 }

    val aggregateAmountValue: Double? get() = aggregateAmount.replace(',', '.').toDoubleOrNull()

    /** Kwota, która trafi do bazy (pasek na dole ekranu). */
    val totalToSave: Double get() = if (aggregate) aggregateAmountValue ?: 0.0 else itemsTotal

    /** Liczba wydatków, które zostaną zapisane. */
    val expensesToSave: Int get() = if (aggregate) 1 else items.size

    companion object {
        const val DEFAULT_AGGREGATE_NAME = "Zakupy"
    }

    /** Suma pozycji różni się od sumy z paragonu → coś mogło zostać źle odczytane. */
    val totalMismatch: Boolean
        get() = receiptTotal != null && kotlin.math.abs(receiptTotal - itemsTotal) >= 0.01
}

@HiltViewModel
class ReceiptReviewViewModel @Inject constructor(
    private val draftHolder: ReceiptDraftHolder,
    private val expenseRepository: ExpenseRepository,
    private val productRepository: ProductRepository,
    private val categoryRepository: CategoryRepository,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReceiptReviewUiState())
    val uiState: StateFlow<ReceiptReviewUiState> = _uiState.asStateFlow()

    private val locale = Locale("pl", "PL")

    init {
        loadDraft()
        observeCategories()
    }

    // ---------- Edycja pozycji ----------

    fun onItemNameChange(id: String, value: String) = updateItem(id) { it.copy(name = value) }

    fun onItemQuantityChange(id: String, value: String) {
        if (value.matches(Regex("^\\d{0,4}([.,]\\d{0,3})?$"))) {
            updateItem(id) { it.copy(quantity = value) }
        }
    }

    fun onItemAmountChange(id: String, value: String) {
        if (value.matches(Regex("^\\d{0,6}([.,]\\d{0,2})?$"))) {
            updateItem(id) { it.copy(amount = value) }
        }
    }

    fun onItemCategorySelected(id: String, option: CategoryOption) =
        updateItem(id) {
            it.copy(
                categoryId = option.id,
                categoryName = option.name,
                categoryFromHistory = false,
                categoryFromAi = false
            )
        }

    fun removeItem(id: String) {
        _uiState.update { state -> state.copy(items = state.items.filterNot { it.id == id }) }
    }

    fun addItem() {
        _uiState.update { it.copy(items = it.items + ReceiptItemDraft()) }
    }

    fun onDateChange(millis: Long) {
        _uiState.update { it.copy(date = startOfDay(millis)) }
    }

    fun onStoreNameChange(value: String) {
        _uiState.update { it.copy(storeName = value) }
    }

    // ---------- Agregacja (jeden wydatek) ----------

    /**
     * Włączenie: kwota = suma z paragonu ("SUMA PLN"). Gdy sumy nie odczytano,
     * bierzemy sumę pozycji – użytkownik może ją poprawić.
     */
    fun onAggregateToggle(enabled: Boolean) {
        _uiState.update { state ->
            if (!enabled) return@update state.copy(aggregate = false, errorMessage = null)
            val amount = state.receiptTotal ?: state.itemsTotal
            state.copy(
                aggregate = true,
                aggregateAmount = if (amount > 0.0) "%.2f".format(locale, amount) else "",
                showInvalid = false,
                errorMessage = null
            )
        }
    }

    fun onAggregateNameChange(value: String) {
        _uiState.update { it.copy(aggregateName = value, errorMessage = null) }
    }

    fun onAggregateAmountChange(value: String) {
        if (value.matches(Regex("^\\d{0,6}([.,]\\d{0,2})?$"))) {
            _uiState.update { it.copy(aggregateAmount = value, errorMessage = null) }
        }
    }

    fun onAggregateCategorySelected(option: CategoryOption) {
        _uiState.update { it.copy(aggregateCategoryId = option.id, aggregateCategoryName = option.name) }
    }

    /** Anulowanie – odrzuca odczytany paragon. */
    fun discard() {
        draftHolder.clear()
    }

    // ---------- Zapis ----------

    fun save() {
        val state = _uiState.value
        if (state.aggregate) {
            saveAggregated(state)
            return
        }
        if (state.items.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Lista jest pusta – dodaj przynajmniej jedną pozycję.") }
            return
        }
        if (state.items.any { !it.isValid }) {
            _uiState.update {
                it.copy(
                    showInvalid = true,
                    errorMessage = "Uzupełnij nazwę, ilość i kwotę w zaznaczonych pozycjach."
                )
            }
            return
        }

        viewModelScope.launch {
            val userId = sessionManager.getUserId()
            if (userId == null) {
                _uiState.update { it.copy(errorMessage = "Brak zalogowanego użytkownika.") }
                return@launch
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }

            try {
                val now = System.currentTimeMillis()
                val expenseDate = expenseTimestamp(state.date, now)

                val expenses = state.items.map { item ->
                    val name = item.name.trim()
                    val categoryId = resolveCategoryId(userId, item, now)
                    val productId = resolveProductId(userId, name, categoryId, now)
                    Expense(
                        id = UUID.randomUUID().toString(),
                        productId = productId,
                        userId = userId,
                        quantity = item.quantityValue ?: 1.0,
                        amount = Math.round((item.amountValue ?: 0.0) * 100), // grosze
                        date = expenseDate,
                        createdAt = now,
                        updatedAt = now
                    )
                }

                expenseRepository.addExpenses(expenses)
                draftHolder.clear()
                _uiState.update { it.copy(isSaving = false, isSaved = true) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = "Nie udało się zapisać wydatków: ${e.message}")
                }
            }
        }
    }

    /** Cały paragon jako jeden wydatek, np. "Zakupy" na kwotę z paragonu. */
    private fun saveAggregated(state: ReceiptReviewUiState) {
        val name = state.aggregateName.trim().ifBlank { ReceiptReviewUiState.DEFAULT_AGGREGATE_NAME }
        val amount = state.aggregateAmountValue
        if (amount == null || amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Podaj kwotę paragonu większą od zera.") }
            return
        }

        viewModelScope.launch {
            val userId = sessionManager.getUserId()
            if (userId == null) {
                _uiState.update { it.copy(errorMessage = "Brak zalogowanego użytkownika.") }
                return@launch
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }

            try {
                val now = System.currentTimeMillis()
                val categoryId = resolveCategoryId(
                    userId = userId,
                    item = ReceiptItemDraft(
                        categoryId = state.aggregateCategoryId,
                        categoryName = state.aggregateCategoryName
                    ),
                    now = now
                )
                val productId = resolveProductId(userId, name, categoryId, now)

                expenseRepository.addExpense(
                    Expense(
                        id = UUID.randomUUID().toString(),
                        productId = productId,
                        userId = userId,
                        quantity = 1.0,
                        amount = Math.round(amount * 100), // grosze
                        date = expenseTimestamp(state.date, now),
                        createdAt = now,
                        updatedAt = now
                    )
                )
                draftHolder.clear()
                _uiState.update { it.copy(isSaving = false, isSaved = true) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = "Nie udało się zapisać wydatku: ${e.message}")
                }
            }
        }
    }

    fun consumeError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    // ---------- Prywatne ----------

    private fun updateItem(id: String, transform: (ReceiptItemDraft) -> ReceiptItemDraft) {
        _uiState.update { state ->
            state.copy(items = state.items.map { if (it.id == id) transform(it) else it })
        }
    }

    private fun loadDraft() {
        viewModelScope.launch {
            val draft = draftHolder.draft.value
            if (draft == null) {
                _uiState.update { it.copy(isLoading = false, hasDraft = false) }
                return@launch
            }
            val receipt = draft.receipt
            val userId = sessionManager.getUserId()

            // Kategorie użytkownika – do dopasowania podpowiedzi AI po nazwie
            val categories = userId?.let {
                runCatching { categoryRepository.observeCategoriesOrderedByUsage(it).first() }.getOrNull()
            }.orEmpty()

            val items = receipt.items.map { parsed -> parsed.toDraft(userId, categories) }

            _uiState.update {
                it.copy(
                    imageUri = draft.imageUri,
                    storeName = receipt.storeName.orEmpty(),
                    date = receipt.date ?: startOfDay(),
                    items = items,
                    receiptTotal = receipt.total,
                    rawText = receipt.rawLines,
                    aiModel = receipt.aiModel,
                    aiNote = draft.aiNote,
                    isLoading = false
                )
            }
        }
    }

    /**
     * Podpowiedź kategorii:
     *  1. ten sam produkt kupiony wcześniej -> jego kategoria (najpewniejsze),
     *  2. inaczej kategoria zaproponowana przez AI, jeśli istnieje na liście użytkownika.
     */
    private suspend fun ParsedReceiptItem.toDraft(
        userId: String?,
        categories: List<CategoryOption>
    ): ReceiptItemDraft {
        val product = userId?.let {
            runCatching { productRepository.findProductByName(it, name.lowercase(Locale.getDefault())) }.getOrNull()
        }
        val category = product?.let { runCatching { categoryRepository.getCategoryById(it.categoryId) }.getOrNull() }

        val aiCategory = if (category == null && suggestedCategory != null) {
            categories.firstOrNull { it.name.equals(suggestedCategory, ignoreCase = true) && it.id != null }
        } else null

        return ReceiptItemDraft(
            name = name,
            quantity = formatQuantity(quantity),
            amount = "%.2f".format(locale, totalPrice),
            categoryId = category?.id ?: aiCategory?.id,
            categoryName = category?.name ?: aiCategory?.name.orEmpty(),
            categoryFromHistory = category != null,
            categoryFromAi = aiCategory != null,
            rawName = rawName?.takeIf { !it.equals(name, ignoreCase = true) }
        )
    }

    private fun formatQuantity(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString()
        else "%.3f".format(locale, value).trimEnd('0').trimEnd(',')

    /** Dzień z paragonu; dziś → aktualna godzina, inny dzień → 12:00, żeby nie wypaść poza dzień. */
    private fun expenseTimestamp(day: Long, now: Long): Long =
        if (startOfDay(now) == day) now
        else Calendar.getInstance().apply {
            timeInMillis = day
            set(Calendar.HOUR_OF_DAY, 12)
        }.timeInMillis

    private suspend fun resolveCategoryId(userId: String, item: ReceiptItemDraft, now: Long): String {
        item.categoryId?.let { return it }

        val name = item.categoryName.ifBlank { "Bez kategorii" }
        categoryRepository.findBuiltinCategoryByName(name)?.let { return it.id }
        categoryRepository.findUserCategoryByName(userId, name)?.let { return it.id }

        val newCategory = Category(
            id = UUID.randomUUID().toString(),
            name = name,
            isBuiltin = false,
            userId = userId,
            createdAt = now,
            updatedAt = now
        )
        categoryRepository.addCategory(newCategory)
        return newCategory.id
    }

    // Tak jak przy ręcznym dodawaniu: produkt po nazwie, tworzony gdy nie istnieje
    private suspend fun resolveProductId(userId: String, name: String, categoryId: String, now: Long): String {
        val nameKey = name.lowercase(Locale.getDefault())

        val existing = productRepository.findProductByName(userId, nameKey)
        if (existing != null) {
            if (existing.categoryId != categoryId) {
                productRepository.updateProduct(existing.copy(categoryId = categoryId, updatedAt = now))
            }
            return existing.id
        }

        val product = Product(
            id = UUID.randomUUID().toString(),
            name = name,
            nameKey = nameKey,
            userId = userId,
            categoryId = categoryId,
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )
        productRepository.addProduct(product)
        return product.id
    }

    private fun observeCategories() {
        viewModelScope.launch {
            val userId = sessionManager.getUserId() ?: return@launch
            categoryRepository.observeCategoriesOrderedByUsage(userId)
                .catch { }
                .collect { categories ->
                    _uiState.update { it.copy(categories = categories) }
                }
        }
    }
}