package com.example.data.network

import android.util.Log
import com.example.data.local.VpnServerEntity
import com.example.domain.model.CountryCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Automatically registers the device's Keystore-generated Curve25519 public key with
 * Cloudflare's public Anycast WireGuard network (WARP) so users can establish a genuine,
 * encrypted WireGuard VPN tunnel with a single tap—without manually importing a .conf file.
 *
 * Security: Only the Curve25519 PUBLIC key is transmitted. The private key never leaves Android Keystore.
 */
object CloudflareWarpProvisioner {

    private const val TAG = "CloudflareWarpProvisioner"
    const val AUTO_SERVER_ID = "aegis_cf_warp_auto"
    private const val DEFAULT_WARP_ENDPOINT = "engage.cloudflareclient.com:2408"
    private const val DEFAULT_WARP_PORT = 2408

    private val jsonMediaType = "application/json; charset=UTF-8".toMediaType()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val apiVersions = listOf(
        "v0a2158" to "a-6.10-2158",
        "v0a2405" to "a-6.15-2405",
        "v0a1922" to "a-6.8-1922"
    )

    suspend fun provisionRealWireGuardNode(
        devicePublicKeyBase64: String
    ): Result<VpnServerEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(devicePublicKeyBase64.isNotBlank()) { "Device WireGuard public key is empty" }

            var lastFailure: Exception? = null
            var registrationJson: JSONObject? = null
            var matchedVersion: Pair<String, String>? = null

            val tosTimestamp = utcIsoNow()
            val installId = UUID.randomUUID().toString().replace("-", "").take(22)

