package playground.hoerhilfe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/** Hält die Hörhilfe am Laufen, auch bei ausgeschaltetem Bildschirm. */
class ListeningService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var receiverRegistered = false

    // Kopfhörer abgezogen: sofort aus, sonst pfeift der Lautsprecher ins Mikrofon.
    private val unpluggedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            message = getString(R.string.unplugged)
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        showNotification()
        if (engine != null) return START_NOT_STICKY

        val headphones = AudioEngine.findHeadphones(this)
        if (headphones == null && intent?.getBooleanExtra(EXTRA_WITHOUT_HEADPHONES, false) != true) {
            Settings.learningRequested = false
            message = getString(R.string.please_plug_in)
            stopSelf()
            return START_NOT_STICKY
        }
        message = null
        registerReceiver(unpluggedReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        receiverRegistered = true
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hoerhilfe:ton").apply { acquire() }
        engine = AudioEngine(applicationContext, headphones) { problem ->
            Handler(Looper.getMainLooper()).post {
                message = getString(R.string.error, problem)
                stopSelf()
            }
        }.also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        engine?.stop()
        engine = null
        if (receiverRegistered) unregisterReceiver(unpluggedReceiver)
        wakeLock?.release()
        super.onDestroy()
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_running), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ListeningService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.icon)
            .setContentTitle(getString(R.string.notification_running))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.power_off), stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notification)
        }
    }

    companion object {
        private const val CHANNEL = "laeuft"
        private const val ACTION_STOP = "stop"
        const val EXTRA_WITHOUT_HEADPHONES = "ohne_kopfhoerer"

        // Dienst und Oberfläche laufen im selben Prozess; für den Prototyp genügt das als Verbindung.
        @Volatile var engine: AudioEngine? = null
            private set
        @Volatile var message: String? = null
    }
}
