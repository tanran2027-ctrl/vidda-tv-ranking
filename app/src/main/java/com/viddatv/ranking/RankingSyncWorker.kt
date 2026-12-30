package com.viddatv.ranking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

                // 顺手把首屏海报抓到本地，下次打开秒出图（电视网络慢，远程图要几十秒）
                try {
                    cacheCovers(normalizedJson)
                } catch (e: Exception) {
                    // 海报缓存失败不影响片单同步
                }

                Result.success()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    /** 把前 PRELOAD_COVERS 条片单的海报下载到 filesDir/covers，并写 manifest 供页面替换本地路径。
        电视单张要好几秒，这里按 6 路并发分批抓，否则 60 张要七八分钟。 */
    private suspend fun cacheCovers(normalizedJson: String) = coroutineScope {
        val items = JSONObject(normalizedJson).getJSONArray("items")
        val coverDir = File(applicationContext.filesDir, "covers")
        coverDir.mkdirs()

        val limit = minOf(items.length(), PRELOAD_COVERS)
        val manifest = JSONObject()

        (0 until limit).chunked(6).forEach { batch ->
            val jobs = batch.map { i ->
                async(Dispatchers.IO) { fetchCover(items.optJSONObject(i), coverDir) }
            }
            jobs.awaitAll().forEach { pair ->
                if (pair != null) manifest.put(pair.first, pair.second)
            }
        }

        File(applicationContext.filesDir, COVER_MANIFEST).writeText(manifest.toString(), Charsets.UTF_8)
    }

    /** 返回 原始地址 -> covers/文件名；已有缓存或失败则按情况返回 */
    private fun fetchCover(item: JSONObject?, coverDir: File): Pair<String, String>? {
        item ?: return null
        val url = item.optString("poster")
        if (!url.startsWith("http")) return null

        val key = md5(url)
        coverDir.listFiles { f -> f.name.startsWith(key) }?.firstOrNull()?.let { existing ->
            if (existing.length() > 512) return url to ("covers/" + existing.name)
        }

        return try {
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.size < 512) return null
                val ct = resp.header("Content-Type") ?: "image/jpeg"
                val ext = when {
                    ct.contains("webp") -> "webp"
                    ct.contains("png") -> "png"
                    else -> "jpg"
                }
                val file = File(coverDir, "$key.$ext")
                file.writeBytes(bytes)
                url to ("covers/" + file.name)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun md5(s: String): String {
        val md = java.security.MessageDigest.getInstance("MD5")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PREFS_NAME = "vidda_tv_ranking_prefs"
        const val KEY_FEED_URL = "feed_url"
        const val KEY_INTERVAL_SEC = "interval_sec"
        const val KEY_LAST_SYNC = "last_sync_ms"
        const val CACHE_FILE_NAME = "ranking_cache.json"
        const val COVER_MANIFEST = "covers_manifest.json"
        const val PRELOAD_COVERS = 60
        const val WORK_NAME = "vidda_tv_periodic_ranking_sync"
    }
}
