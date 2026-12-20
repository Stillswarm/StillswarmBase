plugins { `groovy-gradle-plugin` }

repositories {
    mavenCentral()
    google()
}

dependencies {
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.jetbrains.kotlin:kotlin-metadata-jvm:2.2.10")
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "stillswarm.android.library"
            implementationClass = "com.stillswarm.buildlogic.AndroidLibraryConventionPlugin"
        }
        register("detekt") {
            id = "stillswarm.detekt"
            implementationClass = "com.stillswarm.buildlogic.DetektConventionPlugin"
        }
    }
}
