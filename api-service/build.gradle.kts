plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

description = "IAS Entitlement & Policy Platform API Service (Pure Java 25, Spring Boot 4.2.0, Spring Security 7.2.0)"

dependencies {
    // Pure Java 25 contract ONLY — entitlement-mappings-kotlin is NEVER on the compile/runtime classpath;
    // it is loaded dynamically from policy.jar.path via URLClassLoader.
    implementation(project(":entitlement-contract"))

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-liquibase")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.3.1")

    // H2 for local & test profiles; Oracle JDBC for prod / openshift
    runtimeOnly("com.h2database:h2")
    runtimeOnly("com.oracle.database.jdbc:ojdbc11")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.security:spring-security-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

// Ensure the compiled Kotlin DSL policy JAR + .sha256 are built before running or testing api-service locally
tasks.named("test") {
    dependsOn(":entitlement-mappings-kotlin:assemble")
}

tasks.named("bootRun") {
    dependsOn(":entitlement-mappings-kotlin:assemble")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
