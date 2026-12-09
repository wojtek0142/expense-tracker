package com.example.expense_tracker.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Zalogowane konto na serwerze. */
data class Account(
    val userId: String,
    val email: String,
    val displayName: String,
    val isAdmin: Boolean
)

/**
 * Sesja serwerowa i ustawienia synchronizacji (ten sam DataStore co SessionManager).
 *
 * Token jest zapisany w DataStore bez dodatkowego szyfrowania – świadome uproszczenie,
 * bo serwer działa lokalnie na potrzeby prezentacji. Przy wersji produkcyjnej warto
 * zaszyfrować go kluczem z Android Keystore (np. biblioteką Tink).
 */
@Singleton
class AuthStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val accountFlow: Flow<Account?> = dataStore.data.map { p ->
        val token = p[TOKEN]
        val id = p[ACCOUNT_ID]
        if (token.isNullOrBlank() || id == null) null
        else Account(
            userId = id,
            email = p[EMAIL].orEmpty(),
            displayName = p[DISPLAY_NAME].orEmpty(),
            isAdmin = p[IS_ADMIN] ?: false
        )
    }

    val serverUrlFlow: Flow<String> = dataStore.data.map { it[SERVER_URL] ?: DEFAULT_SERVER_URL }
    val aiEnabledFlow: Flow<Boolean> = dataStore.data.map { it[AI_ENABLED] ?: true }
    val lastSyncAtFlow: Flow<Long?> = dataStore.data.map { it[LAST_SYNC_AT] }

    suspend fun token(): String? = dataStore.data.first()[TOKEN]
    suspend fun account(): Account? = accountFlow.first()
    suspend fun serverUrl(): String = serverUrlFlow.first()

    suspend fun saveLogin(token: String, account: Account) {
        dataStore.edit {
            it[TOKEN] = token
            it[ACCOUNT_ID] = account.userId
            it[EMAIL] = account.email
            it[DISPLAY_NAME] = account.displayName
            it[IS_ADMIN] = account.isAdmin
            // Nowe konto = synchronizacja od zera
            it.remove(SYNC_CURSOR)
            it.remove(LAST_PUSH_AT)
            it.remove(LAST_SYNC_AT)
        }
    }

    suspend fun clearLogin() {
        dataStore.edit {
            listOf(TOKEN, ACCOUNT_ID, EMAIL, DISPLAY_NAME).forEach { key -> it.remove(key) }
            it.remove(IS_ADMIN)
            it.remove(SYNC_CURSOR)
            it.remove(LAST_PUSH_AT)
            it.remove(LAST_SYNC_AT)
        }
    }

    suspend fun setServerUrl(url: String) {
        dataStore.edit { it[SERVER_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setAiEnabled(enabled: Boolean) {
        dataStore.edit { it[AI_ENABLED] = enabled }
    }

    // ---------- stan synchronizacji ----------
    suspend fun syncCursor(): Long = dataStore.data.first()[SYNC_CURSOR] ?: 0L
    suspend fun lastPushAt(): Long = dataStore.data.first()[LAST_PUSH_AT] ?: 0L

    suspend fun saveSyncState(cursor: Long, pushStartedAt: Long, finishedAt: Long) {
        dataStore.edit {
            it[SYNC_CURSOR] = cursor
            it[LAST_PUSH_AT] = pushStartedAt
            it[LAST_SYNC_AT] = finishedAt
        }
    }

    companion object {
        /** Emulator Androida widzi komputer pod adresem 10.0.2.2. Telefon w Wi-Fi: IP laptopa. */
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:8000"

        private val TOKEN = stringPreferencesKey("auth_token")
        private val ACCOUNT_ID = stringPreferencesKey("auth_user_id")
        private val EMAIL = stringPreferencesKey("auth_email")
        private val DISPLAY_NAME = stringPreferencesKey("auth_display_name")
        private val IS_ADMIN = booleanPreferencesKey("auth_is_admin")
        private val SERVER_URL = stringPreferencesKey("server_url")
        private val AI_ENABLED = booleanPreferencesKey("ai_receipts_enabled")
        private val SYNC_CURSOR = longPreferencesKey("sync_cursor")
        private val LAST_PUSH_AT = longPreferencesKey("sync_last_push_at")
        private val LAST_SYNC_AT = longPreferencesKey("sync_last_sync_at")
    }
}
