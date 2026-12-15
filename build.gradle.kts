import com.android.build.api.dsl.ApplicationExtension


plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.21" apply false
    id("com.android.application") version "9.1.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
}

// The host accepts only plugins signed with its own certificate.
configure(listOf(project(":app"), project(":gx85-provider"), project(":transfer-provider"), project(":sonycam-provider"))) {
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<ApplicationExtension> {
            val secrets = listOf("STORE_FILE", "STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
                .associateWith { System.getenv("CAMFERRY_$it") }
            val keyFile = secrets["STORE_FILE"]?.let { file(it) }
            buildTypes.getByName("release").signingConfig = signingConfigs.create("release") {
                storeFile = keyFile
                storePassword = secrets["STORE_PASSWORD"]
                keyAlias = secrets["KEY_ALIAS"]
                keyPassword = secrets["KEY_PASSWORD"]
            }

            val configured = secrets.values.all { !it.isNullOrBlank() }
            val checkSigning = tasks.register("checkReleaseSigning") {
                doLast {
                    if (!configured || keyFile?.isFile != true || !keyFile.canRead()) {
                        throw GradleException("请用 python3 scripts/release.py build 1.0.0 构建签名包")
                    }
                }
            }
            tasks.matching { it.name.startsWith("pre") && it.name.endsWith("ReleaseBuild") }
                .configureEach { dependsOn(checkSigning) }
        }
    }
}
