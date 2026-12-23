package com.tracker.expensetracker.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tracker.expensetracker.domain.model.AppLockMode
import com.tracker.expensetracker.domain.model.AppLockSession
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AppLockAuthentication { UNLOCK, ENABLE, DISABLE }

internal enum class AppLockMessage {
    UNAVAILABLE, NOT_ENROLLED, TEMPORARY_LOCKOUT, PERMANENT_LOCKOUT, AUTHENTICATION_ERROR, SETTINGS_ERROR,
}

internal data class AppLockRequest(val id: Long, val action: AppLockAuthentication)

internal data class AppLockWindowProtection(val blockCapture: Boolean, val hideRecents: Boolean)

internal data class AppLockUiState(
    val session: AppLockSession = AppLockSession(),
    val authentication: AppLockRequest? = null,
    val saving: Boolean = false,
    val message: AppLockMessage? = null,
) {
    val busy: Boolean get() = authentication != null || saving

    fun windowProtection(supportsRecentsProtection: Boolean): AppLockWindowProtection {
        val protectTransition = session.isLoading || session.requiresUnlock ||
            authentication?.action == AppLockAuthentication.ENABLE || saving
        val hideRecents = protectTransition || session.isEnabled
        return AppLockWindowProtection(
            blockCapture = protectTransition || (!supportsRecentsProtection && session.isEnabled),
            hideRecents = hideRecents,
        )
    }
}

internal class AppLockViewModel(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, Dispatchers.IO)

    private val preferences = application.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(AppLockUiState())
    val state = _state.asStateFlow()

    private var started = false
    private var nextRequestId = 0L
    private var deferredSuccess: AppLockRequest? = null

    init {
        viewModelScope.launch {
            val mode = withContext(ioDispatcher) {
                try {
                    val saved = preferences.getString(KEY_MODE, AppLockMode.OFF.name)
                    AppLockMode.entries.firstOrNull { it.name == saved } ?: AppLockMode.IMMEDIATE
                } catch (_: ClassCastException) {
                    AppLockMode.IMMEDIATE
                }
            }
            _state.update { it.copy(session = it.session.load(mode)) }
        }
    }

    fun onForeground(now: Long) {
        started = true
        _state.update { it.copy(session = it.session.onForeground(now)) }
        val success = deferredSuccess
        deferredSuccess = null
        if (success != null) authenticationSucceeded(success)
    }

    fun onBackground(now: Long, isConfigurationChange: Boolean) {
        started = false
        _state.update { it.copy(session = it.session.onBackground(now, isConfigurationChange)) }
    }

    fun beginAuthentication(action: AppLockAuthentication): AppLockRequest? {
        val state = _state.value
        val session = state.session
        if (!started || state.busy || session.isLoading) return null
        val allowed = when (action) {
            AppLockAuthentication.UNLOCK -> session.isEnabled && session.requiresUnlock
            AppLockAuthentication.ENABLE -> session.canShowContent && !session.isEnabled
            AppLockAuthentication.DISABLE -> session.canShowContent && session.isEnabled
        }
        if (!allowed) return null

        val request = AppLockRequest(++nextRequestId, action)
        _state.value = state.copy(authentication = request, message = null)
        return request
    }

    fun authenticationSucceeded(request: AppLockRequest) {
        if (_state.value.authentication != request) return
        if (!started) {
            // A system credential activity can finish the active request before this activity starts.
            deferredSuccess = request
            return
        }
        deferredSuccess = null
        when (request.action) {
            AppLockAuthentication.UNLOCK -> _state.update {
                it.copy(session = it.session.afterAuthentication(), authentication = null, message = null)
            }
            AppLockAuthentication.ENABLE -> saveMode(AppLockMode.IMMEDIATE)
            AppLockAuthentication.DISABLE -> saveMode(AppLockMode.OFF)
        }
    }

    fun authenticationEnded(request: AppLockRequest, message: AppLockMessage? = null) {
        if (_state.value.authentication != request) return
        deferredSuccess = null
        _state.update { it.copy(authentication = null, message = message) }
    }

    fun changeTimeout(mode: AppLockMode) {
        val state = _state.value
        if (!started || state.busy || !state.session.canShowContent || !state.session.isEnabled ||
            mode == AppLockMode.OFF || mode == state.session.mode
        ) return
        saveMode(mode)
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun saveMode(mode: AppLockMode) {
        _state.update { it.copy(authentication = null, saving = true, message = null) }
        viewModelScope.launch {
            val saved = withContext(ioDispatcher) { preferences.edit().putString(KEY_MODE, mode.name).commit() }
            _state.update {
                if (saved) it.copy(session = it.session.changeMode(mode), saving = false)
                else it.copy(saving = false, message = AppLockMessage.SETTINGS_ERROR)
            }
        }
    }

    private companion object {
        const val KEY_MODE = "mode"
    }
}
