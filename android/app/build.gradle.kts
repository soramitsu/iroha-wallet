import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val requiredAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val bridgeLibraries = listOf("libconnect_norito_bridge.so", "libiroha_wallet_codec.so")

// Release packages take the native libraries only from the directory named here, one folder
// for each ABI: the bridge from the SDK's own :client-android:buildNativeLibs and the
// release build of wallet-codec/.
val releaseBridge = providers.gradleProperty("irohaWalletReleaseBridge")

android {
    namespace = "org.sora.irohawallet"
    compileSdk = 37

    defaultConfig {
        applicationId = "jp.co.soramitsu.irohawallet"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "service"
    productFlavors {
        create("sample") {
            dimension = "service"
            applicationIdSuffix = ".sample"
            versionNameSuffix = "-sample"
        }
        create("sdk") {
            dimension = "service"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    sourceSets {
        // scripts/build-android-bridge.sh writes an arm64 Debug bridge here. Only the
        // Debug build may package it, so the flavour itself must not pick it up.
        getByName("sdk").jniLibs.directories.clear()
        maybeCreate("sdkDebug").jniLibs.directories.add("src/sdk/jniLibs")
        releaseBridge.orNull?.let { maybeCreate("sdkRelease").jniLibs.directories.add(it) }
        // The scripted node, for tests on the JVM and for those that need the bridge on a device.
        getByName("testSdk").kotlin.directories.add("src/sharedTestSdk/kotlin")
        getByName("androidTestSdk").kotlin.directories.add("src/sharedTestSdk/kotlin")
        getByName("testSdk").resources.directories.add("src/sharedTestSdk/assets")
        getByName("androidTestSdk").assets.directories.add("src/sharedTestSdk/assets")
        // Payment codes that every Iroha SDK is tested with.
        getByName("testSdk").resources.directories.add("../../iroha/fixtures/sdk")
        getByName("androidTestSdk").assets.directories.add("../../iroha/fixtures/sdk")
        // The backup file that the desktop wallet wrote, also for a device's own memory and cipher.
        getByName("androidTest").assets.directories.add("src/test/resources")
        // Staking frames that the ledger's own code wrote.
        getByName("androidTestSdk").assets.directories.add("../../iroha/fixtures/validator_staking")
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
            excludes += "META-INF/INDEX.LIST"
            merges += listOf(
                "META-INF/io.netty.versions.properties",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }

    lint {
        warningsAsErrors = true
        ignoreTestSources = true
        // Newer library versions are chosen with the SDK's, not by lint. The target is raised
        // together with a test on that version of Android.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }

    testOptions.unitTests.all {
        it.maxParallelForks = 1
        it.maxHeapSize = "512m"
        // -PirohaWalletWriteBackup=<file> lets a test write a backup for the other apps to open.
        providers.gradleProperty("irohaWalletWriteBackup").orNull?.let { file -> it.systemProperty("irohaWalletWriteBackup", file) }
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

androidComponents {
    // The sample app is a development tool and is never released.
    beforeVariants(selector().withFlavor("service" to "sample").withBuildType("release")) {
        it.enable = false
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.zxing)
    // For the scrypt of an encrypted backup, which Android does not offer.
    implementation(libs.bcprov)

    "sdkImplementation"(libs.iroha.core)
    "sdkImplementation"(libs.okhttp)
    // TAIRA needs a key exchange that the TLS library of many Android versions lacks.
    "sdkImplementation"(libs.conscrypt)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

val verifyReleaseBridge = tasks.register("verifyReleaseBridge") {
    val directory = releaseBridge.orNull?.let(::file)
    val debugLibraries = file("src/sdk/jniLibs/arm64-v8a")
    val libraries = bridgeLibraries
    val abis = requiredAbis
    doLast {
        val help = "Build the SDK's :client-android:buildNativeLibs and wallet-codec/ for release, and pass " +
            "-PirohaWalletReleaseBridge=<folder with one folder for each ABI>."
        if (directory == null) {
            throw GradleException("A release needs release native libraries for ${abis.joinToString()}. $help")
        }
        val missing = abis.flatMap { abi -> libraries.map { "$abi/$it" } }.filterNot { directory.resolve(it).isFile }
        if (missing.isNotEmpty()) throw GradleException("$directory has no ${missing.joinToString()}. $help")
        for (library in libraries) {
            val arm64 = directory.resolve("arm64-v8a/$library")
            val debug = debugLibraries.resolve(library)
            if (debug.isFile && arm64.readBytes().contentEquals(debug.readBytes())) {
                throw GradleException("$arm64 is the local Debug library, which must not be released. $help")
            }
        }
    }
}

tasks.configureEach {
    if (name == "preSdkReleaseBuild") dependsOn(verifyReleaseBridge)
}
