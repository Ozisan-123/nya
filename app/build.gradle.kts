plugins {
    id("com.android.application")
}

android {
    namespace = "app.nya.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.nya.mobile"
        minSdk = 26
        targetSdk = 35
        // Keep this increasing so 0.1 can update existing test installations.
        versionCode = 21
        versionName = "0.1.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
