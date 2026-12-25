package carboncan.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.zip.GZIPInputStream

class FakeClock : Clock { var t = 1_000_000L; override fun now() = t; override fun sleep(ms: Long) { t += maxOf(ms, 0) } }

class CoreTest {
    @get:org.junit.Rule val limit: org.junit.rules.Timeout = org.junit.rules.Timeout.seconds(20)
    private val dbc = Dbc.tesla()
    private val kona = PollProfile.load(Car.KONA)
    private val id4 = PollProfile.load(Car.ID4)
    private val song = PollProfile.load(Car.SONG)

    /* ---- DBC ---- */
    @Test fun `вся база загружена без потерь`() {
        val text = resource("Model3CAN.dbc").toString(Charsets.ISO_8859_1)
        assertEquals(text.lineSequence().count { it.trimStart().startsWith("SG_ ") }, dbc.signalCount)
        assertEquals(text.lineSequence().count { it.startsWith("BO_ ") }, dbc.messages.size)
    }
    @Test fun `известный кадр 0x132`() {
        val d = byteArrayOf(0x40, 0x8F.toByte(), 0x18, 0xFC.toByte(), 0, 0, 0, 0)          // 0x8F40, −1000
        val v = dbc.messages[0x132]!!.decode(d)
        assertEquals(366.72, v["BattVoltage132"]!!, 1e-9); assertEquals(100.0, v["SmoothBattCurrent132"]!!, 1e-9)
    }
    @Test fun `каждый сигнал базы кодируется и читается обратно на границах`() {
        for (m in dbc.messages.values) for (s in m.signals) if (s.len < 53) {
            val top = if (s.signed) (1L shl (s.len - 1)) - 1 else (1L shl s.len) - 1
            for (raw in setOf(0L, 1L, top, if (s.signed) -top - 1 else top / 2)) {
                if (raw > top) continue
                val d = ByteArray(64); s.store(d, raw * s.scale + s.offset)
                assertEquals("${m.name}.${s.name}", raw * s.scale + s.offset, s.value(d)!!, Math.abs(s.scale) * .01 + 1e-9)
            }
        }
    }
    @Test fun `порядок Motorola, короткий кадр и мультиплексор`() {
        val x = Dbc.parse("BO_ 5 X: 3 N\n SG_ A : 7|16@0+ (1,0) [0|0] \"\" R\n SG_ B : 3|12@0- (1,0) [0|0] \"\" R\n").messages[5]!!
        val d = byteArrayOf(0x12, 0x34, 0)
        assertEquals(0x1234.toDouble(), x.decode(d)["A"]!!, 0.0); assertEquals(0x234.toDouble(), x.decode(d)["B"]!!, 0.0)
        assertTrue(dbc.messages[0x132]!!.decode(byteArrayOf(1, 2)).keys == setOf("BattVoltage132"))
        val b = dbc.messages[0x332]!!
        assertFalse("BattBrickTempMax332" in b.decode(b.encode(mapOf("BattBrickMultiplexer332" to 1.0))))
    }

    /* ---- протокол ---- */
    private class Bytes(val d: ByteArray, val clock: FakeClock, val step: () -> Int) : Link {
        var i = 0
        override fun write(b: ByteArray) {}
        override fun read(buf: ByteArray, timeoutMs: Long): Int { if (i >= d.size) { clock.sleep(timeoutMs); return 0 }; val n = minOf(step(), d.size - i, buf.size); d.copyInto(buf, 0, i, i + n); i += n; return n }
    }
    private fun lines(d: ByteArray, step: () -> Int): List<String> {
        val c = FakeClock(); val e = Elm(Bytes(d, c, step), c, CommandGuard(null))
        return generateSequence { e.nextLine(10) }.toList()
    }
    @Test fun `строки собираются при любом разрыве пакета`() {
        val text = "132408F18FC00000000\r257 11 22\r\nBUFFER FULL\r\r>"
        val want = listOf("132408F18FC00000000", "2571122", "BUFFERFULL", ">")
        for (n in 1..text.length) assertEquals(want, lines(text.toByteArray()) { n })
        assertEquals(0x132, Elm.frame(want[0], 0)!!.id); assertEquals(2, Elm.frame(want[1], 0)!!.data.size); assertNull(Elm.frame(want[2], 0))
    }
    @Test fun `случайные байты не роняют парсер`() {
        val rnd = Random(7)
        repeat(300) { val d = ByteArray(400).also(rnd::nextBytes); for (l in lines(d) { 1 + rnd.nextInt(40) }) { Elm.frame(l, 0); IsoTp.assemble(listOf(l, l), "7EC") } }
    }
    private fun refused(g: CommandGuard, vararg c: String) = c.forEach { x -> try { g.check(x); fail("пропущено: $x") } catch (_: ForbiddenCommand) {} }
    @Test fun `белый список Tesla не пускает данные в шину`() {
        val g = CommandGuard(null)
        refused(g, "0100", "220101", "3E00", "ATSP0", "ATSH7E4", "ATCSM0", "ATCAF1", "STCMM1", "STPX", "ATMA\r220101", "stm", "ATCRA999", "STFAP132,7F", "", "04")
        for (c in listOf("STM", "ATMA", "STFAP132,7FF", "ATCRA257")) g.check(c)
    }
    @Test fun `белый список Kona пускает только профиль`() {
        val g = CommandGuard(kona)
        refused(g, "220101"); g.check("ATSH7E4"); g.check("220101")
        refused(g, "04", "1003", "1101", "14FFFFFF", "2701", "2E0101", "2F0101", "3101", "3E00", "0100", "220100", "2102", "220107", "ATSH7DF", "ATSH7E0", "ATCRA000", "ATSP7", "ATFCSH7E4", "ATSP0", "STM", "2201011")
        refused(g, "ATSH7E0"); g.check("ATSH7B3"); refused(g, "220101"); g.check("220100")
    }
    @Test fun `белый список ID4 и Song Plus`() {
        val g = CommandGuard(id4); refused(g, "221E3D"); g.check("ATSP7"); g.check("ATCP17"); g.check("ATSHFC007B"); g.check("ATFCSH17FC007B"); g.check("221E3D")
        refused(g, "22295A", "2E1E3D", "1003", "ATSHDB33F1", "ATSH7E7", "ATCP18", "ATFCSH18DB33F1", "ATFCSD310000", "31010203"); g.check("ATSHFC0076"); g.check("22295A"); refused(g, "221E3D")
        val b = CommandGuard(song); b.check("ATSH7E7"); b.check("220005"); b.check("ATCRA151"); refused(b, "2E1FFC1027983A", "2701", "31012008", "1003", "190209", "ATSP7", "ATSHFC007B", "ATCRA7EC", "220006")
    }
    @Test fun `профиль с записью не загружается`() {
        for (bad in listOf("2E0101", "04", "1003")) try { PollProfile(listOf(PollRequest("7E4", "7EC", bad, 0, emptyList()))); fail(bad) } catch (_: IllegalArgumentException) {}
        for ((tx, rx) in listOf("7DF" to "7E8X", "18DB33F1" to "18DAF110", "17FC007B" to "7EC")) try { PollProfile(listOf(PollRequest(tx, rx, "220101", 0, emptyList()))); fail(tx) } catch (_: IllegalArgumentException) {}
    }
    @Test fun `длинный ответ, потеря кадра и отказ`() {
        val ok = listOf("7EC100A620101AABBCC", "7EC2111223344AAAAAA")
        assertArrayEquals(byteArrayOf(0x62, 1, 1, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0x11, 0x22, 0x33, 0x44), IsoTp.assemble(ok, "7EC"))
        assertNull(IsoTp.assemble(ok.take(1), "7EC")); assertNull(IsoTp.assemble(listOf(ok[0], "7EC2211223344AAAAAA"), "7EC")); assertNull(IsoTp.assemble(ok, "7BB")); assertNull(IsoTp.assemble(listOf("NODATA"), "7EC"))
        val r = kona.requests[0]
        assertNull(r.payload(IsoTp.assemble(listOf("7EC037F2231AAAAAAAA"), "7EC")!!))
    }

