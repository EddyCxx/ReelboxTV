package com.reelix.app.data.search

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 豆瓣近期热门榜（电影 + 剧集交错混排）。
 *
 * 输入为空时展示“热门搜索”；有缓存先显示缓存，再在后台静默刷新。
 * 缓存 6 小时，避免每次进搜索页都打第三方接口。
 */
object HotSearch {

    private const val TAG = "HotSearch"
    private const val PREFS = "reelix_hot_search"
    private const val KEY_WORDS = "douban_words"
    private const val KEY_SAVED_AT = "douban_saved_at"
    private const val TTL_MS = 6 * 60 * 60 * 1000L
    private const val MAX_WORDS = 20

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    fun cached(context: Context): List<String> = runCatching {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_WORDS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        json.parseToJsonElement(raw).jsonArray
            .map { it.jsonPrimitive.content }
            .filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    fun isFresh(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedAt = prefs.getLong(KEY_SAVED_AT, 0L)
        if (savedAt <= 0L) return false
        return System.currentTimeMillis() - savedAt in 0..TTL_MS
    }

    /** 拉取并落盘；失败返回空列表，不覆盖已有缓存。 */
    suspend fun refresh(context: Context): List<String> = withContext(Dispatchers.IO) {
        val fresh = runCatching { fetch() }.getOrElse {
            Log.d(TAG, "热门搜索刷新失败（保留缓存）: ${it.message}")
            emptyList()
        }
        if (fresh.isNotEmpty()) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(
                        KEY_WORDS,
                        json.encodeToString(fresh),
                    )
                    .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                    .apply()
            }.onFailure { Log.w(TAG, "热门搜索缓存写入失败: ${it.message}") }
        }
        fresh
    }

    internal fun parseDoubanSubjects(body: String): List<String> {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return emptyList()
        val subjects = root["subjects"]?.jsonArray ?: return emptyList()
        return subjects.asSequence()
            .mapNotNull { it.jsonObject["title"]?.jsonPrimitive?.content }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }

    internal fun interleaveHotWords(
        movies: List<String>,
        tvs: List<String>,
        maxWords: Int = MAX_WORDS,
    ): List<String> {
        val out = LinkedHashSet<String>()
        val limit = maxOf(movies.size, tvs.size)
        for (i in 0 until limit) {
            movies.getOrNull(i)?.trim()?.takeIf { it.isNotBlank() }?.let(out::add)
            if (out.size >= maxWords) break
            tvs.getOrNull(i)?.trim()?.takeIf { it.isNotBlank() }?.let(out::add)
            if (out.size >= maxWords) break
        }
        return out.take(maxWords)
    }

    private fun fetchDoubanSubjects(type: String): List<String> {
        val url = "https://movie.douban.com/j/search_subjects?type=$type&tag=%E7%83%AD%E9%97%A8&sort=recommend&page_limit=10&page_start=0"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", com.reelix.app.data.image.ImageSources.DOUBAN_USER_AGENT)
            .header("Referer", com.reelix.app.data.image.ImageSources.DOUBAN_REFERER)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            parseDoubanSubjects(response.body?.string().orEmpty())
        }
    }

    private fun fetch(): List<String> {
        val movies = runCatching { fetchDoubanSubjects("movie") }.getOrDefault(emptyList())
        val tvs = runCatching { fetchDoubanSubjects("tv") }.getOrDefault(emptyList())
        return interleaveHotWords(movies, tvs, MAX_WORDS)
    }
}
