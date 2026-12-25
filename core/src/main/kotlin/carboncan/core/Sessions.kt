package carboncan.core

/** Что показать владельцу о связи. */
enum class Phase(val text: String) {
    IDLE("Не подключено"), CONNECTING("Подключаюсь к адаптеру"), INIT("Настраиваю адаптер"), LIVE("Связь есть"),
    SILENT("Машина молчит. Проверьте кабель, зажигание и выбор машины"), SLEEP("Машина выключена, опрос остановлен"),
    WRONG_CAR("В шине данные Tesla. Переключитесь на Tesla, запросы не отправлены"),
    WEAK("Адаптер не умеет длинные адреса, для этой машины нужен другой"), UNSAFE("Адаптер не подтвердил молчаливый режим, слушать Tesla им нельзя"), LOST("Связь с адаптером потеряна"),
}
class SessionEnd(val phase: Phase) : Exception(phase.text)

class Status {
    @Volatile var phase = Phase.IDLE
    @Volatile var adapter = ""
    @Volatile var voltage: Double? = null
    @Volatile var rate = 0
    @Volatile var lossPercent: Double? = null
    @Volatile var overflows = 0
    @Volatile var fastFilters = false
    private val lines = ArrayDeque<String>()
    fun journal(s: String) = synchronized(lines) { lines += s; while (lines.size > 120) lines.removeFirst() }
    /** Первые кадры спорных сообщений Tesla и первые ответы на каждый запрос у остальных: по ним видно, что машина ответила на самом деле. */
    private val samples = LinkedHashMap<String, String>()
    fun sample(key: String, text: String) = synchronized(lines) { if (samples.size < 80) samples.putIfAbsent(key, text) }
    fun journal(): List<String> = synchronized(lines) { lines + samples.values }
}

class Env(val clock: Clock, val store: Store, val status: Status, val onFrame: (CanFrame) -> Unit = {}) {
    @Volatile var tab = 0
    @Volatile var wake = false
    val ids = java.util.concurrent.ConcurrentHashMap<Int, Int>()
}

abstract class Session(protected val link: Link, protected val env: Env, guard: CommandGuard) {
    protected val clock = env.clock
    protected val elm = Elm(link, clock, guard, env.status::journal)
    private var second = 0L; private var count = 0

    protected fun counted() {
        val now = clock.now()
        if (now - second >= 1000) { env.status.rate = if (second == 0L) 0 else (count * 1000 / (now - second)).toInt(); second = now; count = 0 }
        count++
    }
    protected fun seen(f: CanFrame) { counted(); env.ids.merge(f.id, 1, Int::plus); env.onFrame(f) }

    protected fun reset() {
        env.status.phase = Phase.INIT
        elm.settle()
        elm.command("ATZ", 4000) ?: elm.command("ATZ", 4000) ?: throw SessionEnd(Phase.LOST)
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH1")) elm.command(c) ?: throw SessionEnd(Phase.LOST)
        env.status.adapter = elm.command("ATI")?.lastOrNull().orEmpty()
        voltage()
        elm.command("ATSP6")
        elm.command("ATCAF0")
    }
    protected fun voltage(): Double? = elm.command("ATRV")?.firstNotNullOfOrNull { Regex("""(\d+\.\d+)V""").find(it)?.groupValues?.get(1)?.toDouble() }.also { env.status.voltage = it }
    abstract fun run(stop: () -> Boolean)
}

/** Tesla: только слушаем. */
class TeslaSession(link: Link, env: Env, private val dbc: Dbc) : Session(link, env, CommandGuard(null)) {
    private var lastFrame = 0L
    private val decoder = TeslaDecoder(dbc)
    private var counter = -1; private var lost = 0; private var got = 0

    override fun run(stop: () -> Boolean) {
        reset()
        val silentA = elm.ok("ATCSM1"); val silentB = elm.ok("STCMM0")
        if (!silentA && !silentB) throw SessionEnd(Phase.UNSAFE)
        val stn = elm.command("STI")?.let { l -> l.isNotEmpty() && l.none { it == "?" } } == true
        lastFrame = clock.now()
        if (!(stn && fast(stop))) if (!stop()) slow(stop)
    }

    /** Аппаратные фильтры STN. false — адаптер их не умеет. */
    private fun fast(stop: () -> Boolean): Boolean {
        while (!stop()) {
            val tab = env.tab
            if (!elm.ok("STFCP")) return false
            for ((i, id) in idsFor(tab).withIndex()) { val h = "%03X,7FF".format(id); if (!elm.ok("STFAP$h") && !elm.ok("STFPA$h")) { if (i < 4) return false; break } }   // у адаптера кончились фильтры: главное уже есть
            env.status.fastFilters = true
            counter = -1
            elm.send("STM")
            if (listen(Long.MAX_VALUE, false) { stop() || env.tab != tab }) elm.stopMonitor()
        }
        return true
    }

