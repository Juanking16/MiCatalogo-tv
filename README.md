# MiCatalogo TV

Cliente Android TV nativo de MiCatalogo. Esta aplicación se desarrolla primero como laboratorio de compatibilidad para el Fly G-110 (Allwinner H618, Android 12, 2 GB RAM).

## Objetivo de la primera etapa
Validar reproducción estable antes de construir catálogo, cuentas o sincronización.

## Decisiones
- Kotlin + Android SDK.
- AndroidX Media3 ExoPlayer como primer motor.
- Arquitectura preparada para evaluar LibVLC y libmpv.
- Sin Cloudflare, backend obligatorio ni servicios de cuenta en esta fase.
- Sin contenido, listas o enlaces de terceros incluidos en el repositorio.

## Estado
Fase inicial: esqueleto Android TV y banco de pruebas de reproducción.

## Pruebas
Registrar firmware, contenedor, códecs, resolución, protocolo, motor, decodificador, tiempo de inicio, FPS, cuadros perdidos, memoria y resultado.

Abrir en Android Studio y sincronizar Gradle. La primera prueba acepta una URI multimedia mediante ACTION_VIEW. Utiliza archivos o streams propios/autorizados.
