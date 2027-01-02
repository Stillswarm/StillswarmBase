import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    id("stillswarm.detekt")
}

// Auto-provision the non-secret CI placeholder when no local google-services.json exists so
// unit tests, lint, Detekt, and debug/release builds work cleanly without live credentials.
val localGoogleServices = file("google-services.json")
val ciGoogleServices = file("google-services.ci.json")
if (!localGoogleServices.exists() && ciGoogleServices.exists()) {
    ciGoogleServices.copyTo(localGoogleServices, overwrite = false)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun configProperty(localKey: String, envKey: String): String =
    localProps.getProperty(localKey)?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: providers.environmentVariable(envKey).orNull?.trim().orEmpty()

fun quotedSafeConfig(name: String, value: String): String {
    require(value.all { it.isLetterOrDigit() || it in "_./+=-" }) { "Invalid config property: $name" }
    return "\"$value\""
}

fun quotedSafeRelayUrl(name: String, value: String): String {
    if (value.isNotEmpty()) {
        val parsed = URI(value)
        require(parsed.scheme in setOf("https", "http") && value.all { it.isLetterOrDigit() || it in ":_./+=-" }) {
            "Invalid relay URL property: $name"
        }
    }
    return "\"$value\""
}

val billingProductId = configProperty(localKey = "billing.productId", envKey = "BILLING_PRODUCT_ID")
val billingPublicKey = configProperty(localKey = "billing.publicKey", envKey = "BILLING_PUBLIC_KEY")
val feedbackRelayUrl = configProperty(localKey = "feedback.relayUrl", envKey = "FEEDBACK_RELAY_URL")

val gitCommitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
}.standardOutput.asText.map { it.trim().toIntOrNull() ?: 1 }.getOrElse(1)

val appVersionName = providers.fileContents(layout.projectDirectory.file("version.properties"))
    .asText
    .map { text ->
        text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("versionName=") }
            ?.substringAfter("versionName=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("Missing versionName in version.properties")
    }
    .get()

val foundationVersion = providers.gradleProperty("foundationVersion")
    .orElse("0.1.3")
    .get()

val releaseKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull?.trim().orEmpty()
val releaseKeystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull.orEmpty()
val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull.orEmpty()
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull.orEmpty()
val hasReleaseSigning =
    releaseKeystorePath.isNotEmpty() &&
        file(releaseKeystorePath).exists() &&
        releaseKeystorePassword.isNotEmpty() &&
        releaseKeyAlias.isNotEmpty() &&
        releaseKeyPassword.isNotEmpty()

android {
    namespace = "com.stillswarm.starter"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.stillswarm.starter"
        minSdk = 24
        targetSdk = 37
        versionCode = gitCommitCount
        versionName = appVersionName
        buildConfigField("String", "BILLING_PRODUCT_ID", quotedSafeConfig("billing.productId", billingProductId))
        buildConfigField("String", "BILLING_PUBLIC_KEY", quotedSafeConfig("billing.publicKey", billingPublicKey))
        buildConfigField("String", "FEEDBACK_RELAY_URL", quotedSafeRelayUrl("feedback.relayUrl", feedbackRelayUrl))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("com.stillswarm.base:foundation-ui:$foundationVersion")
    implementation("com.stillswarm.base:foundation-navigation:$foundationVersion")
    implementation("com.stillswarm.base:foundation-app-shell:$foundationVersion")
    implementation("com.stillswarm.base:foundation-storage:$foundationVersion")
    implementation("com.stillswarm.base:foundation-config:$foundationVersion")
    implementation("com.stillswarm.base:foundation-telemetry:$foundationVersion")
    implementation("com.stillswarm.base:foundation-billing:$foundationVersion")
    implementation("com.stillswarm.base:foundation-feedback:$foundationVersion")
    implementation("com.stillswarm.base:foundation-growth:$foundationVersion")
    implementation("com.stillswarm.base:foundation-notifications:$foundationVersion")
    implementation("com.stillswarm.base:foundation-firebase-config:$foundationVersion")
    implementation("com.stillswarm.base:foundation-firebase-telemetry:$foundationVersion")
    implementation("com.stillswarm.base:foundation-firebase-appcheck:$foundationVersion")
    implementation("com.stillswarm.base:foundation-play-billing:$foundationVersion")
    implementation("com.stillswarm.base:foundation-play-review:$foundationVersion")

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.config)
    implementation(libs.firebase.appcheck)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.firebase.appcheck.debug)

    testImplementation("com.stillswarm.base:foundation-testing:$foundationVersion")
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
