# Plan de validación

1. Entorno: JDK 17 disponible, SDK 36, Gradle 8.13 y FFmpeg/FFprobe comprobados. Wrapper incluido.
2. HDR10: recurso PQ generado y metadatos verificados. Validar decodificación real en Activity antes de activar el servicio.
3. Overlay: implementación experimental. Validar primero 512 px y comparar el banding, luego reducir a 256, 128, 64, 32, 16, 8, 4 y 1 px. Repetir con reproducción y pausa, distintas opacidades y posición parcial fuera de pantalla.
4. Persistencia: verificar servicio tras salir de la Activity, pantalla apagada/encendida, notificación y parada explícita.
5. Diagnóstico: comparar ratio, formato, fotograma, estado y observación directa. Registrar resultados positivos y negativos.

Resultado físico de la versión 0.1.0: el usuario confirmó que el overlay reduce/elimina el banding perceptible, incluso a 1 px, en su S24 Ultra. La versión 0.2.0 incorpora controles en vivo y optimizaciones. La 0.3.0 añade persistencia de la intención de reactivación, receptor de arranque, notificación de recuperación en Android 15+ e icono adaptativo. Validar ambas versiones mediante compilación y regresión física; la caché de Gradle está restringida en la sesión de ejecución.
