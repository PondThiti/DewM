package com.stardewhub.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NexusUserValidateDto(
    @SerialName("user_id") val userId: Int = 0,
    @SerialName("name") val name: String = "",
    @SerialName("is_premium") val isPremium: Boolean = false,
    @SerialName("is_supporter") val isSupporter: Boolean = false
)

@Serializable
data class NexusModDto(
    @SerialName("mod_id") val modId: Int = 0,
    @SerialName("name") val name: String? = null,
    @SerialName("summary") val summary: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("picture_url") val pictureUrl: String? = null,
    @SerialName("author") val author: String? = null,
    @SerialName("uploaded_by") val uploadedBy: String? = null,
    @SerialName("version") val version: String? = null,
    @SerialName("category_id") val categoryId: Int = 0,
    @SerialName("endorsement_count") val endorsementCount: Int = 0,
    @SerialName("mod_downloads") val modDownloads: Int = 0,
    @SerialName("updated_timestamp") val updatedTimestamp: Long = 0L,
    @SerialName("created_timestamp") val createdTimestamp: Long = 0L,
    @SerialName("available") val available: Boolean = true
)

@Serializable
data class NexusModFilesResponseDto(
    @SerialName("files") val files: List<NexusModFileDto> = emptyList()
)

@Serializable
data class NexusModFileDto(
    @SerialName("file_id") val fileId: Int = 0,
    @SerialName("name") val name: String = "",
    @SerialName("version") val version: String = "",
    @SerialName("file_name") val fileName: String = "",
    @SerialName("category_id") val categoryId: Int = 0,
    @SerialName("category_name") val categoryName: String? = null,
    @SerialName("is_primary") val isPrimary: Boolean = false,
    @SerialName("size_kb") val sizeKb: Long = 0L,
    @SerialName("description") val description: String? = null,
    @SerialName("changelog_html") val changelogHtml: String? = null
)

@Serializable
data class NexusDownloadLinkDto(
    @SerialName("name") val name: String = "",
    @SerialName("short_name") val shortName: String = "",
    @SerialName("URI") val uri: String = ""
)