    /** Простой ELM327: по одному адресу за раз, важные — чаще. */
    private fun slow(stop: () -> Boolean) {
        env.status.fastFilters = false
        var turn = 0
        while (!stop()) {
            val tab = env.tab
            val ids = idsFor(tab)
            // Страница с CAC бывает раз в полминуты, по одному адресу её не поймать: на «Статистике» слушаем редкие сообщения вместе.
            val group = tab == 2 && elm.ok("ATCF312") && elm.ok("ATCM71B")
            if (group) { elm.send("ATMA"); if (listen(2500, false) { stop() || env.tab != tab }) elm.stopMonitor() }
            val rest = ids.drop(FAST).filter { if (tab == 2) !group || it and 0x71B != 0x312 else it != 0x3B2 && it != 0x3B6 }
            for (id in ids.take(FAST) + rest[turn++ % rest.size]) {
                if (stop()) return
                if (!elm.ok("ATCRA%03X".format(id))) continue
                elm.send("ATMA")
                // Медленные сообщения чередуют содержимое, поэтому слушаем их дольше одного кадра.
                val quick = id in ids.take(FAST); val began = clock.now()
                // Без ёмкости и буфера не посчитать заряд: в первый раз ждём обе страницы.
                val need = id == 0x352 && (env.store["BMS_nominalFullPackEnergy"] == null || env.store["BMS_energyBuffer"] == null)
                val done = { if (need) env.store["BMS_nominalFullPackEnergy"] != null && env.store["BMS_energyBuffer"] != null else if (id == 0x315) (env.store.age("RearTempStator315") ?: Long.MAX_VALUE) < clock.now() - began   // температура бывает не на каждой странице
                    else !quick && lastFrame > began && clock.now() - began > 250 }
                if (listen(if (quick) 120 else if (need) 2500 else 600, quick) { stop() || done() }) elm.stopMonitor()
            }
        }
    }

    /** true — мониторинг ещё идёт и его надо остановить. */
    private fun listen(ms: Long, single: Boolean, done: () -> Boolean): Boolean {
        val end = if (ms == Long.MAX_VALUE) ms else clock.now() + ms
        while (clock.now() < end && !done()) {
            val l = elm.nextLine(minOf(150, end - clock.now()))
            if (l == ">") return false
            if (l == "BUFFERFULL") { env.status.overflows++; continue }
            val f = l?.let { Elm.frame(it, clock.now()) }
            if (f == null) { if (clock.now() - lastFrame > 3000) { env.status.phase = Phase.SILENT; env.status.rate = 0 }; continue }
            lastFrame = clock.now(); env.status.phase = Phase.LIVE
            take(f, !single)
            if (single) return true
        }
        return true
    }

    private fun take(f: CanFrame, countLoss: Boolean) {
        seen(f)
        val v = decoder.decode(f); val ttl = TeslaDecoder.ttl(f.id)
        if (f.id in ODD && f.data.isNotEmpty()) env.status.sample("${f.id}/${if (f.id == 0x212 || f.id == 0x2B4) 0 else f.data[0].toInt() and (if (f.id == 0x315) 7 else 63)}", "%03X#".format(f.id) + f.data.joinToString("") { "%02X".format(it) })
        for ((k, x) in v) env.store.put(k, x, ttl)
        if (countLoss && f.id == 0x257) {
            val c = v["DI_speedCounter"]?.toInt() ?: return
            if (counter >= 0) { lost += (c - counter - 1) and 15; got++ }
            counter = c
            if (got >= 100) { env.status.lossPercent = 100.0 * lost / (lost + got); lost = 0; got = 0 }
        }
    }

    companion object {
        private const val FAST = 2
        private val ODD = setOf(0x352, 0x3B2, 0x3B6, 0x212, 0x2B4, 0x392, 0x315)
        // Ёмкость нужна для заряда на всех вкладках, а пробег и CAC так редки, что ждать их начинаем сразу.
        private val COMMON = listOf(0x132, 0x257, 0x292, 0x332, 0x352, 0x3B2, 0x3B6)
        fun idsFor(tab: Int) = COMMON + when (tab) {
            1 -> listOf(0x264, 0x214, 0x315, 0x395, 0x2E1, 0x201)
            2 -> listOf(0x3D2, 0x3F2, 0x212, 0x2B4, 0x2E1, 0x392)
            3 -> listOf(0x252, 0x266, 0x108, 0x315, 0x395)
            else -> listOf(0x252, 0x266, 0x315, 0x395)
        }
    }
}

