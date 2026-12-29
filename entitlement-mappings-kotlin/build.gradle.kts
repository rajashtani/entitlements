import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

plugins {
    `java-library`
    kotlin("jvm") version "2.4.21"
}

description = "Standalone build-time compiled Kotlin DSL policy JAR implementing EntitlementEvaluator"

dependencies {
    // Provided by api-service parent classloader at runtime
    compileOnly(project(":entitlement-contract"))

    testImplementation(project(":entitlement-contract"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

tasks.test {
    useJUnitPlatform()
}

// Standalone policy JAR bundling kotlin-stdlib (excluding entitlement-contract) so pure-Java api-service
// can load it via URLClassLoader without adding any Kotlin dependency to api-service.
val policyJar = tasks.register<Jar>("policyJar") {
    group = "build"
    description = "Builds the standalone policy JAR with kotlin-stdlib for URLClassLoader loading"
    archiveFileName.set("entitlement-mappings.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    from(sourceSets.main.get().output)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") && !it.name.startsWith("entitlement-contract") }
            .map { zipTree(it) }
    }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
    }

    manifest {
        attributes(
            "Implementation-Title" to "IAS Entitlement Mappings (Compiled Kotlin DSL)",
            "Implementation-Version" to project.version.toString()
        )
    }
}

val policyJarChecksum = tasks.register("policyJarChecksum") {
    group = "build"
    description = "Generates SHA-256 checksum file for entitlement-mappings.jar"
    dependsOn(policyJar)

    val jarFile = policyJar.flatMap { it.archiveFile }
    val checksumFile = layout.buildDirectory.file("libs/entitlement-mappings.jar.sha256")

    inputs.file(jarFile)
    outputs.file(checksumFile)

    doLast {
        val bytes = jarFile.get().asFile.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = digest.joinToString("") { "%02x".format(it) }
        checksumFile.get().asFile.writeText("$hex  entitlement-mappings.jar\n")
    }
}

val exportCapabilitiesManifest = tasks.register<JavaExec>("exportCapabilitiesManifest") {
    group = "build"
    description = "Exports capabilities.json manifest from compiled Kotlin DSL mappings"
    dependsOn(tasks.classes)

    val outFile = layout.buildDirectory.file("generated/capabilities/capabilities.json")
    outputs.file(outFile)

    classpath = sourceSets.main.get().runtimeClasspath + configurations.compileClasspath.get()
    mainClass.set("com.ias.entitlement.mappings.CapabilitiesManifestExporterKt")
    args(outFile.get().asFile.absolutePath)
}

tasks.assemble {
    dependsOn(policyJar, policyJarChecksum, exportCapabilitiesManifest)
}
