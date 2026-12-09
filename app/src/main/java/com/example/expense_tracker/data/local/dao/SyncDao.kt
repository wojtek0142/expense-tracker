package com.example.expense_tracker.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.expense_tracker.data.local.entity.BudgetEntity
import com.example.expense_tracker.data.local.entity.CategoryEntity
import com.example.expense_tracker.data.local.entity.ExpenseEntity
import com.example.expense_tracker.data.local.entity.ProductEntity
import com.example.expense_tracker.data.local.entity.RecurringPaymentEntity

/**
 * Zapytania na potrzeby synchronizacji z serwerem.
 *
 * Wiersze z serwera zapisujemy przez @Upsert (INSERT … ON CONFLICT DO UPDATE), NIE przez
 * @Insert(REPLACE): REPLACE najpierw usuwa stary wiersz, a klucze obce z ON DELETE CASCADE
 * skasowałyby wtedy np. wszystkie produkty i wydatki danej kategorii.
 *
 * Zapytania "changed…" zwracają także usunięte wiersze (deletedAt != null) – usunięcie
 * też musi trafić na serwer.
 */
@Dao
interface SyncDao {

    // ---------- zmiany lokalne do wysłania ----------
    @Query("SELECT * FROM categories WHERE (user_id = :userId OR user_id IS NULL) AND updatedAt >= :since")
    suspend fun changedCategories(userId: String, since: Long): List<CategoryEntity>

    @Query("SELECT * FROM products WHERE user_id = :userId AND updatedAt >= :since")
    suspend fun changedProducts(userId: String, since: Long): List<ProductEntity>

    @Query("SELECT * FROM expenses WHERE user_id = :userId AND updatedAt >= :since")
    suspend fun changedExpenses(userId: String, since: Long): List<ExpenseEntity>

    @Query("SELECT * FROM budgets WHERE user_id = :userId AND updatedAt >= :since")
    suspend fun changedBudgets(userId: String, since: Long): List<BudgetEntity>

    @Query("SELECT * FROM recurring_payments WHERE user_id = :userId AND updatedAt >= :since")
    suspend fun changedRecurringPayments(userId: String, since: Long): List<RecurringPaymentEntity>

    // ---------- updatedAt wiersza lokalnego (także usuniętego) – do rozstrzygania konfliktów ----------
    @Query("SELECT updatedAt FROM categories WHERE id = :id")
    suspend fun categoryUpdatedAt(id: String): Long?

    @Query("SELECT updatedAt FROM products WHERE id = :id")
    suspend fun productUpdatedAt(id: String): Long?

    @Query("SELECT updatedAt FROM expenses WHERE id = :id")
    suspend fun expenseUpdatedAt(id: String): Long?

    @Query("SELECT updatedAt FROM budgets WHERE user_id = :userId AND month = :month")
    suspend fun budgetUpdatedAt(userId: String, month: String): Long?

    @Query("SELECT updatedAt FROM recurring_payments WHERE id = :id")
    suspend fun recurringPaymentUpdatedAt(id: String): Long?

    // ---------- zapis wierszy z serwera ----------
    @Upsert
    suspend fun upsertCategory(category: CategoryEntity)

    @Upsert
    suspend fun upsertProduct(product: ProductEntity)

    @Upsert
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Upsert
    suspend fun upsertBudget(budget: BudgetEntity)

    @Upsert
    suspend fun upsertRecurringPayment(payment: RecurringPaymentEntity)
}