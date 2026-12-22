# Motor Torrent local para MiCatalogo TV

## Objetivo

Añadir una ruta de reproducción P2P local para torrents que el usuario tenga derecho a reproducir. El motor nativo entrega los datos del archivo seleccionado y un servidor HTTP enlazado exclusivamente a loopback (127.0.0.1) los presenta a Media3. AIOStreams sigue siendo únicamente el proveedor de resultados; no se convierte en el sistema de cuentas ni en el motor de reproducción.

## Dependencia y compatibilidad

- Binding nativo: FrostWire jlibtorrent Android AAR 2.1.3.5.
- Repositorio Maven: https://dl.frostwire.com/maven.
- El AAR Android requiere API 26 o posterior; por eso el minSdk de esta rama pasa de 23 a 26.
- El AAR incluye librerías nativas para las ABI Android. La ABI efectiva del Fly G-110 debe confirmarse en el propio dispositivo antes de cerrar el empaquetado.
- Esta incorporación solo prepara la dependencia. No declara que la reproducción torrent ya esté implementada.

## Flujo previsto

1. El selector detecta infoHash/magnet y clasifica el resultado como TORRENT_PENDING.
2. El usuario elige explícitamente un resultado y confirma el archivo de vídeo dentro del torrent. No se inicia una descarga al mostrar resultados.
3. El motor crea una sesión única, valida hash y metadatos, descarta archivos no seleccionados y aplica límites de recursos.
4. Se priorizan las piezas necesarias para el intervalo solicitado; no se debe confiar únicamente en descarga secuencial para streaming.
5. Un servidor HTTP local sirve únicamente el archivo seleccionado, con soporte de solicitudes Range, espera acotada por piezas y cierre limpio de conexiones.
6. Media3 reproduce http://127.0.0.1:<puerto>/... Al detenerse el reproductor, el motor pausa o elimina la tarea según la política de sesión.

## Límites iniciales para el Fly G-110

- Una sola tarea torrent activa.
- Un solo archivo de vídeo seleccionado por tarea.
- Descarga en caché interna; límite de 4 GB por archivo y reserva mínima de 512 MB de espacio libre antes de iniciar. No se descargan archivos adicionales del torrent.
- Límites conservadores de conexiones/peers y velocidades; no usar consultas bloqueantes de estado desde el hilo principal.
- Tiempo máximo de espera por pieza y errores explícitos si no hay pares o la pieza no llega.
- Servidor HTTP ligado a loopback, sin exposición a la LAN.
- Detener la sesión y liberar sockets, alert loops y handles al salir de reproducción.
- No se puede garantizar fluidez: depende de disponibilidad de piezas, seeders, ancho de banda, almacenamiento y capacidad del firmware.

## Seguridad y privacidad

- Aceptar únicamente magnet links o metadatos torrent procedentes del resultado elegido y validarlos antes de añadirlos.
- No registrar magnets, credenciales, direcciones IP de pares ni nombres completos de archivos.
- No habilitar proxies externos, trackers añadidos por la app ni descargas automáticas.
- El usuario debe usar el motor solo con contenido que tenga autorización para descargar y reproducir.

## Criterios de aceptación antes de activar la función

- CI compila el AAR y ejecuta pruebas unitarias.
- Se valida que el dispositivo expone ABI compatible con el AAR.
- Pruebas con torrents de prueba propios: metadatos, selección de archivo, piezas faltantes, peticiones HTTP Range, pausa, cancelación y liberación de recursos.
- Prueba real en Fly G-110 registrando RAM libre, tiempo al primer frame, buffering, CPU y estabilidad durante al menos 20 minutos.
- Si la memoria cae por debajo del umbral seguro o aparecen bloqueos, la función debe detenerse y mostrar un error recuperable, no congelar la interfaz.

## Estado

Etapa 2 (en desarrollo): dependencia nativa, validación de magnets/info-hash, consulta explícita de metadata y descarga selectiva de un único archivo con prioridades IGNORE para el resto. La interfaz todavía no invoca este motor. Se añadieron un servidor HTTP loopback con soporte GET/HEAD y Range de un solo tramo, token aleatorio por sesión, límite de espera por bloque y una ReadinessGate obligatoria para impedir servir bytes de archivos preasignados que aún no estén descargados. Se añadió un adaptador Media3 y pruebas HTTP de rango/ruta. Android permite cleartext únicamente para 127.0.0.1 mediante Network Security Config. ReadinessGate ya consulta `TorrentHandle.havePiece()` para cada pieza que cubre el bloque solicitado, y pide prioridad temporal mediante `setPieceDeadline()` antes de esperar. La interfaz ahora permite elegir el resultado torrent, consultar metadatos, seleccionar un archivo de vídeo, iniciar la descarga selectiva y abrir el endpoint local en Media3. Se añadieron pruebas de HTTP Range y ruta no autorizada. La compilación de esta integración y las pruebas en hardware todavía deben terminar antes de considerarla validada.
