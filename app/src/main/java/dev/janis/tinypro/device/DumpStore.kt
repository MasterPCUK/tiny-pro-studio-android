package dev.janis.tinypro.device

import java.io.File

data class DumpFile(val file: File) {
    val name: String get() = file.name
    val size: Long get() = file.length()
    val modified: Long get() = file.lastModified()
}

/** Local library of memory dumps (stored in app-private storage). */
class DumpStore(private val dir: File) {
    init { dir.mkdirs() }

    fun list(): List<DumpFile> =
        (dir.listFiles()?.filter { it.isFile } ?: emptyList()).sortedByDescending { it.lastModified() }.map(::DumpFile)

    fun save(name: String, data: ByteArray): DumpFile {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "dump" }
        var f = File(dir, safe)
        var i = 1
        while (f.exists()) {
            f = File(dir, safe.substringBeforeLast('.') + "_" + i++ + "." + safe.substringAfterLast('.', "bin"))
        }
        f.writeBytes(data)
        return DumpFile(f)
    }

    fun rename(d: DumpFile, newName: String): Boolean {
        val safe = newName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (safe.isBlank()) return false
        val target = File(dir, safe)
        return !target.exists() && d.file.renameTo(target)
    }

    fun delete(d: DumpFile) = d.file.delete()

    companion object {
        /** Accepts raw binary, or hex text (.eml / .hex / proxmark style, '#' or '+' comment lines allowed). */
        fun decode(raw: ByteArray): ByteArray {
            val text = runCatching { String(raw, Charsets.US_ASCII) }.getOrNull() ?: return raw
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("+") }
            val joined = lines.joinToString("") { it.replace(Regex("\\s"), "").replace("-", "") }
            val looksHex = joined.isNotEmpty() && joined.length % 2 == 0 &&
                joined.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } &&
                raw.size >= 2 * 16
            return if (looksHex) hexToBytes(joined) else raw
        }

        fun hexToBytes(s: String): ByteArray {
            val c = s.replace(Regex("\\s"), "")
            return ByteArray(c.length / 2) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        fun toHex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }

        /** Text export in .eml style (16 bytes per line). */
        fun toEml(b: ByteArray) = b.toList().chunked(16).joinToString("\n") { line ->
            line.joinToString("") { "%02X".format(it) }
        } + "\n"
    }
}
