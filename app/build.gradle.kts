plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

val releaseKeystore = providers.environmentVariable("SCENE_BREAK_KEYSTORE").orNull

android {
    namespace = "app.scenebreak"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.scenebreak"
        minSdk = 29
        targetSdk = 36
        versionCode = providers.gradleProperty("sceneBreakVersionCode").map { it.toInt() }.getOrElse(83)
        versionName = providers.gradleProperty("sceneBreakVersionName").getOrElse("0.2.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (releaseKeystore != null) {
        val distributionSigning = signingConfigs.create("distribution") {
            storeFile = file(releaseKeystore)
            storePassword = providers.environmentVariable("SCENE_BREAK_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("SCENE_BREAK_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("SCENE_BREAK_KEY_PASSWORD").get()
        }
        buildTypes.named("release") {
            signingConfig = distributionSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1") {
        // The service tests exercise window actions, not native rendering.
        exclude(group = "org.robolectric", module = "nativeruntime-dist-compat")
    }
}
