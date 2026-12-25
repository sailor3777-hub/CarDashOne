package carboncan.core

/** Накопленные счётчики: у каждой машины свои, сохраняются между запусками. */
class Counters(var dc: Double = 0.0, var ac: Double = 0.0, var regen: Double = 0.0, var since: String = "", var rpmFactor: Double = 0.0, var sign: Int = 0, var odo: Double = 0.0, var ein: Double = 0.0, var ebat: Double = 0.0)

/** Превращает сигналы в то, что рисуют скины. Скины о машине и расчётах ничего не знают. */
class Model(val car: Car, private val env: Env, val counters: Counters) {
    private val s = env.store
    private val tesla = car == Car.TESLA
    private var last = 0L
    private var charging = false
    private var rpmSamples = 0
    private var lastU = 0.0; private var lastI = 0.0; private var lastAt = 0L
    private var socFrom = 0L
    private val way = ArrayDeque<DoubleArray>(); private var step = DoubleArray(2)      // последний километр по 100 м: Вт·ч и км, отсюда средний расход
    private var inFrom = 0L; private var inLast = 0L; private var held = 0.0

    val speed: Double? get() = if (tesla) s["DI_vehicleSpeed"]?.let { maxOf(0.0, it) }
        else (s["motor_rpm"]?.takeIf { counters.rpmFactor > 0 }?.let { Math.abs(it) * counters.rpmFactor } ?: s["speed"])
    /** Знак тока перевёрнут. Меняется только после явного перевеса голосов: пара неудачных замеров его не трогает. */
    private var flipped = counters.sign < 0
    private var sure = Math.abs(counters.sign) >= SURE
    /** Внутри приложения расход — плюс, заряд и рекуперация — минус. На «Спидометре» скины показывают наоборот: в батарею — плюс. */
    val power: Double? get() = raw()?.let { if (!tesla && flipped) -it else it }
    private fun raw() = if (tesla) both("BattVoltage132", "SmoothBattCurrent132") { u, i -> u * i / 1000 } else volts()?.let { u -> s["pack_current"]?.let { u * it / 1000 } }
    /** У Zeekr источник знает только батареи на 400 В, сотые доли. На 900 В такое число не поместится, значит там десятые. Остальному не верим. */
    private fun volts(get: (String) -> Double? = s::get) = if (!car.blind) get("pack_voltage") else get("pack_voltage")?.takeIf { it > 50 } ?: get("pack_voltage_raw")?.let { r -> (r / 100).takeIf { it in 250.0..650.0 } ?: (r / 10).takeIf { it in 550.0..1000.0 } }
    /** Признака зарядки у Zeekr и Nammi не знаем: считаем ею минуту тока в батарею без перерыва. */
    private fun longInflow(p: Double?, now: Long): Boolean {
        if (p != null && p > 1) inLast = 0
        if (p != null && p < -.5) { if (inLast == 0L || now - inLast > 5000) inFrom = now; inLast = now }
        return inLast != 0L && now - inLast <= 5000 && inLast - inFrom >= 60_000
    }

    /** Показания остаются на экране, пока не придут новые. Скорость, мощность, зарядка и нагрев — только живые: застывшие они врали бы. */
    private val keep = s::last

    /** Буфер машина в заряд не считает: он лежит ниже нуля процентов. */
    private fun net(part: String, get: (String) -> Double? = keep): Double? {
        val full = get("BMS_nominalFullPackEnergy") ?: return null; val b = get("BMS_energyBuffer") ?: return null; val e = get(part) ?: return null
        return if (full - b > 1) ((e - b) / (full - b) * 100).coerceIn(0.0, 100.0) else null
    }
    private fun soc() = if (!tesla) keep("soc") else net("BMS_nominalEnergyRemaining", s::get)
        ?: s["SOCUI292"].takeIf { socFrom != 0L && last - socFrom > 15_000 }   // ёмкость не пришла: лучше заряд по BMS, чем ничего
        ?: net("BMS_nominalEnergyRemaining") ?: keep("SOCUI292").takeIf { socFrom == 0L || last - socFrom > 15_000 }

