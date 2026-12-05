# Directo MP3 — Paquete multiplataforma v10

App de la familia Directo. Ícono: Audífonos en blanco, de la referencia de David.
Texto: **Directo MP3**, una línea, Noto Sans Bold, blanco.
Degradado: **#FF4D8D → #EF4444**, diagonal, arriba-izquierda a abajo-derecha.
Fórmula: `t = (x/W + y/H) / 2`. Un solo degradado continuo en toda la forma, sin costuras ni vértices.

## Regla 0 — sin archivos repetidos

Un archivo canónico = una imagen. Ningún archivo se repite con otro nombre en este paquete.

- Si un uso necesita otro tamaño, se **escala uniformemente** desde el archivo canónico indicado, con LANCZOS, sin estirar. Nunca se copia el mismo PNG con un nombre distinto.
- Los archivos `icono.ico` e `icono.icns` ya contienen varios tamaños dentro. No extraerlos como PNG duplicados.
- `MANIFIESTO.json` es la versión legible por máquina de esta misma tabla. Si hay conflicto, manda `MANIFIESTO.json`.
- Para 16:9 **nunca** se estira el master 3100×1000. Se usa `banner-tv-1280x720.png`, que es un layout propio a 16:9.

## Archivos canónicos (todos en `canonicos/`)

| Archivo | Qué es | Tamaño |
|---|---|---|
| `icono-cuadrado-1024.png` | Audífonos blancos sobre degradado, cuadrado completo | 1024×1024 |
| `icono-cuadrado-512.png` | Lo mismo, a 512 | 512×512 |
| `icono-transparente-degradado-512.png` | Solo los audífonos, rellenos con su degradado, fondo transparente | 512×512 |
| `icono-transparente-blanco-512.png` | Solo los audífonos en blanco, fondo transparente, al 62% (zona segura) | 512×512 |
| `logo-transparente.png` | Audífonos + texto "Directo MP3", degradado, fondo transparente | 2786×693 |
| `logo-transparente-1024.png` | Lo mismo, a 1024 de ancho | 1024×255 |
| `banner-tv-1280x720.png` | Audífonos + texto, layout 16:9 propio, sin estirar | 1280×720 |
| `barra-superior.png` | Audífonos + texto, pequeño, sobre degradado | 446×144 |
| `barra-superior-oscura.png` | Lo mismo, degradado oscurecido | 446×144 |
| `fondo-degradado-1024.png` | Solo degradado, sin ícono ni texto | 1024×1024 |
| `fondo-degradado-1920x1080.png` | Solo degradado, 16:9 | 1920×1080 |
| `master-3100x1000.png` | Diseño completo, fondo degradado | 3100×1000 |
| `icono.ico` | Windows, contiene 256, 128, 64, 48, 32, 16 | — |
| `icono.icns` | macOS, contiene 1024, 512, 256, 128, 32, 16 | — |
| `icono-macos-1024.png` | macOS, audífonos al 62% con margen, sobre degradado | 1024×1024 |
| `icono-macos-squircle-1024.png` | macOS, vista previa con máscara squircle, fondo transparente | 1024×1024 |

## Definiciones — qué ícono va en cada sitio

### Logo
`canonicos/logo-transparente.png`
Audífonos + texto "Directo MP3", degradado, fondo transparente. Para cabecera de la app, web, splash y presentaciones. **No** usar el ícono cuadrado como logo.

### Acerca de
**El mismo archivo que el logo: `canonicos/logo-transparente.png`.**
Ambos son transparentes y es el mismo diseño, por eso no hay un archivo aparte. Si se necesita a 1024 de ancho, usar `logo-transparente-1024.png`.
Si el Acerca de lleva fondo, el fondo es `fondo-degradado-1920x1080.png`, con el logo transparente encima.

### Barra de estado / barra superior
`canonicos/barra-superior.png` (clara) y `canonicos/barra-superior-oscura.png` (oscura), 446×144. Audífonos + texto en pequeño, dentro de la app.

### Segundo plano / fondo
`canonicos/fondo-degradado-1024.png` (cuadrado) o `canonicos/fondo-degradado-1920x1080.png` (16:9).
Solo degradado, sin ícono ni texto. Es el segundo plano: fondo adaptativo de Android, splash, fondo de TV y fondo de ventana. Encima va el primer plano, que es el ícono en blanco.

