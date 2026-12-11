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
    override fun onCreate() { super.onCreate(); Services.init(this) }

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
