package carboncan.core

/**
 * Имитатор адаптера вместе с машиной. Отвечает теми же байтами, что и настоящий,
 * поэтому демо проходит весь путь: команды, фильтры, сборка, расшифровка.
 */
class DemoLink(private val bus: Car?, private val clock: Clock, private val stn: Boolean, private val dbc: Dbc, private val tab: () -> Int = { 0 }) : Link {
    private val profile = bus?.takeIf { it.profile != null }?.let(PollProfile::load)
    var longAddresses = true
    var hybrid = false
    var flipped = false
    var standard: String? = if (profile?.requests?.isEmpty() == true) "7DF" else null      // машина отвечает только на стандартный OBD: общий адрес, 7DF или 18DB33F1
    var paged = true                          // вид 0x352 у новых прошивок Tesla
    val sent = ArrayList<String>()
    var silentKnown = true
    var carOn = true
    var mangle: (String, List<String>) -> List<String> = { _, l -> l }
    private val out = ArrayDeque<Byte>()
    private val input = StringBuilder()
    private var group: Pair<Int, Int>? = null
    private val filters = HashSet<Int>(); private var single: Int? = null
    private var monitor = false; private var lastGen = 0L
    private var header = ""; private var rx = ""; private var wide = false; private var priority = ""
    private var n = 0
    private val t0 = clock.now()
    private val due = HashMap<Int, Long>()

    private fun say(s: String) { for (c in s) out += c.code.toByte() }
    private fun reply(vararg l: String) = say(l.joinToString("") { it + "\r" } + "\r>")

    override fun write(b: ByteArray) {
        for (x in b) {
            val c = x.toInt().toChar()
            if (monitor) { monitor = false; out.clear(); reply("STOPPED"); continue }      // прерывающий знак теряется, как у ELM327
            if (c == ' ') continue
            if (c != '\r') { input.append(c); continue }
            val cmd = input.toString(); input.clear()
            if (cmd.isNotEmpty()) { sent += cmd; handle(cmd) }
        }
    }

    private fun handle(c: String) {
        when {
            c == "ATZ" -> { filters.clear(); group = null; single = null; wide = false; priority = ""; say("\r\r"); reply("ELM327 v1.5") }
            c == "ATI" -> reply("ELM327 v1.5")
            c == "ATRV" -> reply(if (carOn) "14.1V" else "12.5V")
            c == "ATCSM1" || c == "STCMM0" -> if (silentKnown && (stn || c[0] == 'A')) reply("OK") else reply("?")
            c.startsWith("ST") && !stn -> reply("?")
            c == "STI" -> reply("STN2120 v5.6.19")
            c == "STFCP" -> { filters.clear(); reply("OK") }
            c.startsWith("STFAP") -> { filters += c.substring(5, 8).toInt(16); reply("OK") }
            c == "ATSP7" || c.startsWith("ATCP") || c.startsWith("ATFC") && c != "ATCFC1" -> if (!longAddresses) reply("?") else { if (c == "ATSP7") wide = true; if (c.startsWith("ATCP")) priority = c.drop(4); reply("OK") }
            c == "ATSP6" -> { wide = false; reply("OK") }
            c.startsWith("ATCF") && c.length == 7 -> { group = c.drop(4).toInt(16) to (group?.second ?: 0x7FF); single = null; reply("OK") }
            c.startsWith("ATCM") && c.length == 7 -> { group = (group?.first ?: 0) to c.drop(4).toInt(16); reply("OK") }
            c.startsWith("ATCRA") -> { group = null;  rx = c.drop(5); single = if (rx.length == 3) rx.toInt(16) else -1; reply("OK") }
            c.startsWith("ATSH") -> { header = c.drop(4); reply("OK") }
            c == "STM" || c == "ATMA" -> { monitor = true; lastGen = clock.now(); due.clear() }
            c.startsWith("AT") -> reply("OK")
            Elm.isHex(c) -> answer(c)
            else -> reply("?")
        }
    }

