plugins {
    alias(libs.plugins.android.library)
    id("stillswarm.android.library")
}

android {
    namespace = "com.stillswarm.base.testing"
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":libraries:storage"))
    testImplementation(libs.kotlinx.coroutines.test)
    api(project(":libraries:config"))
    api(project(":libraries:telemetry"))
    api(project(":libraries:billing"))
    api(project(":libraries:feedback"))
    api(project(":libraries:growth"))
    api(project(":libraries:notifications"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
