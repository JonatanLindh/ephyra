import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.aboutlibraries.android)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val envKeystoreFile: String? = System.getenv("KEYSTORE_FILE")
val keystoreProps: Properties? =
    if (envKeystoreFile == null && keystorePropertiesFile.exists()) {
        Properties().apply { load(keystorePropertiesFile.inputStream()) }
    } else null

// CE-owned: beta channel. .github/workflows/beta.yml sets BETA_BUILD to its run number, which
// marks the staging build as a beta and keeps its versionCode increasing across branches.
val betaBuild: Int? = System.getenv("BETA_BUILD")?.toIntOrNull()

// CE-owned: the licence list is built from config/aboutlibraries, without the network. The plugin
// otherwise downloads each licence text during the build and leaves it out when that fails, which
// made the v2.3.0 APK differ from F-Droid's rebuild of it.
aboutLibraries {
    offlineMode = true
    collect { configPath = rootProject.layout.projectDirectory.dir("config/aboutlibraries") }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        rootProject.layout.projectDirectory.file("compose_stability.conf"),
    )
}

java { toolchain { languageVersion = Versions.JAVA } }

android {
    namespace = "dev.jdtech.jellyfin"
    compileSdk = Versions.COMPILE_SDK
    compileSdkMinor = Versions.COMPILE_SDK_MINOR
    buildToolsVersion = Versions.BUILD_TOOLS

    if (envKeystoreFile != null || keystoreProps != null) {
        signingConfigs {
            create("release") {
                if (envKeystoreFile != null) {
                    storeFile = file(envKeystoreFile)
                    storePassword = System.getenv("KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("KEY_ALIAS")
                    keyPassword = System.getenv("KEY_PASSWORD")
                } else {
                    storeFile = rootProject.file(keystoreProps!!.getProperty("storeFile"))
                    storePassword = keystoreProps.getProperty("storePassword")
                    keyAlias = keystoreProps.getProperty("keyAlias")
                    keyPassword = keystoreProps.getProperty("keyPassword")
                }
            }
        }
    }

    defaultConfig {
        applicationId = "nl.midasvo.findroid.ce"
        minSdk = Versions.PHONE_MIN_SDK
        targetSdk = Versions.TARGET_SDK

        // CE-owned: Ephyra's own version (EphyraVersion.kt), not upstream's Versions.APP_*.
        versionCode = EphyraVersion.CODE
        versionName = EphyraVersion.NAME

        testInstrumentationRunner = "dev.jdtech.jellyfin.HiltTestRunner"
    }

    buildTypes {
        named("debug") { applicationIdSuffix = ".debug" }
        named("release") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        register("staging") {
            initWith(getByName("release"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = betaBuild?.let { "-beta.$it" } ?: "-staging"
        }
    }

    flavorDimensions += "variant"
    productFlavors {
        register("libre") {
            dimension = "variant"
            isDefault = true
        }
        register("proprietary") {
            dimension = "variant"
            matchingFallbacks += listOf("libre")
        }
    }

    splits {
        abi {
            // Detect app bundle and conditionally disable split abis
            // This is needed due to a "Multiple shrunk-resources files found in directory" error
            // present since AGP 8.9.0, for more info see:
            // https://issuetracker.google.com/issues/402800800
            val isBuildingBundle =
                gradle.startParameter.taskNames.any { it.lowercase().contains("bundle") }
            isEnable = !isBuildingBundle

            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }

    // CE-owned: Compose UI tests run on the JVM with Robolectric, so CI needs no emulator.
    testOptions { unitTests { isIncludeAndroidResources = true } }

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }
}

androidComponents {
    onVariants { variant ->
        if (variant.buildType != "release" && variant.buildType != "staging") return@onVariants
        // CE-owned (#641): one committed baseline profile for every release-like variant. The
        // plugin only reads src/<variant>/generated/baselineProfiles, which exists for
        // libreRelease alone, so the proprietary flavor and staging would ship without it.
        if (variant.name != "libreRelease") {
            variant.sources.baselineProfiles?.addStaticSourceDirectory(
                "src/libreRelease/generated/baselineProfiles",
            )
        }
        variant.outputs.forEach { output ->
            // Betas from different branches may carry an older version, so derive the code from
            // the run number instead. The beta is its own app, so only its own codes matter.
            if (variant.buildType == "staging" && betaBuild != null) {
                output.versionCode.set(1_000_000 + betaBuild)
                output.versionName.set("${EphyraVersion.NEXT_PATCH}-beta.$betaBuild")
            }
            val abi =
                output.filters
                    .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                    ?.identifier
            // CE-owned: "ephyra-" so the APKs carry the app name, not upstream's.
            output.outputFileName.set(
                "ephyra-v${output.versionName.get()}-${variant.flavorName}-$abi.apk",
            )
        }
    }
}

// CE-owned (#249): the profile is generated on demand (see baselineprofile/README.md) and
// committed under src/libreRelease/generated/baselineProfiles; it never runs as part of a build.
// The proprietary flavor and the staging builds use the same profile (onVariants above).
baselineProfile { automaticGenerationDuringBuild = false }

// #699: the Compose tests run on JUnit Jupiter with runAndroidComposeUiTest / runComposeUiTest,
// which are still ExperimentalTestApi.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (name.endsWith("UnitTestKotlin")) {
        compilerOptions.optIn.add("androidx.compose.ui.test.ExperimentalTestApi")
    }
}

dependencies {
    baselineProfile(projects.baselineprofile)
    implementation(libs.androidx.profileinstaller)
    implementation(projects.core)
    implementation(projects.downloads)
    implementation(projects.application)
    implementation(projects.data)
    // CE (#965): the adapters over the device (codec probe, connectivity).
    implementation(projects.device)
    implementation(projects.domain)
    implementation(projects.http)
    implementation(projects.player.core)
    implementation(projects.player.cast)
    implementation(projects.player.local)
    implementation(projects.setup)
    implementation(projects.modes.film)
    implementation(projects.server.jellyfin)
    // CE (#331): the MDBList adapter of the external ratings.
    implementation(projects.ratings.mdblist)
    implementation(projects.settings)

    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)

    // Compose
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.androidx.core)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.paging)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.work)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.network.cache.control)
    implementation(libs.coil.svg)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlin.metadata.jvm)
    compileOnly(libs.libmpv)
    implementation(libs.material)
    implementation(libs.media3.ffmpeg.decoder)
    implementation(libs.timber)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.savedstate.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.junit.platform)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