/** Машина с профилем: спрашиваем только то, что в нём записано. */
class PollSession(link: Link, env: Env, private val profile: PollProfile, private val dbc: Dbc) : Session(link, env, CommandGuard(profile)) {
    private class Slot(val r: PollRequest) { var due = 0L; var fails = 0 }
    private val own = profile.requests.map(::Slot)
    private var slots = own               // или стандартный OBD, если на свои запросы машина не ответила
    private val ears = profile.heard.associateWith { 0L }.toMutableMap()
    private var header = ""
    private var met = false               // машина ответила хотя бы раз за сеанс
    private var metOwn = false

    override fun run(stop: () -> Boolean) {
        reset()
        elm.command("ATCSM1")
        if (teslaOnBus(stop)) throw SessionEnd(Phase.WRONG_CAR)
        slots = own
        if (!ownBus()) throw SessionEnd(Phase.WEAK)
        for (c in listOf("ATCAF1", "ATCFC1", "ATAT1", "ATST64")) elm.command(c)
        var alive = clock.now()           // когда машина последний раз была включена или заряжалась
        var seekAt = 0L
        while (!stop()) {
            var answered = false
            val fast = slots.filter { it.r.every == 0L }.ifEmpty { slots.take(1) }; val rest = slots - fast.toSet()
            for (s in fast) if (!stop() && ask(s)) answered = true
            val now = clock.now()
            if (answered) env.status.phase = Phase.LIVE else if (fast.all { it.fails >= 3 }) env.status.phase = Phase.SILENT
            if (answered) {
                rest.filter { it.due <= now }.minByOrNull { it.due }?.let(::ask)
                for (h in profile.heard.filter { it.every == 0L }) hear(h, 60)
                profile.heard.filter { it.every > 0 && ears[it]!! <= now }.minByOrNull { ears[it]!! }?.let { hear(it, 250) }
            } else {
                if (profile.standard != null && !metOwn && slots === own && fast.all { it.fails >= 3 } && now >= seekAt && !stop()) { seek(profile.standard, stop); seekAt = clock.now() + 20_000 }
                clock.sleep(300)
            }
            if (profile.alive.any { (k, v) -> env.store[k] == v } || Math.abs(env.store["pack_current"] ?: 0.0) > 3) alive = clock.now()
            if (clock.now() - alive > 60_000) {
                // У стандартного OBD нет признака «включена»: судим по зарядке 12 В. После сна снова пробуем свои запросы.
                if (slots === own || !answered || (voltage() ?: 0.0) < 13.2) { sleep(stop); if (slots !== own && !stop()) { slots = own; for (s in own) { s.fails = 0; s.due = 0 }; ownBus(); seekAt = 0 } }
                alive = clock.now()
            }
        }
    }

    private fun ownBus(): Boolean { header = ""; return !profile.wide || elm.ok("ATSP7") && elm.ok("ATCP${profile.priority}") }

    /** Ищем блоки, которые отвечают по стандарту, и берём у них только то, что они сами объявили. Нечего взять — возвращаемся к своим запросам. */
    private fun seek(o: StandardObd, stop: () -> Boolean) {
        for (route in o.routes) {
            header = ""
            if (!(if (route.wide) elm.ok("ATSP7") && elm.ok("ATCP${StandardObd.PRIORITY}") else elm.ok("ATSP6"))) continue
            elm.command("ATFCSM0")                                            // кому подтверждать длинный ответ, адаптер решает сам
            val found = LinkedHashMap<String, Slot>()
            for (rx in route.rx) {
                val has = HashSet<String>()
                for (m in StandardObd.MAPS) {
                    if (stop()) return
                    if (m != "0100" && m !in has) break
                    has += StandardObd.supported(m, exchange(PollRequest(route.tx, rx, m, 0, emptyList()))?.first ?: break)
                }
                for (r in o.requests) if (r.cmd in has) found.putIfAbsent(r.cmd, Slot(PollRequest(route.tx, rx, r.cmd, r.every, r.signals)))
            }
            if (found.isNotEmpty()) { slots = o.requests.mapNotNull { found[it.cmd] }; return }
        }
        ownBus()
    }

    /**
     * До первого запроса 2 секунды только слушаем. Если в шине тихо, это не Tesla.
     * Если шумно, проверяем прицельно: у Tesla должны быть три её сообщения с разумными числами.
     * Одного шума мало: BYD тоже вещает сам.
     */
    private fun teslaOnBus(stop: () -> Boolean): Boolean {
        if (monitor(2000) { stop() || it != null } == null) return false
        return CommandGuard.TESLA_PROBE.all { id ->
            elm.ok("ATCRA%03X".format(id)) && monitor(500) { f -> f != null && looksTesla(f) }?.let(::looksTesla) == true
        }
    }
    private fun looksTesla(f: CanFrame): Boolean {
        val v = dbc.decode(f)
        return when (f.id) {
            0x132 -> v["BattVoltage132"]?.let { it in 200.0..450.0 } == true && f.data.size == 8
            0x257 -> v["DI_vehicleSpeed"]?.let { it in -5.0..270.0 } == true && f.data.size == 8
            0x292 -> f.data.size == 8 && listOf("SOCUI292", "SOCmin292", "SOCave292", "SOCmax292").all { k -> v[k]?.let { it in 0.0..100.0 } == true } && v["SOCmax292"]!! - v["SOCmin292"]!! in -.5..15.0
            else -> false
        }
    }

