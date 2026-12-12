plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val updateRepository = providers.gradleProperty("updateRepository")
    .orElse(providers.environmentVariable("UPDATE_REPOSITORY"))
    .orNull?.trim().orEmpty().ifEmpty { "kitsch-9527/camferry" }
require(updateRepository.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")) &&
    !updateRepository.contains("..") && !updateRepository.endsWith("/.")) {
    "更新来源 updateRepository 必须是 GitHub 的 用户名/仓库名"
}

val testChannel = providers.gradleProperty("testChannel").orElse("").get()
require(testChannel.matches(Regex("(qa-[0-9]+-[0-9]+)?")))
val testBuild = providers.gradleProperty("testBuild").orElse("4").get().toInt()

val publicVersion = providers.gradleProperty("camferryVersion").orNull
val publicCode = providers.gradleProperty("camferryCode").orNull?.toInt()
require((publicVersion == null) == (publicCode == null))
require(publicVersion == null || !providers.gradleProperty("testChannel").isPresent)

android {
    namespace = "com.kitsch.gx85sync"
    compileSdk = 37

    defaultConfig {
        applicationId = if (testChannel.isEmpty()) "com.kitsch.gx85sync" else "com.kitsch.gx85sync.qa"
        resValue("string", "update_repository", updateRepository)
        resValue("string", "catalog_channel", testChannel.ifEmpty { "stable" })
        manifestPlaceholders["appLabel"] = if (testChannel.isEmpty()) "@string/app_name" else "影渡 测试"
        minSdk = 26
        targetSdk = 36
        versionCode = publicCode ?: if (testChannel.isEmpty()) 11 else testBuild
        versionName = publicVersion ?: if (testChannel.isEmpty()) "0.4.2" else "0.4.2-test.$testBuild"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    sourceSets["androidTest"].assets.directories.add("../examples/provider/src/main/res/raw")
    sourceSets["androidTest"].assets.directories.add("src/test/resources")
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    testImplementation(project(":lumix"))
    implementation(project(":camera-core"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.activity:activity-compose:1.13.0")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("net.engawapg.lib:zoomable:2.16.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
}

// Each variant consumes only its matching signed plugin APKs.
for (type in listOf("debug", "release")) {
    val suffix = type.replaceFirstChar { it.uppercase() }
    val bundle = tasks.register<Sync>("bundle${suffix}Plugins") {
        into(layout.buildDirectory.dir("generated/pluginAssets/$type"))
        fun plugin(module: String, flavor: String, id: String) {
            val name = module.removePrefix(":")
            val variantName = flavor.replaceFirstChar { it.uppercase() } + suffix
            dependsOn("$module:assemble$variantName")
            val path = listOf(flavor, type).filter { it.isNotEmpty() }
            val apk = "$name-${path.joinToString("-")}.apk"
            from(project(module).layout.buildDirectory.file("outputs/apk/${path.joinToString("/")}/$apk")) {
                into("plugins")
                rename { "$id.apk" }
            }
        }
        plugin(":gx85-provider", "", "gx85")
        plugin(":transfer-provider", "sony", "sony")
        plugin(":transfer-provider", "ezshare", "ezshare")
    }
    android.sourceSets.getByName(type).assets.directories.add(layout.buildDirectory.dir("generated/pluginAssets/$type").get().asFile.absolutePath)
    tasks.matching { it.name == "pre${suffix}Build" }.configureEach { dependsOn(bundle) }
}
