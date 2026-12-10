package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.SubscriptionTier
import com.example.ui.components.TierBadge
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState

@Composable
fun MembershipScreen(
    uiState: AegisUiState
) {
    val tier = SubscriptionTier.fromRaw(uiState.userProfile.subscriptionTier)
    var showBillingNotice by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Membership Plans",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Server-verified entitlements powered by Google Play Billing",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Active Account Tier Summary
        item {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.5.dp,
                        Brush.horizontalGradient(listOf(ElectricCyan, DeepRoyalPurple)),
                        RoundedCornerShape(20.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Current Membership",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        TierBadge(tier = tier, dedicatedIp = !uiState.userProfile.dedicatedIp.isNullOrBlank())
                    }
                    Text(
                        text = if (tier == SubscriptionTier.PREMIUM) {
                            "Premium is active on your account with priority routing and expanded country access."
                        } else {
                            "You are on the Free plan with access to Free operational WireGuard nodes and custom endpoints."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!uiState.userProfile.dedicatedIp.isNullOrBlank()) {
                        Text(
                            text = "Assigned Dedicated IP: ${uiState.userProfile.dedicatedIp}",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                    }
                }
            }
        }

        // FREE Plan Card
        item {
            PlanCard(
                title = "Free Plan",
                priceLabel = "$0 / month",
                highlighted = false,
                features = listOf(
                    "Standard WireGuard ChaCha20-Poly1305 encryption",
                    "Access to Free-tier operational server locations",
                    "Import and connect to your own WireGuard endpoints",
                    "DNS & IPv6 leak protection and Kill Switch",
                    "Basic IP reputation & connection diagnostics"
                ),
                ctaLabel = if (tier == SubscriptionTier.FREE) "Current Active Plan" else "Included in Premium",
                ctaEnabled = false,
                onCtaClick = {}
            )
        }

        // PREMIUM Plan Card
        item {
            PlanCard(
                title = "Premium Plan",
                priceLabel = "Play Billing SKU: aegis_premium_monthly",
                highlighted = true,
                features = listOf(
                    "Full access to all 18 global countries when deployed",
                    "Dedicated IP allocation option for consistent reputation",
                    "Priority low-load server access & higher availability",
                    "Advanced backend IP reputation & ASN telemetry",
                    "Multi-location smart failover routing"
                ),
                ctaLabel = if (tier == SubscriptionTier.PREMIUM) "Premium Active" else "Upgrade via Google Play Billing",
                ctaEnabled = tier != SubscriptionTier.PREMIUM,
                onCtaClick = { showBillingNotice = true }
            )
        }

        // Transparent Security & Payment Integrity Note
        item {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = EmeraldConnected,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Payment Security: Membership upgrades are never simulated on-device. Upgrades activate only after Google Play Billing purchase verification via the Aegis backend (/api/v1/subscriptions/verify).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showBillingNotice) {
        AlertDialog(
            onDismissRequest = { showBillingNotice = false },
            containerColor = ObsidianSurface,
            icon = { Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = DeepRoyalPurple) },
            title = { Text("Google Play Billing Configuration Required") },
            text = {
                Text(
                    text = "Aegis VPN enforces real server-side purchase verification and never fakes payment confirmations.\n\n" +
                        "To activate live subscriptions:\n" +
                        "1. Publish this app in Google Play Console and create subscription SKU `aegis_premium_monthly`.\n" +
                        "2. Configure Google Play Developer API credentials in the Node.js backend (`GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`).\n" +
                        "3. Point Settings → Backend API URL to your deployed HTTPS backend.\n\n" +
                        "Admins can also grant verified test/enterprise Premium tiers and Dedicated IPs from the Admin Dashboard.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showBillingNotice = false }) {
                    Text("Understood")
                }
            }
        )
    }
}

@Composable
private fun PlanCard(
    title: String,
    priceLabel: String,
    highlighted: Boolean,
    features: List<String>,
    ctaLabel: String,
    ctaEnabled: Boolean,
    onCtaClick: () -> Unit
) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = if (highlighted) DeepRoyalPurple else ObsidianBorder,
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (highlighted) Icons.Filled.WorkspacePremium else Icons.Filled.Verified,
                    contentDescription = null,
                    tint = if (highlighted) DeepRoyalPurple else ElectricCyan
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = priceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (highlighted) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            features.forEach { feat ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = EmeraldConnected,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = feat,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onCtaClick,
                enabled = ctaEnabled,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (highlighted) Color.Transparent else ObsidianBorder,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .then(
                        if (highlighted && ctaEnabled) {
                            Modifier.background(Brush.horizontalGradient(listOf(ElectricCyan, DeepRoyalPurple)))
                        } else {
                            Modifier
                        }
                    )
                    .testTag(if (highlighted) "upgrade_premium_button" else "free_plan_button")
            ) {
                Text(ctaLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
