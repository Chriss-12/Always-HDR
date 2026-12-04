package dev.rodrix.hdralways

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private val bootKey = booleanPreferencesKey("resume_after_boot")
private val activeKey = booleanPreferencesKey("last_active")

data class BootSettings(val enabled: Boolean = false, val wasActive: Boolean = false)

fun Context.bootSettingsFlow() = settingsStore.data.map { BootSettings(it[bootKey] ?: false, it[activeKey] ?: false) }
suspend fun Context.setBootResume(enabled: Boolean) { settingsStore.edit { it[bootKey] = enabled } }
suspend fun Context.setLastActive(active: Boolean) { settingsStore.edit { it[activeKey] = active } }

/** Restores only an explicitly opted-in session, never bypassing boot FGS restrictions. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(8_000) {
                    val policy = app.bootSettingsFlow().first()
                    if (!policy.enabled || !policy.wasActive) return@withTimeout
                    // Android 15+ prohibits mediaPlayback FGS starts from BOOT_COMPLETED.
                    if (Build.VERSION.SDK_INT < 35 && Settings.canDrawOverlays(app)) {
                        try {
                            app.startForegroundService(Intent(app, OverlayService::class.java))
                        } catch (e: Exception) {
                            Log.w("HDRAlways", "No se pudo iniciar tras el arranque", e)
                            showResumeNotification(app)
                        }
                    } else showResumeNotification(app)
                }
            } catch (e: Exception) {
                Log.e("HDRAlways", "No se pudo recuperar la configuración de inicio", e)
            } finally { pending.finish() }
        }
    }

    companion object {
        private const val CHANNEL = "hdr_boot_resume"
        private const val NOTIFICATION_ID = 2

        fun cancelReminder(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }

        fun showResumeNotification(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Reactivar después de reiniciar", NotificationManager.IMPORTANCE_DEFAULT))
            val overlayAllowed = Settings.canDrawOverlays(context)
            val activate = if (overlayAllowed) {
                PendingIntent.getForegroundService(context, 20, Intent(context, OverlayService::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            } else {
                PendingIntent.getActivity(context, 21, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val action = if (overlayAllowed) "Reactivar HDR" else "Abrir ajustes"
            manager.notify(NOTIFICATION_ID, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_hdr_stat)
                .setContentTitle("HDR Always · listo para continuar")
                .setContentText(if (overlayAllowed) "Toca para restaurar tu superficie HDR." else "Revisa el permiso de superposición.")
                .setContentIntent(activate)
                .addAction(Notification.Action.Builder(null, action, activate).build())
                .setAutoCancel(true)
                .build())
        }
    }
}
