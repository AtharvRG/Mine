// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Live tests call a real provider over the network. They are excluded from the default
// device-test task so that `connectedDebugAndroidTest` is hermetic and can be green offline.
// Run them explicitly with:
//   ./gradlew :app:connectedDebugAndroidTest -PliveTests
// Credentials come from local.properties (git-ignored), never from source.
val localProps = Properties().also { props ->
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { stream -> props.load(stream) }
}
val liveKeyOverride: String = providers.gradleProperty("liveKeyProp").orNull?.trim().orEmpty()
val liveModelOverride: String = providers.gradleProperty("liveModelProp").orNull?.trim().orEmpty()
val liveApiKey: String = sequenceOf(liveKeyOverride, "API_KEY", "key1", "key2", "key3", "key4", "key5", "key6")
    .filter { it.isNotEmpty() }
    .mapNotNull { localProps.getProperty(it)?.trim()?.takeIf { v -> v.isNotEmpty() } }
    .firstOrNull()
    .orEmpty()
val liveEndpoint: String = localProps.getProperty("Endpoint")?.trim()?.takeIf { it.isNotEmpty() }
    ?: "https://api.mistral.ai/v1/chat/completions"
val liveModel: String = sequenceOf(liveModelOverride, "Model", "model2", "model3", "model1", "model4", "model5")
    .filter { it.isNotEmpty() }
    .mapNotNull { localProps.getProperty(it)?.trim()?.takeIf { v -> v.isNotEmpty() } }
    .firstOrNull()
    ?: "mistral-small-latest"

val onnxRuntimeVersion = "1.27.0"

fun elfHash(name: String): Int {
    var h = 0L
    for (b in name.toByteArray(Charsets.US_ASCII)) {
        h = ((h shl 4) + (b.toInt() and 0xff)) and 0xffffffffL
        val g = h and 0xf0000000L
        if (g != 0L) h = h xor (g ushr 24)
        h = h and g.inv()
    }
    return h.toInt()
}

fun alignOrtVerneedInElf(bytes: ByteArray, targetVer: String): ByteArray {
    if (bytes.size < 64 || bytes[0] != 0x7f.toByte() || bytes[1] != 'E'.code.toByte() ||
        bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte() || bytes[5] != 1.toByte()
    ) return bytes
    val is64 = when (bytes[4].toInt()) { 2 -> true; 1 -> false; else -> return bytes }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val shOff = if (is64) buf.getLong(40).toInt() else buf.getInt(32)
    val shEntSize = buf.getShort(if (is64) 58 else 46).toInt() and 0xffff
    val shNum = buf.getShort(if (is64) 60 else 48).toInt() and 0xffff
    val shStrNdx = buf.getShort(if (is64) 62 else 50).toInt() and 0xffff
    if (shStrNdx >= shNum || shOff <= 0) return bytes

    fun secOff(i: Int): Int {
        val b = shOff + i * shEntSize
        return if (is64) buf.getLong(b + 24).toInt() else buf.getInt(b + 16)
    }
    fun secSize(i: Int): Int {
        val b = shOff + i * shEntSize
        return if (is64) buf.getLong(b + 32).toInt() else buf.getInt(b + 20)
    }
    fun cstr(base: Int, off: Int): String {
        var end = base + off
        while (end < bytes.size && bytes[end] != 0.toByte()) end++
        return String(bytes, base + off, end - (base + off), Charsets.US_ASCII)
    }

    val shStrBase = secOff(shStrNdx)
    var dynStrBase = -1
    var verNeedBase = -1
    var verNeedSize = -1
    for (i in 0 until shNum) {
        val nameOff = buf.getInt(shOff + i * shEntSize)
        when (cstr(shStrBase, nameOff)) {
            ".dynstr" -> dynStrBase = secOff(i)
            ".gnu.version_r" -> {
                verNeedBase = secOff(i)
                verNeedSize = secSize(i)
            }
        }
    }
    if (dynStrBase < 0 || verNeedBase < 0 || verNeedSize <= 0) return bytes

    val targetBytes = targetVer.toByteArray(Charsets.US_ASCII)
    val targetHash = elfHash(targetVer)
    var p = verNeedBase
    val end = verNeedBase + verNeedSize
    while (p + 16 <= end) {
        val vnCnt = buf.getShort(p + 2).toInt() and 0xffff
        val vnFileOff = buf.getInt(p + 4)
        val vnAux = buf.getInt(p + 8)
        val vnNext = buf.getInt(p + 12)
        if (cstr(dynStrBase, vnFileOff) == "libonnxruntime.so") {
            var ap = p + vnAux
            for (k in 0 until vnCnt) {
                val vnaNameOff = buf.getInt(ap + 8)
                val vnaNext = buf.getInt(ap + 12)
                val curVer = cstr(dynStrBase, vnaNameOff)
                if (curVer.startsWith("VERS_") && curVer != targetVer) {
                    require(curVer.length == targetBytes.size) {
                        "Cannot align ORT symbol version $curVer -> $targetVer: byte length differs"
                    }
                    System.arraycopy(targetBytes, 0, bytes, dynStrBase + vnaNameOff, targetBytes.size)
                    buf.putInt(ap, targetHash)
                }
                if (vnaNext == 0) break
                ap += vnaNext
            }
        }
        if (vnNext == 0) break
        p += vnNext
    }
    return bytes
}

