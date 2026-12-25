package carboncan.core

/** id совпадает с тем, что знают скины. Tesla слушаем, остальные машины опрашиваем по профилю. */
enum class Car(val id: String, val profile: String?) {
    TESLA("tesla", null), KONA("kona", "hyundai-kona-64.json"), ID4("id4", "vw-id4.json"), SONG("song", "byd-song-plus.json"),
    TANG("tang", "byd-tang.json"), N7("n7", "byd-denza-n7.json"), FORD("ford", "ford-explorer-ev.json"),
    Z009("z009", "zeekr-009.json"), Z8X("z8x", "zeekr-8x.json"), Z9X("z9x", "zeekr-9x.json"),
    NAMMI("nammi", "dongfeng-nammi-06.json");
    /** Song Plus, Tang и Denza N7: одни и те же запросы и голоса шины. */
    val byd get() = this == SONG || this == TANG || this == N7
    /** Zeekr и Nammi: признака зарядки не знаем, судим по току; масштаб напряжения тоже проверяем. */
    val blind get() = this == Z009 || this == Z8X || this == Z9X || this == NAMMI
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: TESLA }
}

class PollSignal(
    val id: String, val byte: Int, val len: Int, val scale: Double, val offset: Double, val signed: Boolean,
    val bit: Int?, val littleEndian: Boolean, private val whenByte: Int?, private val whenValue: Int, private val needByte: Int? = null, private val needBit: Int = 0,
) {
    fun value(p: ByteArray): Double? {
        if (byte + len > p.size) return null
        if (whenByte != null && (whenByte >= p.size || (p[whenByte].toInt() and 0xFF) != whenValue)) return null
        if (needByte != null && (p[needByte].toInt() shr needBit) and 1 == 0) return null       // блок сам сказал, что значения нет
        if (bit != null) return ((p[byte].toInt() shr bit) and 1).toDouble()
        var v = 0L
        for (i in 0 until len) v = (v shl 8) or (p[byte + if (littleEndian) len - 1 - i else i].toLong() and 0xFF)
        if (signed && (v shr (len * 8 - 1)) and 1L == 1L) v -= 1L shl (len * 8)
        return v * scale + offset
    }
    fun store(p: ByteArray, value: Double) {
        if (whenByte != null) p[whenByte] = whenValue.toByte()
        if (needByte != null) p[needByte] = (p[needByte].toInt() or (1 shl needBit)).toByte()
        if (bit != null) { if (value != 0.0) p[byte] = (p[byte].toInt() or (1 shl bit)).toByte(); return }
        val v = Math.round((value - offset) / scale)
        for (i in 0 until len) p[byte + if (littleEndian) i else len - 1 - i] = (v shr (8 * i)).toByte()
    }
}

class PollRequest(val tx: String, val rx: String, val cmd: String, val every: Long, val signals: List<PollSignal>) {
    /** 29-битный адрес, как у VW и Zeekr. */
    val wide get() = tx.length == 8
    /** Данные после эха сервиса и номера; null — ответ не на этот запрос. */
    fun payload(answer: ByteArray): ByteArray? {
        val head = ByteArray(cmd.length / 2) { cmd.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        head[0] = (head[0] + 0x40).toByte()
        if (answer.size < head.size || head.indices.any { answer[it] != head[it] }) return null
        return answer.copyOfRange(head.size, answer.size)
    }
    val size get() = signals.maxOf { it.byte + it.len }
}

/**
 * Стандартный OBD, режим 01: запасной путь для машин, не ответивших на свои запросы. Только чтение текущих значений.
 * Запрос общий для всех блоков, поэтому слушаем ответы по одному блоку. Адреса сюда из файла не расширить.
 */
class StandardObd(val routes: List<Route>, val requests: List<PollRequest>) {
    class Route(val tx: String, val rx: List<String>) { val wide get() = tx.length == 8 }
    init {
        require(routes.all { r -> r.tx == "7DF" && r.rx.all(Regex("7E[89A-F]")::matches) || r.tx == "18DB33F1" && r.rx.all(Regex("18DAF1[0-9A-F]{2}")::matches) }) { "недопустимый адрес OBD" }
        require(requests.all { Regex("01[0-9A-F]{2}").matches(it.cmd) }) { "запрещённый запрос OBD" }
    }
    /** Всё, что вообще можно спросить: списки поддержки и пункты профиля. */
    val commands = MAPS.toSet() + requests.map { it.cmd }
    companion object {
        const val PRIORITY = "18"
        /** Каждый ответ — 32 бита «поддерживаю»; последний бит говорит, есть ли следующий список. */
        val MAPS = listOf("0100", "0120", "0140", "0160", "0180", "01A0")
        fun supported(cmd: String, p: ByteArray): Set<String> {
            val from = cmd.drop(2).toInt(16)
            return (0 until minOf(32, p.size * 8)).filter { (p[it / 8].toInt() shr (7 - it % 8)) and 1 == 1 }.map { "01%02X".format(from + it + 1) }.toSet()
        }
    }
}

/** Сообщение, которое машина шлёт сама: его только слушаем. */
class Heard(val id: String, val every: Long, val signals: List<PollSignal>)

class PollProfile(val requests: List<PollRequest>, val heard: List<Heard> = emptyList(), val broadcast: Boolean = false, val alive: List<Pair<String, Double>> = emptyList(), val standard: StandardObd? = null) {
    val wide = requests.any { it.wide }
    /** Старший байт длинного адреса, его адаптеру задают отдельно: 17 у VW, 1D у Zeekr. */
    val priority = requests.firstOrNull { it.wide }?.tx?.take(2)
    init {
        // Файл профиля не может расширить права: только чтение 21/22 и только диагностические адреса.
        for (r in requests) {
            require(Regex("22[0-9A-F]{4}|21[0-9A-F]{2}").matches(r.cmd)) { "запрещённый запрос ${r.cmd}" }
            require(Regex("7[0-9A-F]{2}").matches(r.tx) && Regex("7[0-9A-F]{2}").matches(r.rx) || Regex("17FC00[0-9A-F]{2}").matches(r.tx) && Regex("17FE00[0-9A-F]{2}").matches(r.rx) || r.tx == "1DD01635" && r.rx == "1EC6AE80") { "недопустимый адрес ${r.tx}" }
        }
        require(requests.all { it.wide == wide && (!wide || it.tx.take(2) == priority) }) { "в профиле смешаны разные виды адресов" }
        require(heard.all { Regex("[0-7][0-9A-F]{2}").matches(it.id) }) { "недопустимый адрес прослушивания" }
    }

