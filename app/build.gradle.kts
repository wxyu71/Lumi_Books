import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.api.tasks.WriteProperties
import org.gradle.api.tasks.testing.Test
import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
    id("androidx.baselineprofile")
}

// Opt in without changing release's debuggability, R8 or resource shrinking.
val releaseStartupTrace = providers.gradleProperty("lumiStartupTrace")
    .map { it.toBooleanStrict() }
    .orElse(false)

// Community fork: always compile the OSS source set. Never bundle the private official edition.
val premiumEdition = false
// KSP/Hilt outputs must not survive a switch to a source set with fewer declarations.
// Concurrent verification in this checkout needs separate generated resources and classes.
val buildTag = providers.gradleProperty("lumi.buildTag").orNull
require(buildTag == null || buildTag.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid lumi.buildTag" }
layout.buildDirectory.set(layout.projectDirectory.dir(
    "build/${if (premiumEdition) "official" else "oss"}${buildTag?.let { "/$it" }.orEmpty()}"
))

android {
    namespace = "com.huangder.lumibooks"
    ndkVersion = "28.0.13004108"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }

    defaultConfig {
        applicationId = "io.github.wxyu71.lumibooks"
        minSdk = 26
        targetSdk = 37
        versionCode = providers.gradleProperty("lumi.communityVersionCode").get().toInt()
        versionName = providers.gradleProperty("lumi.communityVersionName").get()

        buildConfigField("boolean", "DIAGNOSTIC_BUILD", "false")
        buildConfigField("boolean", "STARTUP_TRACE_ENABLED", "false")
        buildConfigField("boolean", "PREMIUM_EDITION", premiumEdition.toString())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            buildConfigField("boolean", "STARTUP_TRACE_ENABLED", releaseStartupTrace.get().toString())
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("diagnostic") {
            initWith(getByName("release"))
            signingConfig = null
            versionNameSuffix = "-diagnostic"
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "DIAGNOSTIC_BUILD", "true")
            buildConfigField("boolean", "STARTUP_TRACE_ENABLED", "true")
        }
        create("benchmark") {
            initWith(getByName("release"))
            buildConfigField("boolean", "STARTUP_TRACE_ENABLED", "false")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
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
    sourceSets {
        getByName("main") {
            java.srcDir(if (premiumEdition) "src/premium/java" else "src/oss/java")
            assets.srcDir("../third_party/libmobi/licenses")
            if (premiumEdition) {
                res.srcDir("src/premium/res")
                assets.srcDir("src/premium/assets")
            } else {
                // Keep Community-only UI resources and policy assets in the same
                // source-set boundary as the OSS implementation.
                res.srcDir("src/oss/res")
                assets.srcDir("src/oss/assets")
            }
        }
        getByName("debug") {
            if (premiumEdition) {
                java.srcDir("src/premium/debug/java")
                res.srcDir("src/premium/debug/res")
            }
        }
        // Only the debug build type includes the development controls.
        listOf("release", "benchmark", "diagnostic").forEach { buildType ->
            getByName(buildType) {
                java.srcDir("src/nonDebug/java")
                if (premiumEdition) java.srcDir("src/premium/nonDebug/java")
            }
        }
        getByName("testDebug") {
            if (premiumEdition) java.srcDir("src/premium/debug/test")
        }
        getByName("test") {
            java.srcDir(if (premiumEdition) "src/premium/test" else "src/oss/test")
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // pdfbox-android 捆绑的 BouncyCastle PQC 参数文件为死资源（全项目无 import），省 ~4MB
            excludes += "org/bouncycastle/**"
        }
    }
    // Delegate error severity to Android Lint itself, not a bespoke XML parser.
    lint {
        abortOnError = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                if (System.getenv("CI") == "true") {
                    // Mainline checks cover Android 13+, older SDK assertions
                    // run unchanged in the scheduled legacy JVM lane.
                    if (System.getenv("LUMI_ROBOLECTRIC_LEGACY") != "1") {
                        it.systemProperty("robolectric.enabledSdks", "33,35,36")
                    }
                    // Resolve SDKs with Gradle, then point Robolectric at the exact cached
                    // artifacts through its standard dependency-properties mechanism.
                    it.systemProperty(
                        "robolectric-deps.properties",
                        layout.buildDirectory.file("robolectric-deps.properties").get().asFile.absolutePath
                    )
                }
                // Optional host JNI build for real Kindle reconstruction tests, never packaged.
                System.getenv("LUMI_KINDLE_NATIVE_DIR")?.let { nativeDirectory ->
                    it.systemProperty("java.library.path", nativeDirectory)
                }
            }
            // 本地单测跑在 JVM 上，解析层里的 android.util.Log 没有实现；
            // 允许框架方法返回默认值，避免 "Method ... not mocked" 直接把用例打挂。
            isReturnDefaultValues = true
        }
    }
}

