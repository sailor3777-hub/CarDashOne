package carboncan.core

/** Последние значения. Для расчётов — со сроком годности (get), для показа — последнее известное (last). */
class Store(private val clock: Clock) {
    private class R(var value: Double, var time: Long, var period: Double, val ttl: Long?, val restored: Boolean = false) { var shown = restored }
    private val map = HashMap<String, R>()

    @Synchronized fun put(name: String, value: Double, ttlMs: Long? = null) {
        val now = clock.now(); val r = map[name]
        if (r == null || r.restored) map[name] = R(value, now, 800.0, ttlMs).also { it.shown = r != null }
        else { val d = (now - r.time).toDouble(); if (d in 1.0..10_000.0) r.period += (d - r.period) * .2; r.value = value; r.time = now }
    }
    @Synchronized operator fun get(name: String): Double? {
        val r = map[name] ?: return null
        val ttl = r.ttl ?: (r.period * 5).toLong().coerceIn(3000, 30_000)
        return if (clock.now() - r.time <= ttl) r.value else null
    }
    /** Последнее известное значение без срока годности, в том числе из прошлого запуска. */
    @Synchronized fun last(name: String): Double? = map[name]?.let { it.shown = true; it.value }
    /** Что показывали на экране: это и сохраняем между запусками. */
    @Synchronized fun remembered(): Map<String, Double> = map.filterValues { it.shown }.mapValues { it.value.value }
    /** Значения прошлого запуска: только для показа, для расчётов они уже просрочены. */
    @Synchronized fun restore(old: Map<String, Double>) { for ((k, v) in old) if (k !in map) map[k] = R(v, clock.now() - 86_400_000, 800.0, null, true) }
    @Synchronized fun age(name: String): Long? = map[name]?.let { clock.now() - it.time }
    @Synchronized fun clear() = map.clear()
    @Synchronized fun all(): Map<String, Double> = map.keys.sorted().mapNotNull { k -> get(k)?.let { k to it } }.toMap()
}