    @Suppress("UNCHECKED_CAST")
    companion object {
        fun parse(text: String): PollProfile {
            val root = Json.parse(text) as Map<String, Any?>
            fun signals(r: Map<String, Any?>) = (r["signals"] as List<Map<String, Any?>>).map { s ->
                fun n(k: String) = s[k] as Double
                val w = s["when"] as List<Double>?; val need = s["need"] as List<Double>?
                PollSignal(s["id"] as String, n("byte").toInt(), n("len").toInt(), n("scale"), n("offset"), s["signed"] == true, (s["bit"] as Double?)?.toInt(), s["littleEndian"] == true, w?.get(0)?.toInt(), w?.get(1)?.toInt() ?: 0, need?.get(0)?.toInt(), need?.get(1)?.toInt() ?: 0)
            }
            fun list(k: String) = root[k] as List<Map<String, Any?>>? ?: emptyList()
            return PollProfile(
                list("requests").map { PollRequest(it["tx"] as String, it["rx"] as String, it["cmd"] as String, (it["every"] as Double).toLong(), signals(it)) },
                list("listen").map { Heard(it["id"] as String, (it["every"] as Double).toLong(), signals(it)) },
                root["broadcast"] == true, (root["alive"] as List<List<Any?>>? ?: emptyList()).map { it[0] as String to it[1] as Double },
                (root["fallback"] as String?)?.let { f ->
                    val o = Json.parse(resource(f).toString(Charsets.UTF_8)) as Map<String, Any?>
                    StandardObd((o["routes"] as List<Map<String, Any?>>).map { StandardObd.Route(it["tx"] as String, it["rx"] as List<String>) },
                        (o["requests"] as List<Map<String, Any?>>).map { PollRequest("7DF", "7E8", it["cmd"] as String, (it["every"] as Double).toLong(), signals(it)) })
                },
            )
        }
        fun load(car: Car) = parse(resource(car.profile!!).toString(Charsets.UTF_8))
    }
}

/** Сборка длинных ответов: строки вида 7EC103E620101… или 17FE007B0462028C87… */
object IsoTp {
    fun assemble(lines: List<String>, rx: String): ByteArray? {
        val n = rx.length
        val fr = lines.filter { it.startsWith(rx) && it.length >= n + 2 && (it.length - n) % 2 == 0 && Elm.isHex(it) }.map { l -> ByteArray((l.length - n) / 2) { l.substring(n + it * 2, n + 2 + it * 2).toInt(16).toByte() } }
        var total = -1; var next = 1
        var out = ByteArray(0)
        for (f in fr) {
            val pci = f[0].toInt() and 0xFF
            when (pci shr 4) {
                0 -> { val k = pci and 15; if (total < 0 && k in 1 until f.size) return f.copyOfRange(1, 1 + k) }
                1 -> { if (total >= 0 || f.size < 8) return null; total = ((pci and 15) shl 8) or (f[1].toInt() and 0xFF); out = f.copyOfRange(2, f.size) }
                2 -> {
                    if (total < 0 || (pci and 15) != next) return null       // потерян или лишний кадр
                    next = (next + 1) and 15
                    out += f.copyOfRange(1, f.size)
                    if (out.size >= total) return out.copyOf(total)
                }
            }
        }
        return null
    }
}
