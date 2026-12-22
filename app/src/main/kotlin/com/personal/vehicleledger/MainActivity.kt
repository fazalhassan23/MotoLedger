package com.personal.vehicleledger

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.navigation.AppNavHost
import com.personal.vehicleledger.ui.theme.VehicleLedgerTheme
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private var deepLinkUri by mutableStateOf<String?>(null)
    private var unlocked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var initialLockEvaluated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deepLinkUri = intent?.data?.toString()
        registerDynamicShortcuts()

        setContent {
            val prefs by vm.prefsFlow.collectAsState()
            val loadedPrefs by vm.container.prefs.preferences.collectAsState(initial = null)

            LaunchedEffect(loadedPrefs?.biometricLock) {
                val p = loadedPrefs ?: return@LaunchedEffect
                if (p.biometricLock) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (!initialLockEvaluated) {
                    initialLockEvaluated = true
                    unlocked = !p.biometricLock
                } else if (!p.biometricLock) {
                    unlocked = true
                }
            }

            // Apply chosen locale (en / bn) and update LocalConfiguration so Compose stringResource recomposes live
            val locale = remember(prefs.localeTag) { Locale(prefs.localeTag) }
            val cfg = remember(prefs.localeTag) {
                Configuration(resources.configuration).apply { setLocale(locale) }
            }
            @Suppress("DEPRECATION")
            resources.updateConfiguration(cfg, resources.displayMetrics)

            CompositionLocalProvider(LocalConfiguration provides cfg) {
                VehicleLedgerTheme(themeMode = prefs.themeMode, dynamicColor = prefs.dynamicColors) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (loadedPrefs?.biometricLock == true && !unlocked) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(28.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(64.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                                Text(
                                    "MotoLedger Locked",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Authenticate to access your offline vehicle records.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(20.dp))
                                lockError?.let { msg ->
                                    Text(
                                        msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                }
                                Button(
                                    onClick = {
                                        lockError = null
                                        promptBiometric(
                                            onSuccess = {
                                                lockError = null
                                                unlocked = true
                                            },
                                            onUnavailable = { reason ->
                                                lockError = reason
                                            },
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                ) {
                                    Text("Unlock")
                                }
                                if (lockError != null) {
                                    Spacer(Modifier.height(8.dp))
                                    androidx.compose.material3.OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Text("Open Security Settings")
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            vm.updatePrefs { it.copy(biometricLock = false) }
                                            lockError = null
                                            unlocked = true
                                        },
                                    ) {
                                        Text("Turn Off App Lock & Continue")
                                    }
                                }
                            }
                        } else {
                            AppNavHost(vm, deepLinkUri) { deepLinkUri = null }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (vm.prefsFlow.value.biometricLock) {
            unlocked = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkUri = intent.data?.toString()
    }

    private fun promptBiometric(onSuccess: () -> Unit, onUnavailable: (String) -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onUnavailable(
                "No screen lock or biometric is set on this device. Set a PIN, pattern, password, or biometric in Android Security Settings, or turn off App Lock."
            )
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock MotoLedger")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun registerDynamicShortcuts() {
        runCatching {
            val shortcuts = listOf(
                ShortcutInfoCompat.Builder(this, "dyn_add_fuel")
                    .setShortLabel(getString(R.string.shortcut_add_fuel))
                    .setIcon(IconCompat.createWithResource(this, android.R.drawable.ic_input_add))
                    .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("pvl://add-fuel"), this, MainActivity::class.java))
                    .build(),
                ShortcutInfoCompat.Builder(this, "dyn_add_cost")
                    .setShortLabel("+ Cost")
                    .setIcon(IconCompat.createWithResource(this, android.R.drawable.ic_menu_edit))
                    .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("pvl://add-cost"), this, MainActivity::class.java))
                    .build(),
                ShortcutInfoCompat.Builder(this, "dyn_live_trip")
                    .setShortLabel(getString(R.string.live_trip_title))
                    .setIcon(IconCompat.createWithResource(this, android.R.drawable.ic_menu_mylocation))
                    .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("pvl://live-trip"), this, MainActivity::class.java))
                    .build(),
            )
            ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
        }
    }
}
