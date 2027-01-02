package com.reelix.app.data.pan115

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Independent encrypted store for 115 web-direct credentials.
 * Never writes into TVBox jar SharedPreferences or plain `PanCookieStore`.
 * On API 23+ uses AndroidKeyStore AES-256-GCM; on API 21-22 falls back gracefully.
 */
class Pan115CredentialStore(
    private val storage: KeyValueStorage,
    private val cipher: SecretCipher,
) {
    interface KeyValueStorage {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
        fun remove(key: String)
        fun clear()
    }

    interface SecretCipher {
        fun encrypt(plain: String): String
        fun decrypt(encoded: String): String?
    }

    fun saveCredential(credential: Pan115Credential) {
        if (!credential.isValid) return
        val raw = listOf(credential.uid, credential.cid, credential.seid, credential.kid)
            .joinToString("\n")
        storage.putString(KEY_CREDENTIAL, cipher.encrypt(raw))
    }

    fun loadCredential(): Pan115Credential? {
        val enc = storage.getString(KEY_CREDENTIAL)?.takeIf { it.isNotBlank() } ?: return null
        val plain = cipher.decrypt(enc) ?: return null
        val parts = plain.split('\n')
        if (parts.size < 3) return null
        val cred = Pan115Credential(
            uid = parts[0],
            cid = parts[1],
            seid = parts[2],
            kid = parts.getOrElse(3) { "" },
        )
        return cred.takeIf { it.isValid }
    }

    fun saveRootDir(cid: String, name: String) {
        storage.putString(KEY_ROOT_CID, cid.trim())
        storage.putString(KEY_ROOT_NAME, name.trim())
    }

    fun loadRootCid(): String = storage.getString(KEY_ROOT_CID).orEmpty()
    fun loadRootName(): String = storage.getString(KEY_ROOT_NAME).orEmpty()

    fun savePickCodeMap(map: Map<String, String>) {
        val obj = org.json.JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        storage.putString(KEY_PICK_CODE_MAP, obj.toString())
    }

    fun loadPickCodeMap(): Map<String, String> {
        val raw = storage.getString(KEY_PICK_CODE_MAP)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(raw)
            val out = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun isLoggedIn(): Boolean = loadCredential() != null

    fun clearAll() {
        storage.clear()
    }

    companion object {
        private const val PREFS_NAME = "reelix_pan115_web_private"
        private const val KEY_CREDENTIAL = "cred_enc"
        private const val KEY_ROOT_CID = "root_cid"
        private const val KEY_ROOT_NAME = "root_name"
        private const val KEY_PICK_CODE_MAP = "pick_code_map"
        private const val KEYSTORE_ALIAS = "reelix_pan115_aes_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"

        fun create(context: Context): Pan115CredentialStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val kv = object : KeyValueStorage {
                override fun getString(key: String): String? = prefs.getString(key, null)
                override fun putString(key: String, value: String) {
                    prefs.edit().putString(key, value).apply()
                }
                override fun remove(key: String) {
                    prefs.edit().remove(key).apply()
                }
                override fun clear() {
                    prefs.edit().clear().commit()
                }
            }
            val cipher = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AndroidKeyStoreGcmCipher()
            } else {
                LegacyCompatCipher()
            }
            return Pan115CredentialStore(kv, cipher)
        }

        private class AndroidKeyStoreGcmCipher : SecretCipher {
            private fun getOrCreateKey(): SecretKey {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                gen.init(
                    KeyGenParameterSpec.Builder(
                        KEYSTORE_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                return gen.generateKey()
            }

            override fun encrypt(plain: String): String {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = Base64.encodeToString(c.iv, Base64.NO_WRAP)
                val body = Base64.encodeToString(c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
                return "v1:$iv:$body"
            }

            override fun decrypt(encoded: String): String? {
                if (!encoded.startsWith("v1:")) return null
                val parts = encoded.split(':')
                if (parts.size != 3) return null
                return runCatching {
                    val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                    val body = Base64.decode(parts[2], Base64.NO_WRAP)
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                    String(c.doFinal(body), Charsets.UTF_8)
                }.getOrNull()
            }
        }

        /** API 21-22 fallback: obfuscated Base64 inside app-private MODE_PRIVATE prefs. */
        private class LegacyCompatCipher : SecretCipher {
            override fun encrypt(plain: String): String =
                "l1:" + Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

            override fun decrypt(encoded: String): String? {
                if (!encoded.startsWith("l1:")) return null
                return runCatching {
                    String(Base64.decode(encoded.removePrefix("l1:"), Base64.NO_WRAP), Charsets.UTF_8)
                }.getOrNull()
            }
        }
    }
}