// One ONNX Runtime for the whole app. sherpa-onnx's AAR and onnxruntime-android both ship
// libonnxruntime.so, and sherpa's native libs link against OrtGetApiBase@VERS_1.28.2 while
// onnxruntime-android 1.27.0 exports VERS_1.27.0 (supporting C API versions [1, 27], covering
// sherpa's requested ORT_API_VERSION=26). Strip sherpa's bundled libonnxruntime.so (which lacks
// XNNPACK) and rewrite sherpa's .gnu.version_r VERS_* dependency to match onnxruntime-android.
val sherpaAar: File = run {
    val source = file("libs/sherpa-onnx-2.0.1.aar")
    val keepOwn = (project.findProperty("sherpaOwnOrt") as String?)?.toBoolean() == true
    if (keepOwn || !source.exists()) return@run source
    val targetSymVer = "VERS_$onnxRuntimeVersion"
    // Bump "-v1" if alignOrtVerneedInElf changes so active Windows daemons never hold locks on a rewritten AAR.
    val out = layout.buildDirectory.file("sherpa/sherpa-onnx-2.0.1-shared-ort-$onnxRuntimeVersion-v1.aar").get().asFile
    if (!out.exists() || out.lastModified() < source.lastModified()) {
        out.parentFile.mkdirs()
        val tmp = File(out.parentFile, out.name + ".tmp")
        ZipInputStream(source.inputStream().buffered()).use { zin ->
            ZipOutputStream(tmp.outputStream().buffered()).use { zout ->
                while (true) {
                    val entry = zin.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.endsWith("/libonnxruntime.so")) continue
                    zout.putNextEntry(ZipEntry(entry.name))
                    if (!entry.isDirectory) {
                        if (entry.name.endsWith(".so")) {
                            zout.write(alignOrtVerneedInElf(zin.readBytes(), targetSymVer))
                        } else {
                            zin.copyTo(zout)
                        }
                    }
                    zout.closeEntry()
                }
            }
        }
        Files.move(
            tmp.toPath(),
            out.toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
    }
    out
}

