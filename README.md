# HDR Always · rodrix.dev

Laboratorio Android nativo para investigar si mantener una superficie HDR10 visible reduce el banding del Samsung Galaxy S24 Ultra. La prueba física del usuario confirmó una mejora visible incluso con el overlay de 1 × 1 px en su dispositivo; no garantiza el mismo resultado en otros dispositivos ni equivale a reparar el panel.

## Compilar en Windows

Requisitos: JDK 17, Android SDK 36, Gradle Wrapper 8.13. Abre el proyecto en Android Studio o ejecuta PowerShell desde esta carpeta:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.14.7-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat assembleDebug
```

El APK esperado es `app/build/outputs/apk/debug/app-debug.apk`. La versión inicial fue compilada y probada físicamente por el usuario. Para la versión 0.4.0, vuelve a compilar: el acceso a la caché Gradle está restringido en la sesión de desarrollo. Las dependencias AndroidX/Media3 pueden requerir acceso a Google Maven y Maven Central.

## Instalar y probar

Activa opciones de desarrollador y depuración USB, conecta y autoriza el teléfono.

```powershell
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.rodrix.hdralways/.MainActivity
adb logcat -s HDRAlways ExoPlayerImpl MediaCodec
adb shell dumpsys display
adb shell dumpsys SurfaceFlinger --list
adb shell dumpsys activity services dev.rodrix.hdralways
```

Primero pulsa Play y comprueba formato y primer fotograma. Pulsa Pausa: el fotograma debe permanecer. Compara visualmente los degradados sin overlay y con overlay, manteniendo brillo y ajustes de pantalla idénticos. Solicita el permiso de superposición desde la app y activa 512 px inicialmente. Prueba pausa, reproducción continua y tamaños menores. Detén el servicio desde la app o notificación.

## Versión 0.2.0

- Panel principal con activación, estado de superficie, tamaño y opacidad.
- Los nueve tamaños siguen disponibles; las instalaciones nuevas comienzan en 1 px.
- Posición X/Y en tiempo real, ajuste de un píxel y accesos a las cuatro esquinas.
- Cambios instantáneos en memoria y persistencia automática tras 300 ms sin cambios. El servicio reutiliza el reproductor y la superficie al mover la ventana.
- Modo eficiente por defecto: reproducción solo hasta mostrar el primer fotograma. El reproductor de diagnóstico se crea bajo demanda y se libera al salir de la Activity.
- Verifica tras actualizar: mover, redimensionar, cambiar opacidad, apagar/encender pantalla, detener, volver a abrir y confirmar datos guardados. El consumo adicional real del procesamiento de pantalla todavía debe medirse.

Android limita la opacidad de overlays no táctiles para evitar bloquear toques en aplicaciones ajenas. La app respeta ese límite; el sistema puede ocultar overlays o ajustar su ubicación. No se intenta forzar el modo HDR global ni garantizar HDR con tamaño mínimo, transparencia o pausa. El servicio es iniciado por el usuario, permite la recuperación normal de Android si el proceso se recupera por reclamación de recursos y libera la superficie con la pantalla apagada. No elude la detención forzosa del sistema.

## Versión 0.4.0: opacidad ultrabaja

- Accesos directos a 5%, 1%, 0,5%, 0,1% y 0%; botones para incrementar o reducir en 0,1 puntos porcentuales.
- El servicio aplica la opacidad real solicitada desde cero hasta el límite de Android y conserva el mismo reproductor y superficie.
- El valor 0% es experimental: el compositor puede omitir la capa completamente transparente y perder el efecto. Mantén 1 px y modo eficiente, y compara un mismo degradado en otra aplicación con HDR activado y desactivado para cada valor.
- Las preferencias anteriores se conservan. La menor opacidad efectiva que funciona debe confirmarse físicamente; no implica automáticamente menor consumo global ni ausencia de desgaste.

## Versión 0.3.0: continuidad

- Activa **Continuidad → Restaurar al reiniciar** y deja HDR activo antes de reiniciar. Conserva los ajustes existentes.
- Android 8–14: el receptor `BOOT_COMPLETED` intenta reactivar el servicio automáticamente después del inicio. Si falla, muestra un aviso.
- Android 15+: Android prohíbe iniciar un foreground service `mediaPlayback` desde `BOOT_COMPLETED`. Después de desbloquear el teléfono se muestra una notificación **Reactivar HDR**, siempre que se hayan permitido las notificaciones. Tócala para reactivar el servicio sin abrir la Activity.
- Si detienes HDR desde la app o desde su notificación, no se reactivará ni avisará en el siguiente arranque. Si revocas el permiso de superposición, el aviso abre la app para que puedas restablecerlo.
- Nuevo icono adaptativo: pantalla con un píxel luminoso, con versión monocroma para la notificación.
- Prueba física: activa HDR, activa continuidad, permite notificaciones, reinicia y desbloquea; verifica el aviso, reactiva y comprueba banding. Después de detener HDR explícitamente, repite el reinicio y confirma que no aparece el aviso.

Referencia: [Android 15: restricciones de servicios en primer plano](https://developer.android.com/about/versions/15/changes/foreground-service-types).

## Recurso de prueba

`app/src/main/res/raw/hdr10_test.mp4`: HEVC Main 10, YUV420P10LE, BT.2020, ST 2084, rango limitado, 512×512, 24 FPS, 4 segundos; mastering 1000 nits, MaxCLL 1000/MaxFALL 334. Se genera una rampa de luminancia en nits y luego se aplica la función PQ inversa, con crominancia neutra. No procede de una imagen SDR reetiquetada.

```powershell
.\scripts\generate-hdr.ps1
ffprobe -v error -select_streams v:0 -show_streams -show_frames -read_intervals '%+#1' -of json app/src/main/res/raw/hdr10_test.mp4
```

HDR compatible significa que la pantalla declara soporte; contenido HDR significa que el archivo y el decodificador tienen señales HDR; procesamiento efectivo requiere observación del dispositivo. El ratio HDR/SDR es una pista de capacidad de luminancia actual, no prueba inequívoca del modo del panel.
