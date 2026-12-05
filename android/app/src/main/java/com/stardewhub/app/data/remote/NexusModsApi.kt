package com.stardewhub.app.data.remote

import com.stardewhub.app.data.remote.dto.NexusDownloadLinkDto
import com.stardewhub.app.data.remote.dto.NexusModDto
import com.stardewhub.app.data.remote.dto.NexusModFilesResponseDto
import com.stardewhub.app.data.remote.dto.NexusUserValidateDto
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path

interface NexusModsApi {

    @GET("users/validate.json")
    suspend fun validateApiKey(
        @Header("apikey") apiKey: String
    ): NexusUserValidateDto

    @GET("games/{gameDomain}/mods/trending.json")
    suspend fun getTrendingMods(
        @Path("gameDomain") gameDomain: String,
        @Header("apikey") apiKey: String
    ): List<NexusModDto>

    @GET("games/{gameDomain}/mods/latest_added.json")
    suspend fun getLatestAddedMods(
        @Path("gameDomain") gameDomain: String,
        @Header("apikey") apiKey: String
    ): List<NexusModDto>

    @GET("games/{gameDomain}/mods/latest_updated.json")
    suspend fun getLatestUpdatedMods(
        @Path("gameDomain") gameDomain: String,
        @Header("apikey") apiKey: String
    ): List<NexusModDto>

    @GET("games/{gameDomain}/mods/{modId}.json")
    suspend fun getModDetails(
        @Path("gameDomain") gameDomain: String,
        @Path("modId") modId: Int,
        @Header("apikey") apiKey: String
    ): NexusModDto

    @GET("games/{gameDomain}/mods/{modId}/files.json")
    suspend fun getModFiles(
        @Path("gameDomain") gameDomain: String,
        @Path("modId") modId: Int,
        @Header("apikey") apiKey: String
    ): NexusModFilesResponseDto

    @GET("games/{gameDomain}/mods/{modId}/files/{fileId}/download_link.json")
    suspend fun getDownloadLinks(
        @Path("gameDomain") gameDomain: String,
        @Path("modId") modId: Int,
        @Path("fileId") fileId: Int,
        @Header("apikey") apiKey: String
    ): List<NexusDownloadLinkDto>
}
