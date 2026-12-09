package com.example.expense_tracker.data.repository

import com.example.expense_tracker.data.local.datastore.Account
import com.example.expense_tracker.data.local.datastore.AuthStore
import com.example.expense_tracker.data.local.datastore.SessionManager
import com.example.expense_tracker.data.local.entity.UserEntity
import com.example.expense_tracker.data.remote.ApiClient
import com.example.expense_tracker.data.remote.LoginResult
import com.example.expense_tracker.data.sync.SyncRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Logowanie do serwera.
 *
 * Po zalogowaniu lokalnym użytkownikiem aplikacji (SessionManager) staje się konto z serwera.
 * Konto admin@local ma id "test-user-123" – to samo co lokalny użytkownik testowy, więc
 * dane już zapisane w telefonie należą do niego i od razu się synchronizują.
 * Po wylogowaniu wracamy do lokalnego użytkownika testowego (aplikacja działa offline).
 */
@Singleton
class AuthRepository @Inject constructor(
    private val api: ApiClient,
    private val authStore: AuthStore,
    private val sessionManager: SessionManager,
    private val userRepository: UserRepository,
    private val syncRepository: SyncRepository
) {
    val accountFlow: Flow<Account?> = authStore.accountFlow

    /** @return true, gdy zmienił się lokalny użytkownik (ekrany trzeba przeładować). */
    suspend fun login(email: String, password: String): Boolean =
        finishLogin(api.login(email.trim(), password))

    suspend fun register(email: String, password: String, displayName: String): Boolean =
        finishLogin(api.register(email.trim(), password, displayName.trim()))

    /** @return true, gdy zmienił się lokalny użytkownik. */
    suspend fun logout(): Boolean {
        val previous = sessionManager.getUserId()
        authStore.clearLogin()
        ensureLocalUser(LOCAL_USER_ID, "test@example.com", "Test User")
        sessionManager.saveUserId(LOCAL_USER_ID)
        return previous != LOCAL_USER_ID
    }

    private suspend fun finishLogin(result: LoginResult): Boolean {
        val previous = sessionManager.getUserId()
        val account = result.account

        ensureLocalUser(account.userId, account.email, account.displayName)
        sessionManager.saveUserId(account.userId)
        authStore.saveLogin(result.token, account)

        // Pierwsza synchronizacja od razu po zalogowaniu (błąd sieci nie blokuje logowania)
        runCatching { syncRepository.sync() }
        return previous != account.userId
    }

    /**
     * Tworzy użytkownika w bazie telefonu, jeśli go nie ma.
     * UWAGA: nigdy nie wstawiamy ponownie istniejącego użytkownika – insertUser używa REPLACE,
     * a REPLACE (usunięcie + wstawienie) skasowałby kaskadowo wszystkie jego dane.
     */
    private suspend fun ensureLocalUser(id: String, email: String, displayName: String) {
        if (userRepository.getUserById(id) != null) return
        val now = System.currentTimeMillis()
        userRepository.insertUser(
            UserEntity(
                id = id,
                email = email,
                displayName = displayName.ifBlank { email.substringBefore('@') },
                createdAt = now,
                updatedAt = now
            )
        )
    }

    companion object {
        /** Lokalny użytkownik testowy z MainActivity – to samo id ma konto admin na serwerze. */
        const val LOCAL_USER_ID = "test-user-123"
    }
}