## Por plataforma

### Android TV
| Uso | Archivo canónico | Destino |
|---|---|---|
| Banner Leanback | `banner-tv-1280x720.png` | `android:banner="@drawable/app_banner"`, `res/drawable-xhdpi/app_banner.png` |
| Banner 640×360 y 320×180 | el mismo banner | Escalar desde 1280×720, no otro archivo |
| Ícono cuadrado (respaldo, lista de apps) | `icono-cuadrado-512.png` | `android:icon="@mipmap/ic_launcher"` |

### Android móvil
| Uso | Archivo canónico | Destino |
|---|---|---|
| Adaptativo, fondo | `fondo-degradado-1024.png` | `res/mipmap-xxxhdpi/ic_launcher_background.png`, 432×432 |
| Adaptativo, primer plano | `icono-transparente-blanco-512.png` | `res/mipmap-xxxhdpi/ic_launcher_foreground.png`, 432×432 |
| Legacy, mipmap | `icono-cuadrado-1024.png` | mdpi 48, hdpi 72, xhdpi 96, xxhdpi 144, xxxhdpi 192 |
| Play Store | `icono-cuadrado-512.png` | Google Play, 512×512 |

Ojo: en el primer plano **no** va la versión con degradado, se fundiría con el fondo. Va los audífonos en blanco, transparente, al 62%.

### iPhone / iOS
| Uso | Archivo canónico | Destino |
|---|---|---|
| App Store | `icono-cuadrado-1024.png` | 1024×1024, sin transparencia, sin esquinas redondeadas: iOS aplica la máscara |
| iPhone | `icono-cuadrado-1024.png` | 180, 120, 87, 80, 58, 40 |
| iPad | `icono-cuadrado-1024.png` | 167, 152, 76 |

Plantilla en `plantillas/ios/AppIcon-Contents.json`. Cada tamaño se genera escalando desde 1024.

### macOS
| Uso | Archivo canónico | Destino |
|---|---|---|
| Ícono de app | `icono-macos-1024.png` | AppIcon 1024×1024 en Xcode / Electron / Tauri |
| Ícono de app (.icns) | `icono.icns` | `AppIcon.icns` en el bundle, tal cual, construido desde `icono-macos-1024.png` |
| Vista previa squircle | `icono-macos-squircle-1024.png` | Solo vista previa, no usar en el bundle |
| Regenerar el .icns, si hace falta | `icono-macos-1024.png` | Generar con `iconutil` desde un iconset |

### Windows
| Uso | Archivo canónico | Destino |
|---|---|---|
| Ícono de app, acceso directo, instalador | `icono.ico` | Tal cual, barra de tareas y Explorador |
| Tile / Microsoft Store | `icono-cuadrado-512.png` | Tile 150×150, 310×310, Store 512×512 |

### Linux
| Uso | Archivo canónico | Destino |
|---|---|---|
| Ícono de app (.desktop) | `icono-cuadrado-1024.png` | `/usr/share/icons/hicolor/<tamaño>x<tamaño>/apps/directo-mp3.png`, tamaños 1024, 512, 256, 128, 64, 48, 32, 16 |
| Bandeja / estado (tray) | `icono-transparente-blanco-512.png` | Sobre fondo oscuro; sobre fondo claro, `icono-transparente-degradado-512.png` |

Plantilla en `plantillas/linux/directo-mp3.desktop` (`Icon=directo-mp3`).

### Web / favicon
`icono.ico`, reutiliza el de Windows. No crear otro favicon.

## Verificación para el agente

1. Leer `MANIFIESTO.json` y comprobar que cada `archivo` existe y su `md5` coincide.
2. Comprobar que no hay dos archivos con el mismo `md5` en `canonicos/`.
3. Al escalar, comprobar proporción: ancho/alto del origen = ancho/alto del destino. Si no coincide, es un layout nuevo, no un estiramiento.
4. Comprobar los transparentes sobre fondo oscuro y sobre fondo claro: no debe quedar halo ni fondo opaco.
5. No afirmar que compila. Este paquete no se ha compilado ni probado en Android Studio, Xcode ni en un instalador. Solo se verificó estructura, integridad del zip y proporciones.
