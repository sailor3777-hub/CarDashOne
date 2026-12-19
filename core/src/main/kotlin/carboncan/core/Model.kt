package carboncan.core

/** Накопленные счётчики: у каждой машины свои, сохраняются между запусками. */
class Counters(var dc: Double = 0.0, var ac: Double = 0.0, var regen: Double = 0.0, var since: String = "", var rpmFactor: Double = 0.0, var sign: Int = 0)

/** Превращает сигналы в то, что рисуют скины. Скины о машине и расчётах ничего не знают. */
class Model(val car: Car, private val env: Env, val counters: Counters) {
    private val s = env.store
    private val tesla = car == Car.TESLA
    private var last = 0L
    private var charging = false
    private var ein = 0.0; private var ebat = 0.0
    private var rpmSamples = 0
    private var lastU = 0.0; private var lastI = 0.0

    val speed: Double? get() = if (tesla) s["DI_vehicleSpeed"]?.let { maxOf(0.0, it) }
        else (s["motor_rpm"]?.takeIf { counters.rpmFactor > 0 }?.let { Math.abs(it) * counters.rpmFactor } ?: s["speed"])
    /** Расход — плюс, заряд и рекуперация — минус. */
    val power: Double? get() = raw()?.let { if (counters.sign < 0) -it else it }
    private fun raw() = if (tesla) both("BattVoltage132", "SmoothBattCurrent132") { u, i -> u * i / 1000 } else both("pack_voltage", "pack_current") { u, i -> u * i / 1000 }

    private inline fun both(a: String, b: String, f: (Double, Double) -> Double): Double? { val x = s[a] ?: return null; val y = s[b] ?: return null; return f(x, y) }

    fun tick() {
        val now = env.clock.now(); val dt = now - last; last = now
        learn()
        val p = power
        val ac = s["ChargeLinePower264"] ?: 0.0
        val dc = both("FC_dcVoltage", "FC_dcCurrent") { u, i -> Math.abs(u * i) / 1000 } ?: 0.0
        val on = when (car) {
            Car.TESLA -> (ac > .2 || dc > .5) && (speed ?: 0.0) < 1
            Car.KONA -> s["charging"] == 1.0
            Car.ID4, Car.FORD -> s["mode"] == 4.0 || s["mode"] == 6.0
            Car.SONG, Car.TANG, Car.N7 -> s["chg_state"] == 3.0
        }
        if (on && !charging) { ein = 0.0; ebat = 0.0 }
        charging = on
        if (p == null || dt !in 1..2000) return                    // пропуск данных не интегрируем
        val h = dt / 3_600_000.0
        if (on) {
            val gain = maxOf(0.0, -p) * h
            ebat += gain; ein += maxOf(ac, dc) * h
            val fast = when (car) { Car.TESLA -> dc > ac; Car.KONA -> s["dc_plug"] == 1.0; Car.ID4, Car.FORD -> s["mode"] == 6.0; Car.SONG, Car.TANG, Car.N7 -> s["chg_ac"] == 0.0 }
            if (fast) counters.dc += gain else counters.ac += gain
        } else if (p < 0) counters.regen += -p * h
    }

    private fun vote(same: Boolean) { counters.sign = (counters.sign + if (same) 1 else -1).coerceIn(-20, 20) }

    private fun learn() {
        when (car) {
            Car.TESLA -> {                                         // знак тока сверяем с мощностью мотора
                val m = s["RearPower266"] ?: return; val p = raw() ?: return
                if (Math.abs(m) > 15 && Math.abs(p) > 15) vote(m * p > 0)
            }
            Car.KONA -> {
                val v = s["speed"] ?: return; val r = s["motor_rpm"] ?: return
                if ((s.age("speed") ?: 9999) > 400 || v < 25) return
                val f = v / Math.abs(r)
                if (f !in .008..(.022)) return
                rpmSamples++
                counters.rpmFactor = if (counters.rpmFactor == 0.0) (if (rpmSamples >= 5) f else 0.0) else counters.rpmFactor + (f - counters.rpmFactor) * .02
            }
            Car.SONG, Car.TANG, Car.N7 -> {                                          // под нагрузкой напряжение падает: отсюда знак тока
                val u = s["pack_voltage"] ?: return; val i = s["pack_current"] ?: return
                if ((s.age("pack_voltage") ?: 9999) > 700 || (s.age("pack_current") ?: 9999) > 700) return
                val du = u - lastU; val di = i - lastI
                if (lastU > 0 && Math.abs(di) > 60 && Math.abs(du) >= 2) vote(du * di < 0)
                if (lastU == 0.0 || Math.abs(di) > 60) { lastU = u; lastI = i }
            }
            Car.ID4, Car.FORD -> {}                                          // знак известен из трёх источников
        }
    }

