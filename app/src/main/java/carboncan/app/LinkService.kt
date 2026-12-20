package carboncan.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Держит связь и запись при погашенном экране. */
class LinkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Hub.init(this); running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("link", Lang.text(this, R.string.channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_note).setContentTitle(getString(R.string.note_title)).setContentText(Lang.text(this, R.string.channel)).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(1, n)
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent: Intent?) { Hub.record(false); Hub.stop(); stopSelf() }

    override fun onDestroy() { running = false; super.onDestroy() }

    companion object {
        @Volatile private var running = false
        /** Переписать уведомление после смены языка. */
        fun refresh(c: Context) { if (running) start(c) }
        fun start(c: Context) {
            // Из фона систему не заставить: тогда связь живёт, пока открыт экран.
            try { c.startForegroundService(Intent(c, LinkService::class.java)) } catch (e: IllegalStateException) { android.util.Log.w("LinkService", e) }
        }
        fun stop(c: Context) { c.stopService(Intent(c, LinkService::class.java)) }
    }
}
