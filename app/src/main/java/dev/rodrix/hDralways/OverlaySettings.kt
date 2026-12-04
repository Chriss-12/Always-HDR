package dev.rodrix.hdralways

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

val Context.settingsStore by preferencesDataStore("overlay")
data class OverlaySettings(val size: Int = 1, val x: Int = 0, val y: Int = 0, val opacity: Float = 1f, val paused: Boolean = true)
/** Preserve Android's touch-through limit, while allowing experimental zero opacity. */
fun Float.effectiveOpacity(limit: Float): Float = if (isFinite()) coerceIn(0f, limit.coerceIn(0f, 1f)) else 0.05f.coerceAtMost(limit)
val sizes = listOf(512, 256, 128, 64, 32, 16, 8, 4, 1)
private val sizeKey = intPreferencesKey("size")
private val xKey = intPreferencesKey("x")
private val yKey = intPreferencesKey("y")
private val alphaKey = floatPreferencesKey("alpha")
private val pausedKey = booleanPreferencesKey("paused")
fun Context.settingsFlow() = settingsStore.data.map { OverlaySettings(it[sizeKey]?.takeIf(sizes::contains) ?: 1, it[xKey] ?: 0, it[yKey] ?: 0, it[alphaKey] ?: 1f, it[pausedKey] ?: true) }
suspend fun Context.saveSettings(s: OverlaySettings) { settingsStore.edit { it[sizeKey] = s.size; it[xKey] = s.x; it[yKey] = s.y; it[alphaKey] = s.opacity; it[pausedKey] = s.paused } }

/** One in-memory source of truth; no disk I/O on each slider event. */
object OverlayPreferences {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow<OverlaySettings?>(null)
    val state = mutable.asStateFlow()
    private var initialized = false

    @OptIn(FlowPreview::class)
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        scope.launch {
            mutable.value = try { app.settingsFlow().first() } catch (e: java.io.IOException) {
                android.util.Log.e("HDRAlways", "Error al leer preferencias", e)
                OverlaySettings()
            }
            mutable.filterNotNull().debounce(300).collect { selected ->
                try { app.saveSettings(selected) } catch (e: java.io.IOException) {
                    android.util.Log.e("HDRAlways", "Error al guardar preferencias", e)
                }
            }
        }
    }

    fun update(transform: (OverlaySettings) -> OverlaySettings) {
        mutable.update { old -> old?.let(transform) }
    }
}