    /** Слушает, пока done не скажет «хватит». Возвращает последний кадр. */
    private fun monitor(ms: Long, done: (CanFrame?) -> Boolean): CanFrame? {
        val end = clock.now() + ms
        var last: CanFrame? = null; var open = true
        elm.send("ATMA")
        while (clock.now() < end) {
            val l = elm.nextLine(minOf(150, end - clock.now()))
            if (l == null) { if (done(null)) break; continue }
            if (l == ">") { open = false; if (clock.now() >= end) break; elm.send("ATMA"); open = true; continue }
            val f = Elm.frame(l, clock.now()) ?: continue
            last = f
            if (done(f)) break
        }
        if (open) elm.stopMonitor()
        return last
    }

    private fun hear(h: Heard, ms: Long) {
        ears[h] = clock.now() + h.every
        header = ""
        elm.command("ATCAF0")                                                // чужие кадры нужны без разбора
        listenFor(h, ms)
        elm.command("ATCAF1")
    }
    private fun listenFor(h: Heard, ms: Long) {
        if (!elm.ok("ATCRA${h.id}")) return
        val id = h.id.toInt(16)
        // Сообщение может чередовать содержимое: ждём то, в котором есть нужное значение.
        monitor(ms) { f ->
            if (f == null || f.id != id) false
            else { seen(f); h.signals.count { s -> s.value(f.data)?.let { env.store.put(s.id, it, maxOf(3000L, h.every * 5 / 2)) } != null } > 0 }
        }
    }

    private fun ask(s: Slot): Boolean {
        val r = s.r
        val (p, lines) = exchange(r) ?: return fail(s)
        met = true; if (slots === own) metOwn = true
        for (l in lines) (if (r.wide) Elm.wideFrame(l, clock.now()) else Elm.frame(l, clock.now()))?.let(::seen)
        s.fails = 0; s.due = clock.now() + r.every
        val ttl = maxOf(3000L, r.every * 5 / 2)
        for (x in r.signals) x.value(p)?.let { env.store.put(x.id, it, ttl) }
        return true
    }
    /** Один запрос: данные ответа и его строки; null — ответа нет или он не на этот запрос. */
    private fun exchange(r: PollRequest): Pair<ByteArray, List<String>>? {
        if (header != r.tx + r.rx) {
            if (!elm.ok("ATSH${r.tx.takeLast(6)}") || !elm.ok("ATCRA${r.rx}")) { header = ""; return null }
            if (r.wide && !r.cmd.startsWith("01")) for (c in listOf("ATFCSH${r.tx}", "ATFCSD300000", "ATFCSM1")) if (!elm.ok(c)) break     // без этого не придут только длинные ответы
            header = r.tx + r.rx
        }
        val wait = "${r.rx}037F${r.cmd.take(2)}78"                          // «подождите», настоящий ответ следом
        val lines = elm.command(r.cmd, 2500)?.filter { !it.startsWith(wait) }
        val p = lines?.let { IsoTp.assemble(it, r.rx) }?.let(r::payload)
        // Один удачный и один неудачный ответ на запрос: отказ блока (7F) и NO DATA — разные причины.
        env.status.sample("${r.tx} ${r.rx} ${r.cmd} ${p != null}", "${r.tx} ${r.cmd} → ${lines?.joinToString(" | ")?.ifEmpty { "пусто" } ?: "нет ответа"}")
        return p?.let { it to lines }
    }
    private fun fail(s: Slot): Boolean { s.fails++; s.due = clock.now() + if (s.fails >= 3) 60_000 else maxOf(s.r.every, 1000); return false }

    /** Машина выключена: блоки не трогаем. Ждём зарядки 12 В, а если машина вещает сама — её голоса. */
    private fun sleep(stop: () -> Boolean) {
        // Не ответившая ни разу машина не обязательно выключена: ей могли не подойти запросы или адаптер.
        env.status.phase = if (met) Phase.SLEEP else Phase.SILENT; env.status.rate = 0; env.wake = false
        while (!stop() && !env.wake) {
            if (profile.broadcast) {
                val h = profile.heard.first()
                if (elm.ok("ATCRA${h.id}") && monitor(400) { stop() || it != null } != null) { header = ""; return }
            } else if ((voltage() ?: 0.0) >= 13.2) return
            for (i in 0 until 25) { if (stop() || env.wake) return; clock.sleep(200) }
        }
    }
}