    override fun read(buf: ByteArray, timeoutMs: Long): Int {
        val voice = when { !monitor || !carOn || wide -> null; bus == Car.TESLA -> PERIOD; bus?.byd == true -> NOISE; else -> null }
        if (out.isEmpty() && voice != null) {
            val ids = voice.keys.filter { id -> group?.let { (f, m) -> id and m == f and m } ?: false } + voice.keys.filter { group == null && (single == it || it in filters || single == null && filters.isEmpty()) }
            if (ids.isNotEmpty()) {
                val now = clock.now()
                val next = ids.minOf { due.getOrPut(it) { now + it % 7 } }
                if (next - now > timeoutMs) { clock.sleep(timeoutMs); return 0 }
                clock.sleep(next - now)
                for (id in ids) if (due[id]!! <= next) { due[id] = next + voice[id]!!; for (d in if (bus?.byd == true) byd(bus, id) else frames(id)) say("%03X".format(id) + hex(d) + "\r") }
            }
        }
        if (out.isEmpty()) { clock.sleep(timeoutMs); return 0 }
        var k = 0
        while (k < buf.size && k < 61 && out.isNotEmpty()) buf[k++] = out.removeFirst()      // рвём строки где попало
        return k
    }
    private fun hex(d: ByteArray) = d.joinToString("") { "%02X".format(it) }

    /** Кадр по битам: страница, её ширина, поля «начало — число». */
    private fun raw(page: Int, width: Int, vararg v: Pair<Int, Double>) = ByteArray(8).also { d -> putBits(d, 0, width, page); for ((s, x) in v) putBits(d, s, minOf(16, 64 - s), Math.round(x).toInt()) }
    private val speedCounter = intArrayOf(0)
    private fun frames(id: Int): List<ByteArray> {
        val w = World.at(Car.TESLA, (clock.now() - t0) / 1000.0, tab() == 1); n++
        fun m(vararg p: Pair<String, Double>) = dbc.messages[id]!!.encode(p.toMap())
        return when (id) {
            0x132 -> listOf(m("BattVoltage132" to w.u, "SmoothBattCurrent132" to w.p * 1000 / w.u))
            0x257 -> listOf(m("DI_vehicleSpeed" to w.v, "DI_speedCounter" to (speedCounter[0]++ and 15).toDouble()))
            0x292 -> listOf(m("SOCUI292" to w.soc + 1.6, "SOCave292" to w.soc + 1.9, "SOCmin292" to w.soc + 1.3, "SOCmax292" to w.soc + 2.1, "BattBeginningOfLifeEnergy292" to 75.0))
            0x332 -> listOf(m("BattBrickMultiplexer332" to 0.0, "BattBrickTempMax332" to w.tmax, "BattBrickTempMin332" to w.tmin),
                m("BattBrickMultiplexer332" to 1.0, "BattBrickVoltageMax332" to w.hi, "BattBrickVoltageMin332" to w.lo, "BattBrickVoltageMaxNum332" to 73.0, "BattBrickVoltageMinNum332" to 38.0))
            0x252 -> listOf(m("BMS_maxRegenPower" to 68.0, "BMS_maxDischargePower" to 290.0))
            0x266 -> listOf(m("RearPower266" to if (w.charging) 0.0 else w.p))
            0x108 -> { val rpm = w.v / 3.6 / .334 * 60 / (2 * Math.PI); listOf(m("DIR_torqueActual" to if (w.charging || rpm < 5) 0.0 else (w.p * 9549 / rpm).coerceIn(-1500.0, 3800.0), "DIR_axleSpeed" to rpm)) }
            0x315 -> if (!paged) listOf(m("RearTempInvPCB315" to 25.0, "RearTempInverter315" to 38.0, "RearTempStator315" to w.st))
                else listOf(raw(0, 3, 3 to 2.0, 8 to 65.0, 16 to 78.0, 24 to w.st + 40, 32 to 70.0, 40 to 72.0, 48 to 60.0, 56 to 90.0), raw(2, 3, 8 to 66.0, 16 to 36000.0), raw(3, 3, 3 to 9000.0, 19 to 41000.0, 52 to 60.0), raw(4, 3, 8 to 36000.0, 24 to 140.0, 56 to 80.0))
            0x395 -> listOf(m("DIR_oilPumpFluidT" to w.oil))
            0x264 -> listOf(m("ChargeLinePower264" to 0.0))
            0x214 -> listOf(m("FC_dcVoltage" to if (w.charging) w.u else 0.0, "FC_dcCurrent" to if (w.charging) -w.p / .93 * 1000 / w.u else 0.0))
            0x2E1 -> listOf(m("VCFRONT_statusIndex" to 1.0, "VCFRONT_sleepCurrent" to -203.0), m("VCFRONT_statusIndex" to 0.0, "VCFRONT_isActiveHeatingBattery" to if (w.mode == 0) 1.0 else 0.0))
            0x201 -> listOf(m("VCFRONT_loggingAndVitals10HzInde" to 4.0, "VCFRONT_hpBatteryLoadType" to if (w.mode == 2) 2.0 else if (w.mode == 0) 1.0 else 0.0))
            0x352 -> {
                val left = 3.2 + w.soc * .682; val soon = left - .27
                if (!paged) listOf(m("BMS_nominalFullPackEnergy" to 71.4, "BMS_nominalEnergyRemaining" to left, "BMS_expectedEnergyRemaining" to soon, "BMS_idealEnergyRemaining" to left, "BMS_energyBuffer" to 3.2))
                else listOf(raw(0, 2, 16 to 71.4 / .02, 32 to left / .02, 48 to left / .02), raw(1, 2, 16 to 3.2 / .01, 32 to soon / .02, 48 to 5.0 / .02), byteArrayOf(2, 0x26, 2, 0x20, 2, 0x80.toByte(), 0, 0))
            }
            0x3B2 -> listOf(raw(0, 7, 8 to 2046.0, 24 to 2034.0, 37 to 56.0, 44 to 2058.0, 57 to 11.0), raw(5, 7, 8 to 777.0))
            0x212 -> listOf(raw(0, 1, 38 to 145 / .125, 56 to (w.tmin + 40) * 2))
            0x2B4 -> listOf(raw(0, 1, 0 to 1360.0, 16 to w.u * 10, 32 to 185.0).copyOf(6))
            0x392 -> listOf(raw(0, 8), raw(1, 8, 8 to 3.0, 16 to 150.0, 40 to 750.0))
            0x3D2 -> listOf(m("TotalChargeKWh3D2" to 16406.3, "TotalDischargeKWh3D2" to 16120.6))
            0x3F2 -> listOf("BMS_acChargerKwhTotal" to 8410.7, "BMS_dcChargerKwhTotal" to 3120.4, "BMS_kwhRegenChargeTotal" to 4875.2, "BMS_kwhDriveDischargeTotal" to 12480.5).mapIndexed { i, p -> m("BMS_kwhCounter_Id" to i.toDouble(), p) }
            0x3B6 -> listOf(m("Odometer3B6" to 84210.0))
            else -> emptyList()
        }
    }

