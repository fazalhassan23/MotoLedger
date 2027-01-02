package com.personal.vehicleledger

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.FragmentActivity
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.navigation.AppNavHost
import com.personal.vehicleledger.ui.theme.VehicleLedgerTheme
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private var deepLinkUri by mutableStateOf<String?>(null)
    private var lockError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app draws behind the system bars, as Android 15 and later require.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        deepLinkUri = intent?.data?.toString()
        registerDynamicShortcuts()
        registerLeaveReceiver()

        setContent {
            val prefs by vm.prefsFlow.collectAsState()
            // Null until read from disk. Nothing is drawn before that, so a locked app never shows records first.
            val loadedPrefs by vm.container.prefs.preferences.collectAsState(initial = vm.container.prefs.cachedOrNull())
            val screens = rememberSaveableStateHolder()

            LaunchedEffect(loadedPrefs?.biometricLock) {
                val p = loadedPrefs ?: return@LaunchedEffect
                if (p.biometricLock) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                // Turning app lock on in Settings must not lock the person out of the screen they are on.
                if (!p.biometricLock) vm.appLock.unlock()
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
                        val showLock = loadedPrefs?.biometricLock
                        if (showLock == true && !vm.appLock.unlocked) {
                            Column(
                                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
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
                                    "MotoLedger is locked",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Unlock to see your records.",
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
                                                vm.appLock.unlock()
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
                                // Only for a phone that has no screen lock left. Otherwise this would open the app to anyone.
                                if (lockError != null && !hasScreenLock()) {
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Text("Open phone settings")
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    TextButton(
                                        onClick = {
                                            vm.updatePrefs { it.copy(biometricLock = false) }
                                            lockError = null
                                            vm.appLock.unlock()
                                        },
                                    ) {
                                        Text("Turn off app lock")
                                    }
                                }
                            }
                        } else if (showLock != null) {
                            // Locking takes the screens away, so what was typed in them is kept here meanwhile.
                            screens.SaveableStateProvider("app") {
                                AppNavHost(vm, deepLinkUri) { deepLinkUri = null }
                            }
                        }
                    }
                }
            }
        }
    }

    private val lockEnabled get() = vm.prefsFlow.value.biometricLock

    /** A stopped activity isn't told that Home was pressed in the picker above it, but the system announces it. */
    private val leaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val left = intent.action == Intent.ACTION_SCREEN_OFF || intent.getStringExtra("reason") in LEAVE_REASONS
            if (left && lockEnabled) vm.appLock.onLeftWhilePicking()
        }
    }

    private fun registerLeaveReceiver() {
        @Suppress("DEPRECATION") // Apps may no longer send it, but still receive it.
        val leaving = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(this, leaveReceiver, leaving, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        unregisterReceiver(leaveReceiver)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        if (lockEnabled) vm.appLock.onReturn()
    }

    override fun onStop() {
        super.onStop()
        if (lockEnabled) vm.appLock.onStop(turningPhone = isChangingConfigurations)
    }

    /** Pickers opened with an activity result launcher come through here with a request code of 0 or more. */
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        if (requestCode >= 0 && lockEnabled) vm.appLock.onPickerOpened()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (lockEnabled) vm.appLock.onReturn()
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkUri = intent.data?.toString()
    }

    private fun hasScreenLock() = getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun promptBiometric(onSuccess: () -> Unit, onUnavailable: (String) -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onUnavailable(
                if (hasScreenLock()) {
                    "Couldn't check that it's you. Try again."
                } else {
                    "This phone has no screen lock. Set one in the phone's settings, or turn off app lock."
                }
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

    /** "Add fuel" is a static shortcut in res/xml/shortcuts.xml, so it is not repeated here. */
    private fun registerDynamicShortcuts() {
        runCatching {
            val shortcuts = listOf(
                ShortcutInfoCompat.Builder(this, "dyn_add_cost")
                    .setShortLabel(getString(R.string.home_add_cost))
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

    private companion object {
        /** Values of the "reason" the system gives when Home or Recents is used. */
        val LEAVE_REASONS = setOf("homekey", "recentapps")
    }
}
