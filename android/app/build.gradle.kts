plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.folio.app"
    compileSdk = 35
    defaultConfig { applicationId = "dev.folio.app"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1.0.0"; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    val releaseKey = System.getenv("FOLIO_KEYSTORE_PATH").orEmpty()
    if (releaseKey.isNotBlank()) {
        fun signingValue(name: String): String = System.getenv(name)
            ?.takeIf { it.isNotBlank() } ?: error("Missing release signing setting: $name")
        signingConfigs.create("repositoryRelease") {
            storeFile = file(releaseKey)
            storePassword = signingValue("FOLIO_STORE_PASSWORD")
            keyAlias = signingValue("FOLIO_KEY_ALIAS")
            keyPassword = signingValue("FOLIO_KEY_PASSWORD")
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("repositoryRelease")
    }
    sourceSets["test"].java.srcDir("../../tests/native")
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/runtimeAssets"))
    packaging { resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }
}
val bundleRuntime by tasks.registering(Copy::class) {
    dependsOn(":runtime:assembleRelease")
    from(project(":runtime").layout.buildDirectory.file("outputs/apk/release/runtime-release-unsigned.apk"))
    into(layout.buildDirectory.dir("generated/runtimeAssets"))
    rename { "runtime.apk" }
}
tasks.named("preBuild") { dependsOn(bundleRuntime); doFirst { check(file("src/main/assets/ui/index.html").exists()) { "Run npm ci && npm run build:android from the repository root first." } } }
dependencies {
    implementation(project(":shared"))
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.android.tools.build:apksig:8.7.3")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
