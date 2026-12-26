package io.github.chenlongapps.modelatlas

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.chenlongapps.modelatlas.data.remote.atlas.logoImageLoader
import javax.inject.Inject
import okhttp3.OkHttpClient

@HiltAndroidApp
class ModelAtlasApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var client: OkHttpClient

    override fun newImageLoader(context: Context): ImageLoader = logoImageLoader(context, client)
}
