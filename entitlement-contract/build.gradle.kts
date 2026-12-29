plugins {
    `java-library`
}

description = "Pure Java 25 immutable contract types for the IAS Entitlement & Policy Platform"

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}
