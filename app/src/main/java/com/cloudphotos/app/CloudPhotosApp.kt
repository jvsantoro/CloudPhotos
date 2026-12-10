package com.cloudphotos.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import com.cloudphotos.app.data.AppSettings
import com.cloudphotos.app.data.B2Client
import com.cloudphotos.app.data.PhotoRepository
import com.cloudphotos.app.data.SearchIndex
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class CloudPhotosApp : Application(), ImageLoaderFactory {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .build()
    }
    val settings by lazy { AppSettings(this) }
    val repository by lazy { PhotoRepository(this, B2Client(http, settings), settings) }
    val searchIndex by lazy { SearchIndex(this) }

    /** Images are cached on the phone so each cloud photo is fetched only once. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(http)
        .respectCacheHeaders(false)
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(500L * 1024 * 1024).build() }
        .components { add(VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .build()
}
