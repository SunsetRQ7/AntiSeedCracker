plugins {
    `java-library`
}

dependencies {
    compileOnly(libs.packetevents.api)
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.key)
    compileOnly(libs.gson)
    compileOnly("org.jetbrains:annotations:26.0.2")

    testImplementation(libs.packetevents.api)
    testImplementation(libs.adventure.api)
    testImplementation(libs.adventure.key)
    testImplementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.mockito.core)
    testImplementation(libs.asm)
}
