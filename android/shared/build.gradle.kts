plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.folio.shared"; compileSdk = 35
    defaultConfig { minSdk = 15 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions {
        jvmTarget = "17"
        // Generated APKs must run on Android 4.x (Dalvik/ART before API 26 cannot execute invokedynamic).
        freeCompilerArgs += listOf("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}
dependencies { testImplementation("junit:junit:4.13.2") }
