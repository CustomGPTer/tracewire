// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.jj.tracewire.data.Dns
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.LinkedBlockingQueue

/**
 * Encrypted DNS (DNS over HTTPS, RFC 8484). Lookups the apps send to Tracewire's DNS address are
 * sent encrypted to the chosen service. If it can't be reached, the lookup goes to the network's
 * normal DNS instead, so the internet never stops working because of this setting.
 *
 * Tracewire's own connections are outside its tunnel, so these requests go straight out.
 */
class Doh(private val provider: () -> Dns, private val fallback: () -> InetAddress) {
    enum class State { OFF, WORKING, FALLING_BACK, IDLE }
    data class Health(val state: State, val provider: Dns, val ok: Long = 0, val fellBack: Long = 0, val lastMs: Int = 0)

    private val _health = MutableStateFlow(Health(State.IDLE, Dns.QUAD9))
    val health: StateFlow<Health> = _health

    private val pool = ThreadPoolExecutor(2, 6, 30, TimeUnit.SECONDS, LinkedBlockingQueue(256)) { r -> Thread(r, "tw-dns").apply { isDaemon = true } }
    /** After a failure, skip the encrypted service for a short while rather than making every lookup wait for it. */
    @Volatile private var avoidUntil = 0L

    fun resolve(query: ByteArray, done: (ByteArray?) -> Unit): Boolean {
        val p = provider()
        if (p.url == null) { _health.value = Health(State.OFF, p); return false }
        try {
            pool.execute {
                val now = System.currentTimeMillis()
                var answer: ByteArray? = null
                if (now >= avoidUntil) {
                    val t0 = System.nanoTime()
                    answer = try { https(p.url, query) } catch (_: Exception) { null }
                    if (answer != null) {
                        val h = _health.value
                        _health.value = Health(State.WORKING, p, if (h.provider == p) h.ok + 1 else 1, if (h.provider == p) h.fellBack else 0, ((System.nanoTime() - t0) / 1_000_000).toInt())
                    } else avoidUntil = now + 30_000L
                }
                if (answer == null) {
                    answer = try { plain(query) } catch (_: Exception) { null }
                    val h = _health.value
                    _health.value = h.copy(state = State.FALLING_BACK, provider = p, fellBack = h.fellBack + 1)
                }
                done(answer)
            }
        } catch (_: Exception) { return false }   // queue full: let the engine forward it the normal way
        return true
    }

    private fun https(url: String, query: ByteArray): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 2500; c.readTimeout = 2500
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("content-type", "application/dns-message")
            c.setRequestProperty("accept", "application/dns-message")
            c.outputStream.use { it.write(query) }
            if (c.responseCode != 200) return null
            val out = ByteArrayOutputStream()
            c.inputStream.use { input -> val b = ByteArray(4096); while (true) { val n = input.read(b); if (n < 0) break; out.write(b, 0, n) } }
            return out.toByteArray().takeIf { it.size >= 12 }
        } finally { c.disconnect() }
    }

    private fun plain(query: ByteArray): ByteArray? = DatagramSocket().use { s ->
        s.soTimeout = 2500
        s.send(DatagramPacket(query, query.size, InetSocketAddress(fallback(), 53)))
        val b = ByteArray(4096); val p = DatagramPacket(b, b.size)
        s.receive(p)
        b.copyOf(p.length)
    }

    fun shutdown() { pool.shutdownNow() }
}
