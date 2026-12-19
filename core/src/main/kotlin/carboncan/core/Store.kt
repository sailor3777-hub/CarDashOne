package carboncan.core

/** Последние значения со сроком годности: устаревшее число хуже прочерка. */
class Store(private val clock: Clock) {
    private class R(var value: Double, var time: Long, var period: Double, val ttl: Long?)
    private val map = HashMap<String, R>()

    @Synchronized fun put(name: String, value: Double, ttlMs: Long? = null) {
        val now = clock.now(); val r = map[name]
        if (r == null) map[name] = R(value, now, 800.0, ttlMs)
        else { val d = (now - r.time).toDouble(); if (d in 1.0..10_000.0) r.period += (d - r.period) * .2; r.value = value; r.time = now }
    }
    @Synchronized operator fun get(name: String): Double? {
        val r = map[name] ?: return null
        val ttl = r.ttl ?: (r.period * 5).toLong().coerceIn(3000, 30_000)
        return if (clock.now() - r.time <= ttl) r.value else null
    }
    @Synchronized fun age(name: String): Long? = map[name]?.let { clock.now() - it.time }
    @Synchronized fun clear() = map.clear()
    @Synchronized fun all(): Map<String, Double> = map.keys.sorted().mapNotNull { k -> get(k)?.let { k to it } }.toMap()
}
