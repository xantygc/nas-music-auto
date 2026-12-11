# Cómo dejar que Google revise una app que necesita un NAS privado

Play exige dar acceso a toda la funcionalidad con credenciales siempre válidas, reutilizables y accesibles desde cualquier lugar ([política](https://support.google.com/googleplay/android-developer/answer/15748846)). Tu NAS privado no debería ser esa puerta.

## Opción A (recomendada, YA CONSTRUIDA): modo demostración dentro de la app
Un botón «Probar sin NAS» que carga una biblioteca de ejemplo con pistas propias incluidas en la app, sin red. Ventajas: Google puede probar siempre y sin credenciales; no expones tu NAS. En las instrucciones de revisión pones: «Pulsa Probar sin NAS en la pantalla de conexión». Las 8 pistas (6-10 s) son música sintética generada por mí, sin derechos de terceros, y están en la app (3 álbumes, 2 artistas, 2 estilos).

**Texto para «Acceso a la app» en Play Console:** «No hace falta cuenta. En la pantalla de conexión pulsa «Probar sin NAS (modo demostración)» para explorar una biblioteca de ejemplo y reproducir pistas. La app normal requiere un NAS Synology propio del usuario.»

Límite: el modo demo no prueba la conexión real con Audio Station; eso solo lo verifica tu propio NAS.

## Opción B: usuario de revisión en tu NAS
Un usuario DSM de solo lectura, sin acceso a administración, limitado a una carpeta con música de licencia libre, accesible por QuickConnect, y que dejarías activo mientras dure la revisión. Riesgo: expone la pantalla de login de tu NAS a revisores y a cualquiera que obtenga la clave; la clave se pone en la consola. Si la eliges, activa bloqueo de IP por intentos fallidos y desactiva el usuario después.

Para ambas, rellena en Play Console → Contenido de la app → Acceso a la app (el nombre del apartado puede variar) con las instrucciones. Si hay 2FA, usa un usuario sin 2FA para revisión.