    private inline fun both(a: String, b: String, f: (Double, Double) -> Double): Double? { val x = s[a] ?: return null; val y = s[b] ?: return null; return f(x, y) }

    private inline fun kept(a: String, b: String, f: (Double, Double) -> Double): Double? { val x = keep(a) ?: return null; val y = keep(b) ?: return null; return f(x, y) }

    fun tick() {
        val now = env.clock.now(); val dt = now - last; last = now
        learn()
        if (tesla && socFrom == 0L && s["SOCUI292"] != null) socFrom = now
        if (tesla) s["Odometer3B6"]?.let { counters.odo = it }     // бывает только у включённой машины и редко: помним последний
        val p = power
        val ac = s["ChargeLinePower264"] ?: 0.0
        val dc = both("FC_dcVoltage", "FC_dcCurrent") { u, i -> Math.abs(u * i) / 1000 } ?: 0.0
        val on = when (car) {
            Car.TESLA -> (ac > .2 || dc > .5) && (speed ?: 0.0) < 1
            Car.KONA -> s["charging"] == 1.0
            Car.ID4, Car.FORD -> s["mode"] == 4.0 || s["mode"] == 6.0
            Car.SONG, Car.TANG, Car.N7 -> s["chg_state"] == 3.0
            Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> longInflow(p, now)
        }
        if (on && !charging) { counters.ein = 0.0; counters.ebat = 0.0 }
        charging = on
        if (held > 0 && !on && (inLast == 0L || now - inLast > 5000)) { counters.regen += held; held = 0.0 }
        if (p == null || dt !in 1..2000) return                    // пропуск данных не интегрируем
        val h = dt / 3_600_000.0
        if (!on) speed?.takeIf { it >= 1 }?.let { v ->             // стоянка в расход не входит
            step[0] += p * h * 1000; step[1] += v * h
            if (step[1] >= .1) { way += step; step = DoubleArray(2); if (way.size > 10) way.removeFirst(); s.put("cons", way.sumOf { it[0] } / way.sumOf { it[1] }) }
        }
        if (on) {
            val gain = maxOf(0.0, -p) * h + held; held = 0.0
            counters.ebat += gain; counters.ein += maxOf(ac, dc) * h
            val fast = when (car) { Car.TESLA -> dc > ac; Car.KONA -> s["dc_plug"] == 1.0; Car.ID4, Car.FORD -> s["mode"] == 6.0; Car.SONG, Car.TANG, Car.N7 -> s["chg_ac"] == 0.0; Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> -p > 22 }
            if (fast) counters.dc += gain else counters.ac += gain
        } else if (p < 0) { if (car.blind) held += -p * h else counters.regen += -p * h }
    }

    private fun vote(same: Boolean) {
        counters.sign = (counters.sign + if (same) 1 else -1).coerceIn(-20, 20)
        if (Math.abs(counters.sign) >= SURE) sure = true else if (sure) return
        flipped = counters.sign < 0
    }

