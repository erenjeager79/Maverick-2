plugins {
    alias(libs.plugins.android.application)
    // AGP 9 has built-in Kotlin: applying org.jetbrains.kotlin.android is a
    // fatal error (verified by first CI run, 2026-12-19).
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp) // Room codegen (KSP2)
}

android {
    namespace = "com.fluxengine.app"
    // Compose BOM 2026.12.00 requires >= 37.1 (CI AAR metadata check).
    // DSL verified: developer.android.com/build (CompileSdkSpec.release + minorApiLevel).
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.fluxengine.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-a1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // Checkpoint I optimizes this; debug-first (§21 A).
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        // Custom types require create(...) in Kotlin DSL — no generated accessor
        // (defect #2, first CI run). Benchmark APK deliverable of §22/§25.
        create("benchmark") {
            isMinifyEnabled = true
            // val MutableList in AGP 9 DSL — mutate, don't assign (defect #3).
            matchingFallbacks?.apply {
                clear()
                add("release")
            }
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":engine"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    // Checkpoint G: Cronet transport (spec §16). Runtime provider falls
    // fallback to OkHttp when Play services is unavailable (§16 fallback).
    implementation(libs.play.services.cronet)
    implementation(libs.cronet.api)
    // The Cronet dependency tree surfaces an androidx.fragment older than
    // 1.3.0, which trips lint InvalidFragmentVersionForActivityResult on
    // MainActivity's registerForActivityResult — pin a modern version so
    // Gradle resolves upward (defect #27).
    implementation("androidx.fragment:fragment:1.8.5")
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
