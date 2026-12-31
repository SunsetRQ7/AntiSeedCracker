import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    `java-library`
    alias(libs.plugins.shadow)
}

dependencies {
    implementation(project(":common"))

    compileOnly("org.spongepowered:spongeapi:${libs.versions.sponge.api.get()}")
    compileOnly(libs.packetevents.api)
    compileOnly(libs.packetevents.sponge)
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.key)
    compileOnly("com.google.inject:guice:7.0.0")

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.asm)
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("LICENSE")) {
        into("META-INF")
    }
}

val shadowJar = tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("AntiSeedCracker")
    archiveClassifier.set("Sponge")
    archiveVersion.set(project.version.toString())

    dependencies {
        include(project(":common"))
    }

    exclude("META-INF/*.SF")
    exclude("META-INF/*.DSA")
    exclude("META-INF/*.RSA")
    exclude("**/module-info.class")
    exclude("META-INF/maven/**")

    manifest {
        attributes(
            "Implementation-Title" to "AntiSeedCracker",
            "Implementation-Version" to project.version.toString(),
            "Implementation-Vendor" to "SunsetRQ7_"
        )
    }
}

tasks.named<Test>("test") {
    exclude("**/*IT.class")
}

val spongeJarTest = tasks.register<Test>("spongeJarTest") {
    description = "Runs ASM bytecode & metadata integrity checks against the shaded Sponge JAR."
    group = "verification"
    dependsOn(shadowJar)
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    include("**/*IT.class")
    systemProperty("sponge.jar", shadowJar.get().archiveFile.get().asFile.absolutePath)
}

tasks.named("check") {
    dependsOn(spongeJarTest)
}

tasks.named("assemble") {
    dependsOn(shadowJar)
}
