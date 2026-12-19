package carboncan.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import carboncan.core.Link
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Bluetooth Classic SPP. Чтение идёт в своём потоке, чтобы у read был таймаут. */
@SuppressLint("MissingPermission")          // доступ проверяет Hub до создания
class BtLink(device: BluetoothDevice) : Link, Closeable {
    private val socket: BluetoothSocket = open(device)
    private val queue = LinkedBlockingQueue<ByteArray>()
    private var rest = EMPTY
    @Volatile private var dead = false

    init {
        Thread({
            val b = ByteArray(2048)
            try { while (true) { val n = socket.inputStream.read(b); if (n < 0) break; queue += b.copyOf(n) } } catch (_: IOException) {}
            dead = true; queue += EMPTY
        }, "bt-read").start()
    }

    override fun write(b: ByteArray) { socket.outputStream.write(b); socket.outputStream.flush() }

    override fun read(buf: ByteArray, timeoutMs: Long): Int {
        if (rest.isEmpty()) {
            rest = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: return 0
            if (rest.isEmpty()) { if (dead) { queue += EMPTY; throw IOException("связь потеряна") }; return 0 }
        }
        val n = minOf(buf.size, rest.size)
        rest.copyInto(buf, 0, 0, n); rest = rest.copyOfRange(n, rest.size)
        return n
    }
    override fun close() { try { socket.close() } catch (_: IOException) {} }

    private companion object {
        val EMPTY = ByteArray(0)
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        fun open(d: BluetoothDevice): BluetoothSocket {
            val a = d.createRfcommSocketToServiceRecord(SPP)
            try { a.connect(); return a } catch (e: IOException) { a.close() }
            val b = d.createInsecureRfcommSocketToServiceRecord(SPP)       // многие клоны принимают только такой вариант
            try { b.connect(); return b } catch (e: IOException) { b.close(); throw e }
        }
    }
}
