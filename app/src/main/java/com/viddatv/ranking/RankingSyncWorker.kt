package com.viddatv.ranking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class RankingSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val feedUrl = prefs.getString(KEY_FEED_URL, "https://vidda-tv-ranking.pages.dev/data/ranking.json")?.trim().orEmpty()
        if (!feedUrl.startsWith("https://")) {
            return@withContext Result.success()
        }

        return@withContext try {
            val request = Request.Builder().url(feedUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext Result.retry()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext Result.retry()

                // Validate JSON structure before overwriting local cache
                val trimmed = body.trim()
                val normalizedJson = if (trimmed.startsWith("[")) {
                    JSONArray(trimmed)
                    JSONObject().put("items", JSONArray(trimmed)).toString()
                } else {
                    val obj = JSONObject(trimmed)
                    obj.getJSONArray("items")
                    obj.toString()
                }

                val cacheFile = File(applicationContext.filesDir, CACHE_FILE_NAME)
                cacheFile.writeText(normalizedJson, Charsets.UTF_8)
                prefs.edit().putLong(KEY_LAST_SYNC, System.currentTimeMillis()).apply()
                Result.success()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val PREFS_NAME = "vidda_tv_ranking_prefs"
        const val KEY_FEED_URL = "feed_url"
        const val KEY_INTERVAL_SEC = "interval_sec"
        const val KEY_LAST_SYNC = "last_sync_ms"
        const val CACHE_FILE_NAME = "ranking_cache.json"
        const val WORK_NAME = "vidda_tv_periodic_ranking_sync"
    }
}
