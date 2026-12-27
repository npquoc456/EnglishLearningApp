plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.englishlearningsoftware"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.englishlearningsoftware"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "API_BASE_URL", "\"https://vbmi1or2w9.execute-api.ap-southeast-2.amazonaws.com/\"")
        buildConfigField("String", "COGNITO_REGION", "\"ap-southeast-2\"")
        buildConfigField("String", "COGNITO_CLIENT_ID", "\"5m05c824e2phmrt0rp4aj7j5u0\"")
        buildConfigField("String", "COGNITO_DOMAIN", "\"https://weblabhub-dev-5c559058.auth.ap-southeast-2.amazoncognito.com\"")
        buildConfigField("String", "COGNITO_REDIRECT_URI", "\"englishlearning://auth/callback\"")
        buildConfigField("String", "COGNITO_LOGOUT_URI", "\"englishlearning://auth/logout\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.transition)
    implementation(libs.material)
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation("androidx.test:core:1.6.1")
    // OkHttp supports Java callbacks without coroutines or Retrofit.
    implementation("com.squareup.okhttp3:okhttp:4.11.0")
}
