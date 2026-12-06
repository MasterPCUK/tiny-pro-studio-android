package dev.janis.tinypro

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import dev.janis.tinypro.ui.App
import dev.janis.tinypro.ui.TinyTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TinyTheme {
                val btOnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    if (vm.isBluetoothOn()) vm.startBleScan()
                }
                // Asked when the user taps Scan (not at launch), so the dialog has context.
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
                    if (res.values.all { it }) {
                        vm.setBlePermissionDenied(false)
                        if (vm.isBluetoothOn()) vm.startBleScan() else btOnLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    } else vm.setBlePermissionDenied(true)
                }
                LaunchedEffect(Unit) {
                    val debugBle = intent?.getStringExtra("ble")
                    val demo = intent?.getStringExtra("demo")
                    val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                    when {
                        demo != null && debuggable -> vm.loadDemo(demo)
                        debugBle != null && vm.hasBlePermission() -> vm.connectBle(debugBle)
                        else -> vm.autoConnect()
                    }
                }
                App(
                    vm,
                    requestBlePermission = { permLauncher.launch(blePermissions()) },
                    requestBluetoothOn = { btOnLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onAppForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.onAppBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) vm.connectUsb()
    }

    private fun blePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}
