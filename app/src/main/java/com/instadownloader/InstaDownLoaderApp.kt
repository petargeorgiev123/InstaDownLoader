package com.instadownloader

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.instadownloader.data.WebViewUserAgent
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class InstaDownLoaderApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var userAgent: WebViewUserAgent

    override fun onCreate() {
        super.onCreate()
        // Read the WebView user agent once on the main thread; download workers reuse it.
        userAgent.value
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