    /** BYD вещает сам, в том числе на адресах, которые есть и у Tesla. */
    private fun byd(car: Car, id: Int): List<ByteArray> {
        val w = World.at(car, (clock.now() - t0) / 1000.0, tab() == 1); val d = ByteArray(8) { (id * 31 + it * 7 + n++).toByte() }
        when (id) {
            0x151 -> d[0] = Math.round(w.v).toByte()
            0x323 -> { d[0] = if (w.charging) 3 else 0; d[3] = 0 }
            0x055 -> d[4] = 0x82.toByte()
            0x3D9 -> { d[0] = if (n++ % 2 == 0) 4 else 5; val km = 284000; for (i in 0..2) d[1 + i] = (km shr (8 * i)).toByte() }
            0x132 -> { d[0] = -1; d[1] = -1 }
        }
        return listOf(d)
    }

    private fun answer(c: String) {
        clock.sleep(35)
        if (standard != null) { obd(c); return }
        val r = profile?.requests?.firstOrNull { it.tx.takeLast(6) == header && it.cmd == c && it.rx == rx && it.wide == wide && (!wide || priority == it.tx.take(2)) }
        if (r == null) { reply("NO DATA"); return }
        if (bus?.byd == true && c == (if (hybrid) "221FFC" else "221FFD")) { reply("7EF037F2231AAAAAAAA"); return }
        val w = World.at(bus!!, (clock.now() - t0) / 1000.0, tab() == 1)
        val p = ByteArray(r.size + 3); val amps = if (carOn) w.p * 1000 / w.u else .4
        val common = mapOf("pack_voltage" to w.u, "pack_current" to if (flipped) -amps else amps, "cell_tmax" to w.tmax, "cell_tmin" to w.tmin, "cell_vmax" to w.hi, "cell_vmax_no" to 41.0, "cell_vmin" to w.lo, "cell_vmin_no" to 17.0,
            "speed" to w.v, "soc" to w.soc, "soc_bms" to w.soc * .955)
        val own = when (bus) {
            Car.KONA -> mapOf("max_regen" to 90.0, "max_power" to 160.0, "charging" to if (w.charging) 1.0 else 0.0, "dc_plug" to if (w.charging) 1.0 else 0.0, "inlet_t" to if (w.mode == 2) w.tmin - 9 else w.tmin,
                "ah_charged" to 41600.3, "ah_discharged" to 40760.1, "kwh_charged" to 14820.4, "kwh_discharged" to 14510.7, "motor_rpm" to w.v / .0149, "isolation" to 3000.0, "ignition" to if (carOn) 1.0 else 0.0, "cabin_t" to 21.0, "ambient_t" to -3.0,
                "inverter_t" to w.oil, "motor_t" to w.st, "heater1_t" to if (w.mode == 0) w.tmax + 20 else w.tmin, "heater2_t" to w.tmin, "soh" to 96.0, "det_max_no" to 23.0, "det_min" to 95.2, "det_min_no" to 64.0, "gear" to 8.0,
                "aux_v" to 14.1, "aux_a" to -2.4, "aux_soc" to 88.0, "odometer" to 71350.0)
            Car.ID4, Car.FORD -> mapOf("mode" to if (w.charging) 6.0 else if (carOn) 1.0 else 0.0, "soc_bms" to (w.soc + 6.4) * 46 / 51, "coolant_in" to w.st, "coolant_out" to w.oil, "charge_limit_a" to 110_000 / w.u, "discharge_limit_a" to 480.0, "ptc_a" to if (w.mode == 0) 14.0 else 0.0,
                "pump" to 45.0, "kwh_charged" to 9120.5, "kwh_discharged_raw" to -8870.2, "soh" to 94.0, "dcdc_a" to 22.0, "dcdc_v" to 14.2, "odometer" to 41200.0)
            Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> mapOf("pack_voltage_raw" to if (w.u > 650) w.u * 10 else w.u * 100, "soc_bms" to (w.soc * 470 + 1500) / 500, "temp_avg" to w.st, "soh" to 94.0, "aux_v" to if (carOn) 14.1 else 12.5, "contactor_open" to if (carOn) 0.0 else 1.0)
            else -> mapOf("temp_avg" to w.st, "ah_now" to if (bus == Car.SONG) 146.4 else 166.0, "ah_new" to if (bus == Car.SONG) 150.0 else 170.0, "kwh_charged" to 5210.0, "kwh_discharged" to 5040.0, "ah_charged" to 12900.0, "ah_discharged" to 12480.0, "sessions" to 212.0, "full_charges" to 61.0)
        }
        for (s in r.signals) s.store(p, own[s.id] ?: common[s.id] ?: if (s.id.startsWith("cell")) (w.hi + w.lo) / 2 else 0.0)
        val full = ByteArray(c.length / 2) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }.also { it[0] = (it[0] + 0x40).toByte() } + p.copyOf(r.size)
        val l = ArrayList<String>()
        if (full.size <= 7) l += rx + "%02X".format(full.size) + hex(ByteArray(7) { j -> full.getOrElse(j) { 0xAA.toByte() } })
        else {
            l += rx + "1%03X".format(full.size) + hex(full.copyOf(6))
            var i = 6; var k = 1
            while (i < full.size) { l += rx + "2%X".format(k++ and 15) + hex(ByteArray(7) { j -> full.getOrElse(i + j) { 0xAA.toByte() } }); i += 7 }
        }
        reply(*mangle(c, l).toTypedArray())
    }

    /** Гибрид, как его видно по стандарту: двигатель на одном блоке, батарея на другом. */
    private fun obd(c: String) {
        val o = profile!!.standard!!; val route = o.routes.first { it.tx == standard }
        val full = if (wide) priority + header else header
        val part = route.rx.take(2).indexOf(rx)
        if (!carOn || full != standard || part < 0) { reply("NO DATA"); return }
        val battery = setOf("015B", "019A", "01B2")
        val has = o.requests.map { it.cmd }.filter { (it in battery) == (part == 1) }
        val w = World.at(bus!!, (clock.now() - t0) / 1000.0, tab() == 1); val from = c.drop(2).toInt(16)
        val p = if (c in StandardObd.MAPS) ByteArray(4).also { d -> for (h in has.map { it.drop(2).toInt(16) } + (0x20..0xA0 step 0x20)) if (h - from in 1..32) { val k = h - from - 1; d[k / 8] = (d[k / 8].toInt() or (0x80 shr (k % 8))).toByte() } }
            else o.requests.firstOrNull { it.cmd == c && c in has }?.let { r -> ByteArray(r.size).also { d -> for (s in r.signals) s.store(d, when (s.id) { "speed" -> w.v; "pack_voltage" -> w.u; "pack_current" -> w.p * 1000 / w.u; "soc" -> w.soc; "soh" -> 94.0; "aux_v" -> 14.1; "odometer" -> 8123.4; "fuel" -> 55.0; else -> 0.0 }) } }
        if (p == null) { reply("NO DATA"); return }
        val a = byteArrayOf(0x41, from.toByte()) + p
        if (a.size <= 7) reply(rx + "%02X".format(a.size) + hex(a.copyOf(7)))
        else reply(rx + "1%03X".format(a.size) + hex(a.copyOf(6)), rx + "21" + hex(a.copyOfRange(6, a.size).copyOf(7)))
    }

    private companion object {
        val NOISE = linkedMapOf(0x151 to 20L, 0x323 to 100L, 0x055 to 100L, 0x3D9 to 100L, 0x132 to 20L, 0x257 to 20L, 0x292 to 50L, 0x266 to 20L, 0x352 to 100L)
        val PERIOD = linkedMapOf(0x132 to 20L, 0x257 to 20L, 0x292 to 100L, 0x332 to 100L, 0x252 to 100L, 0x266 to 20L, 0x108 to 20L, 0x315 to 100L, 0x395 to 100L, 0x264 to 100L, 0x214 to 100L, 0x2E1 to 100L, 0x201 to 100L, 0x352 to 100L, 0x3D2 to 500L, 0x3F2 to 500L, 0x3B6 to 30_000L, 0x3B2 to 30_000L, 0x212 to 100L, 0x2B4 to 100L, 0x392 to 1000L)
    }
}

