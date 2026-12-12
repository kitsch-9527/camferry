plugins {
    id("com.android.application")
}
android {
    namespace = "dev.camferry.plugin.demo"
    compileSdk = 37
    sourceSets["main"].res.directories.add(rootProject.file("plugins/common/res").absolutePath)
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
