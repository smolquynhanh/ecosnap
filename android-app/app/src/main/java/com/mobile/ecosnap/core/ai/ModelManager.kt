package com.mobile.ecosnap.core.ai

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.mobile.ecosnap.core.config.AppConfig
import com.mobile.ecosnap.core.data.EcoSnapRepository
import com.mobile.ecosnap.core.model.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Store immutable files by digest. Publish the version and digest together after a local smoke test. */
internal object ModelManager {
    private const val MAX_BYTES = 25L * 1024 * 1024
    private val lock = Mutex()
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).build() }
    private val validDigest = Regex("[0-9a-f]{64}")
    data class Installed(val file: File, val version: String, val sha256: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("model_release", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, OnDeviceWasteClassifier.OTA_MODEL_DIR)

    fun current(ctx: Context): Installed? {
        val config = prefs(ctx).all
        val hash = config["digest"] as? String ?: return null
        val version = config["version"] as? String ?: return null
        val file = File(dir(ctx), "$hash.tflite")
        return if (validDigest.matches(hash) && file.isFile) Installed(file, version, hash) else null
    }

    internal fun digest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                digest.update(buffer, 0, size)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun verify(file: File, expected: String) {
        require(validDigest.matches(expected) && digest(file) == expected)
        ZipFile(file).use { zip ->
            val labels = zip.getEntry("labels.txt") ?: error("Thiếu labels.txt")
            require(labels.size in 1..4096)
            val names = zip.getInputStream(labels).bufferedReader().use { it.readLines() }
            require(names == WasteCatalog.MODEL_LABELS)
        }
    }

    suspend fun refresh(ctx: Context, repository: EcoSnapRepository) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val origin = AppConfig.DEFAULT_BASE_URL.toHttpUrl()
                if (!origin.isHttps || ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) return@withLock
                val response = repository.latestModel()
                if (response !is ApiResult.Success) return@withLock
                val release = response.data
                val previous = current(ctx)
                if (release.downloadUrl == null && release.version == OnDeviceWasteClassifier.DEFAULT_MODEL_VERSION) {
                    if (previous != null && prefs(ctx).edit().clear().commit()) {
                        OnDeviceWasteClassifier.invalidate()
                        previous.file.delete()
                    }
                    return@withLock
                }
                val hash = release.sha256 ?: return@withLock
                if (previous?.sha256 == hash && previous.version == release.version) return@withLock
                val url = release.downloadUrl?.toHttpUrl() ?: return@withLock
                require(url.isHttps && url.host == origin.host && url.port == origin.port)
                require(url.encodedPath.startsWith("/uploads/models/") && validDigest.matches(hash))
                val directory = dir(ctx).apply { mkdirs() }
                val staged = File.createTempFile("download-", ".part", directory)
                try {
                    client.newCall(Request.Builder().url(url).build()).execute().use { result ->
                        check(result.isSuccessful)
                        val body = checkNotNull(result.body)
                        require(body.contentLength() <= MAX_BYTES)
                        val input = body.byteStream()
                        staged.outputStream().use { out ->
                            val buffer = ByteArray(65536)
                            var size = 0L
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                size += count
                                require(size <= MAX_BYTES)
                                out.write(buffer, 0, count)
                            }
                        }
                    }
                    verify(staged, hash)
                    OnDeviceWasteClassifier.validateModel(ctx, staged)
                    ensureActive()
                    val dest = File(directory, "$hash.tflite")
                    check(staged.renameTo(dest))
                    check(prefs(ctx).edit().putString("version", release.version).putString("digest", hash).commit())
                    OnDeviceWasteClassifier.invalidate()
                    if (previous != null && previous.file != dest) previous.file.delete()
                } finally {
                    staged.delete()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w("ModelManager", "Giữ model hiện tại do cập nhật không thành công", e)
            }
        }
    }
}
