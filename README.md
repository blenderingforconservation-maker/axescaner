# Medidor (Android)

App para medir distancias, áreas y escanear espacios con la cámara del teléfono o la tableta.

## Modos

- **Distancia:** toca dos puntos y verás la medida.
- **Área:** marca 3 o más puntos sobre una superficie y verás el área.
- **Escanear:** graba la forma del espacio como nube de puntos y la guardas en PLY o GLB.

## Uso

1. Abre la app y concede el permiso de cámara.
2. Apunta a la superficie: la mira se vuelve turquesa cuando la detecta.
3. Pulsa **+** para añadir un punto (o toca directamente la pantalla).
4. Para escanear: elige **Escanear**, pulsa el botón rojo y mueve despacio el teléfono alrededor del espacio. Pulsa **parar** al terminar.
5. Pulsa **Guardar o compartir** y elige dónde guardarlo: Google Drive, Archivos, WhatsApp, correo, etc. Se envían dos archivos:
   - `.ply`: nube de puntos (Blender, CloudCompare, MeshLab).
   - `.glb`: modelo 3D (visor web de glTF, Blender, Windows 3D Viewer).

## Requisitos

- Android 8.0 (API 26) o superior.
- Teléfono o tableta compatible con **ARCore**. La app lo indica si no lo es.
- El escaneo necesita soporte de profundidad (Depth API). Con sensor LiDAR o ToF la calidad es mejor.

La precisión depende del dispositivo, la luz y la superficie. Las superficies brillantes, oscuras o lisas miden peor. Para trabajos que exijan precisión, verifica con un metro.

## Obtener el APK

### Opción A: Android Studio (en tu PC)

1. Abre la carpeta `medidor-android` en Android Studio.
2. Espera a que termine la sincronización de Gradle.
3. Ve a **Build → Build APK(s)**.
4. El APK queda en `app/build/outputs/apk/debug/app-debug.apk`. Cópialo al teléfono e instálalo (hay que permitir "instalar apps desconocidas").

### Opción B: GitHub Actions

Si subes el proyecto a un repositorio de GitHub, el workflow `.github/workflows/build-apk.yml` compila el APK automáticamente. Lo descargas desde la pestaña **Actions** → última ejecución → **Artifacts** → `medidor-apk`.

## Estructura

```
app/src/main/java/com/ponteabrillar/medidor/
├── MainActivity.kt    Actividad, permisos y comprobación de ARCore
├── MeasureScreen.kt   Interfaz (visor, mira, resultado, botones)
├── ArEngine.kt        Sesión AR, fondo de cámara, toques y captura de profundidad
├── MeasureState.kt    Estado compartido, distancia, área, buffer de escaneo
└── Export.kt          Escritura de PLY y GLB
```

## Notas

- La versión de ARCore está en `app/build.gradle.kts` (`com.google.ar:core`).
- Las imágenes no se guardan. Solo se guardan los puntos del escaneo, y solo cuando tú lo compartes.
- Los archivos de escaneo quedan en el almacenamiento privado de la app hasta que los compartes.
