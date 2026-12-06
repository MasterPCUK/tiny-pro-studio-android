package dev.janis.tinypro.transport

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Manifest receiver for ACTION_PAIRING_REQUEST with high priority so it runs
 * before the system pairing dialog. The Tiny's BLE module asks for passkey
 * 000000 and times out in about a second, so the confirmation must be sent
 * immediately from here.
 */
class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_PAIRING_REQUEST) return
        @Suppress("DEPRECATION")
        val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        if (device == null) return
        val saved = context.getSharedPreferences("tinypro", Context.MODE_PRIVATE)
            .getString("ble_addr", null)
        if (saved == null || !saved.equals(device.address, ignoreCase = true)) return

        val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
        val key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, -1)
        Log.i("TinyPro", "PairingReceiver variant=$variant key=$key addr=${device.address}")

        try {
            val m = BluetoothDevice::class.java
                .getDeclaredMethod("setPasskey", Int::class.javaPrimitiveType)
            m.isAccessible = true
            m.invoke(device, 0)
            Log.i("TinyPro", "PairingReceiver setPasskey(0) ok")
        } catch (e: Exception) {
            Log.i("TinyPro", "PairingReceiver setPasskey failed: ${e.message}")
        }
        try {
            val m = BluetoothDevice::class.java
                .getDeclaredMethod("setPairingConfirmation", Boolean::class.javaPrimitiveType)
            m.isAccessible = true
            m.invoke(device, true)
            Log.i("TinyPro", "PairingReceiver setPairingConfirmation(true) ok")
        } catch (e: Exception) {
            Log.i("TinyPro", "PairingReceiver setPairingConfirmation failed: ${e.message}")
        }
        try {
            val m = BluetoothDevice::class.java.getDeclaredMethod("setPin", ByteArray::class.java)
            m.isAccessible = true
            m.invoke(device, "000000".toByteArray())
            Log.i("TinyPro", "PairingReceiver setPin ok")
        } catch (e: Exception) {
            Log.i("TinyPro", "PairingReceiver setPin failed: ${e.message}")
        }
        // Never abortBroadcast(): Android 17 refuses the silent confirmation above, and
        // aborting would also suppress the system "Pair" dialog, the path that works.
    }
}
