package app.hybridreading

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Проверка обновлений через GitHub Releases и загрузка APK.
 *
 * Репозиторий публичный, аутентификация не нужна. Сравниваем versionName из последнего релиза
 * с установленной версией; если там новее — предлагаем скачать и поставить.
 */
object UpdateChecker {
    private const val API = "https://api.github.com/repos/HaydenKraus/hybrid-reading/releases/latest"
    private const val MAX_RESPONSE_CHARS = 512 * 1024
    private const val TEMP_UPDATE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

    data class Release(
        val version: String,
        val tag: String,
        val apkUrl: String,
        val notes: String,
        val size: Long,
    )

    sealed interface Check {
        data class Newer(val release: Release) : Check

        data class Actual(val version: String) : Check

        data class Failed(val message: String, val retryable: Boolean = false) : Check
    }

    fun checkInstalledVersion(): String = BuildConfig.VERSION_NAME

    /** Сетевой вызов: дергать из фонового потока. */
    fun check(): Check {
        val connection =
            (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "HybridReading/${BuildConfig.VERSION_NAME}")
            }
        return try {
            val code = connection.responseCode
            if (code != 200) {
                return Check.Failed("GitHub ответил кодом $code", retryable = code >= 500)
            }
            val body =
                connection.inputStream.bufferedReader().use { reader ->
                    val text = StringBuilder()
                    val chunk = CharArray(8192)
                    while (true) {
                        val count = reader.read(chunk)
                        if (count < 0) break
                        if (text.length + count > MAX_RESPONSE_CHARS) {
                            return Check.Failed("Слишком большой ответ GitHub")
                        }
                        text.append(chunk, 0, count)
                    }
                    text.toString()
                }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").ifBlank { return Check.Failed("В ответе нет тега релиза") }
            val version = tag.removePrefix("v").trim()
            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name").endsWith(".apk")) {
                        size = asset.optLong("size")
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
            }
            if (apkUrl.isBlank()) return Check.Failed("В релизе нет APK")
            val release = Release(version, tag, apkUrl, json.optString("body").take(600), size)
            if (isNewer(
                    version,
                    BuildConfig.VERSION_NAME,
                )
            ) {
                Check.Newer(release)
            } else {
                Check.Actual(BuildConfig.VERSION_NAME)
            }
        } catch (e: Exception) {
            Check.Failed(e.message ?: "Не удалось связаться с GitHub", retryable = e is IOException)
        } finally {
            connection.disconnect()
        }
    }

    /** Сравнение версий по числовым частям: 1.9.0 < 1.10.0. */
    fun isNewer(
        candidate: String,
        current: String,
    ): Boolean {
        fun parts(value: String) =
            value.split('.', '-', '+')
                .map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(i) { 0 }
            val right = b.getOrElse(i) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    /** Скачивает APK во внутренний кэш и отдаёт файл для установки. */
    fun download(
        context: Context,
        release: Release,
        onProgress: (Int) -> Unit,
    ): File {
        check(release.size > 0) { "Неизвестный размер APK" }
        val connection =
            (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "HybridReading/${BuildConfig.VERSION_NAME}")
            }
        val cutoff = System.currentTimeMillis() - TEMP_UPDATE_MAX_AGE_MS
        context.cacheDir.listFiles()?.forEach { file ->
            if (
                file.isFile &&
                file.name.startsWith("update-") &&
                file.name.endsWith(".apk") &&
                file.lastModified() < cutoff
            ) {
                file.delete()
            }
        }
        val target = File.createTempFile("update-", ".apk", context.cacheDir)
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Не удалось скачать APK (код ${connection.responseCode})")
            }
            val total = release.size
            val length = connection.contentLengthLong
            check(length < 0 || length == total) { "Размер APK отличается от указанного в релизе" }
            var progress = -1
            var read = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count <= 0) break
                        check(read + count <= total) { "Превышен размер APK" }
                        output.write(buffer, 0, count)
                        read += count
                        val percent = (read * 100 / total).toInt()
                        if (percent != progress) {
                            progress = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            check(target.length() == release.size) { "Файл обновления скачался не полностью" }
            verifyUpdate(context, target, release.version)
            return target
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyUpdate(
        context: Context,
        file: File,
        version: String,
    ) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val apk = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: error("Некорректный APK")
        check(apk.packageName == installed.packageName) { "APK другого приложения" }
        check(apk.versionName == version && apk.versionCode > installed.versionCode) { "Неверная версия APK" }
        val trusted = installed.signatures.orEmpty().toSet()
        check(trusted.isNotEmpty() && apk.signatures.orEmpty().toSet() == trusted) {
            "Подпись APK не совпадает с установленной версией"
        }
    }

    /** Открывает системный установщик для скачанного APK. */
    fun install(
        context: Context,
        apk: File,
    ) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent =
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        context.startActivity(intent)
    }
}
