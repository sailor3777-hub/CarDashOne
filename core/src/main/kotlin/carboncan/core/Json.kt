package carboncan.core

/** Маленький JSON без зависимостей: объекты — Map, массивы — List, числа — Double. */
object Json {
    class Error(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.space()
        if (p.i != text.length) throw Error("лишние данные в позиции ${p.i}")
        return v
    }

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(b: StringBuilder, v: Any?) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(v)
            is Number -> {
                val d = v.toDouble()
                if (d.isNaN() || d.isInfinite()) b.append("null")
                else if (d == Math.rint(d) && Math.abs(d) < 1e15) b.append(d.toLong())
                else b.append(Math.round(d * 1e6) / 1e6)
            }
            is Map<*, *> -> {
                b.append('{')
                var first = true
                for ((k, x) in v) { if (!first) b.append(','); first = false; quote(b, k.toString()); b.append(':'); put(b, x) }
                b.append('}')
            }
            is Iterable<*> -> {
                b.append('[')
                var first = true
                for (x in v) { if (!first) b.append(','); first = false; put(b, x) }
                b.append(']')
            }
            else -> quote(b, v.toString())
        }
    }

    private fun quote(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> b.append('\\').append(c)
            c < ' ' || c == '\u2028' || c == '\u2029' || c == '<' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        b.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun space() { while (i < s.length && s[i] in " \t\r\n\uFEFF") i++ }
        fun fail(): Nothing = throw Error("ошибка JSON в позиции $i")
        fun peek(): Char = if (i < s.length) s[i] else fail()
        fun take(c: Char) { if (peek() != c) fail(); i++ }

        fun value(): Any? {
            space()
            return when (peek()) {
                '{' -> {
                    i++
                    val m = LinkedHashMap<String, Any?>()
                    space()
                    if (peek() == '}') { i++; return m }
                    while (true) {
                        space(); val k = string(); space(); take(':'); m[k] = value(); space()
                        if (peek() == ',') i++ else { take('}'); return m }
                    }
                    @Suppress("UNREACHABLE_CODE") m
                }
                '[' -> {
                    i++
                    val l = ArrayList<Any?>()
                    space()
                    if (peek() == ']') { i++; return l }
                    while (true) { l += value(); space(); if (peek() == ',') i++ else { take(']'); return l } }
                    @Suppress("UNREACHABLE_CODE") l
                }
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> {
                    val from = i
                    while (i < s.length && s[i] in "+-.0123456789eE") i++
                    s.substring(from, i).toDoubleOrNull() ?: fail()
                }
            }
        }

        fun word(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) fail(); i += w.length; return v }

        fun string(): String {
            take('"')
            val b = StringBuilder()
            while (true) {
                val c = peek(); i++
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        val e = peek(); i++
                        when (e) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                            'u' -> { if (i + 4 > s.length) fail(); b.append((s.substring(i, i + 4).toIntOrNull(16) ?: fail()).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}
