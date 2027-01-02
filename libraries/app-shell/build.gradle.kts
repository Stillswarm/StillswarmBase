plugins {
    alias(libs.plugins.android.library)
    id("stillswarm.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.stillswarm.base.shell"
    buildFeatures { compose = true }
}

dependencies {
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.kotlinx.serialization.core)
    androidTestImplementation(project(":testing"))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    api(libs.androidx.navigation.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    api(project(":libraries:ui"))
    api(project(":libraries:navigation"))
    api(project(":libraries:feedback"))
    api(project(":libraries:growth"))
    api(project(":libraries:notifications"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
