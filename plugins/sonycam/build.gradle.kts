plugins { id("com.android.application") }

// Compile just the existing catalog primitives and preview reader, without changing the Sony APK.
val shared = tasks.register<Sync>("sharedPhotoSources") {
    from(rootProject.file("plugins/transfer/src/main/java/dev/camferry/plugin/transfer")) {
        include("Catalog.kt", "CardPreview.kt")
    }
    into(layout.buildDirectory.dir("generated/photoSources"))
}
android {
    namespace = "dev.camferry.sonycam"
    compileSdk = 37
    sourceSets["main"].kotlin.directories.add(rootProject.file("plugins/common/kotlin").absolutePath)
    sourceSets["main"].kotlin.directories.add(layout.buildDirectory.dir("generated/photoSources").get().asFile.absolutePath)
    sourceSets["main"].res.directories.add(rootProject.file("plugins/common/res").absolutePath)
    defaultConfig {
        applicationId = "dev.camferry.plugin.sonycam"
        minSdk = 26
        targetSdk = 36
        versionCode = 1000000
        versionName = "1.0.0"
        manifestPlaceholders["host"] = "com.kitsch.gx85sync"
        manifestPlaceholders["experimental"] = "false"
        manifestPlaceholders["model"] = "ILCE-7S"
        manifestPlaceholders["protocolLabel"] = "CamFerry · Sony 机内同步"
        manifestPlaceholders["defaultAddress"] = "192.168.122.1:8080"
        manifestPlaceholders["addressKind"] = "DESCRIPTION"
        manifestPlaceholders["label"] = "影渡 · Sony 机内同步"
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
tasks.named("preBuild") { dependsOn(shared) }
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":camera-core"))
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
}
