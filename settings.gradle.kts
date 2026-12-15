pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "CamFerry"
include(":app")
include(":camera-core")
include(":demo-provider")
project(":demo-provider").projectDir = file("examples/provider")
include(":lumix")
include(":gx85-provider")
project(":gx85-provider").projectDir = file("plugins/gx85")
include(":transfer-provider")
project(":transfer-provider").projectDir = file("plugins/transfer")
include(":sonycam-provider")
project(":sonycam-provider").projectDir = file("plugins/sonycam")
