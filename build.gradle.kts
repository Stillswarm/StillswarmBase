plugins {
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Keep starter-template/build.gradle.kts on pure published Maven coordinates so it copies
// verbatim into generated shell apps, while monorepo builds/SITR test live workspace modules.
project(":starter-template") {
    val moduleSubstitutions = mapOf(
        "foundation-ui" to ":libraries:ui",
        "foundation-navigation" to ":libraries:navigation",
        "foundation-app-shell" to ":libraries:app-shell",
        "foundation-config" to ":libraries:config",
        "foundation-telemetry" to ":libraries:telemetry",
        "foundation-storage" to ":libraries:storage",
        "foundation-storage-room" to ":libraries:storage-room",
        "foundation-billing" to ":libraries:billing",
        "foundation-feedback" to ":libraries:feedback",
        "foundation-growth" to ":libraries:growth",
        "foundation-notifications" to ":libraries:notifications",
        "foundation-firebase-config" to ":integrations:firebase-config",
        "foundation-firebase-telemetry" to ":integrations:firebase-telemetry",
        "foundation-firebase-appcheck" to ":integrations:firebase-appcheck",
        "foundation-play-billing" to ":integrations:play-billing",
        "foundation-play-review" to ":integrations:play-review",
        "foundation-testing" to ":testing",
    )
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            moduleSubstitutions.forEach { (artifact, projectPath) ->
                substitute(module("com.stillswarm.base:$artifact")).using(project(projectPath))
            }
        }
    }
}
