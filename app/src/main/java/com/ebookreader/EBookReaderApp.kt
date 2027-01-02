package com.ebookreader

import android.app.Application
import android.content.res.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.ebookreader.data.local.BookStorageCleaner
import com.ebookreader.di.Injector
import com.ebookreader.ui.common.PaperTexture
import kotlinx.coroutines.launch
import timber.log.Timber

class EBookReaderApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        Injector.init(this)
        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        PaperTexture.prewarmAsync(isDark = isNightMode)
        Injector.ioScope().launch {
            runCatching { BookStorageCleaner.sweepStaleTempCache(cacheDir) }
        }
        Injector.keywordUpgradeManager().startBackgroundUpgradeIfNeeded()
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .okHttpClient {
                Injector.sharedOkHttpClient().newBuilder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        // Pixiv 图片服务器（i.pximg.net / s.pximg.net）需要 Referer 头，否则 403 加载不出封面
                        if (request.url.host.endsWith("pximg.net")) {
                            chain.proceed(
                                request.newBuilder()
                                    .header("Referer", "https://www.pixiv.net/")
                                    .build()
                            )
                        } else {
                            chain.proceed(request)
                        }
                    }
                    .build()
            }
            .build()
}
