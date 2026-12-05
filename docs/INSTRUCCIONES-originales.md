# DIRECTO-MP3 — Aplicación musical multiproveedor para Android TV

## Objetivo

Desarrollar `directo-mp3`, una aplicación Android TV nativa en Java que funcione como reproductor musical, buscador multiproveedor, biblioteca local y administrador de descargas.

La aplicación debe mantener la identidad visual de `directo-tv`, pero tener su propia arquitectura y código.

## 1. Auditoría inicial

Antes de programar:

- Inspeccionar el proyecto real `directo-tv`.
- Documentar colores, tipografías, tarjetas, navegación, animaciones, transiciones y comportamiento D-pad.
- Inspeccionar el entorno Android y sus dependencias.
- Investigar proveedores, motores de descarga y licencias.
- Presentar arquitectura y plan antes de modificar archivos.

No modificar `directo-tv`.

No comenzar a programar hasta recibir aprobación.

## 2. Tecnología

- Java nativo.
- Android SDK.
- Android Views.
- Media3/ExoPlayer para reproducción.
- SQLite o Room si se justifica.
- Storage Access Framework.
- Servicios multimedia y reproducción en segundo plano.

Evitar Kotlin, Flutter, WebView y frameworks innecesarios.

## 3. Filosofía

- Interfaz minimalista, estilo Windows Metro.
- Navegación optimizada para control remoto D-pad.
- Aplicación vacía al instalarse.
- Sin proveedores, canciones, listas ni catálogos precargados.
- Sin cuentas propias ni backend centralizado.
- Sin telemetría, publicidad ni rastreo.
- Permisos mínimos.
- Código modular y ligero.

## 4. Proveedores

Crear un sistema de adaptadores independientes.

El usuario podrá incorporar manualmente proveedores compatibles.

Investigar:

- YouTube.
- SoundCloud.
- Bandcamp.
- Internet Archive.
- Otras fuentes musicales compatibles.

No integrar Spotify ni Deezer.

Cada proveedor declarará sus capacidades:

- Búsqueda.
- Metadatos.
- Reproducción.
- Descarga autorizada.
- Portadas.
- Autenticación requerida.

Introducir un dominio no debe habilitar automáticamente una integración inexistente.

## 5. Búsqueda unificada

Permitir buscar simultáneamente en todos los proveedores habilitados.

Mostrar resultados combinados con:

- Portada.
- Título.
- Artista.
- Duración.
- Logotipo del proveedor.
- Disponibilidad de reproducción.
- Disponibilidad de descarga.

Permitir filtrar por proveedor y evitar duplicados cuando exista información suficiente.

## 6. Reproductor

Implementar:

- Reproducción y pausa.
- Siguiente y anterior.
- Cola.
- Aleatorio y repetición.
- Favoritos.
- Historial.
- Portadas y metadatos.
- Controles multimedia.
- Reproducción en segundo plano.
- Implementar un servicio de reproducción en primer plano compatible con Android TV.
- Mantener la reproducción al salir de la aplicación o apagar la pantalla, cuando el dispositivo lo permita.
- Integrar controles multimedia en la notificación y pantalla de bloqueo cuando estén disponibles.
- Gestionar correctamente interrupciones, reconexiones y recuperación del reproductor.
- Utilizar Media3/ExoPlayer cuando resulte adecuado.

## 7. Motor avanzado yt-dlp

Investigar e integrar opcionalmente yt-dlp.

Evaluar especialmente:

- yt-dlp-android.
- Chaquopy.
- Python 3.13.
- FFmpeg.
- Dependencias y licencias.

Mantener Java como lenguaje principal. Python será exclusivamente un motor interno.

El modo avanzado podrá permitir:

- Introducir URLs.
- Consultar metadatos y formatos.
- Seleccionar audio cuando esté permitido.
- Gestionar descargas.
- Mostrar progreso.
- Cancelar operaciones.
- Incorporar archivos a la biblioteca.

El motor debe estar desactivado inicialmente.

No implementar elusión de DRM, autenticación obligatoria o restricciones de descarga. Que yt-dlp admita un sitio no significa que cualquier operación esté autorizada.

## 8. Biblioteca y descargas

Implementar una biblioteca local independiente de los proveedores.

- Artistas, álbumes y canciones.
- Listas de reproducción.
- Favoritos.
- Historial.
- Importación de archivos.
- Edición de metadatos.
- Portadas.
- Detección de duplicados.
- Cola de descargas.
- Pausa y reanudación cuando sea compatible.

No eliminar archivos automáticamente ni compartirlos sin autorización explícita.

### Almacenamiento público y persistencia

- Utilizar `Music/directo-mp3/` como destino predeterminado de las descargas, mediante Android MediaStore.
- Permitir seleccionar otra ubicación mediante Storage Access Framework (SAF).
- Mantener la biblioteca independiente de la ubicación física de los archivos.
- Las canciones descargadas deben permanecer en el dispositivo aunque se desinstale la aplicación.
- Reservar el almacenamiento privado para caché, temporales y datos internos.
- Evitar permisos generales de almacenamiento cuando las API modernas de Android permitan prescindir de ellos.
- No utilizar `DCIM` como destino musical predeterminado.

## 9. Arquitectura sugerida

- `core`
- `providers`
- `search`
- `metadata`
- `player`
- `downloads`
- `library`
- `storage`
- `advanced`
- `ytdlp`
- `ui`

Los módulos deben ser independientes. Un proveedor defectuoso no debe afectar al reproductor ni a la biblioteca.

## 10. Licencias y distribución

Preferencia por MIT para el código propio, previa auditoría de dependencias.

Revisar licencias transitivas, componentes nativos y FFmpeg.

Distribución mediante APK y GitHub Releases, con instalación manual.

No depender de Google Play.

## 11. Metodología

1. Auditar `directo-tv`.
2. Investigar proveedores.
3. Evaluar yt-dlp.
4. Auditar licencias.
5. Proponer arquitectura.
6. Diseñar interfaz.
7. Implementar biblioteca y reproductor.
8. Implementar proveedores.
9. Implementar descargas.
10. Probar en dispositivos Android TV físicos.
11. Optimizar y preparar releases.

## Primera entrega

Entregar exclusivamente el informe de auditoría, viabilidad, arquitectura, dependencias, licencias y plan de trabajo.

No modificar ni crear archivos hasta recibir aprobación explícita.