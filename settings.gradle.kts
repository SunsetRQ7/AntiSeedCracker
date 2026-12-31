pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://repo.spongepowered.org/repository/maven-public/")
    }
}

rootProject.name = "AntiSeedCracker"

include(
    "common",
    "bukkit",
    "sponge"
)
