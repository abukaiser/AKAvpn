package com.akavpn.app.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.akavpn.app.R
import com.akavpn.app.data.AppSettings

/** Settings › Privacy › App lock: whether AKAvpn has to be unlocked. Leaving it for a moment (file picker, share) doesn't lock it. */
class AppLock(private val settings: AppSettings, private val clock: () -> Long = SystemClock::elapsedRealtime) : Application.ActivityLifecycleCallbacks {

    private var unlocked = false
    private var visible = 0
    private var leftAt = 0L

    val isLocked: Boolean get() = settings.appLock && !unlocked

    fun unlock() {
        unlocked = true
    }

    fun onVisible() {
        if (visible++ == 0 && leftAt > 0 && clock() - leftAt > GRACE_MS) unlocked = false
    }

    fun onHidden() {
        visible = (visible - 1).coerceAtLeast(0)
        if (visible == 0) leftAt = clock()
    }

    override fun onActivityStarted(activity: Activity) = onVisible()
    override fun onActivityStopped(activity: Activity) = onHidden()
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {
        const val GRACE_MS = 30_000L
        private const val METHODS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        /** False when the phone itself has no screen lock. */
        fun available(context: Context): Boolean =
            BiometricManager.from(context).canAuthenticate(METHODS) == BiometricManager.BIOMETRIC_SUCCESS

        /** Fingerprint, face, or the phone's PIN, pattern or password. */
        fun ask(activity: FragmentActivity, onSuccess: () -> Unit) {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            }
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(activity.getString(R.string.lock_prompt))
                    .setAllowedAuthenticators(METHODS)
                    .build(),
            )
        }
    }
}
