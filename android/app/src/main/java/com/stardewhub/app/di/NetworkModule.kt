package com.stardewhub.app.di

import com.stardewhub.app.BuildConfig
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.data.remote.GitHubReleasesApi
import com.stardewhub.app.data.remote.NexusModsApi
import com.stardewhub.app.data.remote.SmapiWebApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "DewM-Android/${BuildConfig.VERSION_NAME}")
                    .build()
                chain.proceed(req)
            }

        if (BuildConfig.DEBUG) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideGitHubReleasesApi(client: OkHttpClient, json: Json): GitHubReleasesApi {
        return Retrofit.Builder()
            .baseUrl(AppConstants.GITHUB_API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(GitHubReleasesApi::class.java)
    }

    @Provides
    @Singleton
    fun provideNexusModsApi(client: OkHttpClient, json: Json): NexusModsApi {
        return Retrofit.Builder()
            .baseUrl(AppConstants.NEXUS_API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(NexusModsApi::class.java)
    }

    @Provides
    @Singleton
    fun provideSmapiWebApi(client: OkHttpClient, json: Json): SmapiWebApi {
        return Retrofit.Builder()
            .baseUrl(AppConstants.SMAPI_WEB_API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SmapiWebApi::class.java)
    }
}
