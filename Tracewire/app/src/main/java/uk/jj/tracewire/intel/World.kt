// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.intel

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.pow

/** One country's outline (rings of lon/lat pairs) and the point its arcs land on. */
class CountryShape(val cc: String, val lon: Float, val lat: Float, val rings: List<FloatArray>)

/** Country outlines for the map (world.bin, from Natural Earth). */
class World(bytes: ByteArray) {
    val countries: List<CountryShape>
    private val byCode: Map<String, CountryShape>

    init {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getInt() == 0x31575754) { "Not a Tracewire world file" } // "TWW1"
        val n = b.getShort().toInt() and 0xFFFF
        val list = ArrayList<CountryShape>(n)
        repeat(n) {
            val cc = String(byteArrayOf(b.get(), b.get()), Charsets.US_ASCII)
            val lon = b.getFloat(); val lat = b.getFloat()
            val rings = b.getShort().toInt() and 0xFFFF
            val rs = ArrayList<FloatArray>(rings)
            repeat(rings) {
                val pts = b.getShort().toInt() and 0xFFFF
                val arr = FloatArray(pts * 2)
                for (i in 0 until pts) { arr[i * 2] = b.getShort() / 100f; arr[i * 2 + 1] = b.getShort() / 100f }
                rs += arr
            }
            list += CountryShape(cc, lon, lat, rs)
        }
        countries = list
        byCode = list.associateBy { it.cc }
    }

    operator fun get(cc: String?) = cc?.let { byCode[it] }

    companion object {
        /**
         * The Natural Earth projection: a pleasing whole-world map. Returns x in about
         * -2.74..2.74 and y in about -1.42..1.42 (north up, so y is flipped for screens).
         */
        fun project(lon: Float, lat: Float, out: FloatArray) {
            val l = lon * PI / 180; val p = lat.coerceIn(-89.9f, 89.9f) * PI / 180
            val p2 = p * p; val p4 = p2 * p2
            val x = l * (0.870700 - 0.131979 * p2 - 0.013791 * p4 + 0.003971 * p2 * p4.pow(2) - 0.001529 * p4.pow(3))
            val y = p * (1.007226 + 0.015085 * p2 - 0.044475 * p2 * p4 + 0.028874 * p4 * p4 - 0.005916 * p2 * p4 * p4)
            out[0] = x.toFloat(); out[1] = (-y).toFloat()
        }
        const val HALF_W = 2.7355f
        const val TOP = -1.30f      // crop the far Arctic
        const val BOTTOM = 1.02f    // and Antarctica
    }
}
