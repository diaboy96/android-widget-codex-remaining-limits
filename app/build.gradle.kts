import java.net.URI
import java.security.MessageDigest
import java.time.Duration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Optional, machine-local configuration. Nothing in this file is committed.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun config(name: String, env: String): String? =
    (findProperty(name) as String?)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = config("codexUsage.release.storeFile", "CODEX_USAGE_RELEASE_STORE_FILE")

// ---------------------------------------------------------------------------------------------
// Official Codex App Server (open source, github.com/openai/codex), pinned and checksum-verified.
// It is downloaded at build time, never committed, and packaged as lib*.so so Android may run it.
// ---------------------------------------------------------------------------------------------
val codexVersion = "0.175.0"
val codexNativeDir = layout.buildDirectory.dir("codex-native")

// ABI -> (release asset, SHA-256). arm64 is always bundled. x86_64 is only for emulator test builds
// (-PcodexUsage.includeX86_64=true) so the APK installs there; note that Android's app seccomp
// filter on x86_64 blocks the poll(2) syscall used by the static binary, so Codex sign-in and sync
// cannot run on x86_64 emulators. Real arm64 phones are unaffected.
val codexAssets = mapOf(
    "arm64-v8a" to ("codex-app-server-aarch64-unknown-linux-musl.tar.gz" to "2ae27d3fbd936b7352471b06db56db12d8835faeabfb7228c548669542e4d9d3"),
    "x86_64" to ("codex-app-server-x86_64-unknown-linux-musl.tar.gz" to "254a2eaf34565c5eb0eabe235a0a190ac5e7e60d177350a2c9deb01ef474bb1b"),
)
val includeX86 = (findProperty("codexUsage.includeX86_64") as String?) == "true"
val codexAbis = if (includeX86) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")

val fetchCodexAppServer by tasks.registering {
    description = "Downloads and verifies the official codex-app-server $codexVersion."
    val version = codexVersion
    val assets = codexAssets.filterKeys { it in codexAbis }
    val root = codexNativeDir.get().asFile
    val downloadDir = layout.buildDirectory.dir("codex-download/$version").get().asFile
    val binaries = assets.mapValues { (_, asset) ->
        val archive = downloadDir.resolve(asset.first)
        project.tarTree(project.resources.gzip(archive)).matching { include("codex-app-server*") }
    }
    inputs.property("abis", codexAbis)
    inputs.property("version", version)
    inputs.property("checksums", assets.mapValues { it.value.second })
    outputs.dir(codexNativeDir)
    doLast {
        fun sha256(f: File): String = MessageDigest.getInstance("SHA-256").let { md ->
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
        root.listFiles()?.filter { it.name !in assets }?.forEach { it.deleteRecursively() }
        for ((abi, spec) in assets) {
            val (asset, expected) = spec
            val archiveFile = downloadDir.resolve(asset)
            if (!archiveFile.isFile || sha256(archiveFile) != expected) {
                archiveFile.parentFile.mkdirs()
                val url = "https://github.com/openai/codex/releases/download/rust-v$version/$asset"
                logger.lifecycle("Downloading $url")
                URI(url).toURL().openStream().use { input -> archiveFile.outputStream().use { input.copyTo(it) } }
            }
            val actual = sha256(archiveFile)
            check(actual == expected) { "Checksum mismatch for $asset: $actual" }
            val out = File(root, "$abi/libcodex_app_server.so")
            out.parentFile.mkdirs()
            val entry = binaries.getValue(abi).singleFile
            entry.copyTo(out, overwrite = true)
            out.setExecutable(true)
        }
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(fetchCodexAppServer)
}

android {
    namespace = "app.codexusage"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.codexusage"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The bundled official Codex App Server is an ARM64 Linux executable.
        ndk { abiFilters += codexAbis }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = config("codexUsage.release.storePassword", "CODEX_USAGE_RELEASE_STORE_PASSWORD")
                keyAlias = config("codexUsage.release.keyAlias", "CODEX_USAGE_RELEASE_KEY_ALIAS")
                keyPassword = config("codexUsage.release.keyPassword", "CODEX_USAGE_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = false
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*", "/META-INF/NOTICE*")
        // Native libraries must be extracted to disk so the App Server binary can be executed.
        jniLibs.useLegacyPackaging = true
    }

    sourceSets["main"].jniLibs.directories += codexNativeDir.get().asFile.path

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "ObsoleteLintCustomCheck")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.glance.appwidget.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

tasks.withType<Test>().configureEach {
    // Guard against a hung test blocking the build indefinitely.
    timeout.set(Duration.ofMinutes(20))
    maxHeapSize = "2g"
}