// CI-only import of AGP's APK directory and output-metadata.json.
// Preserve native AGP/UTP test execution and reporting.
abstract class ImportCiApks : DefaultTask() {
    @get:InputDirectory
    abstract val sourceDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun importApks() {
        val source = sourceDirectory.get().asFile
        require(source.resolve("output-metadata.json").isFile)
        require(source.listFiles().orEmpty().any { it.isFile && it.extension == "apk" })
        val output = outputDirectory.get().asFile
        check(output.deleteRecursively())
        check(source.copyRecursively(output, overwrite = true))
    }
}

val ciPrebuiltApks = providers.environmentVariable("LUMI_CI_PREBUILT_APKS").orNull
require(ciPrebuiltApks == null || System.getenv("CI") == "true") {
    "Prebuilt APK import is only supported by the verified CI device lane"
}
androidComponents {
    onVariants { variant ->
        if (premiumEdition) variant.sources.manifests.addStaticManifestFile("src/premium/AndroidManifest.xml")
        if (ciPrebuiltApks != null && variant.name == "debug") {
            val test = checkNotNull(variant.androidTest)
            val appApks = tasks.register<ImportCiApks>("importCiDebugApks") {
                sourceDirectory.set(file("$ciPrebuiltApks/app"))
            }
            val testApks = tasks.register<ImportCiApks>("importCiDebugAndroidTestApks") {
                sourceDirectory.set(file("$ciPrebuiltApks/test"))
            }
            variant.artifacts.use(appApks).wiredWith(ImportCiApks::outputDirectory)
                .toCreate(SingleArtifact.APK)
            test.artifacts.use(testApks).wiredWith(ImportCiApks::outputDirectory)
                .toCreate(SingleArtifact.APK)
        }
    }
}

// Fail rather than silently reverting to another compilation on an AGP upgrade.
if (ciPrebuiltApks != null) {
    gradle.taskGraph.whenReady {
        val redundant = listOf("packageDebug", "packageDebugAndroidTest",
            "compileDebugKotlin", "compileDebugAndroidTestKotlin",
            "compileDebugJavaWithJavac", "compileDebugAndroidTestJavaWithJavac")
        check(redundant.none { hasTask(":app:$it") }) {
            "Prebuilt device APK lane unexpectedly scheduled compilation/packaging"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":third_party:subsampling-scale-image-view"))

    // Core Android
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    // Compose
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Vendored subset of Fluent UI System Icons containing only vectors used by AppIcons.
    implementation(files("libs/fluentui-system-icons-used.jar"))
    implementation("dev.chrisbanes.haze:haze:1.1.1")
    implementation(project(":third_party:backdrop"))
    implementation("io.github.kyant0:shapes:1.2.0")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.8.9")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.58")
    ksp("com.google.dagger:hilt-android-compiler:2.58")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")

    // Room
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    // Faithful, sandboxed EPUB HTML/CSS rendering
    implementation("androidx.webkit:webkit:1.16.0")
    implementation("org.jsoup:jsoup:1.22.2")
    implementation(project(path = ":third_party:word-converters", configuration = "shadow"))

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Linear-time regular expressions for local highlight rules.
    implementation("com.google.re2j:re2j:1.8")

    // PDF text extraction and persistent background conversion
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.hilt:hilt-work:1.2.0")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    // MinerU Markdown results -> safe local EPUB
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.24.0")
    implementation("org.commonmark:commonmark-ext-task-list-items:0.24.0")
    implementation("org.commonmark:commonmark-ext-autolink:0.24.0")
    implementation("org.commonmark:commonmark-ext-footnotes:0.24.0")
    implementation("org.commonmark:commonmark-ext-yaml-front-matter:0.24.0")
    implementation("io.noties.markwon:core:4.6.2") {
        exclude(group = "com.atlassian.commonmark")
    }
    implementation("io.noties:prism4j:2.0.0") {
        // Prism4j 2.0.0 still publishes the Java 5 annotations jar, which
        // duplicates the modern annotations artifact already used by AndroidX.
        exclude(group = "org.jetbrains", module = "annotations-java5")
    }
    implementation("ru.noties:jlatexmath-android:0.2.0")
    // Direct dependency: MinerU signed-URL uploads use OkHttp's streaming request body.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coil (Image Loading)
    implementation("io.coil-kt:coil:2.7.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")

    // SVG rasterisation for reader-layout images (coil-svg already pulls this in at runtime;
    // declared explicitly so the reader can rasterise SVG illustrations itself).
    implementation("com.caverock:androidsvg-aar:1.4")

    // Image dominant color extraction
    implementation("androidx.palette:palette-ktx:1.0.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.room:room-testing:2.8.4")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    baselineProfile(project(":benchmark"))
}


