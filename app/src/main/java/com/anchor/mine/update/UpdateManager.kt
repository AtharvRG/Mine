// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.anchor.core.storage.Storage
import com.anchor.mine.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates from GitHub Releases (github.com/AtharvRG/mine/releases).
 *
 * Each release carries the APK and, optionally, a `latest.json`:
 * `{"versionCode":10200,"versionName":"1.2.0","sha256":"…","notes":"…"}`. Without it the version
 * comes from the tag (v1.2.0 → 10200, the D-084 formula) and the checksum from GitHub's own
 * asset digest. The release body is the changelog shown in Settings → Updates.
 *
 * Safety, in order: the file's SHA-256 must match; the APK must be signed with the same
 * certificate as the installed app (a stranger's build is refused before Android is even asked);
 * its versionCode must be higher. Installing goes through Android's PackageInstaller, which
 * still shows its own confirmation. Checks run at most once a day on open, or from the button.
 */
object UpdateManager {
    const val REPO = "AtharvRG/mine"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=15"
    private const val KEY_LAST_CHECK = "update.last_check"
    private const val KEY_SKIP = "update.skip_code"
    const val KEY_CHANGELOG_UNSEEN = "ui.changelog_unseen"
    private const val DAY_MS = 24L * 3600 * 1000

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val apkUrl: String?,
        val apkBytes: Long,
        val sha256: String?,
        val publishedAt: String?,
        val htmlUrl: String,
        val prerelease: Boolean,
    )

    data class State(
        val checking: Boolean = false,
        val lastChecked: Long = 0L,
        /** Newer than this build and not skipped. */
        val available: Release? = null,
        /** Recent releases, newest first, for the changelog. */
        val history: List<Release> = emptyList(),
        val error: String? = null,
        val downloading: Boolean = false,
        val progress: Float = 0f,
        val readyApk: String? = null,
        val installing: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }

    val currentCode: Int get() = BuildConfig.VERSION_CODE
    val currentName: String get() = BuildConfig.VERSION_NAME

    /** Once a day on open; [force] for the "Check now" button. Never throws. */
    suspend fun check(storage: Storage, force: Boolean = false): State = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val last = storage.getSetting(KEY_LAST_CHECK)?.toLongOrNull() ?: 0L
        if (!force && now - last < DAY_MS && _state.value.history.isNotEmpty()) return@withContext _state.value
        if (_state.value.checking) return@withContext _state.value
        _state.update { it.copy(checking = true, error = null) }
        try {
            val releases = fetchReleases()
            val skip = storage.getSetting(KEY_SKIP)?.toIntOrNull() ?: 0
            val stable = releases.filter { !it.prerelease }
            val newest = stable.maxByOrNull { it.versionCode }
            val available = newest?.takeIf { it.versionCode > currentCode && it.versionCode != skip && it.apkUrl != null }
            storage.saveSetting(KEY_LAST_CHECK, now.toString())
            _state.update { it.copy(checking = false, lastChecked = now, available = available, history = releases, error = null) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.update {
                it.copy(checking = false, lastChecked = last, error = when (e) {
                    is java.net.UnknownHostException -> "You're offline. Mine will check again later."
                    is HttpCodeException -> if (e.code == 404) "No releases published yet." else "GitHub answered ${e.code}. Try again later."
                    else -> "Couldn't check for updates: ${e.message ?: e.javaClass.simpleName}"
                })
            }
        }
        _state.value
    }

    suspend fun skip(storage: Storage, r: Release) {
        storage.saveSetting(KEY_SKIP, r.versionCode.toString())
        _state.update { it.copy(available = null) }
    }

    /** Downloads [r] to the app's cache and verifies it. Returns an error message or null. */
    suspend fun download(context: Context, r: Release): String? = withContext(Dispatchers.IO) {
        val url = r.apkUrl ?: return@withContext "This release has no APK attached."
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != "mine-${r.versionCode}.apk") it.delete() }
        val out = File(dir, "mine-${r.versionCode}.apk")
        val part = File(dir, "mine-${r.versionCode}.apk.part")
        _state.update { it.copy(downloading = true, progress = 0f, error = null, readyApk = null) }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val conn = open(url)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.apkBytes
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (isActive) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) _state.update { it.copy(progress = (done.toFloat() / total).coerceIn(0f, 1f)) }
                    }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            val expected = r.sha256?.lowercase()?.removePrefix("sha256:")
            if (expected != null && expected != hex) {
                part.delete()
                return@withContext fail("The download was damaged or changed (checksum mismatch). Nothing was installed.")
            }
            problemWith(context, part, r)?.let { part.delete(); return@withContext fail(it) }
            if (!part.renameTo(out)) { part.copyTo(out, overwrite = true); part.delete() }
            _state.update { it.copy(downloading = false, progress = 1f, readyApk = out.absolutePath) }
            null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) { part.delete(); throw e }
            part.delete()
            fail("Download failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Hands the verified APK to Android's installer. When Mine isn't allowed to install apps yet,
     * opens that settings page instead and returns a message saying so.
     */
    fun install(context: Context): String? {
        val path = _state.value.readyApk ?: return "Download the update first."
        val file = File(path)
        if (!file.exists()) return "The downloaded file is gone. Download it again."
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Allow Mine to install updates, then tap Install again."
        }
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val pending = PendingIntent.getBroadcast(
                    context, id,
                    Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
            _state.update { it.copy(installing = true) }
            null
        } catch (e: Exception) {
            "Couldn't start the installer: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    internal fun onInstallFinished(message: String?) {
        _state.update { it.copy(installing = false, error = message) }
    }

    // ---------------------------------------------------------------------------------------

    private fun fail(msg: String): String {
        _state.update { it.copy(downloading = false, progress = 0f, error = msg) }
        return msg
    }

    /** Same signer, same package, higher version: anything else is refused before installing. */
    private fun problemWith(context: Context, apk: File, r: Release): String? {
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val archive = runCatching { pm.getPackageArchiveInfo(apk.absolutePath, flags) }.getOrNull()
            ?: return "That file isn't a valid Android app."
        if (archive.packageName != context.packageName) return "That APK is a different app (${archive.packageName})."
        if (archive.longVersionCode <= currentCode) return "That build (${archive.longVersionCode}) isn't newer than this one ($currentCode)."
        val mine = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
        val theirs = archive.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val ours = mine?.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        if (theirs.isEmpty() || ours.isEmpty() || theirs != ours) {
            return "This update is signed with a different key than the installed app, so Android would refuse it. " +
                "If you've been using debug builds, back up, uninstall once and install the release (see RELEASE_SIGNING.md)."
        }
        return null // the APK's own versionCode is what Android checks; the tag is only a label
    }

    private class HttpCodeException(val code: Int) : Exception("HTTP $code")

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(5) {
            val c = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
                setRequestProperty("User-Agent", "Mine/${BuildConfig.VERSION_NAME} (Android)")
            }
            val code = c.responseCode
            if (code in 300..399) {
                current = c.getHeaderField("Location") ?: throw HttpCodeException(code)
                c.disconnect()
                return@repeat
            }
            if (code !in 200..299) { c.disconnect(); throw HttpCodeException(code) }
            return c
        }
        throw HttpCodeException(310)
    }

    private fun get(url: String): String = open(url).let { c -> try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() } }

    private fun fetchReleases(): List<Release> {
        val arr = json.parseToJsonElement(get(API)) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if (o["draft"]?.jsonPrimitive?.contentOrNull == "true") return@mapNotNull null
            val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val assets = o["assets"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }
            val apk = assets.firstOrNull { it.str("name")?.endsWith(".apk", ignoreCase = true) == true }
            val meta = assets.firstOrNull { it.str("name").equals("latest.json", ignoreCase = true) }
                ?.str("browser_download_url")?.let { u -> runCatching { json.parseToJsonElement(get(u)).jsonObject }.getOrNull() }
            val code = meta?.get("versionCode")?.jsonPrimitive?.intOrNull ?: codeFromTag(tag) ?: return@mapNotNull null
            Release(
                versionCode = code,
                versionName = meta?.str("versionName") ?: tag.removePrefix("v"),
                notes = (meta?.str("notes")?.takeIf { it.isNotBlank() } ?: o.str("body")).orEmpty().trim(),
                apkUrl = apk?.str("browser_download_url"),
                apkBytes = apk?.get("size")?.jsonPrimitive?.longOrNull ?: 0L,
                sha256 = meta?.str("sha256") ?: apk?.str("digest"),
                publishedAt = o.str("published_at"),
                htmlUrl = o.str("html_url") ?: "https://github.com/$REPO/releases",
                prerelease = o["prerelease"]?.jsonPrimitive?.contentOrNull == "true",
            )
        }.sortedByDescending { it.versionCode }
    }

    private fun JsonObject.str(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull

    /** v1.2.3 → 10203 (MAJOR*10000 + MINOR*100 + PATCH). */
    fun codeFromTag(tag: String): Int? {
        val m = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""").find(tag) ?: return null
        val (a, b, c) = m.destructured
        return a.toInt() * 10_000 + b.toInt() * 100 + (c.toIntOrNull() ?: 0)
    }
}
