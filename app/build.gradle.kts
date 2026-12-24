plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val armOnly = providers.gradleProperty("skyguardArm64").orNull == "true"
if (armOnly) layout.buildDirectory.set(layout.projectDirectory.dir("build/arm64"))

android {
    namespace = "com.skyguard.flight"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.skyguard.flight"
        minSdk = 35
        targetSdk = 37
        buildConfigField("String", "OPEN_SKY_LAN_TOKEN", "\"\"")
        versionCode = 411
        if (armOnly) ndk { abiFilters.add("arm64-v8a") }
        versionName = "4.0.11"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            val token = providers.environmentVariable("SKYGUARD_LOCAL_PROXY_TOKEN").orNull.orEmpty()
            require(token.isEmpty() || token.matches(Regex("[A-Za-z0-9._~-]{32,128}"))) { "Invalid local proxy token format" }
            buildConfigField("String", "OPEN_SKY_LAN_TOKEN", "\"$token\"")
        }
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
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
    // Большинство тестов сверяют русские тексты, английские проверяет UiTextTest.
    testOptions.unitTests.all { it.systemProperty("user.language", "ru") }
}

androidComponents {
    onVariants { variant ->
        val label = (if (armOnly) "arm64-" else "") + if (variant.name == "debug" && !providers.environmentVariable("SKYGUARD_LOCAL_PROXY_TOKEN").orNull.isNullOrBlank()) {
            "local-debug"
        } else variant.name
        variant.outputs.forEach { output ->
            output.outputFileName.set(output.versionName.map { "SkyObs-v$it-$label.apk" })
        }
    }
}

dependencies {
    // Сеть и JSON
    implementation(libs.sky.retrofit)
    implementation(libs.sky.converter.gson)
    implementation(libs.sky.okhttp)
    // Парсинг HTML (для плана «Ковер» из t.me/s/favt_ru)
    implementation(libs.sky.jsoup)
    // Иконки Material (для статусов, самолетов, звездочки)
    implementation(libs.sky.material.icons.extended)

    // Jetpack Glance (виджеты)
    implementation(libs.sky.glance.appwidget)
    implementation(libs.sky.glance.material3)
    // WorkManager (фоновый мониторинг и алерты)
    implementation(libs.sky.work.runtime.ktx)
    // Coil (для загрузки фото самолетов из planespotters.net)
    implementation(libs.sky.coil.compose)
    // OpenStreetMap — карта позиции ВС (без API-ключа)
    implementation(libs.sky.osmdroid.android)
    // CameraX + ML Kit Barcode Scanning + ZXing (генерация QR / PDF417 / Aztec)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.mlkit.vision)
    implementation(libs.google.mlkit.barcode.scanning)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation(libs.google.zxing.core)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
