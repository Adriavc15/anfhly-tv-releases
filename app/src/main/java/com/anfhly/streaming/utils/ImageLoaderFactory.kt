package com.anfhly.streaming.utils

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.util.DebugLogger
import okhttp3.OkHttpClient

object ImageLoaderFactory {
    
    fun createImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .allowRgb565(true) // Reduce consumo de memoria 50% y acelera decodificación en TV
            .crossfade(false) // Desactivar animaciones de fade para navegación instantánea
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizePercent(0.20) // 20% de la memoria disponible
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(256L * 1024 * 1024) // 256MB
                    .build()
            }
            .okHttpClient {
                OkHttpClient.Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .addInterceptor { chain ->
                        val request = chain.request()
                        val url = request.url
                        
                        // Agregar headers para dominios problemáticos
                        val newRequest = if (url.host?.contains("uhdpaper.com") == true) {
                            request.newBuilder()
                                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                                .addHeader("Referer", "https://uhdpaper.com/")
                                .addHeader("Accept", "image/*")
                                .build()
                        } else {
                            request
                        }
                        
                        chain.proceed(newRequest)
                    }
                    .build()
            }
            .respectCacheHeaders(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .build()
    }
}
