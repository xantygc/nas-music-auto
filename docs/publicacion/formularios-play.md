# Respuestas propuestas para los formularios de Play Console

Son mi interpretación; **revísalas al rellenarlas**, porque el formulario de Google manda.

## Seguridad de los datos
- ¿Recopila o comparte datos de usuario? **No.** Los datos que escribe el usuario (dirección, usuario, contraseña) se guardan en el dispositivo y solo se envían al NAS que él mismo configura; el desarrollador no los recibe.
- Duda a revisar: el ID de QuickConnect va a los servidores de Synology. Es un servicio elegido por el usuario y el identificador es de su NAS, pero si el formulario lo trata como «compartir», decláralo como identificador de app o dispositivo, no para publicidad.
- Cifrado en tránsito: **Sí** (HTTPS). Solicitud de eliminación de datos: no aplica, no hay datos en servidores del desarrollador.
- Política de privacidad: URL pública obligatoria.

## Clasificación de contenido (IARC)
Categoría: reproductor de música/utilidad. Violencia, sexo, drogas, juego, lenguaje: **No**. Contenido generado por usuarios: **No**. Compras: **No**. Ubicación: **No**. Resultado esperado: apto para todos los públicos. La música que el usuario reproduzca es suya y no la aloja la app.

## Otros apartados
- Anuncios: **No**. Público objetivo: **13+ o adultos** (no dirigido a niños). App de noticias / COVID / finanzas / salud: **No**.
- **Acceso a la app (credenciales de revisión):** ver `acceso-revision.md`.
- Permisos que declara el APK: INTERNET, WAKE_LOCK, FOREGROUND_SERVICE y FOREGROUND_SERVICE_MEDIA_PLAYBACK (reproducción en segundo plano), POST_NOTIFICATIONS (notificación del reproductor). En «Servicios en primer plano» elige **Reproducción multimedia**.
- Android Auto: se activa al declarar `automotive_app_desc` con `media`; ver `android-auto-checklist.md`.
