plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.durkimat.familychat"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.durkimat.familychat"
        minSdk = 30
        targetSdk = 34
        // release-familychat.sh passes -PfcVersion=1.0.0. The code is major*1000000 + minor*10000 + patch*100 + n, where n is the
        // release candidate's number, or 99 for the release itself, so every candidate sorts above the version before it.
        val fcVersion = (project.findProperty("fcVersion") as String?) ?: "0.0.1"
        val rc = Regex("-rc([0-9]+)$").find(fcVersion)?.groupValues?.get(1)?.toIntOrNull()
        val parts = fcVersion.substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
        versionCode = parts[0] * 1000000 + parts[1] * 10000 + parts[2] * 100 + (rc ?: 99)
        versionName = fcVersion
        ndk { abiFilters += "arm64-v8a" } // the WhatsApp bridge is built for arm64 only
    }

    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":wa-core"))
    implementation(project(":media"))
    implementation(files("../../wabridge/out/wabridge.aar"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
