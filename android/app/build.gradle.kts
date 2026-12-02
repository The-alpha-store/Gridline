import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// -PdevBuild=true builds arm64-v8a only (about half the Rust compile time); CI passes it.
val devBuild = providers.gradleProperty("devBuild").map { it.toBoolean() }.orElse(false).get()
// -Pabis=arm64-v8a,x86_64 picks the CPU types explicitly. Every extra type adds a whole copy of the engine (the biggest
// part of the app), so a release for phones needs arm64-v8a only; x86_64 is for emulators and some Chromebooks.
val abis = providers.gradleProperty("abis").map { it.split(',').map(String::trim).filter(String::isNotEmpty) }
    .orElse(if (devBuild) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64")).get()

// ---- Release signing ----------------------------------------------------------------------
// Real secrets never live in this file or in git. Locally, copy keystore.properties.example to
// keystore.properties (already in .gitignore) and fill it in; in CI, set the four signing
// env vars instead (e.g. from repo secrets) and write the keystore file out before the build.
// Neither present -> releaseSigning stays null and the release build falls back to the debug
// key, so `assembleRelease` still works locally without any of this set up.
data class ReleaseSigning(val storeFile: File, val storePassword: String, val keyAlias: String, val keyPassword: String)

val keystorePropsFile = rootProject.layout.projectDirectory.file("keystore.properties").asFile
val releaseSigning: ReleaseSigning? = if (keystorePropsFile.exists()) {
    val props = Properties().apply { keystorePropsFile.inputStream().use { load(it) } }
    fun need(k: String): String = props.getProperty(k) ?: throw GradleException("keystore.properties is missing \"$k\"")
    val storeFilePath: String = need("storeFile")
    ReleaseSigning(rootProject.layout.projectDirectory.file(storeFilePath).asFile, need("storePassword"), need("keyAlias"), need("keyPassword"))
} else {
    val storeFilePath = System.getenv("KEYSTORE_FILE")
    val storePassword = System.getenv("KEYSTORE_PASSWORD")
    val keyAlias = System.getenv("KEY_ALIAS")
    val keyPassword = System.getenv("KEY_PASSWORD")
    if (storeFilePath != null && storePassword != null && keyAlias != null && keyPassword != null) {
        ReleaseSigning(File(storeFilePath), storePassword, keyAlias, keyPassword)
    } else {
        null
    }
}
if (releaseSigning == null) {
    logger.lifecycle("No release signing configured (no keystore.properties and no signing env vars) — release builds will be signed with the debug key.")
}

android {
    namespace = "com.willkez.sheets"
    compileSdk = 35
    ndkVersion = "27.2.12479018" // keep in sync with NDK_VERSION in .github/workflows/android.yml
    defaultConfig {
        applicationId = "com.willkez.sheets"
        minSdk = 26
        targetSdk = 35
        // CI passes -PversionName (from the tag) and -PversionCode (the run number); a local build keeps these.
        versionCode = providers.gradleProperty("versionCode").map { it.toInt() }.getOrElse(1)
        versionName = providers.gradleProperty("versionName").getOrElse("0.1.0")
        ndk { abiFilters += abis }
        resourceConfigurations += "en"   // the app has no translations; drop library locale strings
    }
    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = releaseSigning.storeFile
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true      // R8: shrink, optimise and obfuscate the code
            isShrinkResources = true    // drop resources nothing refers to
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseSigning != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        // Store the native engine compressed inside the APK: roughly half the download. (The default, uncompressed, makes
        // an APK as large as the library itself, which is why a minified release looked the same size as a debug build.)
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf(
            "META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.version", "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*", "META-INF/NOTICE*", "kotlin/**", "DebugProbesKt.bin", "**/*.kotlin_builtins", "**/*.kotlin_module",
        )
    }
    bundle { language { enableSplit = true }; density { enableSplit = true }; abi { enableSplit = true } }

    sourceSets {
        getByName("main") {
            kotlin.srcDir(layout.buildDirectory.dir("generated/uniffi/kotlin"))
        }
    }
}

// ---- Rust engine -------------------------------------------------------------------------------
val rustDir = rootProject.layout.projectDirectory.dir("rust").asFile
val jniLibs = layout.projectDirectory.dir("src/main/jniLibs").asFile
val bindingsDir = layout.buildDirectory.dir("generated/uniffi/kotlin").get().asFile

val cargoNdk = tasks.register<Exec>("cargoNdk") {
    group = "rust"
    workingDir = rustDir
    commandLine(
        buildList {
            add("cargo"); add("ndk")
            abis.forEach { add("-t"); add(it) }
            addAll(listOf("-o", jniLibs.path, "build", "--release", "--lib"))
        },
    )
    // cc-rs / cargo-ndk warn when the two variables disagree (the runner image sets ANDROID_NDK_ROOT).
    System.getenv("ANDROID_NDK_HOME")?.let { environment("ANDROID_NDK_ROOT", it) }
    outputs.dir(jniLibs)
    outputs.upToDateWhen { false } // cargo does its own incremental builds
}

val uniffiBindgen = tasks.register<Exec>("uniffiBindgen") {
    group = "rust"
    dependsOn(cargoNdk)
    workingDir = rustDir
    commandLine(
        "cargo", "run", "--release", "--bin", "uniffi-bindgen", "--",
        "generate", "--library", File(jniLibs, "arm64-v8a/libsheets_android.so").path,
        "--config", File(rustDir, "uniffi.toml").path, // pins package_name = com.willkez.sheets.bridge
        "--language", "kotlin", "--out-dir", bindingsDir.path,
    )
    outputs.dir(bindingsDir)
    outputs.upToDateWhen { false }
    doFirst { // never compile stale bindings
        bindingsDir.deleteRecursively()
        bindingsDir.mkdirs()
    }
    doLast {
        // uniffi-bindgen exits 0 without writing anything when the .so has no metadata (e.g. stripped).
        if (bindingsDir.walkTopDown().none { it.isFile && it.extension == "kt" }) {
            throw GradleException("uniffi-bindgen wrote no Kotlin to $bindingsDir; is libsheets_android.so stripped?")
        }
    }
}

// The bindings must exist before Kotlin/Java compile, and the .so before JNI libs are merged.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach { dependsOn(uniffiBindgen) }
tasks.withType<JavaCompile>().configureEach { dependsOn(uniffiBindgen) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(cargoNdk) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0") // used directly by ai/ and ui/
    implementation("net.java.dev.jna:jna:5.15.0@aar")
}
