import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

// Firebase needs the storefront app's own google-services.json next to this file. Without it the example still
// builds, but Firebase gives no token, so enable() reports a Firebase error.
val hasGoogleServices = file("google-services.json").exists()
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
} else {
    logger.lifecycle("example: no google-services.json, building without Firebase configuration")
}

android {
    namespace = "com.eyzflow.push.example"
    compileSdk = 36

    defaultConfig {
        applicationId = (findProperty("eyzflowApplicationId") as String?) ?: "com.eyzflow.push.example"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "STOREFRONT_ID", "\"${findProperty("eyzflowStorefrontId") ?: ""}\"")
        buildConfigField("String", "API_BASE_URL", "\"${findProperty("eyzflowApiBaseUrl") ?: "https://api.eyzflow.com"}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":eyzflow-push"))
}