    fun state(): Map<String, Any?> {
        fun n(t: String, other: String?) = if (tesla) s[t] else other?.let { s[it] }
        val p = power
        val hi = n("BattBrickVoltageMax332", "cell_vmax"); val lo = n("BattBrickVoltageMin332", "cell_vmin")
        val d = if (hi != null && lo != null) Math.round((hi - lo) * 1000).toDouble() else null
        val soc = n("SOCUI292", "soc")?.coerceIn(0.0, 100.0)
        val u = n("BattVoltage132", "pack_voltage")
        val low = n("BattBrickTempMin332", "cell_tmin"); val top = n("BattBrickTempMax332", "cell_tmax")
        val reg = when (car) { Car.TESLA -> s["BMS_maxRegenPower"]; Car.ID4, Car.FORD -> both("charge_limit_a", "pack_voltage") { a, v -> a * v / 1000 }; else -> s["max_regen"] }
        val (third, fourth) = when (car) {
            Car.TESLA -> s["RearTempStator315"] to s["DIR_oilPumpFluidT"]
            Car.KONA -> s["motor_t"] to s["inverter_t"]
            Car.ID4, Car.FORD -> s["coolant_in"] to s["coolant_out"]
            Car.SONG, Car.TANG, Car.N7 -> s["temp_avg"] to (if (top != null && low != null) top - low else null)
        }
        return linkedMapOf(
            "v" to speed, "p" to p, "soc" to soc, "u" to u, "max" to hi, "min" to lo, "d" to d, "reg" to reg, "tmin" to low, "tmax" to top, "st" to third, "oil" to fourth,
            "kw" to p?.let { maxOf(0.0, -it) }, "charging" to charging, "bms" to s["soc_bms"], "ein" to ein.takeIf { p != null }, "ebat" to ebat.takeIf { p != null },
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
            Car.SONG, Car.TANG, Car.N7 -> null
        }
    }

    private fun ratio(a: String, b: Double?) = s[a]?.let { x -> b?.takeIf { it > 1 }?.let { x / it } }
    private fun odometer(): List<Double?> = when (car) {
        Car.TESLA -> listOf(s["Odometer3B6"], ratio("TotalDischargeKWh3D2", s["BattBeginningOfLifeEnergy292"]))
        Car.KONA -> listOf(s["odometer"], ratio("kwh_discharged", 64.0))
        Car.ID4, Car.FORD -> listOf(s["odometer"], s["soh"])
        Car.SONG, Car.TANG, Car.N7 -> listOf(s["odometer"], s["full_charges"])
    }

    private fun stats(hi: Double?, lo: Double?, d: Double?, soc: Double?, u: Double?, low: Double?, top: Double?): List<List<Double?>> {
        val c = counters
        fun own(a: Double?, b: Double?) = listOf(a, b, c.dc, c.ac, c.regen)
        return when (car) {
            Car.TESLA -> listOf(
                listOf(s["BMS_dcChargerKwhTotal"], s["BMS_acChargerKwhTotal"], s["BMS_kwhRegenChargeTotal"], s["TotalChargeKWh3D2"], s["TotalDischargeKWh3D2"]),
                listOf(s["BMS_nominalFullPackEnergy"], s["BMS_nominalEnergyRemaining"], s["BMS_energyBuffer"], s["SOCUI292"], both("BMS_expectedEnergyRemaining", "BMS_nominalFullPackEnergy") { a, b -> if (b > 1) a / b * 100 else 0.0 }),
                listOf(hi, lo, d, s["BattBrickVoltageMaxNum332"], s["BattBrickVoltageMinNum332"]),
                listOf(null, null, null, null, null))                  // CAC: сообщение ещё не найдено, раздел 7.3 ТЗ
            Car.KONA -> {
                val full = s["soh"]?.let { 64 * it / 100 }
                listOf(own(s["kwh_charged"], s["kwh_discharged"]),
                    listOf(full, if (full != null && soc != null) full * soc / 100 else null, s["soh"], soc, s["soc_bms"]),
                    listOf(hi, lo, d, s["cell_vmax_no"], s["cell_vmin_no"]),
                    listOf(s["ah_charged"], s["ah_discharged"], s["det_min"], s["det_max_no"], s["det_min_no"]))
            }
            Car.ID4, Car.FORD -> listOf(own(s["kwh_charged"], s["kwh_discharged_raw"]?.let(Math::abs)),
                listOf(soc, s["soc_bms"], s["charge_limit_a"], s["discharge_limit_a"], s["ptc_a"]),
                listOf(hi, lo, d, s["cell_vmax_no"], s["cell_vmin_no"]),
                listOf(s["coolant_in"], s["coolant_out"], s["pump"], s["dcdc_v"], s["dcdc_a"]))
            Car.SONG, Car.TANG, Car.N7 -> listOf(own(s["kwh_charged"], s["kwh_discharged"]),
                listOf(soc, s["soc_bms"], s["temp_avg"], if (top != null && low != null) top - low else null, s["sessions"]),
                listOf(hi, lo, d, if (hi != null && lo != null) (hi + lo) / 2 else null, u),
                listOf(s["ah_charged"], s["ah_discharged"], s["ah_now"], s["ah_new"], both("ah_now", "ah_new") { a, b -> if (b > 1) a / b * 100 else 0.0 }))
        }
    }
}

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
