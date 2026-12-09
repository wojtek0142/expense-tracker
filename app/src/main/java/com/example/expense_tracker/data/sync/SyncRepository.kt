package com.example.expense_tracker.data.sync

import android.database.sqlite.SQLiteConstraintException
import android.util.Log
import androidx.room.withTransaction
import com.example.expense_tracker.data.local.AppDatabase
import com.example.expense_tracker.data.local.dao.SyncDao
import com.example.expense_tracker.data.local.datastore.AuthStore
import com.example.expense_tracker.data.local.datastore.SessionManager
import com.example.expense_tracker.data.remote.ApiClient
import com.example.expense_tracker.data.remote.ApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SyncResult(
    val pushed: Int,
    val pulled: Int,
    val skipped: Int
) {
    val summary: String
        get() = "Wysłano $pushed, pobrano $pulled" + if (skipped > 0) " (pominięto $skipped)" else ""
}

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Done(val result: SyncResult) : SyncState
    data class Failed(val message: String) : SyncState
}

/**
 * Dwukierunkowa synchronizacja bazy telefonu z serwerem.
 *
 *  1. PUSH: wiersze zmienione od ostatniego wysłania (updatedAt >= lastPushAt, łącznie z usuniętymi).
 *  2. PULL: zmiany z serwera od ostatniego kursora; wiersz z serwera zastępuje lokalny tylko,
 *           gdy jest nowszy (ostatni zapis wygrywa – ta sama zasada co na serwerze).
 *
 * Działa tylko dla zalogowanego użytkownika. Bez serwera aplikacja działa normalnie, offline.
 */
@Singleton
class SyncRepository @Inject constructor(
    private val database: AppDatabase,
    private val syncDao: SyncDao,
    private val api: ApiClient,
    private val authStore: AuthStore,
    private val sessionManager: SessionManager
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Synchronizacja "w tle" (np. przy starcie) – bez błędów, gdy ktoś nie jest zalogowany. */
    suspend fun syncIfLoggedIn() {
        if (authStore.account() != null) runCatching { sync() }
    }

    suspend fun sync(): SyncResult = mutex.withLock {
        _state.value = SyncState.Running
        try {
            val account = authStore.account() ?: throw ApiException(401, "Zaloguj się, aby synchronizować")
            val userId = sessionManager.getUserId()?.takeIf { it == account.userId }
                ?: throw ApiException(0, "Sesja niezgodna z kontem – zaloguj się ponownie")

            val pushStartedAt = System.currentTimeMillis()
            val pushed = push(userId, authStore.lastPushAt())
            val (pulled, skipped, cursor) = pull(authStore.syncCursor())

            authStore.saveSyncState(cursor, pushStartedAt, System.currentTimeMillis())
            SyncResult(pushed, pulled, skipped).also { _state.value = SyncState.Done(it) }
        } catch (e: ApiException) {
            _state.value = SyncState.Failed(e.message ?: "Błąd synchronizacji")
            throw e
        } catch (e: JSONException) {
            _state.value = SyncState.Failed("Niepoprawne dane z serwera")
            throw ApiException(0, "Niepoprawne dane z serwera")
        }
    }

    private suspend fun push(userId: String, since: Long): Int {
        val payload = JSONObject()
            .put("categories", JSONArray(syncDao.changedCategories(userId, since).map { it.toJson() }))
            .put("products", JSONArray(syncDao.changedProducts(userId, since).map { it.toJson() }))
            .put("expenses", JSONArray(syncDao.changedExpenses(userId, since).map { it.toJson() }))
            .put("budgets", JSONArray(syncDao.changedBudgets(userId, since).map { it.toJson() }))
            .put(
                "recurring_payments",
                JSONArray(syncDao.changedRecurringPayments(userId, since).map { it.toJson() })
            )

        val count = TABLES.sumOf { payload.getJSONArray(it).length() }
        if (count == 0) return 0

        val response = api.syncPush(payload)
        val errors = response.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            Log.w(TAG, "Serwer odrzucił ${errors.length()} wierszy: $errors")
        }
        return count
    }

    /** Zwraca (pobrane, pominięte, nowy kursor). */
    private suspend fun pull(since: Long): Triple<Int, Int, Long> {
        val json = api.syncPull(since)
        var applied = 0
        var skipped = 0

        // Kolejność ważna przez klucze obce: kategorie -> produkty -> wydatki, budżety, opłaty
        database.withTransaction {
            fun JSONObject.rows(table: String) =
                optJSONArray(table)?.let { arr -> (0 until arr.length()).map { arr.getJSONObject(it) } }.orEmpty()

            suspend fun applyRow(isNewer: suspend () -> Boolean, write: suspend () -> Unit) {
                if (!isNewer()) return
                try {
                    write()
                    applied++
                } catch (e: SQLiteConstraintException) {
                    // np. produkt wskazuje kategorię, której nie ma – pomijamy wiersz, reszta przechodzi
                    skipped++
                    Log.w(TAG, "Pominięto wiersz z serwera: ${e.message}")
                }
            }

            fun newer(remote: Long, local: Long?) = local == null || remote > local

            json.rows("categories").map { it.toCategoryEntity() }.forEach { r ->
                applyRow({ newer(r.updatedAt, syncDao.categoryUpdatedAt(r.id)) }) { syncDao.upsertCategory(r) }
            }
            json.rows("products").map { it.toProductEntity() }.forEach { r ->
                applyRow({ newer(r.updatedAt, syncDao.productUpdatedAt(r.id)) }) { syncDao.upsertProduct(r) }
            }
            json.rows("expenses").map { it.toExpenseEntity() }.forEach { r ->
                applyRow({ newer(r.updatedAt, syncDao.expenseUpdatedAt(r.id)) }) { syncDao.upsertExpense(r) }
            }
            json.rows("budgets").map { it.toBudgetEntity() }.forEach { r ->
                applyRow({ newer(r.updatedAt, syncDao.budgetUpdatedAt(r.user_id, r.month)) }) { syncDao.upsertBudget(r) }
            }
            json.rows("recurring_payments").map { it.toRecurringPaymentEntity() }.forEach { r ->
                applyRow({ newer(r.updatedAt, syncDao.recurringPaymentUpdatedAt(r.id)) }) {
                    syncDao.upsertRecurringPayment(r)
                }
            }
        }
        return Triple(applied, skipped, json.getLong("cursor"))
    }

    companion object {
        private const val TAG = "SyncRepository"
        private val TABLES = listOf("categories", "products", "expenses", "budgets", "recurring_payments")
    }
}