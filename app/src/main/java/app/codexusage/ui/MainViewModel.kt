package app.codexusage.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.codexusage.AppContainer
import app.codexusage.auth.AuthState
import app.codexusage.auth.LoginState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncResult
import app.codexusage.data.SyncTrigger
import app.codexusage.data.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

class MainViewModel(private val container: AppContainer) : ViewModel() {
    val auth: StateFlow<AuthState> = container.authManager.state
    val login: StateFlow<LoginState> = container.authManager.login
    val syncing: StateFlow<Boolean> = container.usageRepository.syncing
    val cached: StateFlow<CachedState?> =
        container.usageRepository.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settings: StateFlow<AppSettings?> =
        container.settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Ticks so countdowns stay current while the app is visible. */
    val now: StateFlow<Instant> = flow {
        while (true) {
            emit(container.clock.now())
            delay(TICK_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), container.clock.now())

    private val _messages = MutableSharedFlow<SyncResult>(extraBufferCapacity = 4)
    val syncResults: SharedFlow<SyncResult> = _messages


    fun onAppVisible() {
        viewModelScope.launch {
            container.awaitReady()
            if (auth.value is AuthState.SignedIn) container.usageRepository.refresh(SyncTrigger.APP_OPEN)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            container.awaitReady()
            _messages.emit(container.usageRepository.refresh(SyncTrigger.MANUAL))
        }
    }

    fun startSignIn() = container.authManager.startLogin()
    fun cancelSignIn() = container.authManager.cancelLogin()
    fun resetSignIn() = container.authManager.resetLogin()

    fun signOut() {
        // Application scope: sign-out must finish even if this screen goes away.
        container.scope.launch { container.signOut() }
    }

    fun update(block: suspend app.codexusage.data.SettingsRepository.() -> Unit) {
        viewModelScope.launch { container.settingsRepository.block() }
    }

    fun setTheme(mode: ThemeMode) = update { setTheme(mode) }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(container) as T
    }

    companion object {
        private const val TICK_MS = 30_000L
    }
}