/** Демо-поездка и зарядка из утверждённых макетов, для каждой машины свои пределы. */
class World(val v: Double, val p: Double, val u: Double, val hi: Double, val lo: Double, val soc: Double, val tmin: Double, val tmax: Double, val st: Double, val oil: Double, val charging: Boolean, val mode: Int) {
    private class Spec(val cells: Int, val step: Double, val spread: Double, val regen: Double, val max: Double, val mass: Int, val fast: Boolean, val rest: Double, val charge: (Double) -> Double, val heat: Int, val cool: Int, val kw: (Double) -> Double)
    companion object {
        private val T = doubleArrayOf(0.0, 0.0, 1.5, 0.0, 9.0, 108.0, 14.0, 112.0, 21.0, 38.0, 24.0, 38.0, 30.0, 134.0, 34.0, 130.0, 43.0, 0.0, 45.0, 0.0)
        private val H = doubleArrayOf(0.0, 0.0, 1.5, 0.0, 11.0, 108.0, 15.0, 112.0, 22.0, 40.0, 25.0, 40.0, 33.0, 128.0, 36.0, 126.0, 43.5, 0.0, 45.0, 0.0)
        private val SPEC = mapOf(
            Car.TESLA to Spec(96, .002, .008, 68.0, 290.0, 1900, true, 3.852, { 3.3 + .0085 * it }, 31, 42, { if (it < 30) 168.0 else 168 - (it - 30) * 2.4 }),
            Car.KONA to Spec(98, .02, .02, 90.0, 160.0, 1760, false, 3.852, { 3.3 + .0085 * it }, 24, 38, { if (it < 40) 75.0 else if (it < 57) 75 - (it - 40) * 1.1 else if (it < 72) 56 - (it - 57) * 1.3 else 36 - (it - 72) * 1.3 }),
            Car.ID4 to Spec(96, 1 / 4096.0, .008, 110.0, 150.0, 2120, false, 3.852, { 3.3 + .0085 * it }, 27, 40, { if (it < 30) 125.0 else 125 - (it - 30) * 1.5 }),
            Car.FORD to Spec(96, 1 / 4096.0, .008, 110.0, 250.0, 2391, false, 3.852, { 3.3 + .0085 * it }, 27, 40, { if (it < 30) 135.0 else 135 - (it - 30) * 1.6 }),
            Car.SONG to Spec(126, .001, .006, 90.0, 150.0, 1950, false, 3.31, { 3.2 + .002 * it }, 24, 38, { if (it < 50) 110.0 else 110 - (it - 50) * 2.2 }),
            Car.TANG to Spec(200, .001, .006, 150.0, 380.0, 2600, false, 3.31, { 3.2 + .002 * it }, 24, 38, { if (it < 50) 170.0 else 170 - (it - 50) * 2.6 }),
            Car.N7 to Spec(168, .001, .006, 150.0, 390.0, 2440, false, 3.31, { 3.2 + .002 * it }, 24, 38, { if (it < 50) 150.0 else 150 - (it - 50) * 2.4 }),
            Car.Z009 to Spec(110, .001, .006, 150.0, 400.0, 2830, false, 3.852, { 3.3 + .0085 * it }, 27, 40, { if (it < 50) 200.0 else 200 - (it - 50) * 3 }),
            Car.NAMMI to Spec(96, .001, .006, 70.0, 135.0, 1975, false, 3.31, { 3.2 + .002 * it }, 24, 38, { if (it < 50) 81.0 else 81 - (it - 50) * 1.6 }),
            Car.Z8X to Spec(220, .001, .006, 200.0, 600.0, 2740, false, 3.852, { 3.3 + .0085 * it }, 27, 40, { if (it < 50) 400.0 else 400 - (it - 50) * 5.5 }),
            Car.Z9X to Spec(220, .001, .006, 200.0, 600.0, 3000, false, 3.852, { 3.3 + .0085 * it }, 27, 40, { if (it < 50) 400.0 else 400 - (it - 50) * 5.5 }),
        )
        private fun speed(k: DoubleArray, t0: Double): Double {
            val t = ((t0 % 45) + 45) % 45
            for (i in 2 until k.size step 2) if (t <= k[i]) { val u = (t - k[i - 2]) / (k[i] - k[i - 2]); return k[i - 1] + (k[i + 1] - k[i - 1]) * u * u * (3 - 2 * u) }
            return 0.0
        }
        fun at(car: Car, t: Double, charge: Boolean): World {
            val s = SPEC[car]!!
            fun make(v: Double, p: Double, c: Double, soc: Double, low: Double, top: Double, hot: Pair<Double, Double>, mode: Int): World {
                val hi = Math.ceil((c + .0032) / s.step - 1e-9) * s.step; val lo = hi - Math.rint(s.spread / s.step) * s.step
                val (st, oil) = when (car) { Car.ID4, Car.FORD -> (if (mode == 2) low - 9 else low - 1) to top - 1; Car.SONG, Car.TANG, Car.N7, Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> (low + top) / 2 to 0.0; else -> hot }
                return World(v, p, c * s.cells, hi, lo, soc, low, top, st, oil, charge, mode)
            }
            if (charge) {
                val u = (t % 45) / 45; val soc = 12 + 68 * u; val kw = minOf(1.0, u * 22) * s.kw(soc)
                val k = maxOf(0.0, 1 - u * 2); val tc = 17 + s.heat * minOf(1.0, u * 1.6)
                return make(0.0, -kw, s.charge(soc) + kw * .0004, soc, tc - 2.5, tc, 38 + 22 * k to 34 + 14 * k, if (tc < 25) 0 else if (tc < s.cool) 1 else 2)
            }
            val key = if (s.fast) T else H
            val v = speed(key, t); val ms = v / 3.6; val a = (speed(key, t + .1) - speed(key, t - .1)) / .72
            val p = ((s.mass * a * ms + .4 * ms * ms * ms + 190 * ms) / 1000 / (if (a > 0) .9 else 1.1) + .6).coerceIn(-s.regen, s.max)
            val w = Math.sin(t * 2 * Math.PI / 45)
            return make(v, p, s.rest - p * .00082, 71.0, 28.5, 31.0, 64 + 6 * w to 52 + 3 * w, 1)
        }
    }
}
