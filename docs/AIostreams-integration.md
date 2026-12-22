# Integración de AIOStreams en MiCatalogo TV

## Alcance de esta fase

AIOStreams se integra inicialmente como proveedor externo de búsqueda de transmisiones. No será el sistema de cuentas de MiCatalogo ni la fuente principal del catálogo y los metadatos.

## Límites de responsabilidad

- **Cuentas MiCatalogo:** identidad y perfiles locales (máximo inicial: cinco).
- **Catálogo/metadatos:** permanecen en su módulo independiente.
- **AIOStreams:** conexión por perfil a una instancia y consulta de `GET /api/v1/search`.
- **Selector de transmisiones:** interpreta los resultados y decide qué adaptador puede intentar reproducirlos.
- **Media3:** motor principal para URLs directas HTTP compatibles; el adaptador aplica `requestHeaders` y se añadió soporte HLS.
- **libmpv:** alternativa que se evaluará por separado.
- **FacilitoPlay:** integración independiente mediante WebView e iframe. No entrega necesariamente URLs directas.

## API implementada

El cliente inicial exige HTTPS y usa HTTP Basic:
`Authorization: Basic base64(uuid:password)`

Consulta:
`GET /api/v1/search?type={type}&id={id}&format=true`

Admite `requiredFields` repetidos. Por defecto no se exige ningún campo, para no descartar resultados útiles que tengan metadatos incompletos.

## Modelo de transmisión

El modelo tipado expone los campos de presentación (`name` y `description`, cuando se solicita `format=true`) y los necesarios para la primera clasificación: `url`, `externalUrl`, `infoHash`, `fileIdx`, `sources`, `seeders`, `filename`, `size`, `type`, `requestHeaders`, `responseHeaders`, `service`, `cached`, `bitrate` y `duration`. También conserva el objeto JSON original para no perder campos que todavía no se consumen.

## Reglas de seguridad

- No incluir UUID ni contraseña en logs, URLs o mensajes de error.
- Las conexiones se guardan por identificador de perfil mediante AES-GCM; la clave AES se genera y conserva en Android Keystore.
- No registrar UUID, contraseña, cabeceras Authorization ni el contenido descifrado.
- No compartir credenciales entre perfiles.
- La contraseña cifrada que entrega AIOStreams es específica de la instancia que la generó.
- Las peticiones de red deben ejecutarse fuera del hilo principal.
- No asumir que todos los resultados contienen una URL directa reproducible.

## Pendiente antes de conectar la interfaz

1. Conectar el almacenamiento cifrado a la pantalla de configuración de perfiles.
2. Pruebas del almacenamiento en dispositivo y del parser con respuestas reales anonimizadas.
3. Conectar el selector y el adaptador Media3 a la interfaz de reproducción.
4. Verificar encabezados, HLS y compatibilidad real de cada fuente en el Fly G-110.
5. Evaluación separada de torrents, enlaces externos y libmpv.
6. Pruebas reales en Fly G-110.

Esta fase no modifica el catálogo, FacilitoPlay ni los motores de reproducción existentes.
