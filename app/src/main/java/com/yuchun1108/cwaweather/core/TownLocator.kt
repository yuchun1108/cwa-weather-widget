package com.yuchun1108.cwaweather.core

import java.io.Reader
import kotlin.math.cos
import kotlin.math.hypot

/** 用內建的鄉鎮界線離線判斷座標所在的鄉鎮，不需把位置傳給第三方。 */
class TownLocator(reader: Reader) {

    private class Town(val place: Place, val rings: List<IntArray>) {
        val minX = rings.minOf { r -> xs(r).min() }
        val maxX = rings.maxOf { r -> xs(r).max() }
        val minY = rings.minOf { r -> ys(r).min() }
        val maxY = rings.maxOf { r -> ys(r).max() }

        private fun xs(r: IntArray) = r.filterIndexed { i, _ -> i % 2 == 0 }
        private fun ys(r: IntArray) = r.filterIndexed { i, _ -> i % 2 == 1 }
    }

    private val towns: List<Town> = reader.buffered().useLines { lines ->
        lines.filter { it.isNotBlank() }.map(::parse).toList()
    }

    val places: List<Place> get() = towns.map { it.place }

    /** 不在任何鄉鎮內、且離最近的界線超過約 5 公里時，回傳 null（不在服務範圍）。 */
    fun find(lat: Double, lon: Double): Place? {
        val x = lon * SCALE
        val y = lat * SCALE
        towns.firstOrNull { it.contains(x, y) }?.let { return it.place }
        return towns.filter { it.near(x, y) }
            .minByOrNull { it.distance(x, y) }
            ?.takeIf { it.distance(x, y) <= MARGIN }
            ?.place
    }

    private fun Town.near(x: Double, y: Double) =
        x >= minX - MARGIN && x <= maxX + MARGIN && y >= minY - MARGIN && y <= maxY + MARGIN

    private fun Town.contains(x: Double, y: Double): Boolean {
        if (x < minX || x > maxX || y < minY || y > maxY) return false
        var inside = false
        for (r in rings) {
            var j = r.size - 2
            for (i in r.indices step 2) {
                val yi = r[i + 1]
                val yj = r[j + 1]
                if ((yi > y) != (yj > y) && x < (r[j] - r[i]).toDouble() * (y - yi) / (yj - yi) + r[i]) {
                    inside = !inside
                }
                j = i
            }
        }
        return inside
    }

    private fun Town.distance(x: Double, y: Double): Double =
        rings.minOf { r -> (r.indices step 2).minOf { i -> hypot(r[i] - x, r[i + 1] - y) } }

    private fun parse(line: String): Town {
        val (county, town, code, shape) = line.split('|')
        val rings = shape.split(';').map { text ->
            val a = text.split(',').map(String::toInt).toIntArray()
            for (i in 2 until a.size) a[i] += a[i - 2]
            a
        }
        return Town(Place(county, town, code), rings)
    }

    private companion object {
        const val SCALE = 10_000.0
        const val MARGIN = 500.0
    }
}

fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
    hypot((lat1 - lat2) * 111.0, (lon1 - lon2) * 111.0 * cos(Math.toRadians((lat1 + lat2) / 2)))
