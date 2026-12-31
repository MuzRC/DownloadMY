package com.muzrc.downloadmy.core

import com.muzrc.downloadmy.BuildConfig
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object HttpClientProvider {

    val userAgent: String =
        "DownloadMY/${BuildConfig.VERSION_NAME} (Android; Resumable HTTP/1.1 ISO Client)"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
