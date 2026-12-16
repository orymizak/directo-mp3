# Licencias de directo-mp3

**Directo MP3 se publica bajo GPL-3.0** (ver `LICENSE`, texto oficial de gnu.org). Motivo: enlaza NewPipe Extractor (GPL-3.0). Decisión del autor, 30-11-2026.

| Componente | Autor | Licencia | Uso | Estado |
|---|---|---|---|---|
| NewPipe Extractor v0.27.1 | Team NewPipe | GPL-3.0 | dependencia enlazada | verificar al publicar |
| Media3 / ExoPlayer 1.4.1 | Google | Apache-2.0 | dependencia | verificar |
| OkHttp 4.12.0 | Square | Apache-2.0 | dependencia | verificar |
| AndroidX (appcompat, recyclerview, documentfile) | Google | Apache-2.0 | dependencia | verificar |
| Open Sans / Noto Sans | Steve Matteson / Google | Apache-2.0 / OFL | fuentes (logos: Noto Sans Bold) | verificar |
| WindowsIcons / Modern UI Icons | Templarian | CC BY 3.0 (según `strings.xml`) | iconos | **verificar licencia y exigir atribución en "Acerca de"** |
| Material Design Icons (`res/drawable/ic_mdi_*.xml` e `ic_menu_search.xml`: « », ojo, aleatorio, repetir, temporizador, estrella, volver, historial, lupa, corazón) | Templarian / Pictogrammers — github.com/Templarian/MaterialDesign | Pictogrammers Free License; iconos Apache-2.0 (LICENSE del repo consultado el 30-11-2026; `history` y `magnify` descargados el 01-12-2026) | iconos del reproductor | compatible con GPL-3.0; acreditado en "Acerca de › Créditos" |
| Octicons `mark-github-24` (`res/drawable/ic_github.xml`) | GitHub Inc. — github.com/primer/octicons | MIT (LICENSE del repo consultado el 15-12-2026). El logo de GitHub es marca de GitHub: se usa solo para enlazar a repositorios en GitHub | "Acerca de › Enlaces" en móvil | compatible con GPL-3.0 |
| `MetroLoaderView` (animación de carga de 5 puntos) | sin atribución (decisión del autor, 30-11-2026: no se encontró el origen; no se atribuye a nadie) | — | `ui/MetroLoaderView.java` | — |
| Estilo de avisos/foco (`ui/Notice.java`, `ui/Modals.java`) | David, de directo-tv | MIT (directo-tv) | código propio adaptado | compatible con GPL-3.0 |
| Fotos de la Portada dinámica (Wikidata + Wikimedia Commons) | autor de cada foto | la de cada archivo (CC BY, CC BY-SA, CC0, dominio público…); el crédito de cada foto mostrada (autor · licencia · archivo) va en Configuración › Acerca de › Créditos (desde el 01-12-2026 ya no sobre la imagen) | se descargan al reproducir, no se redistribuyen con la app | API pública sin clave, User-Agent de la app; revisar política de uso de la API de Wikimedia al publicar |
| Logos e iconos de la app (pack v10, rosa → rojo, audífonos) | generados con muse.ai | por confirmar | recursos propios | ver `_familia/ICONOS.md` |

Python, yt-dlp y QuickJS no forman parte del proyecto (ver `ideas/`, ignorado por git).
Metadatos: la app consulta MusicBrainz, iTunes y Deezer (proveedores de metadatos/carátulas). Revisar sus términos de uso de API.
