package com.stardewhub.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.stardewhub.app.domain.model.ModProfile

@Entity(tableName = "mod_profiles")
data class ModProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val enabledUniqueIdsJoined: String,
    val createdAtMillis: Long
) {
    fun toDomain(): ModProfile = ModProfile(
        id = id,
        name = name,
        enabledUniqueIds = enabledUniqueIdsJoined
            .split('|')
            .filter { it.isNotBlank() }
            .toSet(),
        createdAtMillis = createdAtMillis
    )

    companion object {
        fun fromDomain(profile: ModProfile): ModProfileEntity = ModProfileEntity(
            id = profile.id,
            name = profile.name,
            enabledUniqueIdsJoined = profile.enabledUniqueIds.joinToString("|"),
            createdAtMillis = profile.createdAtMillis
        )
    }
}
