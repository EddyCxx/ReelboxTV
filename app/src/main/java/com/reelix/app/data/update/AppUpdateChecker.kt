package com.reelix.app.data.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val assetName: String,
    val assetSize: Long,
    val downloadUrl: String,
)

/**
 * GitHub Release 更新检查器（纯 Kotlin 逻辑 + 轻量化冷却缓存）。
 * 仅用于公开版覆盖更新：个人版使用 debug 签名，不能直接用公开版 APK 覆盖安装。
 */
object AppUpdateChecker {
    const val LATEST_RELEASE_API = "https://api.github.com/repos/EddyCxx/ReelboxTV/releases/latest"
    const val AUTO_CHECK_COOLDOWN_MS = 24L * 60L * 60L * 1000L

    private const val PREFS_NAME = "reelix_app_update"
    private const val KEY_LAST_CHECK_AT = "last_auto_check_at"
    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun isNewerVersion(currentVersion: String, remoteTag: String): Boolean {
        val currentParts = parseVersionParts(currentVersion) ?: return false
        val remoteParts = parseVersionParts(remoteTag) ?: return false
        val maxLen = maxOf(currentParts.size, remoteParts.size)
        for (i in 0 until maxLen) {
            val c = currentParts.getOrElse(i) { 0 }
            val r = remoteParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    fun shouldRunAutoCheck(
        lastCheckedAtMs: Long,
        nowMs: Long,
        cooldownMs: Long = AUTO_CHECK_COOLDOWN_MS,
    ): Boolean {
        if (lastCheckedAtMs <= 0L || nowMs < lastCheckedAtMs) return true
        return nowMs - lastCheckedAtMs >= cooldownMs
    }

    fun parseLatestRelease(rawJson: String): AppReleaseInfo? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val tagName = root["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (tagName.isBlank()) return null
        val title = root["name"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { tagName }
        val notes = root["body"]?.jsonPrimitive?.content.orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.content.orEmpty()
        val assets = root["assets"]?.jsonArray ?: return null
        val publicAsset = assets.asSequence()
            .mapNotNull { runCatching { it.jsonObject }.getOrNull() }
            .firstOrNull { obj ->
                val name = obj["name"]?.jsonPrimitive?.content.orEmpty()
                name.endsWith(".apk", ignoreCase = true) && name.contains("-public-", ignoreCase = true)
            } ?: return null
        val assetName = publicAsset["name"]?.jsonPrimitive?.content?.trim().orEmpty()
        val downloadUrl = publicAsset["browser_download_url"]?.jsonPrimitive?.content?.trim().orEmpty()
        val assetSize = publicAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L
        if (assetName.isBlank() || downloadUrl.isBlank()) return null
        return AppReleaseInfo(
            tagName = tagName,
            title = title,
            notes = notes,
            htmlUrl = htmlUrl,
            assetName = assetName,
            assetSize = assetSize,
            downloadUrl = downloadUrl,
        )
    }

    fun lastAutoCheckAt(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK_AT, 0L)

    fun markAutoCheckNow(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECK_AT, nowMs)
            .apply()
    }

    suspend fun fetchLatestRelease(): Result<AppReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Reelbox-AndroidTV")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body?.string().orEmpty()
                parseLatestRelease(body) ?: error("Release 中未找到公开版 APK")
            }
        }
    }

    private fun parseVersionParts(raw: String): List<Int>? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        if (cleaned.isBlank()) return null
        val parts = cleaned.split('.')
        if (parts.isEmpty()) return null
        return parts.map { segment -> segment.toIntOrNull() ?: return null }
    }
}
