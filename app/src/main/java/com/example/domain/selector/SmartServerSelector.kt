package com.example.domain.selector

import com.example.domain.model.ReputationStatus
import com.example.domain.model.SmartSelectionResult
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.VpnServer
import kotlin.math.roundToInt

/**
 * Multi-factor server recommendation engine.
 * Evaluates only operational, tier-eligible servers based on latency, load, uptime stability,
 * legitimate IP reputation score, and optional country preference.
 */
object SmartServerSelector {

    fun recommend(
        servers: List<VpnServer>,
        userTier: SubscriptionTier,
        preferredCountryCode: String? = null,
        excludeServerId: String? = null
    ): SmartSelectionResult {
        val eligible = servers.filter { server ->
            server.operational &&
                server.id != excludeServerId &&
                (server.isCustom || userTier == SubscriptionTier.PREMIUM || server.tier == SubscriptionTier.FREE)
        }

        if (eligible.isEmpty()) {
            return SmartSelectionResult(
                recommended = null,
                score = 0,
                reasons = listOf("No operational servers currently configured for your membership tier."),
                alternatives = emptyList()
            )
        }

        val scored = eligible.map { server ->
            val scoreResult = scoreServer(server, preferredCountryCode)
            Triple(server, scoreResult.first, scoreResult.second)
        }.sortedByDescending { it.second }

        val top = scored.first()
        val alternatives = scored.drop(1).take(3).map { it.first }

        return SmartSelectionResult(
            recommended = top.first,
            score = top.second,
            reasons = top.third,
            alternatives = alternatives
        )
    }

    private fun scoreServer(
        server: VpnServer,
        preferredCountryCode: String?
    ): Pair<Int, List<String>> {
        val reasons = mutableListOf<String>()

        // 1. Latency weight (0..30 pts)
        val latencyScore = when (val ping = server.measuredPingMs) {
            null -> 15.0 // Unknown ping gets neutral score
            in 0..40 -> {
                reasons.add("Low latency (${ping} ms)")
                30.0
            }
            in 41..90 -> {
                reasons.add("Responsive ping (${ping} ms)")
                24.0
            }
            in 91..160 -> 16.0
            in 161..250 -> 9.0
            else -> 3.0
        }

        // 2. Server load weight (0..25 pts)
        val clampedLoad = server.serverLoad.coerceIn(0, 100)
        val loadScore = ((100 - clampedLoad) / 100.0) * 25.0
        if (clampedLoad <= 35) {
            reasons.add("Low server load (${clampedLoad}%)")
        }

        // 3. Stability / uptime weight (0..20 pts)
        val clampedUptime = server.uptimePercent.coerceIn(0, 100)
        val uptimeScore = (clampedUptime / 100.0) * 20.0
        if (clampedUptime >= 99) {
            reasons.add("High uptime (${clampedUptime}%)")
        }

        // 4. IP reputation weight (0..15 pts)
        val reputationScore = when (server.reputationStatus) {
            ReputationStatus.CLEAN -> {
                reasons.add("Clean IP reputation (${server.reputationScore}/100)")
                15.0
            }
            ReputationStatus.MODERATE -> 10.0
            ReputationStatus.UNVERIFIED -> 8.0
            ReputationStatus.FLAGGED -> 1.0
        }

        // 5. Country preference bonus (0..10 pts)
        val preferenceBonus = if (
            !preferredCountryCode.isNullOrBlank() &&
            server.countryCode.equals(preferredCountryCode, ignoreCase = true)
        ) {
            reasons.add("Matches preferred country (${server.countryName})")
            10.0
        } else {
            0.0
        }

        if (reasons.isEmpty()) {
            reasons.add("Operational WireGuard node (${server.city}, ${server.countryCode})")
        }

        val total = (latencyScore + loadScore + uptimeScore + reputationScore + preferenceBonus)
            .roundToInt()
            .coerceIn(0, 100)

        return total to reasons
    }
}
