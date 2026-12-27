plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.folio.runtime"; compileSdk = 35
    defaultConfig { applicationId = "dev.folio.runtime"; minSdk = 15; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions {
        jvmTarget = "17"
        // Generated APKs must run on Android 4.x (Dalvik/ART before API 26 cannot execute invokedynamic).
        freeCompilerArgs += listOf("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
    buildTypes { getByName("release") { isMinifyEnabled = false } }
}
dependencies { implementation(project(":shared")) }
