plugins {
    id("com.android.application")
}
val publicVersion = providers.gradleProperty("camferryVersion").orNull
val publicCode = providers.gradleProperty("camferryCode").orNull?.toInt()
require((publicVersion == null) == (publicCode == null))
require(publicVersion == null || !providers.gradleProperty("testChannel").isPresent)

android {
    namespace = "dev.camferry.plugin.gx85"
    compileSdk = 37
    sourceSets["main"].kotlin.directories.add(rootProject.file("plugins/common/kotlin").absolutePath)
    sourceSets["main"].res.directories.add(rootProject.file("plugins/common/res").absolutePath)
    defaultConfig {
        applicationId = "dev.camferry.plugin.gx85"
        manifestPlaceholders["host"] = if (providers.gradleProperty("testChannel").isPresent)
            "com.kitsch.gx85sync.qa" else "com.kitsch.gx85sync"
        minSdk = 26
        targetSdk = 36
        versionCode = publicCode ?: providers.gradleProperty("gxVersion").orElse("5").get().toInt()
        versionName = publicVersion ?: "1.$versionCode"
    }
    androidResources { noCompress += "jpg" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":lumix"))
    implementation(project(":camera-core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
}