android {
    namespace = "com.anchor.mine"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.anchor.mine"
        minSdk = 34
        targetSdk = 35
        versionCode = 10000 // per D-084: MAJOR*10000 + MINOR*100 + PATCH
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testProguardFile("proguard-rules.pro")

        if (!project.hasProperty("liveTests")) {
            testInstrumentationRunnerArguments["notAnnotation"] = "com.anchor.mine.smoke.LiveTest"
        }

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            val path = localProps.getProperty("RELEASE_STORE_FILE")
            if (path != null && file(path).exists()) {
                storeFile = file(path)
                storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
                    ?: error("RELEASE_STORE_PASSWORD must be set in local.properties")
                keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
                    ?: error("RELEASE_KEY_ALIAS must be set in local.properties")
                keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
                    ?: error("RELEASE_KEY_PASSWORD must be set in local.properties")
            } else {
                // No keystore configured — release build will fail at validateSigningRelease.
                // Generate a new keystore outside the repo and configure local.properties.
            }
        }
    }

    buildTypes {
        // H1: LIVE_* credentials exist in DEBUG ONLY. Declaring them in defaultConfig put the
        // key in every variant's BuildConfig, including release. R8 happened to strip the
        // unreferenced field from the minified APK, but that is an accident of minification:
        // any release-reachable reference to BuildConfig.LIVE_API_KEY would have shipped the
        // key in cleartext (proven by experiment, see docs/agent/work/). The only reader is
        // LiveSmoke15Test, which is androidTest-scoped and runs against the debug variant.
        debug {
            buildConfigField("String", "LIVE_API_KEY", "\"${liveApiKey.replace("\"", "\\\"")}\"")
            buildConfigField("String", "LIVE_ENDPOINT", "\"${liveEndpoint.replace("\"", "\\\"")}\"")
            buildConfigField("String", "LIVE_MODEL", "\"${liveModel.replace("\"", "\\\"")}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val relConfig = signingConfigs.getByName("release")
            signingConfig = relConfig
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            pickFirsts += listOf("com/k2fsa/sherpa/onnx/BuildConfig.class")
        }
        jniLibs {
            // Kept as a safety net for -PsherpaOwnOrt=true; by default only one copy exists.
            pickFirsts += listOf("**/libonnxruntime.so")
        }
    }
}

// D-123: `connectedDebugAndroidTest`'s own exit code is not trustworthy on AGP 9.4.0 / UTP 32.4.0
// (it reports failure for green runs and sometimes writes no exit-code file at all; see
// docs/agent/work/connected-red-build-rootcause.md). This task reads UTP's result artifacts
// instead and is the authoritative gate. It is NOT wired into `check`: a red connected run would
// then fail every offline build, and the AGP task still aborts the run before this one executes.
// Run it after any device test:
//   ./gradlew :app:connectedDebugAndroidTestVerify
//   ./gradlew :app:connectedDebugAndroidTest :app:connectedDebugAndroidTestVerify --continue
val connectedResultsDir = layout.buildDirectory.dir("outputs/androidTest-results/connected/debug")
val connectedGateReport = layout.buildDirectory.file("reports/connected-gate/gate.json")

tasks.register("connectedDebugAndroidTestVerify") {
    group = "verification"
    description = "D-123: fail on real connected-test failures, reading UTP's XML/proto instead of its exit code."
    val resultsDir = connectedResultsDir
    val reportFile = connectedGateReport
    val gateScript = rootProject.layout.projectDirectory.file("gradle/connected-results-gate.py")
    // Resolved at configuration time so the task body captures no project/script references
    // (the configuration cache rejects those).
    val python = pythonExecutable()
    // The results directory is this task's INPUT. Without it Gradle sees a task with no inputs
    // and a single output file, so it is UP-TO-DATE forever after the first run: a later run
    // that leaves a failing TEST-*.xml on disk still reports the stale PASS (observed
    // 2026-11-07: UP-TO-DATE / BUILD SUCCESSFUL / exit 0 while the same script run by hand on
    // the same directory reported FAIL - 5 test(s), 1 failed). Declaring the input makes any
    // change to the results re-run the gate.
    inputs.dir(resultsDir).withPropertyName("connectedResults")
    outputs.file(reportFile)
    // G1 added inputs.dir(); the results are written by the connected task, so Gradle now requires
    // an explicit ordering. mustRunAfter (not dependsOn) keeps the documented `--continue` form
    // working: a red connected run must still let this gate read and report its results.
    mustRunAfter("connectedDebugAndroidTest")
    doLast {
        val dir = resultsDir.get().asFile
        val report = reportFile.get().asFile
        val script = gateScript.asFile
        if (!script.exists()) throw GradleException("D-123 gate script missing: $script")
        val command = listOf(python, script.absolutePath, dir.absolutePath, report.absolutePath)
        // ProcessBuilder, not providers.exec: an exec inside the action would capture the build
        // script and the configuration cache rejects that. The child's output is echoed to the
        // build log so the verdict is visible, not just the exit code.
        val exit = try {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            process.inputStream.bufferedReader().use { reader ->
                reader.forEachLine { line -> logger.lifecycle(line) }
            }
            process.waitFor()
        } catch (e: Exception) {
            throw GradleException("D-123 gate could not run ${command.joinToString(" ")}: ${e.message}", e)
        }
        if (exit != 0) {
            val detail = if (report.exists()) report.readText() else "(no report written)"
            throw GradleException("Connected-test gate FAILED (exit $exit). Report: $report\n$detail")
        }
    }
}

