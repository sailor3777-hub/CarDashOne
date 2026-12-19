package carboncan.core

class CanFrame(val id: Int, val data: ByteArray, val timeMs: Long)

class DbcSignal(
    val name: String, val start: Int, val len: Int, val intel: Boolean, val signed: Boolean,
    val scale: Double, val offset: Double, val unit: String, val isMux: Boolean, val mux: Int?,
) {
    private fun bits(): IntArray {
        val r = IntArray(len)
        if (intel) for (i in 0 until len) r[i] = start + i            // r[0] — младший бит
        else { var b = start; for (i in len - 1 downTo 0) { r[i] = b; b = if (b % 8 == 0) b + 15 else b - 1 } }
        return r
    }
    private val map = bits()
    private val lastByte = map.max() / 8

    fun raw(d: ByteArray): Long? {
        if (lastByte >= d.size) return null                          // короткий кадр: данных нет, а не ноль
        var v = 0L
        for (i in 0 until len) if ((d[map[i] / 8].toInt() shr (map[i] % 8)) and 1 == 1) v = v or (1L shl i)
        if (signed && len < 64 && (v shr (len - 1)) and 1L == 1L) v -= 1L shl len
        return v
    }
    fun value(d: ByteArray): Double? = raw(d)?.let {
        val u = if (!signed && len == 64 && it < 0) it.toULong().toDouble() else it.toDouble()
        u * scale + offset
    }
    fun store(d: ByteArray, value: Double) {
        val v = Math.round((value - offset) / scale)
        for (i in 0 until len) {
            val m = 1 shl (map[i] % 8); val k = map[i] / 8
            d[k] = (if ((v shr i) and 1L == 1L) d[k].toInt() or m else d[k].toInt() and m.inv()).toByte()
        }
    }
}

class DbcMessage(val id: Int, val name: String, val length: Int, val signals: List<DbcSignal>) {
    private val selector = signals.firstOrNull { it.isMux }
    fun decode(d: ByteArray): Map<String, Double> {
        val sel = selector?.raw(d)?.toInt()
        val r = LinkedHashMap<String, Double>()
        for (s in signals) if (s.mux == null || s.mux == sel) s.value(d)?.let { r[s.name] = it }
        return r
    }
    fun encode(values: Map<String, Double>): ByteArray = ByteArray(length).also { d ->
        for ((k, v) in values) signals.first { it.name == k }.store(d, v)
    }
}

class Dbc(val messages: Map<Int, DbcMessage>, val signalCount: Int) {
    fun decode(f: CanFrame) = messages[f.id]?.decode(f.data) ?: emptyMap()

    companion object {
        private val MSG = Regex("""^BO_ (\d+) (\S+?)\s*: ?(\d+) .*""")
        private val SIG = Regex("""^\s*SG_ (\S+)\s*(M|m\d+M?)?\s*:\s*(\d+)\|(\d+)@([01])([+-])\s*\(([^,]+),([^)]+)\)\s*\[[^]]*]\s*"([^"]*)".*""")

        fun parse(text: String): Dbc {
            val r = LinkedHashMap<Int, DbcMessage>()
            var id = -1; var name = ""; var length = 0; var count = 0
            var sig = ArrayList<DbcSignal>()
            fun flush() { if (id >= 0) r[id] = DbcMessage(id, name, length, sig) }
            for (line in text.lineSequence()) {
                MSG.matchEntire(line)?.let { m ->
                    flush()
                    id = (m.groupValues[1].toLong() and 0x1FFFFFFF).toInt(); name = m.groupValues[2]; length = m.groupValues[3].toInt(); sig = ArrayList()
                } ?: SIG.matchEntire(line)?.let { m ->
                    val g = m.groupValues
                    sig += DbcSignal(g[1], g[3].toInt(), g[4].toInt(), g[5] == "1", g[6] == "-", g[7].trim().toDouble(), g[8].trim().toDouble(), g[9],
                        g[2].endsWith("M"), Regex("""m(\d+)""").find(g[2])?.groupValues?.get(1)?.toInt())
                    count++
                }
            }
            flush()
            return Dbc(r, count)
        }
        fun tesla(): Dbc = parse(resource("Model3CAN.dbc").toString(Charsets.ISO_8859_1))
    }
}

internal fun resource(name: String): ByteArray =
    (Dbc::class.java.classLoader!!.getResourceAsStream(name) ?: error("нет файла $name")).use { it.readBytes() }
