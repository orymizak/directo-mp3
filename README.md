# Directo MP3

Aplicación Android TV de música, en Java. Proyecto independiente de Directo TV y de Spike A.

- Paquete: `com.directomp3`
- Aplicación: Directo MP3
- Plan técnico de referencia: `directo-mp3-plan-tecnico.md` (v2, corregido)

## Incremento actual (2+3+4)

- Interfaz TV con D-pad: lista de canciones/álbumes, botones enfocables,
  foco visible, atrás sale del filtro de álbum antes que de la app.
- Biblioteca local/USB: MediaStore (música indexada, local y USB) +
  carpeta SAF elegida por el usuario (USB sin indexar).
- Listado de canciones y álbumes (agrupados por álbum + artista).
- Reproducción real con Media3: ExoPlayer en `MusicService`
  (MediaSessionService), controlado desde la Activity con MediaController.
  Cola, play/pausa, anterior/siguiente, progreso actual/total.
- Estados: cargando, vacío, error de escaneo, permiso denegado, error de reproducción.

## Lo que NO hace todavía (no declarar como terminado)

- No busca en servicios online. NewPipe Extractor llega en el Incremento 6.
- No convierte a MP3 (sin ffmpeg).
- La barra de progreso es solo informativa: no hay seek con D-pad.
- Los archivos de una carpeta SAF no muestran duración ni portada,
  porque no se leen sus metadatos en este incremento.
- No hay búsqueda por texto todavía.

## Compilar e instalar (en tu Mac, como Spike A)

```bash
cd directo-mp3
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

La APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Prueba en el Sony BRAVIA VU3

1. Abrir la app: debe pedir el permiso de audio y escanear.
2. Con música local en el TV: debe listar canciones y álbumes.
3. Con un USB con MP3: si el sistema lo indexa, aparece en MediaStore;
   si no, usar “Carpeta USB” y elegir la carpeta del USB.
4. Pulsar una canción con OK: debe sonar, la barra debe mostrar
   título, artista y progreso, y ▶/⏸, ⏮, ⏭ deben funcionar.
5. Salir a la pantalla principal del TV: la música debe seguir sonando
   (servicio en primer plano) y la notificación debe aparecer.
6. Sin música: debe verse “Biblioteca vacía” con las instrucciones.

## Notas

- `minSdk 24` es hipótesis inicial, pendiente de validación en Android 11 / API 30.
- Java 17, AGP 8.5.2, Gradle 8.7, Media3 1.4.1 (fijada).
- Este entorno (Muse) no tiene Java ni Android SDK, así que aquí no se puede
  compilar ni verificar la APK. La compilación y la prueba en el Sony se hacen
  en tu Mac, igual que Spike A.
- Licencia del proyecto: GPL-3.0-or-later (ver plan técnico v2, §3).
