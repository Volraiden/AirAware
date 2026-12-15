package com.dlb.airaware

import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var model: AppModel
    private var afterBluetooth: (() -> Unit)? = null

    // City data needs location (optional) and alerts need notifications (optional); the app works without both.
    private val startPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.start()
    }

    // scan() re-checks the permission itself and shows "Allow Nearby devices" if it was refused.
    private val bluetoothPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        afterBluetooth?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = (application as AirAwareApp).model
        openRequestedTab(intent)

        setContent {
            AirAwareTheme {
                Root(model) { then ->
                    afterBluetooth = then
                    if (model.sensor.hasPermission()) then() else bluetoothPermissions.launch(SensorManager.permissions)
                }
            }
        }

        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Notifier.permission)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isEmpty()) model.start() else startPermissions.launch(wanted.toTypedArray())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRequestedTab(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refreshIfStale()
    }

    private fun openRequestedTab(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TAB)?.let { name ->
            AppTab.entries.firstOrNull { it.name == name }?.let { model.tab.value = it }
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
    }
}

@Composable
fun Root(model: AppModel, requestBluetooth: (then: () -> Unit) -> Unit) {
    val tab by model.tab.collectAsState()
    val items = listOf(AppTab.Home to ("🏠" to "Home"), AppTab.Advice to ("😷" to "Advice"),
        AppTab.Map to ("🗺️" to "Map"), AppTab.Settings to ("⚙️" to "Settings"))

    Scaffold(
        bottomBar = {
            NavigationBar {
                items.forEach { (item, label) ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { model.tab.value = item },
                        icon = { Text(label.first, fontSize = 20.sp) },
                        label = { Text(label.second) })
                }
            }
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        androidx.compose.foundation.layout.Box(content) {
            when (tab) {
                AppTab.Home -> HomeScreen(model)
                AppTab.Advice -> AdviceScreen(model)
                AppTab.Map -> MapScreen(model)
                AppTab.Settings -> SettingsScreen(model, requestBluetooth)
            }
        }
    }
}
