import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val testChannel = providers.gradleProperty("testChannel").orElse("").get()
require(testChannel.matches(Regex("(qa-[0-9]+-[0-9]+)?")))
val testBuild = providers.gradleProperty("testBuild").orElse("4").get().toInt()

android {
    namespace = "com.kitsch.gx85sync"
    compileSdk = 36

    defaultConfig {
        applicationId = if (testChannel.isEmpty()) "com.kitsch.gx85sync" else "com.kitsch.gx85sync.qa"
        resValue("string", "catalog_channel", testChannel.ifEmpty { "stable" })
        manifestPlaceholders["appLabel"] = if (testChannel.isEmpty()) "CamFerry" else "CamFerry 测试"
        minSdk = 26
        targetSdk = 36
        versionCode = if (testChannel.isEmpty()) 10 else testBuild
        versionName = if (testChannel.isEmpty()) "0.4.1" else "0.4.1-test.$testBuild"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets["androidTest"].assets.srcDir("../examples/provider/src/main/res/raw")
    sourceSets["androidTest"].assets.srcDir("src/test/resources")
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    val keystoreProperties = Properties().apply {
        val file = rootProject.file("keystore/keystore.properties")
        if (file.isFile) {
            file.inputStream().use { load(it) }
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProperties.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (keystoreProperties.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation(project(":lumix"))
    implementation(project(":camera-core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.activity:activity-compose:1.10.0")

    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.datastore:datastore-preferences:1.1.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