// Prefetch exactly the SDKs for each CI lane using Gradle's existing
// repositories and cache. Historical @Config(sdk) tests remain in the
// weekly compatibility lane, not in the Android 13+ PR gate.
val modernRobolectricSdks = listOf(
    "13-robolectric-9030017-i7",       // API 33
    "15-robolectric-13954326-i7",      // API 35
    "16-robolectric-13921718-i7"       // API 36
)
val legacyRobolectricSdks = listOf(
    "8.0.0_r4-robolectric-r1-i7",      // API 26
    "9-robolectric-4913185-2-i7",     // API 28
    "10-robolectric-5803371-i7",      // API 29
    "11-robolectric-6757853-i7",      // API 30
    "12-robolectric-7732740-i7",      // API 31
    "12.1-robolectric-8229987-i7",    // API 32
    "14-robolectric-10818077-i7"      // API 34
)
val robolectricSdkVersions = if (System.getenv("LUMI_ROBOLECTRIC_LEGACY") == "1") {
    modernRobolectricSdks + legacyRobolectricSdks
} else {
    modernRobolectricSdks
}
val robolectricSdkDownload = tasks.register<WriteProperties>("robolectricSdkDownload") {
    group = "Dependencies"
    description = "Resolve Robolectric SDKs with Gradle and write their cached paths"
    destinationFile = layout.buildDirectory.file("robolectric-deps.properties")
}

// Keep one Gradle configuration per SDK so version conflict resolution cannot discard
// historical runtimes. This follows Robolectric's dependency-properties contract and
// the pattern used by AnkiDroid for Robolectric 4.16.x.
robolectricSdkVersions.forEachIndexed { index, version ->
    val config = configurations.create("robolectricSdkJar$index") {
        isCanBeResolved = true
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(config.name, "org.robolectric:android-all-instrumented:$version")
    robolectricSdkDownload.configure {
        inputs.files(config).withPropertyName(version)
        property(
            "org.robolectric:android-all-instrumented:$version",
            config.elements.map { elements -> elements.single().asFile.absolutePath }
        )
    }
}

// CI uses the normal Android Gradle Plugin unit-test task. Keep the execution
// model conventional: Robolectric SDK selection is the only CI-specific input;
// Gradle/JUnit remain authoritative for discovery, failures and reports.
tasks.withType<Test>().configureEach {
    if (System.getenv("CI") == "true") dependsOn(robolectricSdkDownload)
    if (name == "testDebugUnitTest" && System.getenv("CI") == "true") {
        // Gradle dynamically schedules all discovered classes; no fixed filters.
        // The standard PR runner pilots two bounded workers; legacy defaults to one.
        maxParallelForks = (System.getenv("LUMI_JVM_PARALLEL_FORKS") ?: "1").toInt()
            .also { require(it in 1..2) }
        // A bounded worker lifetime prevents one test's static state leaking indefinitely.
        forkEvery = 100
        maxHeapSize = "1536m"
        testLogging {
            events("started", "passed", "skipped", "failed")
            showStandardStreams = false
        }
    }
}