    /* ---- полный путь ---- */
    private class Rig(val car: Car, bus: Car?, stn: Boolean, dbc: Dbc) {
        val clock = FakeClock(); var tab = 0; val frames = ArrayList<CanFrame>()
        val env = Env(clock, Store(clock), Status()) { frames += it }
        val link = DemoLink(bus, clock, stn, dbc) { tab }
        val model = Model(car, env, Counters(since = "19.12"))
        val session = if (car == Car.TESLA) TeslaSession(link, env, dbc) else PollSession(link, env, PollProfile.load(car), dbc)
        private var next = 0L
        fun run(sec: Double, each: () -> Unit = {}) { env.tab = tab; val end = clock.now() + (sec * 1000).toLong(); session.run { if (clock.now() >= next) { next = clock.now() + 100; model.tick(); each() }; clock.now() >= end } }
        val start = clock.now()
        fun world(car: Car) = World.at(car, (clock.now() - start) / 1000.0, tab == 1)
        fun num(k: String) = model.state()[k] as Double?
    }
    private fun save(name: String, r: Rig, car: Car) { val f = File(System.getProperty("out") ?: return); f.mkdirs(); File(f, "$name.json").writeText(Json.write(r.model.state() + ("car" to car.id) + ("phase" to r.env.status.phase.name))) }

