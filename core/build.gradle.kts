plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "ir.miaad.optionheatmap.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "TSETMC_TRUST_ALL", "false")
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildTypes {
        debug {
            // Temporary diagnostic switch. Set to false to disable in Debug builds.
            buildConfigField("boolean", "TSETMC_TRUST_ALL", "true")
        }
        release {
            // Match Debug temporarily: bypass TSETMC certificate-chain validation.
            buildConfigField("boolean", "TSETMC_TRUST_ALL", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
}
