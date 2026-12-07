plugins {
    id("com.android.application")
}

android {
    namespace = "ru.zachetka.nativeapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.zachetka.nativeapp"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val copyDebugApk = tasks.register("copyDebugApk") {
    val sourceApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    val targetApk = layout.buildDirectory.file("outputs/apk/debug/Zachetkaa.apk")

    inputs.file(sourceApk)
    outputs.file(targetApk)

    doLast {
        sourceApk.get().asFile.copyTo(targetApk.get().asFile, overwrite = true)
    }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyDebugApk)
}
