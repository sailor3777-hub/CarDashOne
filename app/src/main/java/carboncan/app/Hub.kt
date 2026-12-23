package carboncan.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock as AndroidClock
import carboncan.core.*
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Часы, которые не сбиваются переводом времени и идут во сне телефона. */
private object PhoneClock : Clock {
    override fun now() = AndroidClock.elapsedRealtime()
    override fun sleep(ms: Long) { if (ms > 0) Thread.sleep(ms) }
}

/** Одна связь на всё приложение: экран и служба смотрят сюда. */
@SuppressLint("StaticFieldLeak")            // хранится только контекст приложения
object Hub {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val dbc by lazy { Dbc.tesla() }
    private val timer = Executors.newSingleThreadScheduledExecutor()

    /** Всё, что относится к одной машине. При переключении заменяется целиком. */
    class Run(val car: Car, val env: Env, val model: Model)
    @Volatile lateinit var run: Run private set
    @Volatile var demo = false; private set
    @Volatile private var tab = 0
    @Volatile private var generation = 0
    @Volatile private var active: Closeable? = null
    @Volatile private var log: FrameLog? = null
    private var about: (() -> Unit)? = null
    @Volatile private var alarm = ""
    private var markers = 0
    private var saveAt = 0L
    val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    val frames = CopyOnWriteArrayList<(CanFrame) -> Unit>()

