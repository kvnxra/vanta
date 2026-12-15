package org.openstream.player.data.network

import android.util.Log
import okhttp3.Interceptor
import okhttp3.Response

class CommonHeadersInterceptor(
    private val userAgent: String = DEFAULT_APP_USER_AGENT
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()
        if (original.header("User-Agent") == null) {
            builder.header("User-Agent", userAgent)
        }
        if (original.header("Accept") == null) {
            builder.header("Accept", "application/json, text/plain, */*")
        }
        return chain.proceed(builder.build())
    }

    companion object {
        const val DEFAULT_APP_USER_AGENT =
            "OpenStreamPlayer/1.0 (Android; arm64-v8a) OkHttp/4.12"
        const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
    }
}

class PosterLoggingInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val started = System.currentTimeMillis()
        try {
            val response = chain.proceed(request)
            val elapsed = System.currentTimeMillis() - started
            val length = response.header("content-length") ?: "?"
            Log.i(
                TAG,
                "HTTP ${response.code} ${elapsed}ms len=$length cache=${response.cacheControl} ${request.url}"
            )
            return response
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            Log.w(TAG, "FAIL ${elapsed}ms ${e.javaClass.simpleName}: ${e.message} ${request.url}")
            throw e
        }
    }

    companion object {
        private const val TAG = "OpenStreamPoster"
    }
}
