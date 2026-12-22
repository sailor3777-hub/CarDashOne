package carboncan.core

/** Биты Intel: start — младший бит. null, если кадр короче. */
internal fun bits(d: ByteArray, start: Int, len: Int): Int? {
    if ((start + len - 1) / 8 >= d.size) return null
    var v = 0
    for (i in 0 until len) if ((d[(start + i) / 8].toInt() shr ((start + i) % 8)) and 1 == 1) v = v or (1 shl i)
    return v
}
internal fun putBits(d: ByteArray, start: Int, len: Int, v: Int) {
    for (i in 0 until len) if ((v shr i) and 1 == 1) { val k = start + i; d[k / 8] = (d[k / 8].toInt() or (1 shl (k % 8))).toByte() }
}

/**
 * Поправки к открытой базе: в ней нет CAC, а часть сообщений Tesla с новыми прошивками выглядит иначе.
 * Разметка — из Battery-Emulator (TESLA-BATTERY.cpp). Вариант узнаём по самим числам, номера прошивки в шине не ищем.
 */
class TeslaDecoder(private val dbc: Dbc) {
    private var pages = 0                     // >0: 0x352 разбит на страницы, <0: прежний вид
    private var coldest: Double? = null
    private var shifted = 0                   // 0x315: >0 новый вид со страницами, <0 прежний

    fun decode(f: CanFrame): Map<String, Double> = when (f.id) {
        0x352 -> energy(f.data)
        0x3B2 -> cac(f.data)
        0x315 -> drive(f)
        0x395 -> dbc.decode(f).filter { (k, v) -> k != "DIR_oilPumpFluidT" || v < 215 }     // 255 — «нет данных»
        0x2B4 -> if (f.data.size < 6) dbc.decode(f) else rail(f.data)
        0x212 -> dbc.decode(f) - "BMS_chgPowerAvailable" + chargePower(f.data)
        0x392 -> config(f.data)
        0x292 -> dbc.decode(f).filter { (k, v) -> if (k == "BattBeginningOfLifeEnergy292") v in 20.0..101.0 else k == "BMS_battTempPct" || v <= 101 }   // 102.3 — «нет данных»
        0x3B6, 0x3D2, 0x3F2 -> dbc.decode(f).filter { (k, v) -> v < 4_000_000 && (k != "Odometer3B6" || v > 0) }
        0x332 -> dbc.decode(f).also { it["BattBrickTempMin332"]?.let { t -> coldest = t } }
        else -> dbc.decode(f)
    }

    private fun n(d: ByteArray, start: Int, len: Int, k: Double) = (bits(d, start, len) ?: 0) * k

    private fun energy(d: ByteArray): Map<String, Double> {
        if (d.size < 8) return emptyMap()
        val page = d[0].toInt() and 3
        // страница 0: полная, остаток, идеальный остаток
        val full = n(d, 16, 16, .02); val left = n(d, 32, 16, .02); val ideal = n(d, 48, 16, .02)
        val paged = page == 0 && full in 15.0..130.0 && left <= full * 1.05 && ideal <= full * 1.05 && Math.abs(left - ideal) < full * .2
        // прежний вид: всё в одном кадре, числа обязаны сходиться между собой
        val f0 = n(d, 0, 11, .1); val l0 = n(d, 11, 11, .1); val e0 = n(d, 22, 11, .1); val i0 = n(d, 33, 11, .1); val b0 = n(d, 55, 8, .1)
        val whole = f0 in 15.0..130.0 && l0 <= f0 * 1.05 && e0 <= f0 * 1.05 && i0 <= f0 * 1.05 && Math.abs(l0 - e0) < f0 * .2 && Math.abs(l0 - i0) < f0 * .2 && b0 < 10
        if (paged != whole) pages = (pages + if (paged) 1 else -1).coerceIn(-5, 5)
        if (pages < 0) return if (!whole) emptyMap() else mapOf("BMS_nominalFullPackEnergy" to f0, "BMS_nominalEnergyRemaining" to l0, "BMS_expectedEnergyRemaining" to e0, "BMS_energyBuffer" to b0)
        if (pages == 0) return emptyMap()
        if (paged) return mapOf("BMS_nominalFullPackEnergy" to full, "BMS_nominalEnergyRemaining" to left)
        if (page != 1) return emptyMap()
        val buffer = n(d, 16, 16, .01); val expected = n(d, 32, 16, .02)
        return if (buffer < 10 && expected < 130) mapOf("BMS_energyBuffer" to buffer, "BMS_expectedEnergyRemaining" to expected) else emptyMap()
    }

