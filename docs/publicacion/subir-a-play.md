# Subir el AAB a Google Play con GitHub Actions

El workflow **Subir a Google Play** (`.github/workflows/subir-a-play.yml`) sube a Play un AAB que ya has compilado y firmado tú. No firma nada y no necesita la clave de subida.

## Requisitos (una sola vez)
1. App `com.nasmusicauto.app` creada en Play Console y la primera versión ya subida a mano (la API no puede crear la ficha).
2. Cuenta de servicio de Google Cloud con la API «Google Play Android Developer» activada y con permisos sobre la app en Play Console (Usuarios y permisos).
3. Secreto del repositorio `PLAY_SERVICE_ACCOUNT_JSON` con el contenido completo del JSON de la cuenta de servicio.

## Uso
1. Adjunta el AAB (por ejemplo `nas-music-auto-3-1.0.0.aab`) como asset de una release del repositorio. Debe haber un solo `.aab` en esa release.
2. Actions › Subir a Google Play › Run workflow, con:
   - `release_tag`: el tag de la release (p. ej. `v1.0.0`).
   - `asset`: nombre o patrón del AAB (por defecto `*.aab`).
   - `track`: `alpha` es la prueba cerrada por defecto. Si tu pista cerrada tiene otro nombre, ponlo aquí.
   - `status`: `draft` por defecto. La versión queda como borrador en Play Console y la envías tú a revisión. Usa `completed` solo si quieres publicarla directamente.
   - `release_notes`: notas en español, opcionales (máx. 500 caracteres).
3. Revisa la versión en Play Console y envíala a revisión.

## Notas
- El `versionCode` del AAB debe ser mayor que cualquiera ya subido.
- La acción de terceros (`r0adkll/upload-google-play` v1.1.5) está fijada por SHA.
- Este workflow no se ha podido probar contra Play desde el entorno de desarrollo; la primera ejecución real puede requerir ajustes (permisos de la cuenta de servicio o nombre de la pista).
