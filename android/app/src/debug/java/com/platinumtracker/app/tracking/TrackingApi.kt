package com.platinumtracker.app.tracking

import com.google.gson.JsonObject
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PUT
import retrofit2.http.Path

private const val PathRoot = "api/v1/me/tracked-games"

internal interface TrackingApi {
    @GET(PathRoot)
    suspend fun list(@Header("Authorization") auth: String): Response<ResponseBody>

    @PUT("$PathRoot/{app_id}")
    suspend fun put(
        @Header("Authorization") auth: String,
        @Header("If-Match") version: String,
        @Path("app_id") id: Long,
        @Body body: JsonObject,
    ): Response<ResponseBody>

    @DELETE("$PathRoot/{app_id}")
    suspend fun remove(
        @Header("Authorization") auth: String,
        @Header("If-Match") version: String,
        @Path("app_id") id: Long,
    ): Response<ResponseBody>

    @PUT("$PathRoot/order")
    suspend fun order(
        @Header("Authorization") auth: String,
        @Header("If-Match") version: String,
        @Body body: JsonObject,
    ): Response<ResponseBody>
}
