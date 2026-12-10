package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.secureKeyDataStore by preferencesDataStore(name = "aegis_keystore_vault")

/**
 * Hardware-backed Android Keystore (AES-256-GCM) vault for WireGuard private keys.
 * Private keys are generated locally on-device and encrypted before storage.
 * Private keys are NEVER transmitted to Firestore or logged.
 */
class KeystoreCryptoManager(private val context: Context) {

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS = "aegis_vpn_wg_master_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
        val DEVICE_WG_PRIVATE_KEY = stringPreferencesKey("enc_device_wg_private_key")
        val DEVICE_WG_PUBLIC_KEY = stringPreferencesKey("device_wg_public_key")
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            .apply { init(spec) }
            .generateKey()
    }

    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > 12) { "Encrypted payload is corrupted" }
        val iv = combined.copyOfRange(0, 12)
        val ciphertext = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    /**
     * Returns the persistent on-device Curve25519 WireGuard keypair, generating and
     * encrypting one with Android Keystore if not yet created.
     */
    suspend fun getOrCreateDeviceKeyPair(): Pair<String, String> {
        val prefs = context.secureKeyDataStore.data.first()
        val encryptedPriv = prefs[DEVICE_WG_PRIVATE_KEY]
        val pub = prefs[DEVICE_WG_PUBLIC_KEY]
        if (!encryptedPriv.isNullOrBlank() && !pub.isNullOrBlank()) {
            return runCatching { decrypt(encryptedPriv) to pub }.getOrElse {
                rotateDeviceKeyPair()
            }
        }
        return rotateDeviceKeyPair()
    }

    suspend fun getDevicePublicKey(): String = getOrCreateDeviceKeyPair().second

    suspend fun rotateDeviceKeyPair(): Pair<String, String> {
        val keyPair = KeyPair()
        val privBase64 = keyPair.privateKey.toBase64()
        val pubBase64 = keyPair.publicKey.toBase64()
        val encrypted = encrypt(privBase64)
        context.secureKeyDataStore.edit { prefs ->
            prefs[DEVICE_WG_PRIVATE_KEY] = encrypted
            prefs[DEVICE_WG_PUBLIC_KEY] = pubBase64
        }
        return privBase64 to pubBase64
    }

    /**
     * Encrypts and stores an optional per-server WireGuard private key (for user-imported
     * custom WireGuard configs where the remote server expects a specific client key).
     */
    suspend fun saveCustomServerPrivateKey(serverId: String, privateKeyBase64: String) {
        val key = stringPreferencesKey("enc_custom_priv_$serverId")
        val encrypted = encrypt(privateKeyBase64.trim())
        context.secureKeyDataStore.edit { prefs ->
            prefs[key] = encrypted
        }
    }

    suspend fun getCustomServerPrivateKey(serverId: String): String? {
        val key = stringPreferencesKey("enc_custom_priv_$serverId")
        val encoded = context.secureKeyDataStore.data.first()[key] ?: return null
        return runCatching { decrypt(encoded) }.getOrNull()
    }

    suspend fun deleteCustomServerPrivateKey(serverId: String) {
        val privKey = stringPreferencesKey("enc_custom_priv_$serverId")
        val pskKey = stringPreferencesKey("enc_custom_psk_$serverId")
        context.secureKeyDataStore.edit { prefs ->
            prefs.remove(privKey)
            prefs.remove(pskKey)
        }
    }

    suspend fun saveCustomServerPresharedKey(serverId: String, presharedKeyBase64: String) {
        val key = stringPreferencesKey("enc_custom_psk_$serverId")
        val encrypted = encrypt(presharedKeyBase64.trim())
        context.secureKeyDataStore.edit { prefs ->
            prefs[key] = encrypted
        }
    }

    suspend fun getCustomServerPresharedKey(serverId: String): String? {
        val key = stringPreferencesKey("enc_custom_psk_$serverId")
        val encoded = context.secureKeyDataStore.data.first()[key] ?: return null
        return runCatching { decrypt(encoded) }.getOrNull()
    }
}