    @Test fun `Tesla через быстрые фильтры`() {
        val r = Rig(Car.TESLA, Car.TESLA, true, dbc); var worst = 0.0; var n = 0
        r.run(8.0) { r.model.speed?.let { n++; worst = maxOf(worst, Math.abs(it - r.world(Car.TESLA).v)) } }
        assertEquals(Phase.LIVE, r.env.status.phase); assertTrue(n > 60); assertTrue("ошибка скорости $worst", worst < 1.5)
        assertEquals(r.world(Car.TESLA).p, r.num("p")!!, 4.0); assertEquals(71.0, r.num("soc")!!, .06); assertEquals(8.0, r.num("d")!!, 2.1)
        assertEquals(68.0, r.num("reg")!!, .1); assertEquals(0.0, r.env.status.lossPercent!!, 0.0); assertTrue(r.link.sent.none(Elm::isHex))
        save("tesla-0", r, Car.TESLA)
    }
    /** Ток и мощность мотора приходят не одновременно: после сброса газа одно число ещё старое. Раньше по ним угадывался знак, и он переворачивался. */
    @Test fun `Tesla не путает газ и рекуперацию`() {
        val c = FakeClock(); val s = Store(c); val m = Model(Car.TESLA, Env(c, s, Status()), Counters())
        for (i in 0 until 6000) {                                                    // 10 минут: 3 с газ, 3 с рекуперация, мотор виден с опозданием 2 с
            fun amps(k: Int) = if (k / 30 % 2 == 0) 200.0 else -150.0
            s.put("BattVoltage132", 380.0); s.put("SmoothBattCurrent132", amps(i)); s.put("RearPower266", amps(maxOf(0, i - 20)) * .35)
            c.t += 100; m.tick()
            assertEquals("шаг $i, знак ${m.counters.sign}", amps(i) > 0, m.power!! > 0)
        }
        for (old in listOf(-20, -1, 20)) assertTrue("сохранённый знак $old", Model(Car.TESLA, Env(c, s, Status()), Counters(sign = old)).let { it.power!! > 0 == s["SmoothBattCurrent132"]!! > 0 })
    }
    /** Знак найден, дальше неудачные замеры: напряжение и ток меняются в одну сторону. */
    @Test fun `найденный знак тока не дрожит от неудачных замеров`() {
        for (flip in listOf(1, -1)) {
            val c = FakeClock(); val s = Store(c); val m = Model(Car.SONG, Env(c, s, Status()), Counters()); var up = false
            fun swing(good: Boolean) { up = !up; s.put("pack_voltage", if (up == good) 390.0 else 410.0); s.put("pack_current", flip * if (up) 200.0 else -100.0); c.t += 500; m.tick() }
            repeat(31) { swing(true) }
            repeat(25) { swing(false); assertEquals("замер $it, знак ${m.counters.sign}", up, m.power!! > 0) }
        }
    }
    @Test fun `Tesla через простой клон`() {
        val r = Rig(Car.TESLA, Car.TESLA, false, dbc); r.run(8.0)
        assertFalse(r.env.status.fastFilters); assertEquals(r.world(Car.TESLA).v, r.num("v")!!, 12.0); assertNotNull(r.num("soc")); assertNotNull(r.num("max")); assertTrue(r.link.sent.none(Elm::isHex))
    }
    @Test fun `Tesla зарядка и статистика`() {
        val r = Rig(Car.TESLA, Car.TESLA, true, dbc); r.tab = 1; r.run(36.0)
        assertEquals(true, r.model.state()["charging"]); assertEquals(2, r.model.state()["mode"]); assertTrue(r.num("ebat")!! > .5); assertEquals(.93, r.num("ebat")!! / r.num("ein")!!, .02); save("tesla-1", r, Car.TESLA)
        val q = Rig(Car.TESLA, Car.TESLA, true, dbc); q.tab = 2; q.run(5.0); @Suppress("UNCHECKED_CAST") val s = q.model.state()["stats"] as List<List<Double?>>
        assertEquals(listOf(3120.4, 8410.7, 4875.2, 16406.3, 16120.6), s[0].map { Math.round(it!! * 10) / 10.0 }); assertEquals(70.6, s[1][4]!!, .1); assertEquals(71.4, s[1][0]!!, .01); assertEquals(3.2, s[1][2]!!, .01)
        assertEquals(8, s.size); assertTrue("пустые строки: $s", s.flatten().all { it != null }); assertEquals(listOf(205.8, 203.4, 2.4, 12.0, 57.0), s[3].map { Math.round(it!! * 10) / 10.0 }); assertEquals(145.0, s[4][4]!!, .01); assertEquals(-203.0, s[7][0]!!, .01)
        assertEquals(84210.0, (q.model.state()["od"] as List<*>)[0] as Double, .01); save("tesla-2", q, Car.TESLA)
    }
    @Test fun `Tesla вкладка Приборы`() {
        for (stn in listOf(true, false)) {
            val r = Rig(Car.TESLA, Car.TESLA, stn, dbc); r.tab = 3; r.run(5.0); assertTrue("0x108 не слушаем", r.link.sent.any { it.startsWith("STFAP108") || it == "ATCRA108" })
            r.run(24.0); val w = r.world(Car.TESLA)
            assertEquals(29.8, r.num("tavg")!!, .3); assertEquals(290.0, r.num("dis")!!, .1); assertEquals(68.0, r.num("reg")!!, .1); assertNotNull(r.num("st")); assertNotNull(r.num("oil"))
            if (stn) { assertEquals(w.p, r.num("rp")!!, 5.0); assertTrue("момент ${r.num("rt")}", r.num("rt")!! > 500); save("tesla-3", r, Car.TESLA) }
        }
    }
    @Test fun `расход за последний километр`() {
        val c = FakeClock(); val e = Env(c, Store(c), Status()); val m = Model(Car.TESLA, e, Counters())
        fun go(sec: Int, kmh: Double, amps: Double) = repeat(sec * 10) { c.sleep(100); e.store.put("DI_vehicleSpeed", kmh); e.store.put("BattVoltage132", 400.0); e.store.put("SmoothBattCurrent132", amps); m.tick() }
        go(3, 72.0, 36.0); assertNull(m.state()["cons"])                                  // 60 м: ещё рано
        go(60, 72.0, 36.0); assertEquals(200.0, m.state()["cons"] as Double, .5)          // 14.4 кВт на 72 км/ч
        go(60, 0.0, 10.0); assertEquals(200.0, m.state()["cons"] as Double, .5)           // стоянка не считается
        go(60, 72.0, -18.0); assertEquals(-100.0, m.state()["cons"] as Double, .5)        // прежний километр вытеснен
    }
    @Test fun `Tesla заряд без буфера, оба вида 0x352, пустые страницы не стирают ёмкость`() {
        // числа со скриншота владельца
        val c = FakeClock(); val st = Store(c); val m = Model(Car.TESLA, Env(c, st, Status()), Counters()); val t = TeslaDecoder(dbc)
        fun frame(id: Int, size: Int, vararg v: Triple<Int, Int, Int>) = CanFrame(id, ByteArray(size).also { d -> for ((s, l, x) in v) putBits(d, s, l, x) }, 0)
        fun feed(f: CanFrame) { for ((k, x) in t.decode(f)) st.put(k, x, TeslaDecoder.ttl(f.id)); m.tick() }
        feed(CanFrame(0x292, dbc.messages[0x292]!!.encode(mapOf("SOCUI292" to 58.1, "SOCmin292" to 54.0, "SOCmax292" to 58.7, "SOCave292" to 58.5, "BattBeginningOfLifeEnergy292" to 52.4)), 0)); assertNull(m.state()["soc"])
        val a = frame(0x352, 8, Triple(16, 16, 2215), Triple(32, 16, 1195), Triple(48, 16, 1195)); val b = frame(0x352, 8, Triple(0, 2, 1), Triple(16, 16, 199), Triple(32, 16, 1195), Triple(48, 16, 900))
        val e = CanFrame(0x352, byteArrayOf(2, 0x26, 2, 0x20, 2, 0x80.toByte(), 0, 0), 0)
        repeat(4) { for (f in listOf(b, e, a, e, CanFrame(0x352, ByteArray(8), 0))) { feed(f); c.t += 1000 } ; @Suppress("UNCHECKED_CAST") assertEquals(44.3, (m.state()["stats"] as List<List<Double?>>)[1][0]!!, .01) }
        assertEquals(51.8, m.state()["soc"] as Double, .1)
        feed(frame(0x3D2, 8, Triple(0, 31, 23_038_000), Triple(32, 31, 23_705_000))); @Suppress("UNCHECKED_CAST") val s = m.state()["stats"] as List<List<Double?>>
        assertEquals(520.0, (m.state()["od"] as List<*>)[1] as Double, .5); assertEquals(535.0, s[4][1]!!, .5); assertEquals(21.9, s[4][2]!!, .05); assertEquals(58.1, s[5][0]!!, .01)
        // прежний вид и нулевой кадр после него
        val o = TeslaDecoder(dbc); val old = CanFrame(0x352, dbc.messages[0x352]!!.encode(mapOf("BMS_nominalFullPackEnergy" to 71.4, "BMS_nominalEnergyRemaining" to 51.6, "BMS_expectedEnergyRemaining" to 51.3, "BMS_idealEnergyRemaining" to 51.6, "BMS_energyBuffer" to 3.2)), 0)
        assertEquals(71.4, o.decode(old)["BMS_nominalFullPackEnergy"]!!, .01); assertTrue(o.decode(CanFrame(0x352, ByteArray(8), 0)).isEmpty())
        // CAC: оба вида, чужая страница и «нет данных»; держится между редкими кадрами
        fun cac(base: IntArray) = frame(0x3B2, 8, Triple(base[0], 13, 1320), Triple(base[1], 13, 1301), Triple(base[2], 7, 82), Triple(base[3], 13, 1320), Triple(base[4], 7, 14))
        for (l in listOf(intArrayOf(8, 24, 37, 44, 57), intArrayOf(6, 19, 32, 40, 56))) { val v = t.decode(cac(l)); assertEquals(listOf(132.0, 130.1, 132.0, 83.0, 15.0), listOf("cac_avg", "cac_min", "cac_max", "cac_min_no", "cac_max_no").map { Math.round(v[it]!! * 10) / 10.0 }) }
        assertTrue(t.decode(CanFrame(0x3B2, ByteArray(8) { if (it == 0) 5 else 60 }, 0)).isEmpty()); assertTrue(t.decode(CanFrame(0x3B2, ByteArray(8) { if (it == 0) 0 else -1 }, 0)).isEmpty())
        feed(cac(intArrayOf(8, 24, 37, 44, 57))); feed(CanFrame(0x3B6, dbc.messages[0x3B6]!!.encode(mapOf("Odometer3B6" to 91234.0)), 0)); c.t += 120_000
        assertEquals(132.0, st["cac_max"]!!, .01); assertEquals(91234.0, st["Odometer3B6"]!!, .01); assertTrue(t.decode(CanFrame(0x3B6, ByteArray(4) { -1 }, 0)).isEmpty())
    }
    @Test fun `статор Tesla в обоих видах 0x315`() {
        fun f(vararg b: Int) = CanFrame(0x315, ByteArray(8) { b[it].toByte() }, 0)
        fun st(t: TeslaDecoder, x: CanFrame) = t.decode(x)["RearTempStator315"]
        // новый вид: статор 48°, инвертор 38°; на чужих страницах в прежнем месте статора лежит 140 (это 100°)
        val new = listOf(f(16, 65, 78, 88, 70, 72, 60, 90), f(2, 66, 140, 140, 0, 0, 0, 0), f(0x43, 0x19, 140, 5, 2, 0x40, 0xC0, 3), f(4, 10, 140, 1, 0, 70, 70, 80))
        for (from in 0..3) { val t = TeslaDecoder(dbc); val got = (0 until 40).mapNotNull { st(t, new[(from + it) % 4]) }; assertTrue(got.size >= 8); assertTrue("$got", got.all { it == 48.0 }) }
        // прежний вид, при любой температуре платы от −8°, в том числе похожей на номер страницы
        for (pcb in 32..140) { val t = TeslaDecoder(dbc); val got = (0 until 10).mapNotNull { st(t, f(pcb, 78, 88, 70, 72, 60, 90, 2)) }; assertTrue("плата $pcb", got.size == 8 && got.all { it == 48.0 }) }
        // «нет данных» — прочерк, а не −40
        val t = TeslaDecoder(dbc); repeat(10) { assertNull(st(t, f(16, 65, 78, 0, 70, 72, 60, 90))) }
        for (stn in listOf(true, false)) for (paged in listOf(true, false)) { val r = Rig(Car.TESLA, Car.TESLA, stn, dbc); r.link.paged = paged; r.run(20.0); assertEquals("$stn $paged", r.world(Car.TESLA).st, r.num("st")!!, 6.0) }
    }

