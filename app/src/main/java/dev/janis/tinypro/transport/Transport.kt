package dev.janis.tinypro.transport

import dev.janis.tinypro.usb.RxBuffer
import java.io.Closeable

/** Telemetry from the BLE bridge's control characteristic. */
data class ModuleInfo(
    val millivolts: Int,
    val percent: Int,
    val firmware: String,
)

/** A byte pipe to the Chameleon's text terminal (USB CDC or BLE serial). */
interface Transport : Closeable {
    val label: String
    val rx: RxBuffer
    /** Set for BLE; null for USB and while the module info is unknown. */
    val moduleInfo: ModuleInfo? get() = null
    /** Re-reads module telemetry. Default keeps the current value. */
    suspend fun refreshModuleInfo(): ModuleInfo? = moduleInfo
    fun write(data: ByteArray)
}
