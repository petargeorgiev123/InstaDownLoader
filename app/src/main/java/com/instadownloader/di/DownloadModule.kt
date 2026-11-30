package com.instadownloader.di

import com.instadownloader.domain.AlreadyDownloadedNotice
import com.instadownloader.domain.DownloadQueue
import com.instadownloader.download.DownloadNotifier
import com.instadownloader.download.DownloadScheduler
import com.instadownloader.download.MediaStoreSaver
import com.instadownloader.download.VideoStore
import com.instadownloader.extract.EmbedExtractor
import com.instadownloader.extract.ExtractorChain
import com.instadownloader.extract.GraphQlExtractor
import com.instadownloader.extract.OgMetaExtractor
import com.instadownloader.extract.VideoExtractor
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadModule {

    @Binds abstract fun bindVideoStore(impl: MediaStoreSaver): VideoStore

    @Binds abstract fun bindDownloadQueue(impl: DownloadScheduler): DownloadQueue

    companion object {
        /** Order from the design: GraphQL, embed page, og:video meta tags. */
        @Provides
        @Singleton
        fun provideVideoExtractor(client: OkHttpClient): VideoExtractor = ExtractorChain(
            listOf(GraphQlExtractor(client), EmbedExtractor(client), OgMetaExtractor(client)),
        )

        @Provides
        fun provideAlreadyDownloadedNotice(notifier: DownloadNotifier): AlreadyDownloadedNotice =
            AlreadyDownloadedNotice(notifier::showAlreadyDownloaded)
    }
}
