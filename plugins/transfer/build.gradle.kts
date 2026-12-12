plugins {
    id("com.android.application")
}
val publicVersion = providers.gradleProperty("camferryVersion").orNull
val publicCode = providers.gradleProperty("camferryCode").orNull?.toInt()
require((publicVersion == null) == (publicCode == null))
require(publicVersion == null || !providers.gradleProperty("testChannel").isPresent)

android {
    namespace = "dev.camferry.plugin.transfer"
    compileSdk = 37
    sourceSets["main"].kotlin.directories.add(rootProject.file("plugins/common/kotlin").absolutePath)
    sourceSets["main"].res.directories.add(rootProject.file("plugins/common/res").absolutePath)
    defaultConfig {
        applicationId = "dev.camferry.plugin.transfer"
        manifestPlaceholders["host"] = if (providers.gradleProperty("testChannel").isPresent)
            "com.kitsch.gx85sync.qa" else "com.kitsch.gx85sync"
        minSdk = 26
        targetSdk = 36
        versionCode = publicCode ?: providers.gradleProperty("transferVersion").orElse("5").get().toInt()
        versionName = publicVersion ?: "1.$versionCode"
    }
    buildFeatures { buildConfig = true }
    flavorDimensions += "protocol"
    productFlavors {
        for (protocol in listOf("sony", "ezshare")) {
            create(protocol) {
                dimension = "protocol"
                applicationId = "dev.camferry.plugin.$protocol"
                val sony = protocol == "sony"
                manifestPlaceholders["experimental"] = "false"
                manifestPlaceholders["model"] = if (sony) "ILCE-7S" else "ezShare"
                manifestPlaceholders["protocolLabel"] = if (sony) "Sony α7S" else "ezShare"
                manifestPlaceholders["defaultAddress"] = if (sony) "192.168.122.1" else "192.168.4.1"
                manifestPlaceholders["addressKind"] = if (sony) "DESCRIPTION" else "HTTP"
                manifestPlaceholders["label"] = "影渡 $protocol"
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
    testImplementation("junit:junit:4.13.2")
    implementation(project(":camera-core"))
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
}
