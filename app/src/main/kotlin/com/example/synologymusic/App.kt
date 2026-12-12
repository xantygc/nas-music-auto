package com.example.synologymusic

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath

/** Carga de carátulas con caché en memoria y en disco (200 MB), que no depende de la sesión del NAS. */
class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Services.init(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // El NAS no envía cabeceras de caché útiles: forzamos 30 días para que Coil reutilice el disco.
        val http = Services.client.http.newBuilder().addNetworkInterceptor { chain ->
            chain.proceed(chain.request()).newBuilder().header("Cache-Control", "public, max-age=2592000").removeHeader("Pragma").build()
        }.build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
            .build()
    }
}

/** Guarda el error de un cierre inesperado para poder verlo (y copiarlo) en el siguiente arranque. No contiene credenciales. */
object CrashLog {
    private fun file(ctx: android.content.Context) = java.io.File(ctx.filesDir, "last_crash.txt")
    fun install(ctx: android.content.Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file(app).writeText("Hilo: ${t.name}\n" + android.util.Log.getStackTraceString(e).take(6000)) }
            prev?.uncaughtException(t, e)
        }
    }
    fun read(ctx: android.content.Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear(ctx: android.content.Context) { runCatching { file(ctx).delete() } }
}
