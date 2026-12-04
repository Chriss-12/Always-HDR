package dev.rodrix.hdralways

import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

class OverlayService : Service() {
    companion object {
        val running = MutableStateFlow(false)
        val report = MutableStateFlow(PlaybackReport())
        const val STOP = "dev.rodrix.hdralways.STOP"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    private lateinit var windowContext: Context
    private var surface: SurfaceView? = null
    private var playback: HdrPlayer? = null
    private var config: OverlaySettings? = null
    private var applied: OverlaySettings? = null
    private var layout: WindowManager.LayoutParams? = null
    private var opacityLimit = 1f
    private var screenOn = true
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action == Intent.ACTION_SCREEN_ON
            if (screenOn && running.value) show() else remove()
        }
    }
    override fun onCreate() {
        super.onCreate()
        windowContext = if (Build.VERSION.SDK_INT >= 30) {
            val display = getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else this
        wm = windowContext.getSystemService(WindowManager::class.java)
        // Cache the system's touch-through limit instead of querying on every drag.
        if (Build.VERSION.SDK_INT >= 31) opacityLimit = getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        val filter = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED) else registerReceiver(receiver, filter)
        OverlayPreferences.initialize(this)
        scope.launch { OverlayPreferences.state.filterNotNull().collect { config = it; if (running.value && screenOn) show() } }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            running.value = false
            remove()
            BootReceiver.cancelReminder(this)
            scope.launch {
                try { setLastActive(false) } catch (e: java.io.IOException) { android.util.Log.e("HDRAlways", "No se pudo guardar la desactivación", e) }
                stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("hdr", "Superficie HDR", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, OverlayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "hdr").setSmallIcon(R.drawable.ic_hdr_stat).setContentTitle("HDR Always activo").setContentText("Superficie experimental · detener cuando quieras").setContentIntent(open).addAction(Notification.Action.Builder(null, "Detener", stop).build()).setOngoing(true).build())
        BootReceiver.cancelReminder(this)
        running.value = true
        scope.launch { try { setLastActive(true) } catch (e: java.io.IOException) { android.util.Log.e("HDRAlways", "No se pudo guardar la activación", e) } }
        if (screenOn) show()
        // Android may restore a running session after ordinary process reclamation.
        // Explicit stop clears the persisted state; system force-stop is respected.
        return START_STICKY
    }
    private fun show() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        val desired = config ?: return
        val previous = applied
        if (surface != null && previous == desired) return
        try {
            val existing = surface
            if (existing == null) {
                val params = WindowManager.LayoutParams(desired.size, desired.size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE).apply {
                    gravity = Gravity.TOP or Gravity.LEFT
                    x = desired.x; y = desired.y; alpha = desired.opacity.effectiveOpacity(opacityLimit)
                    colorMode = android.content.pm.ActivityInfo.COLOR_MODE_HDR
                }
                val newSurface = SurfaceView(windowContext)
                wm.addView(newSurface, params)
                layout = params
                surface = newSurface
                playback = HdrPlayer(this, newSurface, report)
                playback?.play(desired.paused)
            } else {
                if (previous?.copy(paused = desired.paused) != desired) {
                    val params = checkNotNull(layout)
                    params.width = desired.size; params.height = desired.size
                    params.x = desired.x; params.y = desired.y
                    params.alpha = desired.opacity.effectiveOpacity(opacityLimit)
                    wm.updateViewLayout(existing, params)
                }
                if (previous?.paused != desired.paused) playback?.play(desired.paused)
            }
            applied = desired
        } catch (e: Exception) { android.util.Log.e("HDRAlways", "Error de overlay", e); report.value = report.value.copy(error = e.toString()); remove(); stopSelf() }
    }
    private fun remove() { playback?.release(); playback = null; surface?.let { runCatching { wm.removeView(it) } }; surface = null; layout = null; applied = null }
    override fun onDestroy() { running.value = false; scope.cancel(); unregisterReceiver(receiver); remove(); stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
