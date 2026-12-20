plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.navhud"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.navhud"
        minSdk = 26
        targetSdk = 34
        versionCode = 13
        versionName = "1.1.2"
    }

    buildTypes {
        debug { }
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the release APK is installable out of the box.
            // Replace with your own keystore for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    // Bundled (offline) ML Kit text recognition - Latin script model ships inside the APK.
    implementation("com.google.mlkit:text-recognition:16.0.0")
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.8.0")
    testImplementation("junit:junit:4.13.2")
}
