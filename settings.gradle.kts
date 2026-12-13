pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("io.quarkus") version providers.gradleProperty("quarkusVersion").get()
    }
}

rootProject.name = "jandaira-back"
