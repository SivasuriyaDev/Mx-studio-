package com.mxstudio.player

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.network.MoviesRepository

class MxStudioApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        ConnectivityRepository.init(this)
        MoviesRepository.ensureInitialized(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { ConnectivityRepository.imageClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
    }
}

