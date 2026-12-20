// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import java.nio.ByteBuffer

/**
 * A FIFO byte buffer that keeps its contents contiguous, so the bytes waiting at the
 * front can be handed straight to a socket or re-sent to the app without copying.
 * The backing array grows on demand up to [cap].
 */
class ByteQueue(val cap: Int, initial: Int = 4096) {
    var arr = ByteArray(minOf(initial, cap)); private set
    var head = 0; private set
    private var tail = 0

    val size get() = tail - head
    val free get() = cap - size
    fun isEmpty() = tail == head

    /** Makes room for [n] more bytes at the tail (n must be <= free). */
    private fun room(n: Int) {
        if (tail + n <= arr.size) return
        val need = size + n
        if (need <= arr.size) {
            System.arraycopy(arr, head, arr, 0, size)
        } else {
            var newSize = arr.size
            while (newSize < need) newSize *= 2
            val a = ByteArray(minOf(newSize, cap))
            System.arraycopy(arr, head, a, 0, size)
            arr = a
        }
        tail -= head; head = 0
    }

    fun write(src: ByteArray, off: Int, len: Int): Int {
        val n = minOf(len, free)
        if (n <= 0) return 0
        room(n)
        System.arraycopy(src, off, arr, tail, n)
        tail += n
        return n
    }

    /** A buffer over free space at the tail, at most [max] bytes. Call [commit] with what was filled. */
    fun writeBuffer(max: Int): ByteBuffer {
        val n = minOf(max, free)
        room(n)
        return ByteBuffer.wrap(arr, tail, n)
    }

    fun commit(n: Int) { tail += n }

    /** The waiting bytes, for handing to a socket. Call [consume] with what was taken. */
    fun readBuffer(): ByteBuffer = ByteBuffer.wrap(arr, head, size)

    fun consume(n: Int) {
        head += minOf(n, size)
        if (head == tail) { head = 0; tail = 0 }
    }

    fun clear() { head = 0; tail = 0 }
}