    /**
     * Температуры заднего привода. Прежде: плата, инвертор, статор… с первого байта. В прошивках 2025 года и новее первый байт — номер страницы,
     * температуры лежат на нулевой и сдвинуты на байт, а на остальных ресурс и пробег. По прежней разметке статор показывал инвертор и мусор.
     * Разметка — talas9/tesla-can-signal-db. На новом виде первый байт от 32 бывает только у страниц 1 и 3.
     */
    private fun drive(f: CanFrame): Map<String, Double> {
        val d = f.data
        if (d.size < 8) return emptyMap()
        val first = d[0].toInt() and 0xFF; val page = first and 7; val last = d[7].toInt() and 0xFF
        val new = if (page == 0) first < 32 && last > 3 else first == 1 || first == 2 || first == 4
        val old = first >= 32 && (page != 1 && page != 3 || last <= 3)
        if (new != old) shifted = (shifted + if (new) 1 else -1).coerceIn(-5, 5)
        if (Math.abs(shifted) < 3) return emptyMap()                                   // пока не уверены — прочерк
        val v = if (shifted < 0) dbc.decode(f) else if (page != 0 || first >= 32) return emptyMap()
            else dbc.decode(CanFrame(f.id, d.copyOfRange(1, 8) + ((first shr 3) and 3).toByte(), f.timeMs))
        return v.filter { (k, x) -> x > -40 || "Pct" in k || k == "DIR_inverterTQF" }  // ноль — «нет данных»
    }

    /** Ёмкость ячеек, А·ч. Страница приходит примерно раз в полминуты. */
    private fun cac(d: ByteArray): Map<String, Double> {
        if (d.size < 8 || d[0].toInt() and 0x3F != 0) return emptyMap()
        fun read(avg: Int, min: Int, minNo: Int, max: Int, maxNo: Int): Map<String, Double>? {
            val a = n(d, avg, 13, .1); val lo = n(d, min, 13, .1); val hi = n(d, max, 13, .1); val i = n(d, minNo, 7, 1.0) + 1; val j = n(d, maxNo, 7, 1.0) + 1
            if (lo !in 20.0..400.0 || hi > 400 || a < lo || a > hi || lo < hi * .5 || i > 120 || j > 120) return null
            return mapOf("cac_avg" to a, "cac_min" to lo, "cac_max" to hi, "cac_min_no" to i, "cac_max_no" to j)
        }
        return (if (d[0].toInt() and 0x7F == 0) read(8, 24, 37, 44, 57) else null) ?: read(6, 19, 32, 40, 56) ?: emptyMap()
    }

    private fun rail(d: ByteArray): Map<String, Double> {
        val a = bits(d, 32, 13)!!
        return mapOf("PCS_dcdcLvBusVolt" to n(d, 0, 13, .01), "PCS_dcdcHvBusVolt" to n(d, 16, 14, .1), "PCS_dcdcLvOutputCurrent" to (if (a >= 0x1000) a - 0x2000 else a) * .1)
    }

    /** Новый вид сдвинут на два бита. Его выдаёт последний байт: там температура батареи, а раньше был номер состояния. */
    private fun chargePower(d: ByteArray): Map<String, Double> {
        if (d.size < 8) return emptyMap()
        val last = d[7].toInt() and 0xFF
        val start = if (last <= 10) 40 else if (coldest?.let { Math.abs(last * .5 - 40 - it) <= 5 } == true) 38 else return emptyMap()
        return mapOf("BMS_chgPowerAvailable" to n(d, start, 11, .125))
    }

    /** Ёмкость новой батареи. На старых прошивках под этим адресом бывает другое, поэтому проверяем соседние поля. */
    private fun config(d: ByteArray): Map<String, Double> {
        if (d.size < 8 || d[0].toInt() != 1 || (d[1].toInt() and 7) !in 1..5 || (d[2].toInt() and 0xFF) !in 30..200) return emptyMap()
        val e = n(d, 40, 10, .1)
        return if (e in 20.0..101.0) mapOf("full_new" to e) else emptyMap()
    }

    companion object {
        /** Редкие сообщения: их числа меняются медленно, поэтому держим дольше обычного. */
        fun ttl(id: Int): Long? = when (id) { 0x352 -> 60_000; 0x292, 0x2E1, 0x212, 0x2B4, 0x315 -> 30_000; 0x3B2, 0x3B6, 0x3D2, 0x3F2, 0x392 -> 3_600_000; else -> null }
    }
}
