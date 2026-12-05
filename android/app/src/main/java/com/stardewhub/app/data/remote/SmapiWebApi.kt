package com.stardewhub.app.data.remote

import com.stardewhub.app.data.remote.dto.SmapiModCheckRequestDto
import com.stardewhub.app.data.remote.dto.SmapiModCheckResponseDto
import retrofit2.http.Body
import retrofit2.http.POST

interface SmapiWebApi {
    @POST("v3.0/mods")
    suspend fun checkModUpdates(
        @Body request: SmapiModCheckRequestDto
    ): List<SmapiModCheckResponseDto>
}
