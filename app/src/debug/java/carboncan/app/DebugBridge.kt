package carboncan.app

import carboncan.core.CanFrame
import carboncan.core.Json
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Отладочный мост: adb forward tcp:35000 tcp:35000. Слушает только сам телефон, в машину писать не умеет. */
object DebugBridge {
    private var started = false
    @Synchronized fun start() {
        if (started) return
        started = true
        Thread({
            try { ServerSocket(35000, 4, InetAddress.getByName("127.0.0.1")).use { s -> while (true) { val c = s.accept(); Thread { try { c.use(::serve) } catch (_: IOException) {} }.start() } } }
            catch (e: IOException) { android.util.Log.w("Bridge", e) }
        }, "bridge").apply { isDaemon = true }.start()
    }
    private fun hex(f: CanFrame) = mapOf("id" to "%03X".format(f.id), "data" to f.data.joinToString("") { "%02X".format(it) }, "t" to f.timeMs)

    private fun serve(c: Socket) {
        val input = c.getInputStream().bufferedReader(); val out = c.getOutputStream()
        fun say(v: Any?) { out.write((Json.write(v) + "\n").toByteArray()); out.flush() }
        while (true) {
            val w = (input.readLine() ?: return).trim().split(' ')
            val st = Hub.run.env.status
            when (w[0]) {
                "status" -> say(mapOf("car" to Hub.run.car.name, "phase" to st.phase.name, "adapter" to st.adapter, "rate" to st.rate, "loss" to st.lossPercent, "overflows" to st.overflows, "fast" to st.fastFilters, "volt" to st.voltage, "journal" to st.journal()))
                "ids" -> say(Hub.run.env.ids.toSortedMap().mapKeys { "%03X".format(it.key) })
                "log" -> say(mapOf("ok" to Hub.record(w.getOrNull(1) == "start")))
                "ui" -> say(Hub.run.model.state())
                "signals" -> while (true) { val all = Hub.run.env.store.all(); say(w.getOrNull(1)?.let { n -> all.filterKeys { it.contains(n, true) } } ?: all); Thread.sleep(500) }
                "frames" -> {
                    val id = w.getOrNull(1)?.toIntOrNull(16); val q = ArrayBlockingQueue<CanFrame>(2000)
                    val l: (CanFrame) -> Unit = { f -> if (id == null || f.id == id) q.offer(f) }
                    Hub.frames += l
                    try { while (true) say(hex(q.poll(1, TimeUnit.SECONDS) ?: continue)) } finally { Hub.frames -= l }
                }
                else -> say(mapOf("commands" to listOf("status", "ids", "ui", "signals [имя]", "frames [id]", "log start", "log stop")))
            }
        }
    }
}
