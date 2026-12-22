plugins {
    alias(libs.plugins.android.library)
    id("stillswarm.android.library")
}

android {
    namespace = "com.stillswarm.base.firebase.appcheck"
}

dependencies {
    api(platform(libs.firebase.bom))
    api(libs.firebase.appcheck)
    api(libs.firebase.appcheck.playintegrity)
    api(project(":libraries:feedback"))
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
