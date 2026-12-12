plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.camferry.plugin.transfer"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.camferry.plugin.transfer"
        manifestPlaceholders["host"] = if (providers.gradleProperty("testChannel").isPresent)
            "com.kitsch.gx85sync.qa" else "com.kitsch.gx85sync"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("transferVersion").orElse("2").get().toInt()
        versionName = "1.$versionCode"
    }
    buildFeatures { buildConfig = true }
    flavorDimensions += "protocol"
    productFlavors {
        for (protocol in listOf("sony", "ezshare")) {
            create(protocol) {
                dimension = "protocol"
                applicationId = "dev.camferry.plugin.$protocol"
                val sony = protocol == "sony"
                manifestPlaceholders["model"] = if (sony) "ILCE-7S" else "ezShare"
                manifestPlaceholders["protocolLabel"] = if (sony) "Sony α7S" else "ezShare"
                manifestPlaceholders["defaultAddress"] = if (sony) "192.168.122.1" else "192.168.4.1"
                manifestPlaceholders["addressKind"] = if (sony) "DESCRIPTION" else "HTTP"
                manifestPlaceholders["label"] = "CamFerry $protocol"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
