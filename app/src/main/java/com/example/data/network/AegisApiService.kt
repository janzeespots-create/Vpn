package com.example.data.network

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class ApiServerDto(
    val id: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val hostname: String,
    val endpoint: String,
    val publicKey: String,
    val allowedIps: String = "0.0.0.0/0, ::/0",
    val dnsServers: String = "1.1.1.1, 9.9.9.9",
    val mtu: Int = 1420,
    val tier: String = "FREE",
    val dedicatedIp: Boolean = false,
    val operational: Boolean = true,
    val serverLoad: Int = 0,
    val uptimePercent: Int = 100,
    val reputationScore: Int = 80,
    val reputationStatus: String = "UNVERIFIED",
    val asnType: String = "DATACENTER"
)

@JsonClass(generateAdapter = true)
data class DeviceAuthRequest(
    val clientPublicKey: String,
    val devicePlatform: String = "android"
)

@JsonClass(generateAdapter = true)
data class DeviceAuthResponse(
    val token: String,
    val expiresAtIso: String
)

@JsonClass(generateAdapter = true)
data class PeerProvisionRequest(
    val clientPublicKey: String,
    val ipv6Enabled: Boolean = true
)

@JsonClass(generateAdapter = true)
data class PeerProvisionResponse(
    val serverId: String,
    val interfaceAddress: String,
    val serverPublicKey: String,
    val endpoint: String,
    val dnsServers: String,
    val allowedIps: String,
    val mtu: Int = 1420,
    val persistentKeepalive: Int = 25,
    val expiresAtIso: String? = null
)

@JsonClass(generateAdapter = true)
data class PeerRevokeRequest(
    val clientPublicKey: String
)

@JsonClass(generateAdapter = true)
data class ServerHealthDto(
    val serverId: String,
    val countryCode: String,
    val operational: Boolean,
    val serverLoad: Int,
    val activePeers: Int = 0,
    val checkedAtIso: String
)

@JsonClass(generateAdapter = true)
data class ApiReputationDto(
    val ip: String,
    val score: Int,
    val status: String,
    val asn: String,
    val organization: String,
    val asnType: String,
    val datacenterDetected: Boolean,
    val hostingDetected: Boolean,
    val proxyOrVpnRange: Boolean,
    val countryCode: String,
    val city: String,
    val provider: String,
    val recommendation: String
)

@JsonClass(generateAdapter = true)
data class SubscriptionVerifyRequest(
    val platform: String = "android_play_billing",
    val productId: String,
    val purchaseToken: String
)

@JsonClass(generateAdapter = true)
data class SubscriptionStatusDto(
    val tier: String,
    val active: Boolean,
    val dedicatedIp: String? = null,
    val expiresAtIso: String? = null
)

@JsonClass(generateAdapter = true)
data class ApiHealthDto(
    val status: String,
    val service: String,
    val timestamp: String
)

interface AegisApiService {

    @GET("api/v1/health")
    suspend fun health(): ApiHealthDto

    @POST("api/v1/auth/device-token")
    suspend fun issueDeviceToken(
        @Body request: DeviceAuthRequest
    ): DeviceAuthResponse

    @GET("api/v1/servers")
    suspend fun listOperationalServers(
        @Header("Authorization") bearerToken: String? = null
    ): List<ApiServerDto>

    @GET("api/v1/servers/{serverId}/health")
    suspend fun getServerHealth(
        @Header("Authorization") bearerToken: String? = null,
        @Path("serverId") serverId: String
    ): ServerHealthDto

    @POST("api/v1/servers/{serverId}/provision")
    suspend fun provisionWireGuardPeer(
        @Header("Authorization") bearerToken: String? = null,
        @Path("serverId") serverId: String,
        @Body request: PeerProvisionRequest
    ): PeerProvisionResponse

    @POST("api/v1/servers/{serverId}/revoke")
    suspend fun revokeWireGuardPeer(
        @Header("Authorization") bearerToken: String? = null,
        @Path("serverId") serverId: String,
        @Body request: PeerRevokeRequest
    )

    @GET("api/v1/reputation/{ip}")
    suspend fun checkIpReputation(
        @Header("Authorization") bearerToken: String? = null,
        @Path("ip") ip: String
    ): ApiReputationDto

    @GET("api/v1/subscriptions/status")
    suspend fun getSubscriptionStatus(
        @Header("Authorization") bearerToken: String? = null
    ): SubscriptionStatusDto

    @POST("api/v1/subscriptions/verify")
    suspend fun verifySubscription(
        @Header("Authorization") bearerToken: String? = null,
        @Body request: SubscriptionVerifyRequest
    ): SubscriptionStatusDto
}

object AegisApiClientFactory {

    fun create(baseUrl: String): AegisApiService? {
        val normalized = baseUrl.trim().let { raw ->
            if (raw.isEmpty()) return null
            if (!raw.startsWith("https://")) return null
            if (raw.endsWith("/")) raw else "$raw/"
        }

        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        return runCatching {
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(okHttp)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(AegisApiService::class.java)
        }.getOrNull()
    }
}
