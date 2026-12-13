# NAS Music Auto

App Android (Kotlin, Jetpack Compose, Media3) para reproducir la música de un NAS Synology (Audio Station) en el móvil y en Android Auto. Aplicación independiente, no afiliada a Synology Inc.

- Paquete: `com.nasmusicauto.app`
- Compilar: instalar el Android SDK (plataforma 37.1) y ejecutar `./gradlew assembleDebug` (requiere JDK 17+; AGP 9.5 usa Gradle 9.9.4 vía wrapper).
- Release firmado: crear `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) **fuera del control de versiones** y ejecutar `./gradlew bundleRelease`.
- Modo demostración: botón «Probar sin NAS» en la pantalla de conexión.
- Material de publicación en `docs/publicacion/`.

## Licencia

Código bajo [Apache License 2.0](LICENSE). Puedes usarlo y modificarlo, pero debes conservar el aviso de copyright y el fichero [NOTICE](NOTICE),
indicar los cambios que hagas y mencionar al autor original. Las dependencias de terceros mantienen sus propias licencias.
