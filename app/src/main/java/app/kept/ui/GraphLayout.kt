package app.kept.ui

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Fruchterman–Reingold force layout (deterministic seed) for the memory graph (R15.3). Runs off the main thread;
 * positions are in a unit-ish square centred on 0 and scaled by the canvas.
 */
object GraphLayout {
    data class Pos(val x: Float, val y: Float)

    /**
     * Lays out each connected component separately and packs them: the largest fills the top of the canvas,
     * smaller ones share rows below. Avoids islands squeezing the main cluster.
     */
    fun layout(ids: List<Long>, edges: List<Triple<Long, Long, Int>>, iterations: Int = 300, seed: Int = 7): Map<Long, Pos> {
        val parent = HashMap<Long, Long>(); ids.forEach { parent[it] = it }
        fun find(x: Long): Long { var r = x; while (parent[r] != r) r = parent.getValue(r); return r }
        edges.forEach { (a, b, _) -> if (a in parent && b in parent) parent[find(a)] = find(b) }
        val comps = ids.groupBy { find(it) }.values.sortedByDescending { it.size }
        if (comps.size <= 1) return layoutOne(ids, edges, iterations, seed)
        val out = HashMap<Long, Pos>()
        fun place(comp: List<Long>, cx: Float, cy: Float, halfW: Float, halfH: Float) {
            val set = comp.toSet()
            layoutOne(comp, edges.filter { it.first in set && it.second in set }, iterations, seed)
                .forEach { (id, p) -> out[id] = Pos(cx + p.x * halfW, cy + p.y * halfH) }
        }
        // Rows: the largest component alone, then up to 2 per row. Heights ∝ √(largest size in row),
        // widths ∝ √(component size). Tiny components (≤ 2 nodes) are flattened.
        val rows = listOf(listOf(comps.first())) + comps.drop(1).chunked(2)
        val rowW = rows.map { r -> sqrt(r.maxOf { it.size }.toFloat()) }
        val totalH = rowW.sum()
        var top = -1f
        rows.forEachIndexed { ri, row ->
            val h = 2f * rowW[ri] / totalH
            val weights = row.map { sqrt(it.size.toFloat()) }
            val total = weights.sum()
            var left = -1f
            row.forEachIndexed { i, comp ->
                val w = 2f * weights[i] / total
                place(comp, left + w / 2, top + h / 2, w / 2 * 0.82f, h / 2 * if (comp.size <= 2) 0.2f else 0.8f)
                left += w
            }
            top += h
        }
        return out
    }

    private fun layoutOne(ids: List<Long>, edges: List<Triple<Long, Long, Int>>, iterations: Int, seed: Int): Map<Long, Pos> {
        val n = ids.size
        if (n == 0) return emptyMap()
        val index = ids.withIndex().associate { it.value to it.index }
        val rnd = Random(seed)
        val x = FloatArray(n) { rnd.nextFloat() * 2 - 1 }
        val y = FloatArray(n) { rnd.nextFloat() * 2 - 1 }
        val k = 1.8f * sqrt(4f / n)        // ideal edge length in a 2×2 box (generous: labels need room)
        var temp = 0.2f
        val e = edges.mapNotNull { (a, b, w) -> val i = index[a]; val j = index[b]; if (i != null && j != null) Triple(i, j, w) else null }
        val dx = FloatArray(n); val dy = FloatArray(n)
        repeat(iterations) {
            dx.fill(0f); dy.fill(0f)
            for (i in 0 until n) for (j in i + 1 until n) {          // repulsion
                val ddx = x[i] - x[j]; val ddy = y[i] - y[j]
                val d2 = max(ddx * ddx + ddy * ddy, 1e-4f); val d = sqrt(d2)
                val f = k * k / d
                dx[i] += ddx / d * f; dy[i] += ddy / d * f; dx[j] -= ddx / d * f; dy[j] -= ddy / d * f
            }
            for ((i, j, w) in e) {                                     // attraction, stronger for frequent co-mentions
                val ddx = x[i] - x[j]; val ddy = y[i] - y[j]
                val d = max(sqrt(ddx * ddx + ddy * ddy), 1e-3f)
                val f = d * d / k * (1f + 0.15f * min(w, 5))
                dx[i] -= ddx / d * f; dy[i] -= ddy / d * f; dx[j] += ddx / d * f; dy[j] += ddy / d * f
            }
            for (i in 0 until n) {                                     // gravity keeps islands on screen
                dx[i] -= x[i] * 0.05f; dy[i] -= y[i] * 0.05f
                val d = max(sqrt(dx[i] * dx[i] + dy[i] * dy[i]), 1e-6f)
                x[i] += dx[i] / d * min(d, temp); y[i] += dy[i] / d * min(d, temp)
            }
            temp = max(temp * 0.985f, 0.002f)
        }
        // Overlap removal: nodes closer than minDist are pushed apart (labels stay readable).
        val minDist = 0.9f * k
        repeat(60) {
            for (i in 0 until n) for (j in i + 1 until n) {
                val ddx = x[i] - x[j]; val ddy = y[i] - y[j]
                val d = sqrt(ddx * ddx + ddy * ddy)
                if (d < minDist) {
                    val push = (minDist - d) / 2 / max(d, 1e-3f)
                    val ox = if (d < 1e-3f) 0.01f * (i - j) else ddx; val oy = if (d < 1e-3f) 0.01f else ddy
                    x[i] += ox * push; y[i] += oy * push; x[j] -= ox * push; y[j] -= oy * push
                }
            }
        }
        // Normalise into [-1, 1].
        val maxAbs = max((0 until n).maxOf { kotlin.math.abs(x[it]) }, (0 until n).maxOf { kotlin.math.abs(y[it]) }).coerceAtLeast(1e-3f)
        return ids.withIndex().associate { (i, id) -> id to Pos(x[i] / maxAbs, y[i] / maxAbs) }
    }
}