    private fun learn() {
        when (car) {
            // Знак известен из базы и Battery-Emulator. Сверять с мощностью мотора нельзя: числа приходят не вместе, и при сбросе газа знак переворачивался.
            Car.TESLA -> {}
            Car.KONA -> {
                val v = s["speed"] ?: return; val r = s["motor_rpm"] ?: return
                if ((s.age("speed") ?: 9999) > 400 || v < 25) return
                val f = v / Math.abs(r)
                if (f !in .008..(.022)) return
                rpmSamples++
                counters.rpmFactor = if (counters.rpmFactor == 0.0) (if (rpmSamples >= 5) f else 0.0) else counters.rpmFactor + (f - counters.rpmFactor) * .02
            }
            Car.SONG, Car.TANG, Car.N7, Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> {                                          // под нагрузкой напряжение падает: отсюда знак тока
                val u = volts() ?: return; val i = s["pack_current"] ?: return
                if ((s.age(if (s["pack_voltage"] == null) "pack_voltage_raw" else "pack_voltage") ?: 9999) > 700 || (s.age("pack_current") ?: 9999) > 700) return
                // Зарядка идёт долго: напряжение растёт, ток спадает, и знак вышел бы обратным. Сравниваем только близкие замеры.
                if (car.blind && last - lastAt > 3000) { lastU = u; lastI = i; lastAt = last; return }
                val du = u - lastU; val di = i - lastI
                if (lastU > 0 && Math.abs(di) > 60 && Math.abs(du) >= 2) vote(du * di < 0)
                if (lastU == 0.0 || Math.abs(di) > 60) { lastU = u; lastI = i; lastAt = last }
            }
            Car.ID4, Car.FORD -> {}                                          // знак известен из трёх источников
        }
    }

    fun state(): Map<String, Any?> {
        fun n(t: String, other: String?) = if (tesla) keep(t) else other?.let { keep(it) }
        val p = power
        val hi = n("BattBrickVoltageMax332", "cell_vmax"); val lo = n("BattBrickVoltageMin332", "cell_vmin")
        val d = if (hi != null && lo != null) Math.round((hi - lo) * 1000).toDouble() else null
        val soc = soc()?.coerceIn(0.0, 100.0)
        val was = volts(keep); val u = if (tesla) keep("BattVoltage132") else volts() ?: was
        val low = n("BattBrickTempMin332", "cell_tmin"); val top = n("BattBrickTempMax332", "cell_tmax")
        val reg = when (car) { Car.TESLA -> keep("BMS_maxRegenPower"); Car.ID4, Car.FORD -> kept("charge_limit_a", "pack_voltage") { a, v -> a * v / 1000 }; else -> keep("max_regen") }
        val (third, fourth) = when (car) {
            Car.TESLA -> keep("RearTempStator315") to keep("DIR_oilPumpFluidT")
            Car.KONA -> keep("motor_t") to keep("inverter_t")
            Car.ID4, Car.FORD -> keep("coolant_in") to keep("coolant_out")
            Car.SONG, Car.TANG, Car.N7, Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> keep("temp_avg") to (if (top != null && low != null) top - low else null)
        }
        val dis = when (car) { Car.TESLA -> keep("BMS_maxDischargePower"); Car.KONA -> keep("max_power"); Car.ID4, Car.FORD -> kept("discharge_limit_a", "pack_voltage") { a, v -> a * v / 1000 }; else -> null }
        return linkedMapOf(
            "v" to speed, "p" to p, "soc" to soc, "u" to u, "max" to hi, "min" to lo, "d" to d, "reg" to reg, "tmin" to low, "tmax" to top, "st" to third, "oil" to fourth,
            "kw" to p?.let { maxOf(0.0, -it) }, "charging" to charging, "bms" to keep("soc_bms"), "ein" to counters.ein.takeIf { u != null }, "ebat" to counters.ebat.takeIf { u != null },
            "tavg" to (if (top != null && low != null) (top + low) / 2 else null), "dis" to dis, "cons" to keep("cons"), "aux" to keep("aux_v"), "rp" to s["RearPower266"], "rt" to s["DIR_torqueActual"],
            "mode" to heat(low, top), "since" to counters.since, "od" to odometer(), "stats" to stats(hi, lo, d, soc, u, low, top),
        )
    }

