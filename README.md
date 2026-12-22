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
Fase de integración: cliente AIOStreams Search API, almacenamiento cifrado por perfil, selector inicial de streams y pruebas unitarias del selector. La interfaz y la reproducción conectada siguen pendientes.

## Pruebas
Registrar firmware, contenedor, códecs, resolución, protocolo, motor, decodificador, tiempo de inicio, FPS, cuadros perdidos, memoria y resultado.

Abrir en Android Studio y sincronizar Gradle. La rama `integration/aiostreams-search` contiene el trabajo de integración y un flujo de GitHub Actions para ejecutar pruebas unitarias y generar un APK debug. Utiliza archivos o streams propios/autorizados.
