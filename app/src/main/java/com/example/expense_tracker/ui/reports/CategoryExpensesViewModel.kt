package com.example.expense_tracker.ui.reports

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.local.datastore.SessionManager
import com.example.expense_tracker.data.repository.ExpenseRepository
import com.example.expense_tracker.ui.main.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CategoryExpensesUiState(
    val categoryName: String = "",
    val transactions: List<Transaction> = emptyList(),
    val totalAmount: Double = 0.0,
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

@HiltViewModel
class CategoryExpensesViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val expenseRepository: ExpenseRepository,
    private val sessionManager: SessionManager
) : ViewModel() {

    val categoryName: String = checkNotNull(savedStateHandle["categoryName"])

    private val _uiState = MutableStateFlow(CategoryExpensesUiState(categoryName = categoryName))
    val uiState: StateFlow<CategoryExpensesUiState> = _uiState.asStateFlow()

    init {
        observeCategoryExpenses()
    }

    private fun observeCategoryExpenses() {
        viewModelScope.launch {
            val userId = sessionManager.getUserId() ?: "default_user"

            expenseRepository.observeExpensesByCategoryName(userId, categoryName)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Błąd ładowania wydatków: ${e.message}"
                        )
                    }
                }
                .collect { transactions ->
                    val sum = transactions.sumOf { it.amount }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            transactions = transactions,
                            totalAmount = sum
                        )
                    }
                }
        }
    }
}
