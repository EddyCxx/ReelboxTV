package com.reelix.app.data.cloudpan

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Partitioned encrypted credential store for new cloud drives (`quark_web`, `uc_web`, `cloud189_tv`).
 * Completely isolated from `Pan115CredentialStore` and plaintext `PanCookieStore`.
 */
class CloudPanCredentialStore(
    val providerKey: String,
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

    fun saveSecret(plain: String) {
        if (plain.isBlank()) return
        storage.putString(key(KEY_SECRET), cipher.encrypt(plain))
    }

    fun loadSecret(): String? {
        val enc = storage.getString(key(KEY_SECRET))?.takeIf { it.isNotBlank() } ?: return null
        return cipher.decrypt(enc)?.takeIf { it.isNotBlank() }
    }

    fun saveCloud189Session(session: Cloud189Session) {
        if (!session.isValid) return
        saveSecret(session.serialize())
    }

    fun loadCloud189Session(): Cloud189Session? {
        val raw = loadSecret() ?: return null
        return Cloud189Session.deserialize(raw)
    }

    fun saveRootDir(rootId: String, rootName: String) {
        storage.putString(key(KEY_ROOT_ID), rootId.trim())
        storage.putString(key(KEY_ROOT_NAME), rootName.trim())
    }

    fun loadRootId(): String = storage.getString(key(KEY_ROOT_ID)).orEmpty()
    fun loadRootName(): String = storage.getString(key(KEY_ROOT_NAME)).orEmpty()

    fun savePathToFileIdMap(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
        }
        storage.putString(key(KEY_PATH_MAP), obj.toString())
    }

    fun loadPathToFileIdMap(): Map<String, String> {
        val raw = storage.getString(key(KEY_PATH_MAP))?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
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

    fun isLoggedIn(): Boolean = loadSecret() != null

    /** Clears only this provider's partitioned keys. */
    fun clearAll() {
        storage.remove(key(KEY_SECRET))
        storage.remove(key(KEY_ROOT_ID))
        storage.remove(key(KEY_ROOT_NAME))
        storage.remove(key(KEY_PATH_MAP))
    }

    private fun key(suffix: String): String = "${providerKey}_$suffix"

    companion object {
        private const val PREFS_NAME = "reelix_cloudpan_private"
        private const val KEY_SECRET = "secret_enc"
        private const val KEY_ROOT_ID = "root_id"
        private const val KEY_ROOT_NAME = "root_name"
        private const val KEY_PATH_MAP = "path_file_id_map"
        private const val KEYSTORE_ALIAS = "reelix_cloudpan_aes_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"

        fun create(context: Context, providerKey: String): CloudPanCredentialStore {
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
            return CloudPanCredentialStore(providerKey, kv, cipher)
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
