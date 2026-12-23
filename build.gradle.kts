plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// A synced folder (OneDrive, Dropbox) conflicts with Gradle's
// file-locking during incremental builds. Redirect all build output to a
// local-disk directory (override with -Ptrenchcoat.buildDir=...).
val buildRoot: String = (findProperty("trenchcoat.buildDir") as String?)
    ?: if (System.getProperty("os.name").lowercase().contains("win")) {
        "${System.getProperty("user.home")}/AppData/Local/Trenchcoat/build"
    } else {
        "${System.getProperty("user.home")}/.cache/Trenchcoat/build"
    }

allprojects {
    layout.buildDirectory = file("$buildRoot/${project.name}")
}
