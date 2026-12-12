import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

// JitPack builds a git tag and passes it in VERSION (for example v0.1.0), and serves the artifact under that tag;
// local builds use VERSION_NAME.
val publishVersion: String = providers.environmentVariable("VERSION").orNull
    ?: property("VERSION_NAME") as String

android {
    namespace = "com.eyzflow.push"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "VERSION_NAME", "\"${property("VERSION_NAME")}\"")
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // Versions are pinned on purpose: newer androidx releases need compileSdk 37, and new releases appear
        // daily, which would make CI results depend on the day.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    testOptions {
        unitTests.isReturnDefaultValues = false
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(platform(libs.firebase.bom))
    api(libs.firebase.messaging)
    api(libs.kotlinx.coroutines.android)
    api(libs.androidx.activity)
    // Firebase brings fragment 1.1; the Activity Result API needs 1.3 or later.
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.core)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.github.eyzflow"
            artifactId = "eyzflow-push"
            version = publishVersion
            afterEvaluate {
                from(components["release"])
            }
            pom {
                name.set("EYZFlow Push")
                description.set("EYZFlow push notifications for Android storefront apps")
                url.set("https://github.com/eyzflow/eyzflow-push-android")
                licenses {
                    license {
                        name.set("MIT")
                        url.set("https://github.com/eyzflow/eyzflow-push-android/blob/main/LICENSE")
                    }
                }
            }
        }
    }
}
