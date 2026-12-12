plugins { id("com.android.application") }

android {
    namespace = "org.mushaf.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.mushaf.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.9.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
