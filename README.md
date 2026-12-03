# PhoneCam

Usá la cámara de tu Android como webcam en Windows **por WiFi**, sin modo desarrollador, sin marcas de agua y sin límite de resolución.

```
App Android (CameraX → MJPEG :8080) ──WiFi──▶ PhoneCam.exe ──▶ "OBS Virtual Camera" ──▶ Zoom / Meet / Discord
```

- `android/`: app del celular. Muestra la IP, botón para girar cámara, resolución 480p/720p/1080p y calidad JPEG.
- `desktop/`: app de Windows. Encuentra el celular sola (broadcast UDP 45454), vista previa, opción de espejo y salida a la cámara virtual.

## Requisitos
- Celular y PC en la **misma red WiFi**.
- **OBS Studio** instalado en la PC (se usa solo su driver de cámara virtual, no hace falta abrirlo).
- Para instalar el APK: permitir "Instalar apps desconocidas" (no es modo desarrollador).

## Uso
1. Abrí PhoneCam en el celular y aceptá el permiso de cámara.
2. Abrí `PhoneCam.exe`, elegí el celular (o escribí la IP que muestra la app) y tocá **Conectar**.
3. En la videollamada elegí **OBS Virtual Camera**.
4. Si Windows pregunta por el Firewall, permití el acceso en redes privadas.

## Compilar
- Android: `cd android; gradle wrapper; .\gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk` (JDK 17 + Android SDK).
- Escritorio: `cd desktop; .\build.ps1` → `dist\PhoneCam.exe` (Python 3.10+).
