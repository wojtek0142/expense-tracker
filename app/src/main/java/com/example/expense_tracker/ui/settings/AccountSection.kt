package com.example.expense_tracker.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.expense_tracker.data.local.datastore.Account
import com.example.expense_tracker.data.local.datastore.AuthStore
import com.example.expense_tracker.data.repository.AuthRepository
import com.example.expense_tracker.data.sync.SyncRepository
import com.example.expense_tracker.data.sync.SyncState
import com.example.expense_tracker.ui.auth.restartApp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val syncRepository: SyncRepository,
    authStore: AuthStore
) : ViewModel() {

    val account: StateFlow<Account?> = authRepository.accountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val serverUrl: StateFlow<String> = authStore.serverUrlFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AuthStore.DEFAULT_SERVER_URL)

    val lastSyncAt: StateFlow<Long?> = authStore.lastSyncAtFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val syncState: StateFlow<SyncState> = syncRepository.state

    /** Zdarzenie: po wylogowaniu zmienił się lokalny użytkownik -> restart aplikacji. */
    private val _restartNeeded = MutableStateFlow(false)
    val restartNeeded: StateFlow<Boolean> = _restartNeeded.asStateFlow()

    fun syncNow() {
        viewModelScope.launch { runCatching { syncRepository.sync() } }
    }

    fun logout() {
        viewModelScope.launch {
            if (authRepository.logout()) _restartNeeded.value = true
        }
    }
}

/** Karta "Konto i synchronizacja" w ustawieniach. */
@Composable
fun AccountSection(
    onLoginClick: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel()
) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val lastSyncAt by viewModel.lastSyncAt.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val restartNeeded by viewModel.restartNeeded.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(restartNeeded) {
        if (restartNeeded) context.restartApp()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "KONTO I SYNCHRONIZACJA",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val acc = account
            if (acc == null) {
                LoggedOutContent(serverUrl = serverUrl, onLoginClick = onLoginClick)
            } else {
                LoggedInContent(
                    account = acc,
                    serverUrl = serverUrl,
                    lastSyncAt = lastSyncAt,
                    syncState = syncState,
                    onSync = viewModel::syncNow,
                    onLogout = viewModel::logout
                )
            }
        }
    }
}

@Composable
private fun LoggedOutContent(serverUrl: String, onLoginClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Nie zalogowano", fontWeight = FontWeight.SemiBold)
            Text(
                "Dane są tylko na telefonie. Zaloguj się, aby synchronizować je z serwerem " +
                        "i poprawiać paragony przez AI.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Text("Serwer: $serverUrl", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = onLoginClick, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text("Zaloguj się")
    }
}

@Composable
private fun LoggedInContent(
    account: Account,
    serverUrl: String,
    lastSyncAt: Long?,
    syncState: SyncState,
    onSync: () -> Unit,
    onLogout: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(account.displayName.ifBlank { account.email }, fontWeight = FontWeight.Bold)
            Text(account.email, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (account.isAdmin) {
            AssistChip(onClick = {}, label = { Text("Admin", fontSize = 11.sp) })
        }
    }

    // Stan synchronizacji
    val syncText = when (syncState) {
        SyncState.Running -> "Synchronizuję…"
        is SyncState.Failed -> "Błąd: ${syncState.message}"
        is SyncState.Done -> "${syncState.result.summary} • ${formatTime(lastSyncAt)}"
        SyncState.Idle -> lastSyncAt?.let { "Ostatnia synchronizacja: ${formatTime(it)}" }
            ?: "Jeszcze nie synchronizowano"
    }
    Text(
        text = syncText,
        fontSize = 12.sp,
        color = if (syncState is SyncState.Failed) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant
    )
    Text("Serwer: $serverUrl", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = onSync,
            enabled = syncState != SyncState.Running,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (syncState == SyncState.Running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Synchronizuj")
        }
        OutlinedButton(onClick = onLogout, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Wyloguj")
        }
    }
}

private fun formatTime(millis: Long?): String =
    millis?.let { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(it)) } ?: "—"