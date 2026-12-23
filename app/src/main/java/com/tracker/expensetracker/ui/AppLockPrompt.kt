package com.tracker.expensetracker.ui

import android.app.KeyguardManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.tracker.expensetracker.R

internal class AppLockPrompt(
    private val activity: FragmentActivity,
    private val viewModel: AppLockViewModel,
) {
    init {
        // AndroidX delivers an in-flight prompt's result to the new activity after rotation.
        viewModel.state.value.authentication?.let(::createPrompt)
    }

    fun authenticate(action: AppLockAuthentication) {
        val priorMessage = viewModel.state.value.message
        val request = viewModel.beginAuthentication(action) ?: return
        val biometrics = BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK)
        val hasScreenLock = activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        val unavailable = unavailableAuthenticationMessage(biometrics, hasScreenLock)
        if (unavailable != null) {
            viewModel.authenticationEnded(request, unavailable)
            return
        }

        val title = when (action) {
            AppLockAuthentication.UNLOCK -> R.string.app_lock_unlock_title
            AppLockAuthentication.ENABLE -> R.string.app_lock_enable_title
            AppLockAuthentication.DISABLE -> R.string.app_lock_disable_title
        }
        val allowed = appLockAuthenticators(
            supportsCredentialOnly = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
            hasScreenLock = hasScreenLock,
            priorMessage = priorMessage,
        )
        try {
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(title))
                .setAllowedAuthenticators(allowed)
                .build()
            createPrompt(request).authenticate(info)
        } catch (_: IllegalArgumentException) {
            viewModel.authenticationEnded(request, AppLockMessage.UNAVAILABLE)
        } catch (_: IllegalStateException) {
            viewModel.authenticationEnded(request, AppLockMessage.AUTHENTICATION_ERROR)
        }
    }

    private fun createPrompt(request: AppLockRequest): BiometricPrompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                viewModel.authenticationSucceeded(request)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                viewModel.authenticationEnded(request, authenticationErrorMessage(errorCode))
            }
        },
    )
}

internal fun unavailableAuthenticationMessage(biometrics: Int, hasScreenLock: Boolean): AppLockMessage? = when {
    hasScreenLock || biometrics == BiometricManager.BIOMETRIC_SUCCESS -> null
    biometrics == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> AppLockMessage.NOT_ENROLLED
    else -> AppLockMessage.UNAVAILABLE
}

internal fun appLockAuthenticators(
    supportsCredentialOnly: Boolean,
    hasScreenLock: Boolean,
    priorMessage: AppLockMessage?,
): Int {
    val lockedOut = priorMessage == AppLockMessage.TEMPORARY_LOCKOUT ||
        priorMessage == AppLockMessage.PERMANENT_LOCKOUT
    return if (supportsCredentialOnly && hasScreenLock && lockedOut) DEVICE_CREDENTIAL
    else BIOMETRIC_WEAK or DEVICE_CREDENTIAL
}

internal fun authenticationErrorMessage(errorCode: Int): AppLockMessage? = when (errorCode) {
    BiometricPrompt.ERROR_CANCELED,
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> null

    BiometricPrompt.ERROR_NO_BIOMETRICS,
    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> AppLockMessage.NOT_ENROLLED

    BiometricPrompt.ERROR_HW_NOT_PRESENT,
    BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED -> AppLockMessage.UNAVAILABLE

    BiometricPrompt.ERROR_LOCKOUT -> AppLockMessage.TEMPORARY_LOCKOUT
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> AppLockMessage.PERMANENT_LOCKOUT
    else -> AppLockMessage.AUTHENTICATION_ERROR
}