    /** 0 нагрев, 2 охлаждение; для остального подтверждённого признака пока нет. */
    private fun heat(low: Double?, top: Double?): Int? {
        fun cooled(inlet: Double?) = inlet != null && low != null && top != null && top >= 30 && inlet < low - 4
        return when (car) {
            Car.TESLA -> when { s["VCFRONT_isActiveHeatingBattery"] == 1.0 || s["VCFRONT_hpBatteryLoadType"] == 1.0 -> 0; s["VCFRONT_hpBatteryLoadType"] == 2.0 -> 2; else -> null }
            Car.KONA -> { val h = listOfNotNull(s["heater1_t"], s["heater2_t"]).maxOrNull(); when { h != null && top != null && h > top + 8 -> 0; cooled(s["inlet_t"]) -> 2; else -> null } }
            Car.ID4, Car.FORD -> when { (s["ptc_a"] ?: 0.0) > 1 -> 0; cooled(s["coolant_in"]) -> 2; else -> null }
            Car.SONG, Car.TANG, Car.N7, Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> null
        }
    }

    private fun fresh() = keep("full_new") ?: keep("BattBeginningOfLifeEnergy292")
    private fun ratio(a: String, b: Double?) = keep(a)?.let { x -> b?.takeIf { it > 1 }?.let { x / it } }
    private fun odometer(): List<Double?> = when (car) {
        Car.TESLA -> listOf(keep("Odometer3B6") ?: counters.odo.takeIf { it > 0 }, ratio("TotalDischargeKWh3D2", keep("BMS_nominalFullPackEnergy")))
        Car.KONA -> listOf(keep("odometer"), ratio("kwh_discharged", 64.0))
        Car.ID4, Car.FORD -> listOf(keep("odometer"), keep("soh"))
        Car.SONG, Car.TANG, Car.N7 -> listOf(keep("odometer"), keep("full_charges"))
        Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> listOf(keep("odometer"), keep("soh"))
    }

    private fun stats(hi: Double?, lo: Double?, d: Double?, soc: Double?, u: Double?, low: Double?, top: Double?): List<List<Double?>> {
        val c = counters
        fun own(a: Double?, b: Double?) = listOf(a, b, c.dc, c.ac, c.regen)
        return when (car) {
            Car.TESLA -> listOf(
                listOf(keep("BMS_dcChargerKwhTotal"), keep("BMS_acChargerKwhTotal"), keep("BMS_kwhRegenChargeTotal"), keep("TotalChargeKWh3D2"), keep("TotalDischargeKWh3D2")),
                listOf(keep("BMS_nominalFullPackEnergy"), keep("BMS_nominalEnergyRemaining"), keep("BMS_energyBuffer"), net("BMS_nominalEnergyRemaining"), net("BMS_expectedEnergyRemaining")),
                listOf(hi, lo, d, keep("BattBrickVoltageMaxNum332"), keep("BattBrickVoltageMinNum332")),
                listOf(keep("cac_max"), keep("cac_min"), kept("cac_max", "cac_min") { a, b -> a - b }, keep("cac_max_no"), keep("cac_min_no")),
                // вторая страница
                listOf(keep("BMS_kwhDriveDischargeTotal"), ratio("TotalChargeKWh3D2", keep("BMS_nominalFullPackEnergy")), kept("BMS_nominalEnergyRemaining", "BMS_energyBuffer") { a, b -> maxOf(0.0, a - b) }, fresh(), keep("BMS_chgPowerAvailable")),
                listOf(keep("SOCUI292"), keep("SOCmin292"), keep("SOCmax292"), keep("SOCave292"), ratio("BMS_nominalFullPackEnergy", fresh())?.let { it * 100 }),
                listOf(top, low, if (top != null && low != null) (top + low) / 2 else null, if (hi != null && lo != null) (hi + lo) / 2 else null, keep("cac_avg")),
                listOf(keep("VCFRONT_sleepCurrent"), keep("PCS_dcdcLvBusVolt"), keep("PCS_dcdcHvBusVolt"), keep("PCS_dcdcLvOutputCurrent"), u))
            Car.KONA -> {
                val full = keep("soh")?.let { 64 * it / 100 }
                listOf(own(keep("kwh_charged"), keep("kwh_discharged")),
                    listOf(full, if (full != null && soc != null) full * soc / 100 else null, keep("soh"), soc, keep("soc_bms")),
                    listOf(hi, lo, d, keep("cell_vmax_no"), keep("cell_vmin_no")),
                    listOf(keep("ah_charged"), keep("ah_discharged"), keep("det_min"), keep("det_max_no"), keep("det_min_no")))
            }
            Car.ID4, Car.FORD -> listOf(own(keep("kwh_charged"), keep("kwh_discharged_raw")?.let(Math::abs)),
                listOf(soc, keep("soc_bms"), keep("charge_limit_a"), keep("discharge_limit_a"), keep("ptc_a")),
                listOf(hi, lo, d, keep("cell_vmax_no"), keep("cell_vmin_no")),
                listOf(keep("coolant_in"), keep("coolant_out"), keep("pump"), keep("dcdc_v"), keep("dcdc_a")))
            Car.SONG, Car.TANG, Car.N7 -> listOf(own(keep("kwh_charged"), keep("kwh_discharged")),
                listOf(soc, keep("soc_bms"), keep("temp_avg"), if (top != null && low != null) top - low else null, keep("sessions")),
                listOf(hi, lo, d, if (hi != null && lo != null) (hi + lo) / 2 else null, u),
                listOf(keep("ah_charged"), keep("ah_discharged"), keep("ah_now"), keep("ah_new"), kept("ah_now", "ah_new") { a, b -> if (b > 1) a / b * 100 else 0.0 }))
            Car.Z009, Car.Z8X, Car.Z9X, Car.NAMMI -> {
                val mid = if (hi != null && lo != null) (hi + lo) / 2 else null
                listOf(own(null, null),
                    listOf(soc, keep("soc_bms"), keep("soh"), keep("temp_avg"), if (top != null && low != null) top - low else null),
                    listOf(hi, lo, d, mid, u),
                    listOf(s["pack_current"]?.let { if (flipped) -it else it }, if (u != null && mid != null && mid > 1) u / mid else null, top, low, keep("aux_v")))
            }
        }
    }
}

