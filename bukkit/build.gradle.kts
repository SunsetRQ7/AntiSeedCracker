import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    `java-library`
    alias(libs.plugins.shadow)
}

configurations.configureEach {
    if (name == "compileClasspath" || name == "testCompileClasspath" || name == "testRuntimeClasspath") {
        attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

dependencies {
    implementation(project(":common"))

    compileOnly(libs.folia.api)
    compileOnly(libs.guava)
    compileOnly(libs.gson)

    implementation(libs.packetevents.spigot)
    implementation(libs.adventure.api)
    implementation(libs.adventure.key)
    implementation(libs.adventure.minimessage)
    implementation(libs.adventure.legacy)
    implementation(libs.adventure.gson)
    implementation(libs.adventure.plain)
    implementation(libs.adventure.slf4j)
    implementation(libs.bstats.bukkit)

    testImplementation(libs.folia.api)
    testImplementation(libs.guava)
    testImplementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.mockito.core)
    testImplementation(libs.asm)
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("LICENSE")) {
        into("META-INF")
    }
}

val shadowJar = tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("AntiSeedCracker")
    archiveClassifier.set("Bukkit")
    archiveVersion.set(project.version.toString())

    dependencies {
        exclude(dependency("io.netty:.*"))
        exclude(dependency("org.slf4j:.*"))
        exclude(dependency("com.google.auto.service:.*"))
        exclude(dependency("org.jetbrains:annotations"))
        exclude(dependency("org.jspecify:jspecify"))
    }

    relocate("com.github.retrooper.packetevents", "me.sunsetrqsv.antiseedcracker.lib.packetevents")
    relocate("io.github.retrooper.packetevents", "me.sunsetrqsv.antiseedcracker.lib.packetevents.impl")
    relocate("net.kyori.examination", "me.sunsetrqsv.antiseedcracker.lib.examination")
    relocate("net.kyori.adventure", "me.sunsetrqsv.antiseedcracker.lib.adventure")
    relocate("net.kyori.option", "me.sunsetrqsv.antiseedcracker.lib.option")
    relocate("org.bstats", "me.sunsetrqsv.antiseedcracker.lib.bstats")

    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()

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

tasks.named("assemble") {
    dependsOn(shadowJar)
}

val shadedJarTest = tasks.register<Test>("shadedJarTest") {
    description = "Verifies shaded Bukkit JAR bytecode (<= Java 21 / major 65) and relocations."
    group = "verification"
    dependsOn(shadowJar)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/ShadedJarIntegrityIT.class")
    systemProperty("shaded.jar", shadowJar.get().archiveFile.get().asFile.absolutePath)
}

tasks.named<Test>("test") {
    exclude("**/ShadedJarIntegrityIT.class")
}

tasks.named("check") {
    dependsOn(shadedJarTest)
}
