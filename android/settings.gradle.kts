pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "iroha-wallet-android"
include(":app")

// The live service compiles the Kotlin SDK from the pinned checkout. core-jvm has
// its own settings, so none of the SDK's Android or native modules are configured.
// scripts/setup-iroha.sh creates the checkout; the sample flavour builds without it.
val coreJvm = file("../iroha/kotlin/core-jvm")
if (coreJvm.resolve("settings.gradle.kts").isFile) {
    includeBuild(coreJvm) {
        dependencySubstitution {
            substitute(module("org.hyperledger.iroha.sdk:core-jvm")).using(project(":"))
        }
    }
}
