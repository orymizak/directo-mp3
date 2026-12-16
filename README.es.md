<p align="center">
  <img src="iconos-mp3/canonicos/logo-transparente-1024.png" alt="Directo MP3" width="400">
</p>

<p align="center">
  <b>Reproductor de música para Android y Android TV, con tu biblioteca local y búsqueda online opcional.</b><br>
  Android 7.0+ (Móvil, Tablet y Android TV)
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Español</b> · <a href="README.pt.md">Português</a>
</p>

---

## Descripción

Directo MP3 es un reproductor de música ligero y sin anuncios pensado para teléfonos Android,
tablets y Android TV. Reproduce la música guardada en tu dispositivo o en memorias USB, organiza
tu colección con playlists y favoritos y, si lo deseas, busca, reproduce o descarga canciones
online desde la misma interfaz.

La app siempre abre directamente en tu biblioteca local y funciona sin conexión salvo que decidas
usar la búsqueda online.

## Características

- **Música local y USB:** detecta automáticamente la música de tu dispositivo y permite elegir
  carpetas en almacenamiento externo o memorias USB.
- **Pensado para táctil y control remoto de TV:** menú lateral y deslizado horizontal entre
  secciones en móvil y tablet; navegación completa con cruceta (D-pad) en Android TV.
- **Vista de lista y cuadrícula:** alterna entre listas compactas y cuadrículas con carátulas.
- **Reproductor completo:** reproducción en segundo plano, cola, aleatorio, repetición,
  temporizador, carátula a pantalla completa y fondos dinámicos de artistas.
- **Tu colección organizada:** playlists personalizadas (con reordenamiento y selección múltiple),
  favoritos e historial de reproducción.
- **Carátulas y datos automáticos:** completa portadas e información faltante de tus canciones.
- **Búsqueda online y descargas opcionales:** busca, escucha y descarga desde YouTube, SoundCloud
  y Bandcamp con gestor de descargas integrado (se puede activar o desactivar en Configuración).
- **Varios idiomas:** disponible en inglés, español y portugués, con tamaño de interfaz ajustable
  en TV.
- **Actualizaciones en la app:** avisa cuando hay una nueva versión y verifica cada descarga
  automáticamente.

## Descarga e instalación

1. Descarga el `.apk` más reciente desde [Releases](https://github.com/orymizak/directo-mp3/releases).
2. Ábrelo en tu teléfono Android, tablet o Android TV (la misma APK universal sirve para todos) y
   permite instalar desde orígenes desconocidos si el sistema lo solicita.
3. Concede el permiso de acceso a audio al abrirla por primera vez para escanear tu música.

Las actualizaciones futuras se pueden comprobar e instalar desde **Configuración › General ›
Buscar actualizaciones ahora**.

## Requisitos

- **Android o Android TV 7.0+** (móvil, tablet o TV)

## Créditos y licencia

Directo MP3 es software libre publicado bajo licencia [GPL-3.0](LICENSE). El detalle completo de
componentes y licencias está en [`LICENCIAS.md`](LICENCIAS.md), incluyendo:

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0)
- [AndroidX Media3 / ExoPlayer](https://github.com/androidx/media) y [OkHttp](https://github.com/square/okhttp) (Apache-2.0)
- [Material Design Icons](https://github.com/Templarian/MaterialDesign) (Apache-2.0)
- Fotos dinámicas de artistas de Wikimedia Commons / Wikidata (créditos individuales en **Configuración › Acerca de › Créditos**)

<details>
<summary>Compilar desde el código fuente (para desarrolladores)</summary>

Requiere JDK 17 y Android SDK (`compileSdk 34`).

```bash
./gradlew assembleDebug    # APK de depuración
./gradlew assembleRelease  # APK de release (firmar con tu keystore antes de instalar)
```

- Las cadenas de la interfaz se generan desde `scripts/i18n/strings.py` (`python3 scripts/i18n/strings.py`).
- La firma de release lee `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` y
  `RELEASE_KEY_PASSWORD` desde propiedades de Gradle o variables de entorno.
- Cada release debe adjuntar el `.apk` firmado y `SHA256SUMS.txt` (`shasum -a 256 *.apk > SHA256SUMS.txt`).

</details>