/** Сколько голосов нужно, чтобы поверить в знак тока. */
private const val SURE = 10

/** Сырой лог: candump внутри gzip, на диск раз в секунду. */
class FrameLog(out: java.io.OutputStream, private val clock: Clock, private val wallStartMs: Long) : java.io.Closeable {
    private val zip = java.util.zip.GZIPOutputStream(out, 8192, true)
    private val t0 = clock.now(); private var flushed = t0
    var frames = 0L; private set
    @Synchronized fun add(f: CanFrame) {
        val ms = wallStartMs + f.timeMs - t0
        val b = StringBuilder(48).append('(').append(ms / 1000).append('.').append("%03d000".format(ms % 1000)).append(") can0 ").append((if (f.id > 0x7FF) "%08X#" else "%03X#").format(f.id))
        for (x in f.data) b.append("%02X".format(x))
        zip.write(b.append('\n').toString().toByteArray()); frames++
        if (clock.now() - flushed >= 1000) { zip.flush(); flushed = clock.now() }
    }
    @Synchronized fun marker(n: Int) { zip.write("# marker $n\n".toByteArray()); zip.flush() }
    @Synchronized override fun close() = zip.close()
    companion object {
        private val LINE = Regex("""\((\d+)\.(\d+)\) \S+ ([0-9A-F]{3}|[0-9A-F]{8})#([0-9A-F]*)""")
        fun read(text: String): Sequence<CanFrame> = text.lineSequence().mapNotNull { l -> LINE.matchEntire(l)?.groupValues?.let { g ->
            CanFrame(g[3].toInt(16), ByteArray(g[4].length / 2) { g[4].substring(it * 2, it * 2 + 2).toInt(16).toByte() }, g[1].toLong() * 1000 + g[2].toLong() / 1000) } }
    }
}
