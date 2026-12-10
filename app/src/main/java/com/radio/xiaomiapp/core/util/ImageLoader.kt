package com.radio.xiaomiapp.core.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 轻量图片加载器（避免引入 Glide，控制 APK 体积）
 * 0.1.4：并发限制 + 失败负缓存，避免大量失效图标反复 6 秒超时。
 * 版本：0.1.4
 */
object ImageLoader {

    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val failed = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val semaphore = Semaphore(4)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    fun load(url: String?, imageView: ImageView) {
        imageView.tag = url
        if (url.isNullOrBlank() || !url.startsWith("http")) {
            imageView.setImageResource(R.drawable.ic_radio)
            return
        }
        val cached = cache.get(url)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageResource(R.drawable.ic_radio)
        if (failed.contains(url)) return
        scope.launch {
            val bitmap = fetch(url)
            if (bitmap != null) {
                cache.put(url, bitmap)
                withContext(Dispatchers.Main) {
                    if (imageView.tag == url) imageView.setImageBitmap(bitmap)
                }
            } else {
                if (failed.size > 800) failed.clear()
                failed.add(url)
            }
        }
    }

    private suspend fun fetch(url: String): Bitmap? = semaphore.withPermit {
        runCatching {
            val request = Request.Builder().url(url).header("User-Agent", "XiaomiRadio/0.1.4").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val bytes = response.body?.bytes() ?: return@runCatching null
                if (bytes.size > 512 * 1024) return@runCatching null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.onFailure {
            AppLog.d("ImageLoader", "加载图标失败: ${it.message}")
        }.getOrNull()
    }
}