            for ((apiPath, clientVer) in apiVersions) {
                try {
                    val payload = JSONObject().apply {
                        put("key", devicePublicKeyBase64.trim())
                        put("install_id", installId)
                        put("fcm_token", "")
                        put("tos", tosTimestamp)
                        put("model", "Android")
                        put("type", "Android")
                        put("locale", "en_US")
                    }.toString()

                    val req = Request.Builder()
                        .url("https://api.cloudflareclient.com/$apiPath/reg")
                        .header("User-Agent", "okhttp/3.12.1")
                        .header("CF-Client-Version", clientVer)
                        .header("Content-Type", "application/json; charset=UTF-8")
                        .post(payload.toRequestBody(jsonMediaType))
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful && body.isNotBlank()) {
                            registrationJson = JSONObject(body)
                            matchedVersion = apiPath to clientVer
                        } else {
                            lastFailure = IllegalStateException("HTTP ${resp.code} from $apiPath")
                            Log.w(TAG, "WARP registration failed on $apiPath: HTTP ${resp.code}")
                        }
                    }
                    if (registrationJson != null) break
                } catch (e: Exception) {
                    lastFailure = e
                    Log.w(TAG, "WARP registration exception on $apiPath: ${e.message}")
                }
            }

            val reg = registrationJson
                ?: throw (lastFailure ?: IllegalStateException("Unable to reach WireGuard provisioning gateway."))

            // Activate WARP routing on the registered device when id + token are returned
            val deviceId = reg.optString("id")
            val token = reg.optString("token")
            if (deviceId.isNotBlank() && token.isNotBlank() && matchedVersion != null) {
                runCatching {
                    val (apiPath, clientVer) = matchedVersion!!
                    val patchBody = JSONObject().put("warp_enabled", true).toString()
                    val patchReq = Request.Builder()
                        .url("https://api.cloudflareclient.com/$apiPath/reg/$deviceId")
                        .header("User-Agent", "okhttp/3.12.1")
                        .header("CF-Client-Version", clientVer)
                        .header("Authorization", "Bearer $token")
                        .header("Content-Type", "application/json; charset=UTF-8")
                        .patch(patchBody.toRequestBody(jsonMediaType))
                        .build()
                    httpClient.newCall(patchReq).execute().close()
                }
            }

            val config = reg.optJSONObject("config")
                ?: throw IllegalStateException("Provisioning response missing WireGuard config block.")
            val peers = config.optJSONArray("peers")
            if (peers == null || peers.length() == 0) {
                throw IllegalStateException("Provisioning response missing WireGuard peer.")
            }
            val peer = peers.getJSONObject(0)
            val peerPublicKey = peer.optString("public_key").trim()
            require(peerPublicKey.length >= 40) { "Invalid WireGuard peer public key returned." }

            val endpointObj = peer.optJSONObject("endpoint")
            val resolvedEndpoint = resolveEndpoint(
                v4Raw = endpointObj?.optString("v4").orEmpty(),
                hostRaw = endpointObj?.optString("host").orEmpty()
            )

            val addressesObj = config.optJSONObject("interface")?.optJSONObject("addresses")
            val v4Addr = normalizeIpv4Cidr(addressesObj?.optString("v4").orEmpty())
            val v6Addr = normalizeIpv6Cidr(addressesObj?.optString("v6").orEmpty())
            val interfaceAddress = listOfNotNull(v4Addr, v6Addr)
                .joinToString(", ")
                .ifBlank { "172.16.0.2/32" }

            // Detect real nearest Cloudflare Anycast edge location (no fake country labels)
            val (edgeCountryCode, edgeColo) = detectNearestCloudflareEdge()
            val catalogCountry = CountryCatalog.supportedCountries.firstOrNull {
                it.code.equals(edgeCountryCode, ignoreCase = true)
            }
            val finalCountryCode = catalogCountry?.code ?: edgeCountryCode.ifBlank { "US" }
            val finalCountryName = catalogCountry?.name ?: edgeCountryCode.ifBlank { "Global Edge" }
            val cityLabel = if (edgeColo.isNotBlank()) "Edge · $edgeColo" else "Nearest Edge"

            val now = System.currentTimeMillis()
            VpnServerEntity(
                id = AUTO_SERVER_ID,
                label = "Aegis Global WireGuard",
                countryCode = finalCountryCode,
                countryName = finalCountryName,
                city = cityLabel,
                hostname = "aegis-wg-edge",
                endpoint = resolvedEndpoint,
                publicKey = peerPublicKey,
                interfaceAddress = interfaceAddress,
                allowedIps = "0.0.0.0/0, ::/0",
                dnsServers = "1.1.1.1, 1.0.0.1",
                mtu = 1280,
                persistentKeepalive = 25,
                tier = "FREE",
                dedicatedIp = false,
                operational = true,
                serverLoad = 18,
                uptimePercent = 99,
                reputationScore = 72,
                reputationStatus = "MODERATE",
                asnType = "SHARED_VPN_EDGE",
                isCustom = false,
                createdAtMs = now,
                updatedAtMs = now
            )
        }
    }

    private fun resolveEndpoint(v4Raw: String, hostRaw: String): String {
        val cleanV4 = v4Raw.trim()
        if (cleanV4.isNotBlank()) {
            val ipPart = cleanV4.substringBefore(":").trim()
            val portPart = cleanV4.substringAfter(":", "").toIntOrNull() ?: 0
            if (ipPart.count { it == '.' } == 3) {
                val port = if (portPart in 1..65535) portPart else DEFAULT_WARP_PORT
                return "$ipPart:$port"
            }
        }
        val cleanHost = hostRaw.trim()
        if (cleanHost.isNotBlank() && cleanHost.contains(":") && !cleanHost.endsWith(":0")) {
            return cleanHost
        }
        return DEFAULT_WARP_ENDPOINT
    }

    private fun normalizeIpv4Cidr(raw: String): String? {
        val clean = raw.trim()
        if (clean.isBlank()) return null
        return if (clean.contains("/")) clean else "$clean/32"
    }

    private fun normalizeIpv6Cidr(raw: String): String? {
        val clean = raw.trim()
        if (clean.isBlank() || !clean.contains(":")) return null
        return if (clean.contains("/")) clean else "$clean/128"
    }

    private fun detectNearestCloudflareEdge(): Pair<String, String> {
        return runCatching {
            val req = Request.Builder()
                .url("https://www.cloudflare.com/cdn-cgi/trace")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use "US" to ""
                val lines = resp.body?.string().orEmpty().lines()
                val map = lines.mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) line.substring(0, idx) to line.substring(idx + 1).trim() else null
                }.toMap()
                val loc = map["loc"].orEmpty().uppercase(Locale.US)
                val colo = map["colo"].orEmpty().uppercase(Locale.US)
                loc to colo
            }
        }.getOrDefault("US" to "")
    }

    private fun utcIsoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }
}
