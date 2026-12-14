# Publicar NAS Music Auto en Google Play: qué está hecho y qué te toca a ti

Fecha: 2026-12-11. Paquete: `com.nasmusicauto.app` (definitivo una vez publicado). Nombre: «NAS Music Auto».

## Ya preparado (en esta carpeta)
- `app/nas-music-auto-1-0.1.aab`: paquete de publicación firmado con la clave de subida. **No lo he instalado ni probado en un dispositivo.**
- `app/nas-music-auto-release.apk`: el mismo build como APK firmado, para instalar en tu móvil y probar la versión de release (se instala aparte de la de depuración).
- Contraseña del NAS cifrada con Android Keystore, soporte de verificación en dos pasos (sin verificar contra un NAS real), icono adaptativo, nombre sin marca Synology.
- Textos: `privacidad.md` (publicada desde `docs/privacidad.html` en GitHub Pages), `ficha-play.md`, `formularios-play.md`, `android-auto-checklist.md`, `acceso-revision.md`.

## Solo puedes hacerlo tú
1. **Cuenta de desarrollador de Play Console** y verificación de identidad (pago único; el importe actual lo ves al registrarte).
2. **Guardar la clave de firma** (`privado/upload.jks` + `keystore.properties`): descárgala, guárdala en un gestor de contraseñas y **bórrala de esta carpeta**. Es una clave de *subida*: activa **Play App Signing** al crear la app y, si la pierdes, Google permite restablecerla.
3. **Política de privacidad**: ya publicada con GitHub Pages en https://xantygc.github.io/nas-music-auto/privacidad.html (Settings › Pages › Deploy from a branch › main › /docs). Si cambias `privacidad.md`, actualiza también `docs/privacidad.html`.
4. **Subir el AAB**, la ficha, las capturas y rellenar los formularios (respuestas propuestas en `formularios-play.md`).
5. **Prueba cerrada obligatoria si tu cuenta es personal y nueva** (creada tras 13-nov-2023): mínimo 12 testers con la prueba aceptada de forma continua 14 días antes de pedir acceso a producción. Fuente: [ayuda de Play Console](https://support.google.com/googleplay/android-developer/answer/14151465).
6. **Acceso de revisión**: pega en Play Console el texto de `acceso-revision.md` (modo demostración, sin credenciales).
7. Probar en el coche o en el DHU la lista de `android-auto-checklist.md`.

## Pendiente de mi lado si quieres
- (Hecho) Modo demostración integrado: botón «Probar sin NAS» en la pantalla de conexión.
- Optimización R8/ofuscación del release (desactivada porque no puedo probarla en un dispositivo).
- Capturas de pantalla (necesito un dispositivo o emulador; aquí no lo tengo: hazlas tú en el móvil).
