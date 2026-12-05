package com.stardewhub.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SmapiModCheckRequestDto(
    @SerialName("mods") val mods: List<SmapiModQueryDto>,
    @SerialName("apiVersion") val apiVersion: String = "4.1.10",
    @SerialName("gameVersion") val gameVersion: String = "1.6.15",
    @SerialName("platform") val platform: String = "Android",
    @SerialName("includeExtendedMetadata") val includeExtendedMetadata: Boolean = true
)

@Serializable
data class SmapiModQueryDto(
    @SerialName("id") val id: String,
    @SerialName("updateKeys") val updateKeys: List<String> = emptyList(),
    @SerialName("installedVersion") val installedVersion: String? = null,
    @SerialName("isBroken") val isBroken: Boolean = false
)

@Serializable
data class SmapiModCheckResponseDto(
    @SerialName("id") val id: String = "",
    @SerialName("suggestedUpdate") val suggestedUpdate: SmapiSuggestedUpdateDto? = null,
    @SerialName("metadata") val metadata: SmapiExtendedMetadataDto? = null,
    @SerialName("errors") val errors: List<String> = emptyList()
)

@Serializable
data class SmapiSuggestedUpdateDto(
    @SerialName("version") val version: String = "",
    @SerialName("url") val url: String? = null
)

@Serializable
data class SmapiExtendedMetadataDto(
    @SerialName("name") val name: String? = null,
    @SerialName("nexusID") val nexusId: Int? = null,
    @SerialName("gitHubRepo") val gitHubRepo: String? = null,
    @SerialName("compatibilityStatus") val compatibilityStatus: String? = null,
    @SerialName("compatibilitySummary") val compatibilitySummary: String? = null
)