    @Test fun `пробег Tesla виден и у выключенной машины`() {
        val c = FakeClock(); val k = Counters(); fun od(m: Model) = (m.state()["od"] as List<*>)[0]
        val e = Env(c, Store(c), Status()); val m = Model(Car.TESLA, e, k); assertNull(od(m))
        e.store.put("Odometer3B6", 91234.0, TeslaDecoder.ttl(0x3B6)); m.tick(); c.t += 8 * 3_600_000; m.tick(); assertNull(e.store["Odometer3B6"]); assertEquals(91234.0, od(m))
        val e2 = Env(c, Store(c), Status()); val n = Model(Car.TESLA, e2, Counters(odo = k.odo)); n.tick(); assertEquals(91234.0, od(n))
        e2.store.put("Odometer3B6", 91300.0); n.tick(); assertEquals(91300.0, od(n))
    }
    @Test fun `Tesla прежний вид 0x352 и статистика через простой клон`() {
        val r = Rig(Car.TESLA, Car.TESLA, true, dbc); r.link.paged = false; r.run(3.0); assertEquals(71.0, r.num("soc")!!, .2)
        val q = Rig(Car.TESLA, Car.TESLA, false, dbc); q.tab = 2; q.run(20.0); @Suppress("UNCHECKED_CAST") val s = q.model.state()["stats"] as List<List<Double?>>
        assertTrue("пустые строки: $s", s.flatten().all { it != null }); assertTrue("ATCM71B" in q.link.sent); assertTrue(q.link.sent.none(Elm::isHex))
        assertTrue(q.env.status.journal().any { it.startsWith("3B2#") })
    }
    @Test fun `адаптер без молчаливого режима не допускается к Tesla`() {
        val r = Rig(Car.TESLA, Car.TESLA, true, dbc); r.link.silentKnown = false
        try { r.run(5.0); fail() } catch (e: SessionEnd) { assertEquals(Phase.UNSAFE, e.phase) }
        assertTrue(r.link.sent.none { it == "STM" || it == "ATMA" })
    }
    @Test fun `Kona на простом клоне`() {
        val r = Rig(Car.KONA, Car.KONA, false, dbc); r.run(20.0)
        assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(Car.KONA).v, r.num("v")!!, 3.0); assertEquals(71.0, r.num("soc")!!, 0.0); assertEquals(20.0, r.num("d")!!, 0.0)
        assertEquals(.0149, r.model.counters.rpmFactor, .0004); assertEquals(90.0, r.num("reg")!!, 0.0)
        val first = r.link.sent.indexOfFirst(Elm::isHex); assertTrue(r.link.sent.indexOf("ATMA") in 0 until first); save("kona-0", r, Car.KONA)
        assertTrue(r.link.sent.filter(Elm::isHex).all { c -> kona.requests.any { it.cmd == c } })
        r.tab = 2; save("kona-2", r, Car.KONA)
        val q = Rig(Car.KONA, Car.KONA, false, dbc); q.tab = 1; q.run(38.0); assertEquals(2, q.model.state()["mode"]); assertTrue(q.model.counters.dc > .3); assertEquals(0.0, q.model.counters.ac, 0.0); save("kona-1", q, Car.KONA)
    }
    @Test fun `в Tesla ни один профиль не отправляет запросов`() {
        for (car in Car.entries - Car.TESLA) for (stn in listOf(true, false)) {
            val r = Rig(car, Car.TESLA, stn, dbc)
            try { r.run(10.0); fail() } catch (e: SessionEnd) { assertEquals(Phase.WRONG_CAR, e.phase) }
            assertTrue(r.link.sent.none { Elm.isHex(it) || it.startsWith("ATSH") })
        }
    }
    private fun asked(r: Rig) = r.link.sent.filter(Elm::isHex).toSet()
    @Test fun `ID4 с длинными адресами`() {
        val r = Rig(Car.ID4, Car.ID4, false, dbc); r.run(25.0)
        assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(Car.ID4).v, r.num("v")!!, 5.0); assertEquals(71.0, r.num("soc")!!, .5); assertEquals(8.0, r.num("d")!!, 1.0); assertEquals(110.0, r.num("reg")!!, 8.0)
        assertEquals(id4.requests.map { it.cmd }.toSet(), asked(r)); assertTrue(r.frames.any { it.id == 0x17FE007B })
        @Suppress("UNCHECKED_CAST") val s = r.model.state()["stats"] as List<List<Double?>>
        assertEquals(9120.5, s[0][0]!!, .01); assertEquals(8870.2, s[0][1]!!, .01); assertEquals(14.2, s[3][3]!!, .01); assertTrue(s.drop(1).flatten().all { it != null }); save("id4-0", r, Car.ID4); save("id4-2", r, Car.ID4)
        val q = Rig(Car.ID4, Car.ID4, false, dbc); q.tab = 1; q.run(38.0); assertEquals(true, q.model.state()["charging"]); assertEquals(2, q.model.state()["mode"]); assertTrue(q.model.counters.dc > .4); save("id4-1", q, Car.ID4)
        val w = Rig(Car.ID4, Car.ID4, false, dbc); w.link.longAddresses = false
        try { w.run(10.0); fail() } catch (e: SessionEnd) { assertEquals(Phase.WEAK, e.phase) }; assertTrue(asked(w).isEmpty())
    }
    @Test fun `Ford Explorer проходит полный путь по запросам ID4`() {
        val ford = PollProfile.load(Car.FORD); val r = Rig(Car.FORD, Car.FORD, false, dbc); r.run(25.0)
        assertEquals(id4.requests.map { Triple(it.tx, it.rx, it.cmd) }, ford.requests.map { Triple(it.tx, it.rx, it.cmd) }); assertEquals(ford.requests.map { it.cmd }.toSet(), asked(r))
        assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(Car.FORD).v, r.num("v")!!, 5.0); assertEquals(71.0, r.num("soc")!!, .5); assertEquals(110.0, r.num("reg")!!, 8.0)
        @Suppress("UNCHECKED_CAST") val s = r.model.state()["stats"] as List<List<Double?>>
        assertTrue(s.drop(1).flatten().all { it != null }); save("ford-0", r, Car.FORD); save("ford-2", r, Car.FORD)
        val q = Rig(Car.FORD, Car.FORD, false, dbc); q.tab = 1; q.run(38.0); assertEquals(true, q.model.state()["charging"]); assertTrue(q.model.counters.dc > .4); save("ford-1", q, Car.FORD)
    }
    @Test fun `Song Plus в шумной шине не принят за Tesla`() {
        for (hybrid in listOf(false, true)) {
            val r = Rig(Car.SONG, Car.SONG, false, dbc); r.link.hybrid = hybrid; r.run(40.0)
            assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(Car.SONG).v, r.num("v")!!, 6.0); assertEquals(71.0, r.num("soc")!!, 0.0); assertEquals(6.0, r.num("d")!!, 1.0); assertNull(r.num("reg"))
            @Suppress("UNCHECKED_CAST") val od = r.model.state()["od"] as List<Double?>
            assertEquals(28400.0, od[0]!!, .1); assertEquals(61.0, od[1]!!, 0.0)
            @Suppress("UNCHECKED_CAST") val s = r.model.state()["stats"] as List<List<Double?>>
            assertTrue("$s", s.drop(1).flatten().all { it != null }); assertEquals(97.6, s[3][4]!!, .05); save("song-0", r, Car.SONG); save("song-2", r, Car.SONG)
        }
        val q = Rig(Car.SONG, Car.SONG, false, dbc); q.tab = 1; q.run(30.0); assertEquals(true, q.model.state()["charging"]); assertTrue(q.num("kw")!! > 40); assertTrue(q.model.counters.dc > .2); save("song-1", q, Car.SONG)
    }
    @Test fun `Tang и Denza N7 проходят полный путь`() {
        for (car in listOf(Car.TANG, Car.N7)) {
            val r = Rig(car, car, false, dbc); r.run(40.0)
            assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(car).v, r.num("v")!!, 6.0); assertEquals(71.0, r.num("soc")!!, 0.0); assertEquals(r.world(car).u, r.num("u")!!, 25.0); assertNull(r.num("reg"))
            assertEquals(PollProfile.load(car).requests.map { it.cmd }.toSet(), asked(r))
            @Suppress("UNCHECKED_CAST") val s = r.model.state()["stats"] as List<List<Double?>>
            assertTrue("$car $s", s.drop(1).flatten().all { it != null }); assertEquals(97.6, s[3][4]!!, .05); save("${car.id}-0", r, car); save("${car.id}-2", r, car)
            val q = Rig(car, car, false, dbc); q.tab = 1; q.run(30.0); assertEquals(true, q.model.state()["charging"]); assertTrue(q.num("kw")!! > 80); assertTrue(q.model.counters.dc > .2); save("${car.id}-1", q, car)
        }
    }
    @Test fun `Tang и Denza N7 спрашивают не больше, чем Song Plus`() {
        val known = song.requests.map { Triple(it.tx, it.rx, it.cmd) }.toSet()
        for (car in listOf(Car.TANG, Car.N7)) {
            assertTrue(PollProfile.load(car).requests.all { Triple(it.tx, it.rx, it.cmd) in known })
            refused(CommandGuard(PollProfile.load(car)), "221FFD", "2E1FFC1027983A", "1003")
        }
    }
    @Test fun `Zeekr проходят полный путь по длинным адресам`() {
        for (car in listOf(Car.Z009, Car.Z8X, Car.Z9X)) {
            val z = PollProfile.load(car); val r = Rig(car, car, false, dbc); r.run(40.0)
            assertEquals(Phase.LIVE, r.env.status.phase); assertTrue("ATCP1D" in r.link.sent && "ATCP17" !in r.link.sent); assertTrue(r.frames.any { it.id == 0x1EC6AE80 })
            assertEquals(z.requests.map { it.cmd }.toSet(), asked(r)); assertEquals(71.0, r.num("soc")!!, .01); assertEquals(69.74, r.num("bms")!!, .01); assertEquals(6.0, r.num("d")!!, 1.0)
            assertEquals(r.world(car).u, r.num("u")!!, 25.0); assertNull(r.num("v")); assertNull(r.num("reg")); assertEquals(false, r.model.state()["charging"])
            @Suppress("UNCHECKED_CAST") val s = r.model.state()["stats"] as List<List<Double?>>
            assertTrue("$car $s", s.drop(1).flatten().all { it != null }); assertEquals(if (car == Car.Z009) 110.0 else 220.0, s[3][1]!!, 6.0); save("${car.id}-0", r, car); save("${car.id}-2", r, car)
            val q = Rig(car, car, false, dbc); q.tab = 1; q.run(80.0); assertEquals(true, q.model.state()["charging"]); assertTrue(q.model.counters.dc > 1); assertEquals(0.0, q.model.counters.ac, 0.0); assertEquals(0.0, q.model.counters.regen, 1e-9); save("${car.id}-1", q, car)
            val g = CommandGuard(z); refused(g, "224801"); g.check("ATSHD01635"); g.check("224801")
            refused(g, "1003", "1181", "14FFFFFF", "31013003", "2E4801", "22FE42", "ATCP17", "ATSHFC007B", "ATSH735", "ATFCSH17FC007B")
        }
        val w = Rig(Car.Z009, Car.Z009, false, dbc); w.link.longAddresses = false
        try { w.run(10.0); fail() } catch (e: SessionEnd) { assertEquals(Phase.WEAK, e.phase) }; assertTrue(asked(w).isEmpty())
    }
    @Test fun `Zeekr масштаб напряжения и зарядка по току`() {
        val c = FakeClock(); val e = Env(c, Store(c), Status()); val k = Counters(); val m = Model(Car.Z9X, e, k)
        fun u(raw: Double): Any? { e.store.put("pack_voltage_raw", raw, 600_000); return m.state()["u"] }
        assertEquals(423.7, u(42370.0)); assertEquals(847.4, u(8474.0)); assertNull(u(0.0)); assertNull(u(65535.0)); assertNull(u(20000.0)); u(40000.0)
        fun go(sec: Int, amps: Double) = repeat(sec) { c.t += 1000; e.store.put("pack_current", amps, 600_000); m.tick() }
        go(1, 0.0); go(20, -25.0); assertEquals(0.0, k.regen, 0.0); go(1, 25.0)
        assertEquals(200.0 / 3600, k.regen, 1e-9); assertEquals(false, m.state()["charging"])
        go(90, -25.0); assertEquals(true, m.state()["charging"]); assertEquals(900.0 / 3600, k.ac, 1e-9); assertEquals(200.0 / 3600, k.regen, 1e-9); assertEquals(0.0, k.dc, 0.0)
        go(10, 0.5); assertEquals(false, m.state()["charging"])
    }
    @Test fun `выключенный Zeekr перестаём опрашивать`() {
        val r = Rig(Car.Z009, Car.Z009, false, dbc); r.run(5.0); r.link.carOn = false; r.run(80.0); assertEquals(Phase.SLEEP, r.env.status.phase)
        r.link.carOn = true; r.run(15.0); assertEquals(Phase.LIVE, r.env.status.phase)
    }
    @Test fun `молчащий Zeekr не назван выключенным, а ответы видны в журнале`() {
        val r = Rig(Car.Z8X, Car.Z8X, false, dbc); r.link.carOn = false; r.link.mangle = { c, _ -> if (c == "224801") listOf("1EC6AE80037F2231AAAAAAAA") else listOf("NO DATA") }
        r.run(80.0); assertEquals(Phase.SILENT, r.env.status.phase)
        val n = r.link.sent.count(Elm::isHex); assertTrue(n > 0)
        val j = r.env.status.journal()
        assertEquals(1, j.count { it == "1DD01635 224801 → 1EC6AE80037F2231AAAAAAAA" }); assertEquals(1, j.count { it == "1DD01635 224803 → NODATA" })
        val q = Rig(Car.Z8X, Car.Z8X, false, dbc); q.run(10.0); assertTrue(q.env.status.journal().any { it.startsWith("1DD01635 224801 → 1EC6AE8005624801") })
    }
    @Test fun `гибрид Zeekr без своих ответов читаем по стандартному OBD`() {
        for (car in listOf(Car.Z8X, Car.Z9X)) for (tx in listOf("7DF", "18DB33F1")) {
            val r = Rig(car, car, false, dbc); r.link.standard = tx; r.run(40.0)
            assertEquals("$car $tx", Phase.LIVE, r.env.status.phase); assertEquals(71.0, r.num("soc")!!, .3); assertEquals(r.world(car).u, r.num("u")!!, 25.0)
            assertNotNull(r.num("v")); assertNotNull(r.num("p")); assertEquals(listOf<Double?>(8123.4, 94.0), (r.model.state()["od"] as List<*>).map { Math.round((it as Double) * 10) / 10.0 }.let { listOf(it[0], Math.round(it[1]).toDouble()) })
            assertTrue(r.env.status.journal().any { it.startsWith("$tx 0100 → ") && "4100" in it }); assertTrue(r.frames.isNotEmpty())
            r.run(90.0); assertEquals(Phase.LIVE, r.env.status.phase)                                  // стоим включённые: опрос не засыпает
            r.link.carOn = false; r.run(90.0); assertEquals(Phase.SLEEP, r.env.status.phase)
            r.link.standard = null; r.link.carOn = true; r.run(20.0); assertNotNull(r.num("d"))        // после сна свои запросы пробуем снова
        }
        // то же за один сеанс: сон, затем пробуждение по зарядке 12 В и возврат к своим запросам
        val one = Rig(Car.Z8X, Car.Z8X, false, dbc); one.link.standard = "7DF"; val t0 = one.clock.now(); var slept = false; var speed = false
        one.run(180.0) { val t = one.clock.now() - t0; if (t < 40_000 && one.num("v") != null) speed = true; if (one.env.status.phase == Phase.SLEEP) slept = true; one.link.carOn = t !in 40_000..140_000; if (t > 130_000) one.link.standard = null }
        assertTrue(speed && slept); assertEquals(Phase.LIVE, one.env.status.phase); assertNotNull(one.num("d"))
        val own = Rig(Car.Z8X, Car.Z8X, false, dbc); own.run(20.0); own.link.carOn = false; own.link.mangle = { _, _ -> listOf("NO DATA") }; own.run(40.0)
        assertTrue(own.link.sent.none { it.startsWith("01") })                                         // отвечала на свои: стандартный OBD не нужен
        assertNull(PollProfile.load(Car.Z009).standard); assertNull(PollProfile.load(Car.KONA).standard)
    }
    @Test fun `Nammi 06 сразу читаем по стандартному OBD`() {
        val n = PollProfile.load(Car.NAMMI); assertTrue(n.requests.isEmpty()); assertNotNull(n.standard)
        for (tx in listOf("7DF", "18DB33F1")) {
            val r = Rig(Car.NAMMI, Car.NAMMI, false, dbc); r.link.standard = tx; r.run(40.0)
            assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(71.0, r.num("soc")!!, .3); assertEquals(r.world(Car.NAMMI).u, r.num("u")!!, 15.0); assertEquals(14.1, r.num("aux")!!, .01)
            assertNotNull(r.num("v")); assertNotNull(r.num("p")); assertNull(r.num("d")); assertNull(r.num("tmax")); assertTrue(asked(r).all { it.startsWith("01") })
            if (tx == "7DF") { save("nammi-0", r, Car.NAMMI); save("nammi-2", r, Car.NAMMI); save("nammi-3", r, Car.NAMMI) }
            r.link.carOn = false; r.run(90.0); assertEquals(Phase.SLEEP, r.env.status.phase); r.link.carOn = true; r.run(30.0); assertEquals(Phase.LIVE, r.env.status.phase)
        }
        val q = Rig(Car.NAMMI, Car.NAMMI, false, dbc); q.tab = 1; q.run(90.0); assertEquals(true, q.model.state()["charging"]); assertTrue(q.model.counters.dc > .5); assertEquals(0.0, q.model.counters.regen, 1e-9); save("nammi-1", q, Car.NAMMI)
        val m = Rig(Car.NAMMI, Car.NAMMI, false, dbc); m.link.standard = null; m.run(50.0); assertEquals(Phase.SILENT, m.env.status.phase); assertTrue(m.env.status.journal().any { it.startsWith("7DF 0100 → ") })
        val g = CommandGuard(n); g.check("ATSH7DF"); g.check("0100"); refused(g, "04", "0902", "1003", "22F190", "224801", "ATSH7E0", "ATSHD01635")
    }
    @Test fun `стандартный OBD не расширяет права`() {
        val g = CommandGuard(PollProfile.load(Car.Z8X))
        refused(g, "0100", "010D"); g.check("ATSH7DF"); g.check("0100"); g.check("019A")
        refused(g, "03", "04", "0902", "0111", "1003", "224801", "2E4801", "3E00", "0100 04", "ATSH7E0", "ATCRA7E0", "ATCP17")
        g.check("ATSHD01635"); refused(g, "0100"); g.check("224801")
        refused(CommandGuard(PollProfile.load(Car.KONA)), "ATSH7DF", "0100"); refused(CommandGuard(PollProfile.load(Car.Z009)), "ATSH7DF"); refused(CommandGuard(null), "ATSH7DF", "0100")
        assertEquals(setOf("011C"), StandardObd.supported("0100", byteArrayOf(0, 0, 0, 0x10)))
        for (bad in listOf("04", "0902", "22F190")) try { StandardObd(emptyList(), listOf(PollRequest("7DF", "7E8", bad, 0, emptyList()))); fail(bad) } catch (_: IllegalArgumentException) {}
        try { StandardObd(listOf(StandardObd.Route("7E0", listOf("7E8"))), emptyList()); fail() } catch (_: IllegalArgumentException) {}
        val a = PollProfile.load(Car.Z8X).standard!!.requests.first { it.cmd == "019A" }                // 847.5 В, −25 А; без битов поддержки — ничего
        val d = byteArrayOf(6, 0, 0xD3.toByte(), 0xE0.toByte(), 0xFF.toByte(), 0x06)
        assertEquals(listOf(847.5, -25.0), a.signals.map { it.value(d)!! }); assertTrue(a.signals.all { it.value(d.also { x -> x[0] = 0 }) == null })
    }
    @Test fun `Song Plus сам находит знак тока`() {
        for (flip in listOf(false, true)) {
            val r = Rig(Car.SONG, Car.SONG, false, dbc); r.link.flipped = flip; r.run(40.0)
            assertEquals("знак ${r.model.counters.sign}", flip, r.model.counters.sign < 0); assertEquals(r.world(Car.SONG).p, r.num("p")!!, 25.0)
        }
    }
    @Test fun `Song Plus засыпает и просыпается по голосу шины`() {
        val r = Rig(Car.SONG, Car.SONG, false, dbc); val t0 = r.clock.now(); var slept = false
        r.link.mangle = { _, l -> if (r.link.carOn) l else listOf("NO DATA") }
        r.run(150.0) { r.link.carOn = r.clock.now() - t0 !in 10_000..120_000; if (r.env.status.phase == Phase.SLEEP) slept = true }
        assertTrue(r.env.status.phase == Phase.LIVE); assertTrue("не уснул", slept)
    }
    @Test fun `Kona переживает потери, отказы и ожидание`() {
        val r = Rig(Car.KONA, Car.KONA, false, dbc); var i = 0
        r.link.mangle = { _, l -> when (i++ % 5) { 1 -> l.filterIndexed { k, _ -> k != 2 }; 2 -> listOf("NO DATA"); 3 -> listOf("7EC037F2278AAAAAAAA") + l; else -> l } }
        r.run(20.0); assertEquals(Phase.LIVE, r.env.status.phase); assertEquals(r.world(Car.KONA).v, r.num("v")!!, 12.0)
    }
    @Test fun `выключенную Kona перестаём опрашивать и просыпаемся сами`() {
        val r = Rig(Car.KONA, Car.KONA, false, dbc); var asleep = 0; var quiet = -1
        r.link.carOn = false; val t0 = r.clock.now()
        r.run(130.0) { if (r.env.status.phase == Phase.SLEEP) { val n = r.link.sent.count(Elm::isHex); if (quiet < 0) quiet = n; assertEquals(quiet, n); asleep++ }; if (r.clock.now() - t0 > 100_000) r.link.carOn = true }
        assertTrue("не уснул", asleep > 0); assertEquals(Phase.LIVE, r.env.status.phase); assertTrue(r.link.sent.count(Elm::isHex) > quiet)
    }
    @Test fun `переподключение к адаптеру, который остался слушать шину`() {
        for (stn in listOf(true, false)) {
            val r = Rig(Car.TESLA, Car.TESLA, stn, dbc)
            r.link.write("ATMA\r".toByteArray()); r.run(4.0)
            assertEquals(Phase.LIVE, r.env.status.phase); assertEquals("быстрые фильтры", stn, r.env.status.fastFilters); assertNotNull(r.num("v"))
        }
    }
    @Test fun `молчащая шина и старые значения`() {
        val r = Rig(Car.TESLA, null, true, dbc); r.run(6.0); assertEquals(Phase.SILENT, r.env.status.phase); assertNull(r.num("v")); assertNull(r.num("p"))
        val c = FakeClock(); val s = Store(c); s.put("x", 5.0); assertEquals(5.0, s["x"]!!, 0.0); c.t += 31_000; assertNull(s["x"])
    }
    @Test fun `показания остаются без связи и после перезапуска, живые величины гаснут`() {
        val live = setOf("v", "p", "kw", "rp", "rt", "charging", "mode")
        for (car in Car.entries) {
            val r = Rig(car, car, car == Car.TESLA, dbc); r.run(40.0); val before = r.model.state()
            assertNotNull("$car", before["soc"]); assertNotNull("$car", before["u"])
            r.clock.t += 600_000; val after = r.model.state()                          // связь пропала, программа та же
            for ((k, v) in before) if (k !in live && k != "stats" && v != null) assertNotNull("$car $k", after[k])
            assertNull(after["v"]); assertNull(after["p"]); assertNull(after["kw"])
            // новый запуск: через тот же JSON, что лежит в памяти телефона
            @Suppress("UNCHECKED_CAST") val saved = Json.parse(Json.write(r.env.store.remembered())) as Map<String, Double>
            val c = FakeClock(); val e = Env(c, Store(c), Status()); e.store.restore(saved); val k = r.model.counters; val m = Model(car, e, k)
            assertEquals("$car", Json.write(after), Json.write(m.state()))
            val dc = k.dc; val ac = k.ac; val regen = k.regen
            repeat(20) { c.t += 100; m.tick() }; assertTrue(e.store.all().isEmpty()); assertNull(m.power)
            assertEquals(dc, k.dc, 0.0); assertEquals(ac, k.ac, 0.0); assertEquals(regen, k.regen, 0.0)
            // пришло новое число: старое заменено, остальные на месте
            val name = if (car == Car.TESLA) "BattBrickTempMax332" else "cell_tmax"
            if (name in saved) { e.store.put(name, 33.0); assertEquals("$car", 33.0, m.state()["tmax"]); assertEquals(after["max"] as Double, m.state()["max"] as Double, 1e-5); assertTrue(name in e.store.remembered()) }
        }
    }
    @Test fun `заряд Tesla без ёмкости тоже остаётся`() {
        val c = FakeClock(); val s = Store(c); val m = Model(Car.TESLA, Env(c, s, Status()), Counters())
        repeat(200) { c.t += 100; s.put("SOCUI292", 58.0); m.tick() }; assertEquals(58.0, m.state()["soc"])
        c.t += 60_000; m.tick(); assertEquals(58.0, m.state()["soc"])
        val n = Store(c); n.restore(s.remembered()); assertEquals(58.0, Model(Car.TESLA, Env(c, n, Status()), Counters()).state()["soc"])
    }
    @Test fun `пропуск данных не интегрируется`() {
        val c = FakeClock(); val e = Env(c, Store(c), Status()); val m = Model(Car.KONA, e, Counters())
        fun put() { e.store.put("pack_voltage", 360.0, 60_000); e.store.put("pack_current", -100.0, 60_000) }
        put(); m.tick(); repeat(10) { c.t += 1000; put(); m.tick() }
        assertEquals(36.0 * 10 / 3600, m.counters.regen, 1e-9); c.t += 20_000; m.tick(); assertEquals(36.0 * 10 / 3600, m.counters.regen, 1e-9)
    }
    @Test fun `лог читается обратно и даёт те же значения`() {
        val c = FakeClock(); val b = ByteArrayOutputStream(); val log = FrameLog(b, c, 1_700_000_000_000); val w = Rig(Car.TESLA, Car.TESLA, true, dbc); w.run(3.0)
        for (f in w.frames) log.add(CanFrame(f.id, f.data, c.t++)); log.marker(1); log.close()
        val back = FrameLog.read(GZIPInputStream(ByteArrayInputStream(b.toByteArray())).reader().readText()).toList()
        assertEquals(w.frames.size, back.size); for ((x, y) in w.frames zip back) { assertEquals(x.id, y.id); assertArrayEquals(x.data, y.data) }
    }
    @Test fun `JSON туда и обратно`() {
        val t = """{"a":[1,-2.5,null,true],"b":{"c":"кав\"ычка\n"}}"""; assertEquals(Json.parse(t), Json.parse(Json.write(Json.parse(t))))
        for (bad in listOf("{", "[1,", "{\"a\"}", "tru", "1 2", "")) try { Json.parse(bad); fail(bad) } catch (_: Json.Error) {}
    }
}
