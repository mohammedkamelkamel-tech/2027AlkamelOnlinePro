import java.time.Duration
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

base {
    archivesName.set("Alkamel-Online-Pro")
}

android {
    namespace = "ye.alkamel.cardsender"
    compileSdk = 35

    val baseVersionCode = 100
    val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    val resolvedVersionCode = System.getenv("APP_VERSION_CODE")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        ?: ciRunNumber?.let { baseVersionCode + it }
        ?: baseVersionCode
    val resolvedVersionName = System.getenv("APP_VERSION_NAME")?.trim()?.takeIf { it.isNotBlank() }
        ?: if (ciRunNumber != null) "1.0.$ciRunNumber" else "1.0.0"

    defaultConfig {
        applicationId = "ye.alkamel.sales"
        minSdk = 24
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
        resourceConfigurations += listOf("ar")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    fun readSigningEnv(primary: String, legacy: String): String? =
        System.getenv(primary)?.trim('\r', '\n')?.takeIf { it.isNotBlank() }
            ?: System.getenv(legacy)?.trim('\r', '\n')?.takeIf { it.isNotBlank() }

    val releaseKeystorePath = readSigningEnv("SIGNING_KEY_PATH", "ALKAMEL_SALES_KEYSTORE_PATH")?.trim()
    val releaseStorePassword = readSigningEnv("KEY_STORE_PASSWORD", "ALKAMEL_SALES_STORE_PASSWORD")
    val releaseKeyAlias = readSigningEnv("KEY_ALIAS", "ALKAMEL_SALES_KEY_ALIAS")?.trim()
    val releaseKeyPassword = readSigningEnv("KEY_PASSWORD", "ALKAMEL_SALES_KEY_PASSWORD")
    val releaseKeystoreFile = releaseKeystorePath?.let { file(it) }?.takeIf { it.isFile && it.length() > 0L }
    val hasReleaseSigningConfig = releaseKeystoreFile != null &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()
    val requireReleaseSigning = System.getenv("REQUIRE_RELEASE_SIGNING").equals("true", ignoreCase = true) ||
        System.getenv("GITHUB_ACTIONS").equals("true", ignoreCase = true)

    signingConfigs {
        create("release") {
            if (hasReleaseSigningConfig) {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        getByName("release") {
            // NEVER fall back to debug signing for release builds; release APKs must use the permanent release keystore.
            signingConfig = if (hasReleaseSigningConfig) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    gradle.taskGraph.whenReady {
        val runningReleasePackage = allTasks.any { task ->
            task.path.startsWith(":app:") &&
                task.name.contains("Release", ignoreCase = true) &&
                (task.name.startsWith("assemble") || task.name.startsWith("package") || task.name.startsWith("bundle"))
        }
        if (runningReleasePackage && requireReleaseSigning && !hasReleaseSigningConfig) {
            val missing = buildList {
                if (releaseKeystorePath.isNullOrBlank()) add("SIGNING_KEY_PATH")
                else if (releaseKeystoreFile == null) add("SIGNING_KEY_PATH (file not found or empty: $releaseKeystorePath)")
                if (releaseStorePassword.isNullOrBlank()) add("KEY_STORE_PASSWORD")
                if (releaseKeyAlias.isNullOrBlank()) add("KEY_ALIAS")
                if (releaseKeyPassword.isNullOrBlank()) add("KEY_PASSWORD")
            }
            throw GradleException(
                "Permanent release signing configuration is required and must never fall back to debug signing. " +
                    "Missing or invalid: ${missing.joinToString(", ")}. " +
                    "Configure GitHub Secrets: SIGNING_KEY (Base64), KEY_ALIAS, KEY_STORE_PASSWORD, and KEY_PASSWORD."
            )
        }
    }

    androidResources {
        // Exclude unused CJK (Chinese/Japanese/Korean) PDFBox CMap assets (~1.1 MB)
        // while keeping Identity-H/V, glyphlist, BidiMirroring, AFM metrics, and LiberationSans
        // intact for Arabic, Latin, and numeric card PDF import.
        ignoreAssetsPattern =
            "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:" +
            "UniCNS*:UniGB*:UniJIS*:UniKS*:Adobe-CNS*:Adobe-GB*:Adobe-Japan*:Adobe-Korea*:" +
            "B5*:CNS*:ETen*:EUC*:GB*:HK*:KSC*:90ms*:90pv*:Add-RKSJ*:Ext-RKSJ*:RKSJ*:WP-Symbol*"
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.version",
                "/META-INF/CHANGES",
                "/META-INF/README.md",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                // App uses only Ed25519 from BouncyCastle; exclude unused PQC (~4 MB) & X509 resource bundles.
                "org/bouncycastle/pqc/**",
                "org/bouncycastle/x509/**"
            )
        }
    }

    val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            val dirPath = robolectricDepsDir.get().asFile.absolutePath
            it.dependsOn("prepareRobolectricDependencies")
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", dirPath)
            it.systemProperty("robolectric.enabledSdks", "35")
            it.maxHeapSize = "2048m"
        }
    }
}

val robolectricDeps by configurations.creating {
    isTransitive = false
}

val robolectricDepsDirProvider = layout.buildDirectory.dir("robolectric-deps")
val robolectricSdkJarName = "android-all-instrumented-15-robolectric-12650502-i7.jar"

fun isValidJarFile(file: File): Boolean {
    if (!file.isFile || file.length() < 1_000_000L) return false
    return try {
        ZipFile(file).use { it.size() > 0 }
    } catch (_: Exception) {
        false
    }
}

val prepareRobolectricDependencies = tasks.register("prepareRobolectricDependencies") {
    outputs.upToDateWhen {
        val dir = robolectricDepsDirProvider.get().asFile
        isValidJarFile(File(dir, robolectricSdkJarName))
    }
    doLast {
        val dir = robolectricDepsDirProvider.get().asFile
        dir.mkdirs()
        val expectedJar = File(dir, robolectricSdkJarName)
        if (isValidJarFile(expectedJar)) {
            logger.lifecycle("Robolectric SDK 35 already cached at ${expectedJar.absolutePath} — skipping download.")
            return@doLast
        }
        if (expectedJar.exists()) {
            expectedJar.delete()
        }
        val resolvedFiles = robolectricDeps.resolve()
        resolvedFiles.forEach { src ->
            val target = File(dir, src.name)
            val tmp = File(dir, "${src.name}.tmp")
            src.copyTo(tmp, overwrite = true)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        if (!isValidJarFile(expectedJar)) {
            expectedJar.delete()
            throw GradleException(
                "Missing or corrupted pre-fetched Robolectric SDK jar at ${expectedJar.absolutePath}. " +
                    "Cannot run offline Robolectric tests."
            )
        }
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricDependencies)
    timeout.set(Duration.ofMinutes(8))
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDepsDirProvider.get().asFile.absolutePath)
    systemProperty("robolectric.enabledSdks", "35")
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT
        showStandardStreams = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Core v1.21.0 preserved business dependencies
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.72")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1") {
        // Hard-block MavenArtifactFetcher / HttpURLConnection network downloads during unit tests
        exclude(group = "org.robolectric", module = "plugins-maven-dependency-resolver")
    }
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    robolectricDeps("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}