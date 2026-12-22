package carboncan.core

import java.io.IOException

interface Clock { fun now(): Long; fun sleep(ms: Long) }
object SystemClock : Clock {
    override fun now() = System.nanoTime() / 1_000_000
    override fun sleep(ms: Long) { if (ms > 0) Thread.sleep(ms) }
}

/** Канал до адаптера. read возвращает 0 по таймауту; обрыв — IOException. */
interface Link { fun write(b: ByteArray); fun read(buf: ByteArray, timeoutMs: Long): Int }

class ForbiddenCommand(cmd: String) : Exception("команда запрещена: $cmd")

/**
 * Единственный путь к адаптеру. Пропускает только белый список.
 * Tesla: данные в шину не уходят вообще. Остальные: только пары «адрес + чтение» из профиля машины.
 */
class CommandGuard(private val profile: PollProfile?) {
    private var tx: String? = null
    private val wide = profile?.wide == true
    private val own: Set<String> = if (profile == null) emptySet() else buildSet {
        addAll(listOf("ATMA", "ATCAF1", "ATCFC1", "ATAT1", "ATST64"))
        for (id in TESLA_PROBE) add("ATCRA%03X".format(id))                    // только приём: проверка, не Tesla ли это
        for (h in profile.heard) add("ATCRA${h.id}")
        for (r in profile.requests) add("ATCRA${r.rx}")
        if (wide) { addAll(listOf("ATSP7", "ATCP${profile.priority}", "ATFCSD300000", "ATFCSM1")); for (r in profile.requests) add("ATFCSH${r.tx}") }
        profile.standard?.let { o ->
            for (r in o.routes) for (x in r.rx) add("ATCRA$x")
            addAll(listOf("ATSP7", "ATCP${StandardObd.PRIORITY}", "ATFCSM0"))
        }
    }

    fun check(cmd: String) {
        if (cmd in COMMON || cmd in own) return
        if (profile == null) { if (TESLA.matches(cmd)) return; throw ForbiddenCommand(cmd) }
        if (cmd.startsWith("ATSH")) {
            tx = (profile.requests.map { it.tx } + profile.standard?.routes.orEmpty().map { it.tx }).firstOrNull { it.takeLast(6) == cmd.drop(4) } ?: throw ForbiddenCommand(cmd)
            return
        }
        if (profile.requests.any { it.tx == tx && it.cmd == cmd }) return
        profile.standard?.let { o -> if (o.routes.any { it.tx == tx } && cmd in o.commands) return }
        throw ForbiddenCommand(cmd)
    }

    companion object {
        val TESLA_PROBE = listOf(0x132, 0x257, 0x292)
        private val COMMON = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATI", "AT@1", "STI", "STDI", "ATRV", "ATSP6", "ATCAF0", "ATCSM1", "ATAL")
        private val TESLA = Regex("ATMA|STM|STCMM0|STFCP|(STFAP|STFPA)[0-7][0-9A-F]{2},7FF|ATCRA[0-7][0-9A-F]{2}|ATC[FM][0-7][0-9A-F]{2}")
    }
}

/** Строковый обмен с ELM327/STN поверх Link. */
class Elm(private val link: Link, private val clock: Clock, private val guard: CommandGuard, private val journal: (String) -> Unit = {}) {
    private val buf = ByteArray(1024)
    private val line = StringBuilder()
    private val ready = ArrayDeque<String>()
    var garbage = 0; private set

    /** Следующая строка; ">" — приглашение; null — таймаут. Строки собираются через границы пакетов. */
    fun nextLine(timeoutMs: Long): String? {
        val end = clock.now() + timeoutMs
        while (ready.isEmpty()) {
            val left = end - clock.now()
            if (left <= 0) return null
            val n = link.read(buf, left)
            if (n < 0) throw IOException("связь с адаптером потеряна")
            for (i in 0 until n) when (val c = (buf[i].toInt() and 0xFF).toChar()) {
                '\r', '\n' -> flush()
                '>' -> { flush(); ready += ">" }
                ' ', '\u0000' -> {}
                in '!'..'~' -> if (line.length < 256) line.append(c) else { line.clear(); garbage++ }
                else -> garbage++
            }
        }
        return ready.removeFirst()
    }
    private fun flush() { if (line.isNotEmpty()) { ready += line.toString(); line.clear() } }

    fun send(cmd: String) { guard.check(cmd); link.write((cmd + "\r").toByteArray(Charsets.US_ASCII)) }

    /** Ответ до приглашения; null — адаптер не ответил вовремя. */
    fun command(cmd: String, timeoutMs: Long = 1500): List<String>? {
        val r = once(cmd, timeoutMs)
        return if (r != null && "STOPPED" in r) once(cmd, timeoutMs) else r      // команда ушла на остановку прослушивания
    }
    private fun once(cmd: String, timeoutMs: Long): List<String>? {
        send(cmd)
        val r = ArrayList<String>()
        val end = clock.now() + timeoutMs
        while (true) {
            val l = nextLine(end - clock.now()) ?: run { if (!isHex(cmd)) journal("$cmd → нет ответа"); return null }
            if (l == ">") break
            if (l != cmd) r += l
        }
        if (!isHex(cmd)) journal("$cmd → ${r.joinToString(" | ").ifEmpty { "пусто" }}")
        return r
    }
    fun ok(cmd: String) = command(cmd)?.any { it.endsWith("OK") } == true

    /** Прерывает мониторинг пробелом и ждёт приглашение. Одиночный CR нельзя: в покое он повторяет прошлую команду. */
    fun stopMonitor(): Boolean {
        link.write(byteArrayOf(' '.code.toByte()))
        val end = clock.now() + 1000
        while (true) { if ((nextLine(end - clock.now()) ?: return false) == ">") return true }
    }

    /** Адаптер мог остаться в любом состоянии: прерываем его и дожидаемся тишины. */
    fun settle() {
        send("ATI")
        val end = clock.now() + 2000
        while (clock.now() < end) nextLine(300) ?: return
    }

    companion object {
        fun isHex(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' || it in 'A'..'F' }
        /** Кадр с 29-битным адресом: 8 знаков адреса и до 8 байт. */
        fun wideFrame(s: String, t: Long): CanFrame? {
            if (s.length !in 10..24 || s.length % 2 != 0 || !isHex(s) || s[0] > '1') return null
            return CanFrame(s.substring(0, 8).toInt(16), ByteArray((s.length - 8) / 2) { s.substring(8 + it * 2, 10 + it * 2).toInt(16).toByte() }, t)
        }
        /** Кадр мониторинга: 3 знака адреса и до 8 байт. */
        fun frame(s: String, t: Long): CanFrame? {
            if (s.length !in 5..19 || s.length % 2 == 0 || !isHex(s) || s[0] > '7') return null
            return CanFrame(s.substring(0, 3).toInt(16), ByteArray((s.length - 3) / 2) { s.substring(3 + it * 2, 5 + it * 2).toInt(16).toByte() }, t)
        }
    }
}
