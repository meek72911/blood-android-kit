plugins { id("com.android.application") }
android {
    namespace = "local.blood.gradlesample"
    compileSdk = 35
    defaultConfig {
        applicationId = "local.blood.gradlesample"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += "arm64-v8a" }
    }
}
dependencies {
    implementation("androidx.activity:activity:1.9.3")
}
