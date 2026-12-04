package dev.rodrix.hdralways

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.text.NumberFormat

private val Background = Color(0xFF101722)
private val Panel = Color(0xFF192332)
private val Indigo = Color(0xFF3E3D68)
private val Petrol = Color(0xFF34799A)
private val Turquoise = Color(0xFF31BFC0)
private val Mint = Color(0xFFA6E9D5)
private val Muted = Color(0xFFA8B7C8)

class MainActivity : ComponentActivity() {
    private val localReport = MutableStateFlow(PlaybackReport())
    private var local: HdrPlayer? = null
    private var previewSurface: SurfaceView? = null
    private val notificationsAllowed = MutableStateFlow(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshNotificationPermission() }
    private val overlayPermission = MutableStateFlow(false)
    private val ratio = MutableStateFlow("No disponible")

    override fun onResume() { super.onResume(); overlayPermission.value = Settings.canDrawOverlays(this); refreshNotificationPermission(); updateRatio() }
    private fun refreshNotificationPermission() { notificationsAllowed.value = getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
    private fun updateRatio() {
        ratio.value = if (Build.VERSION.SDK_INT >= 34 && display?.isHdrSdrRatioAvailable == true) "%.2f".format(display?.hdrSdrRatio) else "No disponible"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OverlayPreferences.initialize(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Background, surface = Panel, primary = Turquoise, secondary = Mint, tertiary = Petrol, primaryContainer = Indigo, onPrimary = Background, onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Muted)) { Screen() }
        }
    }

    private fun releasePreview() { local?.release(); local = null }
    private fun startPreview(paused: Boolean = false) {
        val view = previewSurface ?: return
        val player = local ?: HdrPlayer(this, view, localReport).also { local = it }
        player.play(paused)
    }
    override fun onStop() { releasePreview(); super.onStop() }
    override fun onDestroy() { releasePreview(); previewSurface = null; super.onDestroy() }

    @Composable private fun Screen() {
        val config by OverlayPreferences.state.collectAsState()
        val active by OverlayService.running.collectAsState()
        val report by OverlayService.report.collectAsState()
        val allowed by overlayPermission.collectAsState()
        val bootPolicy by remember { bootSettingsFlow() }.collectAsState(initial = BootSettings())
        val canNotify by notificationsAllowed.collectAsState()
        val uiScope = rememberCoroutineScope()
        var message by remember { mutableStateOf("") }
        var diagnosticsOpen by rememberSaveable { mutableStateOf(false) }
        var previewOpen by rememberSaveable { mutableStateOf(false) }

        // Recalculate physical coordinates when the device configuration changes.
        val configuration = LocalConfiguration.current
        val (width, height) = remember(configuration) {
            if (Build.VERSION.SDK_INT >= 30) windowManager.maximumWindowMetrics.bounds.let { it.width() to it.height() }
            else resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        }
        val opacityLimit = remember {
            if (Build.VERSION.SDK_INT >= 31) getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch else 1f
        }

        Surface(color = Background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("HDR Always", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("10-bit display lab", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    StatusPill("HDR10 · PQ", Mint)
                }
                val selected = config
                val ready = active && report.firstFrame
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Indigo, Panel)), RoundedCornerShape(24.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(9.dp).background(if (ready) Mint else if (active) Turquoise else Muted, CircleShape))
                        Text(if (ready) "SUPERFICIE ACTIVA" else if (active) "INICIANDO SUPERFICIE" else "SERVICIO INACTIVO", color = if (ready) Mint else Muted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(if (ready) "Superficie HDR lista" else "Control de HDR", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(if (selected == null) "Cargando preferencias…" else if (selected.paused) "Modo eficiente · fotograma pausado" else "Reproducción continua", color = Muted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("TAMAÑO", selected?.let { "${it.size} × ${it.size}" } ?: "—", "px", Modifier.weight(1f))
                        Metric("OPACIDAD", selected?.let { opacityLabel(it.opacity.effectiveOpacity(opacityLimit)) } ?: "—", "%", Modifier.weight(1f))
                    }
                    if (!allowed) {
                        Text("Android necesita tu permiso para mostrar la superficie sobre otras aplicaciones.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }, modifier = Modifier.fillMaxWidth()) { Text("Conceder permiso") }
                    } else if (active) {
                        OutlinedButton(onClick = { startService(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.STOP)) }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Detener HDR") }
                    } else {
                        Button(enabled = selected != null, onClick = {
                            try {
                                startForegroundService(Intent(this@MainActivity, OverlayService::class.java))
                                message = ""
                                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } catch (e: Exception) { message = e.toString() }
                        }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Activar HDR") }
                    }
                    if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                    if (report.error.isNotEmpty()) Text(report.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (selected != null) {
                    Section("Tamaño", "Píxeles físicos · cambios instantáneos") {
                        sizes.chunked(3).forEach { group ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                group.forEach { size ->
                                    FilterChip(selected = selected.size == size, onClick = {
                                        OverlayPreferences.update { it.copy(size = size, x = it.x.coerceIn(1-size, width-1), y = it.y.coerceIn(1-size, height-1)) }
                                    }, modifier = Modifier.weight(1f), label = { Text("$size px", fontWeight = if (selected.size == size) FontWeight.Bold else FontWeight.Normal) })
                                }
                            }
                        }
                        Text("1 px: probado en el S24 Ultra original. Conservamos todos los tamaños para experimentar.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }

                    Section("Posición", "Mueve la superficie sin guardar ni reiniciar") {
                        val minimum = 1 - selected.size
                        val maxX = (width - 1).coerceAtLeast(0)
                        val maxY = (height - 1).coerceAtLeast(0)
                        val x = selected.x.coerceIn(minimum, maxX)
                        val y = selected.y.coerceIn(minimum, maxY)
                        PositionSlider("Horizontal · X", x, minimum, maxX) { next -> OverlayPreferences.update { it.copy(x = next) } }
                        PositionSlider("Vertical · Y", y, minimum, maxY) { next -> OverlayPreferences.update { it.copy(y = next) } }
                        Text("Accesos rápidos", color = Muted, style = MaterialTheme.typography.labelMedium)
                        val right = (width - selected.size).coerceAtLeast(0)
                        val bottom = (height - selected.size).coerceAtLeast(0)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PositionPreset("Sup. izq.", Modifier.weight(1f)) { OverlayPreferences.update { it.copy(x = 0, y = 0) } }
                            PositionPreset("Sup. der.", Modifier.weight(1f)) { OverlayPreferences.update { it.copy(x = right, y = 0) } }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PositionPreset("Inf. izq.", Modifier.weight(1f)) { OverlayPreferences.update { it.copy(x = 0, y = bottom) } }
                            PositionPreset("Inf. der.", Modifier.weight(1f)) { OverlayPreferences.update { it.copy(x = right, y = bottom) } }
                        }
                    }

                    Section("Visibilidad y energía", "Ajustes guardados automáticamente") {
                        val alpha = selected.opacity.effectiveOpacity(opacityLimit)
                        fun changeOpacity(value: Float) {
                            OverlayPreferences.update { it.copy(opacity = ((value * 1000f).roundToInt() / 1000f).effectiveOpacity(opacityLimit)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Opacidad")
                            Text("${opacityLabel(alpha)}%", color = Mint, fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { changeOpacity(alpha - .001f) }, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp), enabled = alpha > 0f) { Text("−") }
                            Slider(value = alpha, onValueChange = { changeOpacity(it) }, valueRange = 0f..opacityLimit, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { changeOpacity(alpha + .001f) }, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp), enabled = alpha < opacityLimit) { Text("+") }
                        }
                        Text("Opacidad ultrabaja · prueba rápida", color = Muted, style = MaterialTheme.typography.labelMedium)
                        listOf(listOf(.05f, .01f, .005f), listOf(.001f, 0f)).forEach { group ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                group.forEach { preset ->
                                    FilterChip(selected = abs(alpha - preset) < .00005f, onClick = { changeOpacity(preset) }, enabled = preset <= opacityLimit, modifier = Modifier.weight(1f), label = { Text("${opacityLabel(preset)}%") })
                                }
                            }
                        }
                        if (alpha == 0f) Text("0% experimental: Android puede omitir una superficie totalmente transparente. Comprueba si desaparece el efecto HDR.", color = Mint, style = MaterialTheme.typography.bodySmall)
                        else Text("Ajuste fino: ±0,1 puntos porcentuales. Hasta ${opacityLabel(opacityLimit)}% para no bloquear los toques de otras aplicaciones.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider(color = Color.White.copy(alpha = .08f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Modo eficiente", fontWeight = FontWeight.SemiBold)
                                Text("Pausar tras renderizar el primer fotograma", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = selected.paused, onCheckedChange = { paused -> OverlayPreferences.update { it.copy(paused = paused) } })
                        }
                        Text("La superficie se libera al apagar la pantalla y se restaura al encenderla.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                } else LinearProgressIndicator(Modifier.fillMaxWidth())

                Section("Continuidad", "Recuperación tras reiniciar el teléfono") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Restaurar al reiniciar", fontWeight = FontWeight.SemiBold)
                            Text("Solo si HDR estaba activo antes del reinicio.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = bootPolicy.enabled, onCheckedChange = { enabled ->
                            uiScope.launch {
                                try {
                                    setBootResume(enabled)
                                    if (!enabled) BootReceiver.cancelReminder(this@MainActivity)
                                    else if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } catch (e: java.io.IOException) { message = e.toString() }
                            }
                        })
                    }
                    Text(if (Build.VERSION.SDK_INT >= 35) "Android 15 o posterior: al desbloquear, toca la notificación para reactivar HDR sin abrir la app." else "Android permite intentar la reactivación automática tras el arranque.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    if (bootPolicy.enabled && !canNotify) {
                        Text("Habilita las notificaciones para recibir el aviso de reactivación.", color = Mint, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }, modifier = Modifier.fillMaxWidth()) { Text("Permitir notificaciones") }
                    }
                }

                Section("Diagnóstico", "Información técnica del dispositivo") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("SERVICIO", if (active) "Activo" else "Inactivo", "", Modifier.weight(1f))
                        Metric("FOTOGRAMA", if (report.firstFrame) "Listo" else "Pendiente", "", Modifier.weight(1f))
                    }
                    OutlinedButton(onClick = { diagnosticsOpen = !diagnosticsOpen }, modifier = Modifier.fillMaxWidth()) { Text(if (diagnosticsOpen) "Ocultar diagnóstico" else "Ver diagnóstico") }
                    if (diagnosticsOpen) Diagnostics(report)
                }
                Section("Laboratorio de video", "Reproducción HDR10 independiente del overlay") {
                    OutlinedButton(onClick = { previewOpen = !previewOpen }, modifier = Modifier.fillMaxWidth()) { Text(if (previewOpen) "Cerrar reproductor" else "Abrir reproductor") }
                    if (previewOpen) Preview()
                }
                Text("Diseñado por rodrix.dev · experimental", style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp))
            }
        }
    }

    @Composable private fun PositionSlider(label: String, value: Int, minimum: Int, maximum: Int, update: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Muted)
            Text("$value px", color = Mint, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { update((value - 1).coerceAtLeast(minimum)) }, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text("−") }
            Slider(value = value.toFloat(), onValueChange = { update(it.toInt().coerceIn(minimum, maximum)) }, valueRange = minimum.toFloat()..maximum.toFloat(), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { update((value + 1).coerceAtMost(maximum)) }, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text("+") }
        }
    }

    @Composable private fun PositionPreset(label: String, modifier: Modifier, action: () -> Unit) {
        OutlinedButton(onClick = action, modifier = modifier, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) { Text(label, style = MaterialTheme.typography.labelMedium) }
    }

    @Composable private fun Diagnostics(report: PlaybackReport) {
        val hdrRatio by ratio.collectAsState()
        val screen = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
        val types = screen?.hdrCapabilities?.supportedHdrTypes?.map { when (it) {
            Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
            Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
            else -> "Tipo $it"
        } }.orEmpty()
        Text("${Build.MANUFACTURER} ${Build.MODEL}")
        Text("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}", color = Muted)
        Text("Pantalla: ${types.joinToString().ifEmpty { "No detectada" }}")
        Text("HDR/SDR: $hdrRatio")
        OutlinedButton(onClick = { updateRatio() }) { Text("Actualizar ratio") }
        Report(report)
        Text("La compatibilidad HDR y el primer fotograma no prueban por sí solos el procesamiento del panel.", color = Muted, style = MaterialTheme.typography.bodySmall)
    }

    @Composable private fun Preview() {
        val preview by localReport.collectAsState()
        DisposableEffect(Unit) { onDispose { releasePreview(); previewSurface = null } }
        AndroidView(factory = { ctx -> SurfaceView(ctx).also { previewSurface = it } }, modifier = Modifier.fillMaxWidth().height(180.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { startPreview() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Play") }
            OutlinedButton(onClick = { startPreview(true) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Pausa") }
            OutlinedButton(onClick = { releasePreview() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Stop") }
        }
        Report(preview)
    }

    @Composable private fun Report(report: PlaybackReport) {
        Text("Superficie: ${report.surface}", style = MaterialTheme.typography.bodySmall)
        Text("Reproductor: ${report.player}", style = MaterialTheme.typography.bodySmall)
        Text("Formato: ${report.format}", color = Muted, style = MaterialTheme.typography.bodySmall)
        Text("Primer fotograma: ${if (report.firstFrame) "Renderizado" else "Pendiente"}", style = MaterialTheme.typography.bodySmall)
        if (report.error.isNotEmpty()) Text(report.error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable private fun Section(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable private fun Metric(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Background.copy(alpha = .55f), RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(if (unit.isEmpty()) value else "$value $unit", color = Mint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable private fun StatusPill(text: String, color: Color) {
    Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.background(color.copy(alpha = .12f), CircleShape).padding(horizontal = 12.dp, vertical = 8.dp))
}

private fun opacityLabel(alpha: Float): String = NumberFormat.getNumberInstance().apply {
    maximumFractionDigits = 1
    minimumFractionDigits = 0
    isGroupingUsed = false
}.format(alpha * 100.0)
