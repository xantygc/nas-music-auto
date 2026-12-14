# Política de privacidad de NAS Music Auto

Última actualización: 14 de diciembre de 2026

**Responsable:** Santiago González Courel · Contacto: santiago.gonzalez.courel@gmail.com

## Qué hace la app
NAS Music Auto es un reproductor independiente que se conecta a **tu propio servidor Synology NAS** (Audio Station) para reproducir tu música en el móvil y en Android Auto. No está afiliada ni respaldada por Synology Inc.

## Datos que usa la app
- **Dirección del NAS (o ID de QuickConnect), usuario y contraseña**: los introduces tú. Se guardan **solo en tu dispositivo**; la contraseña se cifra con el Android Keystore. Se envían únicamente a tu NAS para iniciar sesión.
- **Token de dispositivo de verificación en dos pasos**, si lo activas en tu NAS: se guarda en el dispositivo.
- **Tu música y sus metadatos** (artistas, álbumes, carátulas): se descargan desde tu NAS para mostrarlos y reproducirlos. No se guardan en servidores del desarrollador.

## Datos que se guardan en tu dispositivo
Todo lo siguiente se almacena únicamente en el almacenamiento privado de la app, no se envía al desarrollador ni a terceros, y no se copia a copias de seguridad en la nube (la app tiene desactivadas las copias de seguridad):
- **Descargas para escuchar sin conexión**: las canciones y carátulas que decidas descargar desde tu NAS.
- **Caché**: carátulas y listados de tu biblioteca (artistas, álbumes, canciones) para que la app cargue más rápido; los listados se renuevan periódicamente.
- **Listas locales**: tus canciones recientes, las más escuchadas y las favoritas, y el punto de reproducción para reanudar al conectar el coche. Viven solo en el móvil; no se guardan en tu NAS.
- **Registro de errores**: si la app falla, guarda en el dispositivo un texto técnico con el error (sin contraseñas). No se envía a ningún sitio; solo lo copiarías tú si decides compartirlo.

## Permisos
- **Internet**: para comunicarse con tu NAS (y con QuickConnect si lo usas).
- **Servicio en primer plano y notificaciones**: para mantener la reproducción en segundo plano y en Android Auto, y para mostrar el progreso de las descargas. Las notificaciones son locales.
- **Evitar suspensión (WAKE_LOCK)**: para que la música no se corte con la pantalla apagada.

## Qué NO hace
No recopilamos, vendemos ni compartimos datos personales. No hay cuentas de usuario, anuncios, analíticas ni rastreadores. El desarrollador no recibe ningún dato tuyo.

## Servicios de terceros
Si usas un **ID de QuickConnect**, la app consulta los servidores de QuickConnect de Synology (`quickconnect.to`) para localizar tu NAS, y la conexión puede pasar por su servicio de relé. Se rige por la política de privacidad de Synology. Si usas una dirección propia (VPN o dominio), no interviene Synology.

## Seguridad
Las conexiones usan HTTPS (el tráfico sin cifrar está bloqueado). La contraseña se almacena cifrada. Android Auto y Android reciben únicamente los datos necesarios para mostrar la música (título, artista, álbum y carátula).

## Tus derechos y eliminación
- **Cerrar sesión** en la app borra la dirección del NAS, el usuario, la contraseña, el token de dos pasos y la caché de listados.
- Las **descargas** se eliminan desde la pantalla Descargas de la app. Las listas locales (recientes, favoritas) y la caché de carátulas se eliminan desde Ajustes de Android › Aplicaciones › NAS Music Auto › Almacenamiento › Borrar datos, o desinstalando la app, que elimina todo lo guardado.
- Como no recibimos datos tuyos, no tenemos nada que borrar en nuestros sistemas. Para cualquier consulta (RGPD) escribe a santiago.gonzalez.courel@gmail.com.

## Menores
La app no está dirigida a menores ni recoge datos de ellos.

## Cambios
Si esta política cambia, se publicará aquí con la nueva fecha.
