// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.update

import com.anchor.core.storage.Storage
import com.anchor.mine.BuildConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class UpdateManagerLogicTest {

    private fun fakeSettingsStorage(initial: Map<String, String> = emptyMap()): Pair<Storage, MutableMap<String, String>> {
        val map = initial.toMutableMap()
        val proxy = Proxy.newProxyInstance(
            Storage::class.java.classLoader,
            arrayOf(Storage::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getSetting" -> map[args!![0] as String]
                "saveSetting" -> {
                    map[args!![0] as String] = args[1] as String
                    Unit
                }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    List::class.java -> emptyList<Any?>()
                    Map::class.java -> emptyMap<Any?, Any?>()
                    Set::class.java -> emptySet<Any?>()
                    else -> null
                }
            }
        } as Storage
        return proxy to map
    }

    @Test
    fun parseReleasesJson_filtersDraftsAndPrereleasesIncludingSemverTags() {
        val json = """
            [
              {
                "tag_name": "v2.1.0-beta.1",
                "draft": false,
                "prerelease": false,
                "body": "Beta should be skipped",
                "assets": [{"name": "mine.apk", "browser_download_url": "https://example.com/beta.apk", "size": 100}]
              },
              {
                "tag_name": "v2.0.9",
                "draft": false,
                "prerelease": true,
                "body": "Flagged prerelease should be skipped",
                "assets": [{"name": "mine.apk", "browser_download_url": "https://example.com/pre.apk", "size": 100}]
              },
              {
                "tag_name": "v2.0.5",
                "draft": true,
                "prerelease": false,
                "body": "Draft should be skipped",
                "assets": [{"name": "mine.apk", "browser_download_url": "https://example.com/draft.apk", "size": 100}]
              },
              {
                "tag_name": "v1.4.0",
                "draft": false,
                "prerelease": false,
                "body": "Stable release 1.4.0",
                "assets": [{"name": "mine-release.apk", "browser_download_url": "https://example.com/140.apk", "size": 12345}]
              },
              {
                "tag_name": "v1.5.0",
                "draft": false,
                "prerelease": false,
                "body": "Stable release 1.5.0",
                "assets": [{"name": "mine-release.apk", "browser_download_url": "https://example.com/150.apk", "size": 23456}]
              }
            ]
        """.trimIndent()

        val releases = UpdateManager.parseReleasesJson(json)
        assertEquals(listOf(10500, 10400), releases.map { it.versionCode })
        assertEquals("1.5.0", releases[0].versionName)
        assertEquals("https://example.com/150.apk", releases[0].apkUrl)
    }

    @Test
    fun resolveHttpsRedirect_permitsRelativeHttpsAndRejectsHttpDowngrade() {
        val redirected = UpdateManager.resolveHttpsRedirect(
            "https://github.com/AtharvRG/mine/releases/latest",
            "/AtharvRG/mine/releases/tag/v1.5.0",
        )
        assertEquals("https://github.com/AtharvRG/mine/releases/tag/v1.5.0", redirected)

        var rejected = false
        try {
            UpdateManager.resolveHttpsRedirect(
                "https://github.com/AtharvRG/mine/releases/latest",
                "http://insecure.example.com/mine.apk",
            )
        } catch (_: SecurityException) {
            rejected = true
        }
        assertTrue("HTTP downgrade redirect must throw SecurityException", rejected)
    }

    @Test
    fun resolveChangelogForVersion_prefersLocalCacheBeforeNetwork() = runBlocking {
        val cachedNotes = "- Improved XNNPACK inference\n- New changelog modal"
        val (storage, _) = fakeSettingsStorage(
            mapOf(UpdateManager.changelogKey(10500) to cachedNotes)
        )
        val resolved = UpdateManager.resolveChangelogForVersion(storage, versionCode = 10500, versionName = "1.5.0")
        assertEquals(cachedNotes, resolved)
    }

    @Test
    fun appMigrations_setsPostUpdatePopupOnlyWhenVersionBumpsUpward() = runBlocking {
        // Fresh install: records version code, no post-update modal.
        val (freshStorage, freshMap) = fakeSettingsStorage()
        assertFalse(AppMigrations.run(freshStorage))
        assertEquals(BuildConfig.VERSION_CODE.toString(), freshMap["app.version_code"])
        assertNull(freshMap[UpdateManager.KEY_POST_UPDATE_CODE])

        // Upgrade from older version: returns true and arms post-update modal for current code.
        val olderCode = (BuildConfig.VERSION_CODE - 1).coerceAtLeast(1)
        val (upgradeStorage, upgradeMap) = fakeSettingsStorage(
            mapOf("app.version_code" to olderCode.toString())
        )
        assertTrue(AppMigrations.run(upgradeStorage))
        assertEquals(BuildConfig.VERSION_CODE.toString(), upgradeMap["app.version_code"])
        assertEquals(BuildConfig.VERSION_CODE.toString(), upgradeMap[UpdateManager.KEY_POST_UPDATE_CODE])
        assertEquals("1", upgradeMap[UpdateManager.KEY_CHANGELOG_UNSEEN])

        // Re-running on same version: no-op.
        assertFalse(AppMigrations.run(upgradeStorage))
    }
}
