plugins {
    id("com.android.application")
}

android {
    namespace = "app.scenebreak.e2e"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.scenebreak.e2e.target"
        minSdk = 29
        targetSdk = 36
    }
}
