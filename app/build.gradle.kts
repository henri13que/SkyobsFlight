import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val armOnly = providers.gradleProperty("skyguardArm64").orNull == "true"
if (armOnly) layout.buildDirectory.set(layout.projectDirectory.dir("build/arm64"))

// Release signing key. The values come only from the environment (GitHub Actions secrets) and never
// from the repository. Without them, local builds keep using the machine's own debug key.
val signingEnv = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { providers.environmentVariable("SKYOBS_$it").orNull.orEmpty() }
val hasSigningKey = signingEnv.values.all { it.isNotEmpty() }
require(hasSigningKey || signingEnv.values.all { it.isEmpty() }) {
    "Incomplete signing setup, missing: " + signingEnv.filterValues { it.isEmpty() }.keys.joinToString { "SKYOBS_$it" }
}

val uploadPropsFile = listOf(rootProject.file("upload-key.properties"), project.file("upload-key.properties"))
    .firstOrNull { it.isFile }
val uploadProps = Properties().apply {
    if (uploadPropsFile != null) uploadPropsFile.inputStream().use { load(it) }
}
val uploadEnv = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith {
        providers.environmentVariable("SKYOBS_UPLOAD_$it").orNull?.takeIf { v -> v.isNotEmpty() }
            ?: uploadProps.getProperty("SKYOBS_UPLOAD_$it")?.takeIf { v -> v.isNotEmpty() }
            ?: uploadProps.getProperty(it).orEmpty()
    }
val hasUploadKey = uploadEnv.values.all { it.isNotEmpty() }
require(hasUploadKey || uploadEnv.values.all { it.isEmpty() }) {
    "Incomplete upload key setup, missing: " + uploadEnv.filterValues { it.isEmpty() }.keys.joinToString { "SKYOBS_UPLOAD_$it" }
}

android {
    namespace = "com.skyguard.flight"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.skyguard.flight"
        minSdk = 29
        targetSdk = 37
        buildConfigField("String", "OPEN_SKY_LAN_TOKEN", "\"\"")
        buildConfigField("boolean", "PLAY", "false")
        versionCode = 439
        if (armOnly) ndk { abiFilters.add("arm64-v8a") }
        versionName = "4.0.39"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (hasSigningKey) signingConfigs.create("skyobs") {
        storeFile = file(signingEnv.getValue("KEYSTORE_FILE"))
        storePassword = signingEnv.getValue("KEYSTORE_PASSWORD")
        keyAlias = signingEnv.getValue("KEY_ALIAS")
        keyPassword = signingEnv.getValue("KEY_PASSWORD")
    }

    if (hasUploadKey) signingConfigs.create("upload") {
        storeFile = file(uploadEnv.getValue("KEYSTORE_FILE"))
        storePassword = uploadEnv.getValue("KEYSTORE_PASSWORD")
        keyAlias = uploadEnv.getValue("KEY_ALIAS")
        keyPassword = uploadEnv.getValue("KEY_PASSWORD")
    }

    buildTypes {
        if (hasSigningKey) configureEach { signingConfig = signingConfigs.getByName("skyobs") }
        debug {
            val token = providers.environmentVariable("SKYGUARD_LOCAL_PROXY_TOKEN").orNull.orEmpty()
            require(token.isEmpty() || token.matches(Regex("[A-Za-z0-9._~-]{32,128}"))) { "Invalid local proxy token format" }
            buildConfigField("String", "OPEN_SKY_LAN_TOKEN", "\"$token\"")
        }
        release {
            // Без этой строки R8 не видит proguard-rules.pro, и правила из него не действуют.
            proguardFiles("proguard-rules.pro")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
        // Версия для Google Play: своё имя пакета, поэтому ставится рядом с личной и не трогает её данные.
        // Ключ загрузки берётся только из SKYOBS_UPLOAD_* или локального upload-key.properties (без отката на debug-ключ).
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "PLAY", "true")
            if (hasUploadKey) signingConfig = signingConfigs.getByName("upload")
        }
    }
    gradle.taskGraph.whenReady {
        val packagingPlay = allTasks.any {
            it.project == project && it.name in setOf("bundlePlay", "assemblePlay", "packagePlayBundle", "packagePlay")
        }
        if (packagingPlay && !hasUploadKey) {
            error("Play build requires upload signing key (set SKYOBS_UPLOAD_* or upload-key.properties). Refusing to fall back to debug key.")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // Логотипы авиакомпаний общие для личной версии и версии для Google Play.
    listOf("debug", "play").forEach { name ->
        sourceSets.getByName(name) {
            kotlin.directories.add("src/logos/java")
            res.directories.add("src/logos/res")
            assets.directories.add("src/logos/assets")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Большинство тестов сверяют русские тексты, английские проверяет UiTextTest.
    testOptions.unitTests.all { it.systemProperty("user.language", "ru") }
}

androidComponents {
    onVariants(selector().withBuildType("play")) { it.applicationId.set("com.skyobs.flight") }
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
    testImplementation(libs.sky.mockwebserver)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
