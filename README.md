# NAS Music Auto

App Android (Kotlin, Jetpack Compose, Media3) para reproducir la música de un NAS Synology (Audio Station) en el móvil y en Android Auto. Aplicación independiente, no afiliada a Synology Inc.

- Paquete: `com.nasmusicauto.app`
- Compilar: instalar el Android SDK (plataforma 37.1) y ejecutar `./gradlew assembleDebug` (requiere JDK 17+; AGP 9.5 usa Gradle 9.9.4 vía wrapper).
- Release firmado: crear `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) **fuera del control de versiones** y ejecutar `./gradlew bundleRelease`.
- Modo demostración: botón «Probar sin NAS» en la pantalla de conexión.
- Material de publicación en `docs/publicacion/`.

## Licencia

Código bajo [GNU AGPL-3.0](LICENSE). Puedes usarlo y modificarlo, pero cualquier versión modificada que distribuyas
(o que ofrezcas como servicio en red) debe publicarse con su código fuente bajo la misma licencia, conservando el aviso de copyright de [NOTICE](NOTICE)
y mencionando al autor original. La AGPL **no prohíbe el uso comercial**: obliga a quien lo haga a liberar su código.
Las dependencias de terceros mantienen sus propias licencias.
Contacto: Santiago González Courel, santiago.gonzalez.courel@gmail.com.
