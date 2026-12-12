plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.camferry.plugin.demo"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.camferry.plugin.demo"
        manifestPlaceholders["host"] = if (providers.gradleProperty("testChannel").isPresent)
            "com.kitsch.gx85sync.qa" else "com.kitsch.gx85sync"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("demoVersion").orElse("1").get().toInt()
        versionName = "1.$versionCode"
    }
    androidResources { noCompress += "jpg" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
