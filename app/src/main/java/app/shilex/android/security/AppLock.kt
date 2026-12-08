package app.shilex.android.security

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import app.shilex.android.Branding

/** Fingerprint, face or the phone's PIN before the app opens. Uses Android's own prompt, so no data about the finger ever reaches this app. */
object AppLock {
    const val GRACE_MS = 60_000L

    fun available(activity: Activity): Boolean = activity.getSystemService(KeyguardManager::class.java).isDeviceSecure

    @Suppress("DEPRECATION")
    fun prompt(activity: Activity, onResult: (Boolean) -> Unit) {
        val builder = BiometricPrompt.Builder(activity).setTitle("Unlock ${Branding.ASSISTANT_NAME}")
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            builder.setDeviceCredentialAllowed(true)
        }
        builder.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onResult(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onResult(false)
        })
    }
}