    @Synchronized fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("hub", Context.MODE_PRIVATE)
        run = create(Car.of(prefs.getString("car", null)))
        timer.scheduleWithFixedDelay({ try { tick() } catch (e: Exception) { android.util.Log.e("Hub", "tick", e) } }, 100, 100, TimeUnit.MILLISECONDS)
    }

    private fun key(car: Car) = car.id
    private fun create(car: Car): Run {
        val k = key(car); fun d(n: String) = Double.fromBits(prefs.getLong("$k.$n", 0L))
        val since = prefs.getString("$k.since", null) ?: SimpleDateFormat("dd.MM", Locale.ROOT).format(Date()).also { prefs.edit().putString("$k.since", it).apply() }
        val env = Env(PhoneClock, Store(PhoneClock), Status()) { f -> if (!demo) log?.add(f); for (l in frames) l(f) }
        env.tab = tab
        val c = if (demo) Counters(312.5, 486.1, 205.3, since) else Counters(d("dc"), d("ac"), d("regen"), since, d("rpm"), prefs.getInt("$k.sign", 0), d("odo"), d("ein"), d("ebat"))
        if (!demo) env.store.restore(last(k))
        return Run(car, env, Model(car, env, c))
    }
    /** Показания прошлого запуска. */
    private fun last(k: String): Map<String, Double> = try {
        (Json.parse(prefs.getString("$k.last", null) ?: "{}") as Map<*, *>).entries.mapNotNull { (n, v) -> (v as? Double)?.let { n.toString() to it } }.toMap()
    } catch (e: Exception) { android.util.Log.w("Hub", "last", e); emptyMap() }
    private fun save(r: Run) {
        if (demo) return
        val k = key(r.car); val c = r.model.counters
        r.model.state()                       // отмечает, какие значения нужны экрану: в фоне его никто не вызывает
        prefs.edit().putLong("$k.dc", c.dc.toBits()).putLong("$k.ac", c.ac.toBits()).putLong("$k.regen", c.regen.toBits()).putLong("$k.rpm", c.rpmFactor.toBits()).putInt("$k.sign", c.sign).putLong("$k.odo", c.odo.toBits())
            .putLong("$k.ein", c.ein.toBits()).putLong("$k.ebat", c.ebat.toBits()).putString("$k.last", Json.write(r.env.store.remembered())).apply()
    }

    private fun tick() {
        val r = run
        r.model.tick()
        if (PhoneClock.now() - saveAt > 10_000) { saveAt = PhoneClock.now(); save(r) }
        if (listeners.isEmpty()) return
        val st = r.env.status
        val json = Json.write(r.model.state() + mapOf("car" to key(r.car), "phase" to st.phase.name, "text" to (alarm.ifEmpty { st.phase.text }), "demo" to demo, "rec" to (log != null),
            "rate" to st.rate, "loss" to st.lossPercent, "volt" to st.voltage, "adapter" to st.adapter, "fast" to st.fastFilters, "over" to st.overflows))
        for (l in listeners) l(json)
    }

    /* ---- управление ---- */
    @Synchronized fun setCar(id: String): Boolean {
        val car = Car.of(id)
        if (car == run.car) return true
        if ((run.model.speed ?: 0.0) > 5 && !demo) return false             // на ходу нельзя
        val was = active != null
        stop(); record(false)
        prefs.edit().putString("car", key(car)).apply()
        run = create(car)
        if (was) { if (demo) startDemo() else prefs.getString("adapter.${key(car)}", prefs.getString("adapter", null))?.let(::connect) }
        return true
    }
    fun setTab(i: Int) { tab = i; run.env.tab = i }
    fun wake() { run.env.wake = true }

    @Synchronized fun stop() {
        generation++
        active?.let { try { it.close() } catch (_: Exception) {} }; active = null
        if (::run.isInitialized) { save(run); run.env.status.phase = Phase.IDLE; run.env.status.rate = 0 }
    }
    @Synchronized fun startDemo() {
        stop(); record(false); demo = true; alarm = ""; run = create(run.car)
        val car = run.car
        work { DemoLink(car, PhoneClock, car == Car.TESLA, dbc) { tab } }
    }
    fun allowed() = Build.VERSION.SDK_INT < 31 || app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private val bluetooth get() = app.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }

    @SuppressLint("MissingPermission")
    fun devices(): String {
        if (!allowed()) return "[]"
        val sel = prefs.getString("adapter.${key(run.car)}", prefs.getString("adapter", null))
        val known = Regex("vlinker|obd|elm|motodia|v-?gate|icar", RegexOption.IGNORE_CASE)
        return Json.write(bluetooth?.bondedDevices.orEmpty().map { (it.name ?: it.address) to it.address }.sortedBy { (n, a) -> if (a == sel) 0 else if (known.containsMatchIn(n)) 1 else 2 }
            .map { (n, a) -> mapOf("name" to n, "addr" to a, "sel" to (a == sel)) })
    }
    val remembered: String? get() = prefs.getString("adapter.${key(run.car)}", null)

    @SuppressLint("MissingPermission")
    @Synchronized fun connect(address: String): Boolean {
        if (!allowed()) return false
        val device = bluetooth?.bondedDevices?.firstOrNull { it.address == address } ?: return false
        stop()
        if (demo) { demo = false }
        alarm = ""; run = create(run.car)
        prefs.edit().putString("adapter", address).putString("adapter.${key(run.car)}", address).apply()
        work { BtLink(device) }
        LinkService.start(app)
        return true
    }

    private fun work(open: () -> Link) {
        val me = generation; val r = run
        val holder = object : Closeable { @Volatile var link: Link? = null; override fun close() { (link as? Closeable)?.close() } }
        active = holder
        Thread({
            val pause = longArrayOf(1000, 2000, 5000, 10_000); var fails = 0
            while (generation == me) {
                r.env.status.phase = Phase.CONNECTING
                val began = PhoneClock.now()
                try {
                    val l = open(); holder.link = l
                    if (generation != me) { holder.close(); break }
                    val s = if (r.car == Car.TESLA) TeslaSession(l, r.env, dbc) else PollSession(l, r.env, PollProfile.load(r.car), dbc)
                    s.run { generation != me }
                    holder.close(); break
                } catch (e: SessionEnd) {
                    holder.close()
                    if (generation != me) break
                    r.env.status.phase = e.phase
                    if (e.phase == Phase.WRONG_CAR || e.phase == Phase.UNSAFE || e.phase == Phase.WEAK) break       // сами не повторяем, решает владелец
                } catch (e: IOException) {
                    holder.close()
                    if (generation != me) break
                    r.env.status.phase = Phase.LOST; r.env.status.journal("обрыв: ${e.message}")
                } catch (e: Exception) {
                    holder.close(); r.env.status.phase = Phase.LOST; r.env.status.journal("ошибка: $e"); android.util.Log.e("Hub", "session", e)
                }
                if (PhoneClock.now() - began > 30_000) fails = 0
                val until = PhoneClock.now() + pause[minOf(fails++, 3)]
                while (generation == me && PhoneClock.now() < until) Thread.sleep(100)
            }
        }, "session").start()
    }

    /* ---- запись ---- */
    @Synchronized fun record(on: Boolean): Boolean {
        if (!on) { log?.close(); log = null; about?.let { try { it() } catch (e: IOException) { android.util.Log.e("Hub", "journal", e) } }; about = null; return true }
        if (log != null) return true
        if (demo) return false
        val dir = File(app.getExternalFilesDir(null) ?: return false, "logs").apply { mkdirs() }
        if (dir.usableSpace < 500L shl 20) return false
        val now = System.currentTimeMillis(); val name = key(run.car) + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(now))
        val r = run
        val write = { File(dir, "$name.json").writeText(Json.write(mapOf("car" to key(r.car), "adapter" to r.env.status.adapter, "app" to app.packageManager.getPackageInfo(app.packageName, 0).versionName, "journal" to r.env.status.journal()))) }
        write(); about = write                // при остановке пишем ещё раз: журнал за это время пополнился
        markers = 0; log = FrameLog(File(dir, "$name.candump.gz").outputStream(), PhoneClock, now)
        return true
    }
    @Synchronized fun marker() { log?.marker(++markers) }
}
