package com.tracker.expensetracker.ui

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import com.tracker.expensetracker.domain.model.AppLockMode
import com.tracker.expensetracker.domain.model.AppLockSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val application = mockk<Application>()
    private val preferences = mockk<SharedPreferences>()
    private val editor = mockk<SharedPreferences.Editor>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { application.getSharedPreferences("app_lock", Context.MODE_PRIVATE) } returns preferences
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun cancellationAndStaleResultsCannotUnlockASecondRequest() {
        val appLock = load(AppLockMode.IMMEDIATE)
        val cancelled = checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK))
        appLock.authenticationEnded(cancelled)
        val retry = checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK))

        appLock.authenticationSucceeded(cancelled)
        appLock.authenticationEnded(cancelled, AppLockMessage.AUTHENTICATION_ERROR)
        assertFalse(appLock.state.value.session.canShowContent)
        assertEquals(retry, appLock.state.value.authentication)
        assertNull(appLock.state.value.message)

        appLock.authenticationSucceeded(retry)
        assertTrue(appLock.state.value.session.canShowContent)
        assertFalse(appLock.state.value.busy)
    }

    @Test
    fun aSuccessfulCredentialHandoffWaitsForForegroundAndCannotUnlockTwice() {
        val appLock = load(AppLockMode.IMMEDIATE)
        val request = checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK))
        appLock.onBackground(10, isConfigurationChange = false)
        appLock.authenticationSucceeded(request)
        assertFalse(appLock.state.value.session.canShowContent)

        appLock.onForeground(20)
        assertTrue(appLock.state.value.session.canShowContent)
        appLock.onBackground(30, isConfigurationChange = false)
        appLock.onForeground(40)
        appLock.authenticationSucceeded(request)
        assertFalse(appLock.state.value.session.canShowContent)
    }

    @Test
    fun failedDisableKeepsTheExistingModeAndRequiresAuthenticationAfterLeaving() {
        val appLock = load(AppLockMode.IMMEDIATE)
        appLock.authenticationSucceeded(checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK)))
        val disable = checkNotNull(appLock.beginAuthentication(AppLockAuthentication.DISABLE))
        appLock.authenticationEnded(disable, AppLockMessage.PERMANENT_LOCKOUT)
        verify(exactly = 0) { preferences.edit() }
        assertEquals(AppLockMode.IMMEDIATE, appLock.state.value.session.mode)
        assertEquals(AppLockMessage.PERMANENT_LOCKOUT, appLock.state.value.message)

        appLock.onBackground(10, isConfigurationChange = false)
        appLock.onForeground(20)
        assertFalse(appLock.state.value.session.canShowContent)
    }

    @Test
    fun failedPreferenceWriteLeavesLockEnabled() {
        every { preferences.edit() } returns editor
        every { editor.putString("mode", AppLockMode.OFF.name) } returns editor
        every { editor.commit() } returns false
        val appLock = load(AppLockMode.IMMEDIATE)
        appLock.authenticationSucceeded(checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK)))
        appLock.authenticationSucceeded(checkNotNull(appLock.beginAuthentication(AppLockAuthentication.DISABLE)))
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(AppLockMode.IMMEDIATE, appLock.state.value.session.mode)
        assertEquals(AppLockMessage.SETTINGS_ERROR, appLock.state.value.message)
        assertFalse(appLock.state.value.saving)
    }

    @Test
    fun restoredModeRequiresAuthenticationInEachNewViewModel() {
        val first = load(AppLockMode.FIVE_MINUTES)
        first.authenticationSucceeded(checkNotNull(first.beginAuthentication(AppLockAuthentication.UNLOCK)))
        assertTrue(first.state.value.session.canShowContent)

        val restarted = load(AppLockMode.FIVE_MINUTES)
        assertFalse(restarted.state.value.session.canShowContent)
        assertEquals(AppLockMode.FIVE_MINUTES, restarted.state.value.session.mode)
    }

    @Test
    fun malformedRestoredPreferenceFailsClosed() {
        every { preferences.getString("mode", AppLockMode.OFF.name) } throws ClassCastException()
        val appLock = AppLockViewModel(application, dispatcher)
        appLock.onForeground(0)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(AppLockMode.IMMEDIATE, appLock.state.value.session.mode)
        assertFalse(appLock.state.value.session.canShowContent)
    }

    @Test
    fun windowPolicyAllowsUnlockedCaptureOnlyWithIndependentRecentsProtection() {
        val locked = AppLockUiState(session = AppLockSession().load(AppLockMode.IMMEDIATE))
        val unlocked = locked.copy(session = locked.session.afterAuthentication())
        val off = AppLockUiState(session = AppLockSession().load(AppLockMode.OFF))
        val turningOn = off.copy(authentication = AppLockRequest(1, AppLockAuthentication.ENABLE))
        val protected = AppLockWindowProtection(blockCapture = true, hideRecents = true)

        assertEquals(protected, AppLockUiState().windowProtection(true))
        assertEquals(protected, locked.windowProtection(true))
        assertEquals(protected, locked.windowProtection(false))
        assertEquals(protected, unlocked.windowProtection(false))
        assertEquals(AppLockWindowProtection(false, true), unlocked.windowProtection(true))
        assertEquals(AppLockWindowProtection(false, false), off.windowProtection(true))
        assertEquals(protected, turningOn.windowProtection(true))
    }

    @Test
    fun availabilityAndLockoutLeaveCredentialFallbackToAndroid() {
        assertEquals(AppLockMessage.NOT_ENROLLED, unavailableAuthenticationMessage(
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            hasScreenLock = false,
        ))
        assertEquals(AppLockMessage.UNAVAILABLE, unavailableAuthenticationMessage(
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            hasScreenLock = false,
        ))
        assertNull(unavailableAuthenticationMessage(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE, true))
        assertNull(authenticationErrorMessage(BiometricPrompt.ERROR_USER_CANCELED))
        assertEquals(AppLockMessage.TEMPORARY_LOCKOUT, authenticationErrorMessage(BiometricPrompt.ERROR_LOCKOUT))
        assertEquals(AppLockMessage.PERMANENT_LOCKOUT, authenticationErrorMessage(BiometricPrompt.ERROR_LOCKOUT_PERMANENT))
        assertEquals(DEVICE_CREDENTIAL, appLockAuthenticators(true, true, AppLockMessage.PERMANENT_LOCKOUT))
        assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL,
            appLockAuthenticators(false, true, AppLockMessage.PERMANENT_LOCKOUT))
    }

    private fun load(mode: AppLockMode): AppLockViewModel {
        every { preferences.getString("mode", AppLockMode.OFF.name) } returns mode.name
        val appLock = AppLockViewModel(application, dispatcher)
        appLock.onForeground(0)
        dispatcher.scheduler.advanceUntilIdle()
        return appLock
    }
}
