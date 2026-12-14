plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.project"
version = "0.0.1-SNAPSHOT"
description = "Project template - Spring Boot backend"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

configurations {
    compileOnly {
        extendsFrom(configurations.annotationProcessor.get())
    }
}

repositories {
    // 폐쇄망: 사내 Nexus mirror 로 교체 (docs/AIRGAP.md)
    mavenCentral()
}

// Spring Boot BOM 이 관리하지 않는 3rd-party 버전
val mybatisStarterVersion = "4.1.0"
val springdocVersion = "3.3.0"
val shedlockVersion = "7.12.0"
val poiVersion = "5.5.1"

dependencies {
    // --- Web / API ---
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$springdocVersion")

    // --- Security (JWT: Spring Security OAuth2 Resource Server + Nimbus) ---
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")

    // --- Persistence: JPA + MyBatis (같은 DataSource / 같은 트랜잭션) ---
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.mybatis.spring.boot:mybatis-spring-boot-starter:$mybatisStarterVersion")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    implementation("org.flywaydb:flyway-mysql")
    runtimeOnly("com.mysql:mysql-connector-j")
    implementation("org.flywaydb:flyway-database-oracle")
    runtimeOnly("com.oracle.database.jdbc:ojdbc11")

    // --- Batch / Scheduling ---
    implementation("org.springframework.boot:spring-boot-starter-batch-jdbc")
    implementation("net.javacrumbs.shedlock:shedlock-spring:$shedlockVersion")
    implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc-template:$shedlockVersion")

    // --- Utils ---
    implementation("org.apache.poi:poi-ooxml:$poiVersion")

    // --- Lombok / Processors ---
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    // --- Test ---
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-mysql")
    testCompileOnly("com.mysql:mysql-connector-j")
    testImplementation("org.testcontainers:testcontainers-oracle-free")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test> {
    // Docker 가 없는 환경에서는 통합테스트 제외: ./gradlew test -PexcludeIntegration
    val excludeIntegration = project.hasProperty("excludeIntegration")
    useJUnitPlatform {
        if (excludeIntegration) excludeTags("integration")
    }
    // 셸 스크립트 테스트(DockerEntrypointTest, HealthcheckScriptTest) 대상: 스크립트만 바뀌어도 테스트를 다시 실행
    inputs.files("docker-entrypoint.sh", "healthcheck.sh")
}

tasks.register<Test>("mysqlTest") {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("test.mysql", "true")
    // 운영과 같은 mysql 프로필 설정(application-mysql.yml)으로 실행한다
    systemProperty("spring.profiles.include", "mysql")
    filter {
        includeTestsMatching("*AttachmentCleanupServiceIntegrationTest")
        includeTestsMatching("*UserAdminIntegrationTest")
        includeTestsMatching("*DatabaseBehaviorIntegrationTest")
        includeTestsMatching("*MigrationParityIntegrationTest")
        includeTestsMatching("*PasswordChangeIntegrationTest")
        includeTestsMatching("*BatchRunIntegrationTest")
        includeTestsMatching("*NoticeArchiveBatchIntegrationTest")
        includeTestsMatching("*AuditLogWriterIntegrationTest")
        includeTestsMatching("*AuditLogApiIntegrationTest.verifyValidChain")
        includeTestsMatching("*AuditLogApiIntegrationTest.targetLikeEscapesWildcards")
    }
}

// 개발 실행(make be): 프로필을 정하지 않았으면 local. 운영 jar 에는 기본 프로필이 없다 (application.yml)
tasks.bootRun {
    if (System.getenv("SPRING_PROFILES_ACTIVE").isNullOrBlank()) {
        systemProperty("spring.profiles.active", "local")
    }
}

tasks.register<Test>("oracleTest") {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("test.oracle", "true")
    systemProperty("spring.profiles.include", "oracle")
    filter {
        includeTestsMatching("*AttachmentCleanupServiceIntegrationTest")
        includeTestsMatching("*UserAdminIntegrationTest")
        includeTestsMatching("*DatabaseBehaviorIntegrationTest")
        includeTestsMatching("*PasswordChangeIntegrationTest")
        includeTestsMatching("*BatchRunIntegrationTest")
        includeTestsMatching("*BatchHistoryIntegrationTest")
        includeTestsMatching("*NoticeArchiveBatchIntegrationTest")
        includeTestsMatching("*NoticeIntegrationTest")
        includeTestsMatching("*AuditLogWriterIntegrationTest")
        includeTestsMatching("*AuditLogApiIntegrationTest.verifyValidChain")
        includeTestsMatching("*AuditLogApiIntegrationTest.targetLikeEscapesWildcards")
    }
}

tasks.bootJar {
    archiveFileName = "app.jar"
}

tasks.jar {
    enabled = false
}
