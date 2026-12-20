// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.export

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Packet capture to a standard .pcap file (opens in Wireshark and similar tools). Every packet the
 * phone's apps send and receive through Tracewire is written as it passes, with its time.
 * Secure (HTTPS) contents stay encrypted: Tracewire never decrypts anything.
 */
class Pcap(private val dir: File) {
    data class State(val recording: Boolean = false, val file: File? = null, val bytes: Long = 0, val packets: Long = 0,
                     val startedAt: Long = 0, val stoppedBecause: String? = null)

    private val _state = MutableStateFlow(State(file = latest()))
    val state: StateFlow<State> = _state
    @Volatile private var out: BufferedOutputStream? = null
    private var bytes = 0L
    private var packets = 0L
    private var lastPublish = 0L
    private val lock = Any()

    fun start(now: Long = System.currentTimeMillis()): File {
        stop()
        dir.mkdirs()
        dir.listFiles { f -> f.name.endsWith(".pcap") }?.forEach { it.delete() }   // keep only the newest capture
        val name = "Tracewire-capture-" + java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.UK).format(java.util.Date(now)) + ".pcap"
        val f = File(dir, name)
        synchronized(lock) {
            val o = BufferedOutputStream(FileOutputStream(f), 256 * 1024)
            o.write(header())
            bytes = HEADER.toLong(); packets = 0
            out = o
        }
        _state.value = State(true, f, bytes, 0, now)
        return f
    }

    fun stop(because: String? = null) {
        val f: File?
        synchronized(lock) {
            val o = out ?: return
            out = null
            try { o.flush(); o.close() } catch (_: Exception) {}
            f = _state.value.file
        }
        _state.value = _state.value.copy(recording = false, file = f, bytes = bytes, packets = packets, stoppedBecause = because)
    }

    val recording get() = out != null

    /** Called by the engine for every packet. Cheap when not recording. */
    fun write(buf: ByteArray, off: Int, len: Int, now: Long = System.currentTimeMillis()) {
        if (out == null) return
        synchronized(lock) {
            val o = out ?: return
            try {
                val rec = ByteArray(16)
                le32(rec, 0, (now / 1000).toInt()); le32(rec, 4, ((now % 1000) * 1000).toInt())
                le32(rec, 8, len); le32(rec, 12, len)
                o.write(rec); o.write(buf, off, len)
                bytes += 16 + len; packets++
            } catch (e: Exception) { stopLater("Couldn't write the file: ${e.message}"); return }
            if (bytes >= LIMIT) { stopLater("Stopped at the ${LIMIT / 1_000_000} MB limit"); return }
            if (now - lastPublish > 500) { lastPublish = now; _state.value = _state.value.copy(bytes = bytes, packets = packets) }
        }
    }

    private fun stopLater(why: String) { Thread { stop(why) }.start() }

    fun delete() {
        stop()
        _state.value.file?.delete()
        _state.value = State()
    }

    private fun latest(): File? = dir.listFiles { f -> f.name.endsWith(".pcap") }?.maxByOrNull { it.lastModified() }

    companion object {
        const val HEADER = 24
        const val LIMIT = 500_000_000L
        /** Raw IP packets, no link layer (IPv4 and IPv6). */
        const val LINKTYPE_RAW = 101

        fun header(): ByteArray {
            val h = ByteArray(HEADER)
            le32(h, 0, 0xa1b2c3d4.toInt())
            h[4] = 2; h[5] = 0; h[6] = 4; h[7] = 0     // version 2.4
            le32(h, 16, 65535)                         // snapshot length
            le32(h, 20, LINKTYPE_RAW)
            return h
        }

        private fun le32(b: ByteArray, at: Int, v: Int) {
            b[at] = v.toByte(); b[at + 1] = (v ushr 8).toByte(); b[at + 2] = (v ushr 16).toByte(); b[at + 3] = (v ushr 24).toByte()
        }
    }
}
