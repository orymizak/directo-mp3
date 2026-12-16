# Deuda técnica: Tema de color y transiciones de «Buscar online»

**Estado:** Desactivado temporalmente (comentado en el código fuente; recursos y utilidades conservados en el repositorio).  
**Motivo:** En móvil, la transición de fondo y cuadros al entrar/salir de **Buscar online** producía *lag* / caída de fotogramas.

---

## 1. Qué se había integrado

La sección **Buscar online** tenía una paleta propia (tonos morados/rosa oscuro) que sustituía al tema neutro con un fundido de `280 ms` (`Fades.SECTION_MS`):

### Recursos preservados (sin uso en tiempo de ejecución)
- **Paleta en `app/src/main/res/values/colors.xml`:**
  - `online_bg` (`#FF1C111C`): fondo principal, barra de estado y barra de navegación.
  - `online_bar` (`#FF300D2D`): barra superior y mini-reproductor inferior.
  - `online_item` (`#FF2A1529`), `online_tile` (`#FF451C40`), `online_selected` (`#FF3C2040`): filas, botones de barra y miniaturas.
  - `online_drawer` (`#FF210E1F`), `online_drawer_item` (`#FF1B0B1A`), `online_drawer_index` (`#FF2B1229`): drawer lateral y menú `⋮` en móvil.
- **Selectores en `app/src/main/res/drawable/`:**
  - `selector_icon_online.xml`
  - `selector_nav_online.xml`
  - `selector_index_online.xml`
  - `selector_field_online.xml`
  - `selector_row_fill_online.xml`
  - `selector_row_button_online.xml`

### Código preservado / comentado
- **`app/src/main/java/com/directomp3/SectionNav.java`** *(comentado en `applySectionColors` y métodos auxiliares)*:
  - `paintSectionTheme(boolean online)`: animaba `main_root`, `top_bar`, `now_playing_box`, barra de estado y barra de navegación con `ValueAnimator` + `ArgbEvaluator` (`280 ms`), y disparaba el reteñido de barra, drawer, historial y resultados.
  - `applyTopBarTiles(boolean online)`: aplicaba `Fades.crossfadeBackground` a los botones de la barra superior, el campo `online_query_input`, el fondo del `nav_drawer` y los 5 botones del drawer (más `fadeNavIconBox` con `Fades.crossfadeLayer` para la capa 0 del icono).
  - `fadeResultsInAfterLayout()`: usaba `OnPreDrawListener` para fundir las filas de `OnlineTrackAdapter` de gris a morado tras maquetar.
  - `shownOnlineTiles` en `showMobileDropdown()` / `addDropdownItem()`: teñía el menú `⋮` cuando Online estaba activo.
- **`app/src/main/java/com/directomp3/MainActivity.java`** *(comentado en `sectionSwipe`)*:
  - `BodySwipe.Listener.onPeekStart()`: al empezar a deslizar fuera de Online, pasaba filas a neutro sin animación, lanzaba `paintSectionTheme(false)` y devolvía `true` para que `BodySwipe` hiciera `fadeSnapshot()`.
  - `BodySwipe.Listener.onPeekEnd()`: llamaba a `sectionNav.applySectionColors()` al asentarse el deslizamiento.
- **`app/src/main/java/com/directomp3/SectionSearch.java`** *(comentado en `showSearchHistory` y `fadeHistoryInAfterLayout`)*:
  - Entraba el historial de búsquedas en gris y lo fundía al tono Online tras el layout mediante `OnPreDrawListener` + `songAdapter.fadeOnlineTiles(true, listView)`.
- **Utilidades intactas (no invocadas mientras esté desactivado):**
  - `app/src/main/java/com/directomp3/ui/Fades.java`: `crossfadeBackground` y `crossfadeLayer` basados en `LayerDrawable` + `ValueAnimator`.
  - `app/src/main/java/com/directomp3/ui/BodySwipe.java`: `fadeSnapshot()` (segunda captura superpuesta con fundido).
  - `app/src/main/java/com/directomp3/ui/OnlineTrackAdapter.java`: `retheme(...)` y `applyTheme(...)`.
  - `app/src/main/java/com/directomp3/ui/SongAdapter.java`: `fadeOnlineTiles(...)`, `setOnlineTilesNow(...)`, `retheme(...)` y `applyTheme(...)`.

---

## 2. Causas del *lag* detectadas en móvil

1. **IPC al sistema en cada fotograma (`SectionNav.paintSectionColors` / `paintNavBar`):**
   - `Window.setStatusBarColor`, `Window.setNavigationBarColor`, `setNavigationBarContrastEnforced(false)` y `WindowCompat.getInsetsController(...).setAppearanceLightNavigationBars(false)` se invocaban en cada tick del `ValueAnimator` (60–120 Hz), generando llamadas Binder a `SystemUI` e invalidaciones de `DecorView` en cada frame.
2. **Decenas de `ValueAnimator` e inflados XML simultáneos (`Fades.java` + adaptadores):**
   - Se lanzaban ~40–60 `ValueAnimator` independientes en el mismo frame (incluyendo vistas `View.GONE` y el `nav_drawer` cerrado/oculto), inflando ~80–120 `StateListDrawable` desde XML en el hilo principal y dibujando doble capa (`LayerDrawable`) con mezcla alfa cada frame.
3. **Doble captura `Bitmap` en CPU al iniciar el swipe (`BodySwipe.java`):**
   - Al deslizar fuera de Online, en el primer `ACTION_MOVE` se ejecutaban a la vez: `takeSnapshot()` (`ARGB_8888` completo + `draw` por CPU), `onPeekStart()` (reteñido + `paintSectionTheme`), `fadeSnapshot()` (segundo `ARGB_8888` completo + segundo `draw` por CPU) y `onStep.accept(...)` (cambio de adaptador y layout de la sección vecina).
4. **Colisión al abrir desde el drawer:**
   - El cierre animado del `DrawerLayout`, el `notifyDataSetChanged()`, la animación `alpha`/`translationX` de `contentFrame` y todos los fundidos de color arrancaban en los mismos fotogramas.

---

## 3. Plan recomendado para la futura reimplementación

- **Barras del sistema sin IPC por frame:** configurar `setNavigationBarContrastEnforced(false)` y `setAppearanceLightNavigationBars(false)` una sola vez (no dentro del animador). Idealmente usar *edge-to-edge* con barras transparentes sobre el propio fondo de `main_root`, o bien cambiar `statusBarColor`/`navigationBarColor` una sola vez (sin interpolar por frame). Cachear referencias a `main_root` y `top_bar`.
- **Un único `ValueAnimator` compartido y cero animaciones en vistas ocultas:** si `!v.isShown()` (o el drawer está cerrado), aplicar el fondo final directamente sin animar. Para las vistas realmente visibles, conducir la transición desde un solo reloj y preferir tintes/colores sólidos (`ColorDrawable` / `GradientDrawable.setColor`) en lugar de inflar pares de `StateListDrawable` y envolverlos en `LayerDrawable` en cada transición.
- **Evitar el segundo `Bitmap` en `BodySwipe`:** no llamar a `fadeSnapshot()` en el primer `ACTION_MOVE` (o bien no cambiar colores durante el arrastre, solo al confirmar el cambio de sección, y reciclar el `Bitmap` del snapshot al retirarlo del overlay).
- **Desacoplar del cierre del drawer:** si se entra desde el drawer lateral, iniciar el fundido de color cuando el drawer termine de cerrarse (o sin animar vistas del drawer mientras se cierra).
