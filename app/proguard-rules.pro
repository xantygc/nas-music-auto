# Reglas de R8 para NAS Music Auto.
# Media3, Coil, OkHttp y Compose incluyen sus propias reglas de consumidor.
# El código propio no usa reflexión ni serialización automática: el JSON se
# procesa a mano con org.json y la cifrado usa el Keystore por su API pública.

# Trazas legibles (el registro de errores de la app copia la traza al portapapeles).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Clases declaradas en el manifiesto (AAPT ya genera reglas; se refuerzan por seguridad).
-keep class com.example.synologymusic.PlaybackService { *; }
-keep class com.example.synologymusic.DownloadService { *; }
-keep class com.example.synologymusic.MainActivity { *; }
-keep class com.example.synologymusic.App { *; }

# Dependencias opcionales de OkHttp que no están en el classpath de Android.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
