package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.data.Prefs
import com.forgex.onetarget.system.SystemSetup
import com.forgex.onetarget.ui.SettingsActivity

/**
 * Servicio en primer plano que mantiene las franjas de borde. No sustituye al
 * launcher de HyperOS: solo añade ventanas superpuestas encima de cualquier app.
 */
class OverlayService : Service() {

    private lateinit var controller: OverlayController
    private val prefs get() = AppRepository.prefs

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in Prefs.EDGE_KEYS) {
            controller.refreshEdges()
            if (key == Prefs.K_PAUSED) updateNotification()
        }
    }

    /** Botón Inicio, Recientes o pantalla apagada: cerrar menú y cajón. */
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = controller.closeAll(animated = false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // El <service> sí declara foregroundServiceType="specialUse" (manifiesto principal);
    // lint lo pasa por alto en la variante "gestos", que añade su propio manifiesto.
    @SuppressLint("ForegroundServiceType")
    override fun onCreate() {
        super.onCreate()
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        running = true
        controller = OverlayController(this)
        if (!SystemSetup.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        controller.refreshEdges()
        prefs.sp.registerOnSharedPreferenceChangeListener(prefsListener)
        @Suppress("DEPRECATION")
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, closeReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private var receiverRegistered = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> prefs.paused = !prefs.paused
            ACTION_TEST_PIE -> if (!prefs.paused) controller.showTestPie()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller.onConfigurationChanged()
    }

    override fun onDestroy() {
        running = false
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefsListener)
        if (receiverRegistered) unregisterReceiver(closeReceiver)
        controller.destroy()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openSettings = PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), immutable)
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE), immutable
        )
        val paused = prefs.paused
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(if (paused) R.string.notif_text_paused else R.string.notif_text_active))
            .setContentIntent(openSettings)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(if (paused) R.string.notif_resume else R.string.notif_pause), toggle)
            .addAction(0, getString(R.string.notif_settings), openSettings)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "edge_service"
        private const val NOTIF_ID = 1
        const val ACTION_TOGGLE_PAUSE = "com.forgex.onetarget.TOGGLE_PAUSE"
        const val ACTION_TEST_PIE = "com.forgex.onetarget.TEST_PIE"
        const val ACTION_STOP = "com.forgex.onetarget.STOP"

        @Volatile
        var running = false
            private set

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
        }

        fun send(ctx: Context, action: String) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java).setAction(action))
        }
    }
}
