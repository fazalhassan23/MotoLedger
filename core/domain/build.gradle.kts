plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin { jvmToolchain(17) }

dependencies {
    api(libs.kotlinx.serialization.json)
    implementation(libs.bouncycastle.prov)
    testImplementation(libs.junit)
}

tasks.test {
    useJUnit()
    finalizedBy(tasks.jacocoTestReport)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

tasks.jacocoTestReport {
    reports { xml.required.set(true); html.required.set(true) }
}