// G2: the gate's failure-message path, pinned by fixtures. The gate is the only artifact a reader
// has after a red device run, so "FAILED <name>" with no assertion text made every failure
// undiagnosable. These fixtures build XML/proto result dirs and assert the message reaches both
// stdout and gate.json on the xml route, the proto route (D-123 fallback) and the empty-body case.
// Wired into `check` because a gate nobody tests is how the message got dropped in the first place.
tasks.register<Exec>("connectedGateFixtures") {
    group = "verification"
    description = "G2: assert connected-test failure messages survive into the gate's output."
    val fixtures = rootProject.layout.projectDirectory.file("gradle/test_connected_results_gate.py")
    commandLine(pythonExecutable(), fixtures.asFile.absolutePath)
}

tasks.named("check") { dependsOn("connectedGateFixtures") }

// Picks an interpreter that exists; CI images and Windows both differ. Fails loudly rather than
// silently skipping the gate, because a gate that cannot run must not look green.
fun pythonExecutable(): String {
    val candidates = if (org.gradle.internal.os.OperatingSystem.current().isWindows) {
        listOf("python", "py", "python3")
    } else {
        listOf("python3", "python")
    }
    for (candidate in candidates) {
        val probe = providers.exec {
            commandLine(candidate, "-c", "import sys")
            isIgnoreExitValue = true
        }
        if (probe.result.get().exitValue == 0) return candidate
    }
    throw GradleException("D-123 gate needs Python 3 on PATH (tried ${candidates.joinToString()})")
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation(libs.phosphor.icon)
    // Companion UI: ViewModel-backed store and lifecycle-aware state collection.
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Modern SQLCipher + AndroidX SQLite
    implementation("net.zetetic:sqlcipher-android:4.19.1")
    implementation("androidx.sqlite:sqlite:2.4.0")

    // Bouncy Castle for Argon2id Export Encryption
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // Sherpa-ONNX for Offline Speech (VAD + Zipformer STT + Kokoro TTS). Used with its own copy of
    // libonnxruntime.so removed (see sherpaAar below) so ONNX Runtime Java's copy serves both.
    implementation(files(sherpaAar))

    // LiteRT-LM for On-Device Chat LLMs (Gemma 3 / Qwen / Phi / DeepSeek)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    // OkHttp: HTTP/2 for NVIDIA NIM Whisper (gRPC framed by hand, see RivaAsrProto) and for
    // resumable model downloads. Requested feature; one stable dependency instead of grpc-java +
    // protobuf + codegen. 4.12.0 is the final 4.x release.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // ONNX Runtime for downloadable sentence-embedding models (IBM Granite R2, MiniLM, BGE).
    // This copy of libonnxruntime.so is the only one in the APK (see sherpaAar above). HUMAN-GATED:
    // verify on device that voice (sherpa) and embeddings (ORT Java) both load.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:$onnxRuntimeVersion")

    // Jsoup for Safe Web Search HTML Sanitization & Reader Mode
    implementation("org.jsoup:jsoup:1.18.3")

    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("junit:junit:4.13.2") // THIS FIXES THE JUNIT ERRORS
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.tracing:tracing:1.2.0")
    // O-2: ProviderScreen's field state is UI-local, so only a Compose test can prove a save
    // does not concatenate onto the previous value.
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
