plugins {
    jacoco
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.kotlin.jpa)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

group = "com.neup"
version = "0.0.1"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

val mutationTool: Configuration by configurations.creating

dependencies {
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.security.oauth2.client)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.flyway.database.postgresql)
    implementation(libs.jackson.module.kotlin)
    implementation(libs.kotlin.reflect)
    implementation(libs.sentry)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)

    mutationTool(libs.pitest.command.line)
    mutationTool(libs.pitest.junit5.plugin)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

tasks.bootRun {
    systemProperty("spring.profiles.active", "local")
}

tasks.withType<Test> {
    useJUnitPlatform()
    systemProperty("spring.profiles.active", "test")
}

jacoco {
    toolVersion = libs.versions.jacoco.get()
}

tasks.jacocoTestReport {
    reports {
        csv.required = true
    }
}

// 틀리면 보안 사고나 데이터 손실로 이어지는 코드입니다. 바꾸면 mutation.yml의 paths도 함께 바꿉니다.
val mutationTargets = listOf(
    "com.neup.server.auth.*",
    "com.neup.server.common.proxy.*",
    "com.neup.server.common.ratelimit.*",
    "com.neup.server.moderation.Word*",
    "com.neup.server.purge.*"
)

// 고친 파일만 검사하면 빨리 끝나므로, PR에서는 고친 파일 목록을 받습니다. 대상에 맞는 파일이 없으면 모두 검사합니다.
val changedMutationTargets = providers.environmentVariable("MUTATION_FILES").getOrElse("").lines()
    .filter { it.startsWith("src/main/kotlin/") && it.endsWith(".kt") }
    .map { it.removePrefix("src/main/kotlin/").removeSuffix(".kt").replace('/', '.') }
    .filter { name -> mutationTargets.any { name.startsWith(it.removeSuffix("*")) } }
    .map { "$it*" }

tasks.register<JavaExec>("mutationTest") {
    group = "verification"
    description = "중요한 코드를 일부러 틀리게 바꿔 테스트가 알아채는지 확인합니다."
    val mainClasses = sourceSets.main.get().output.classesDirs
    val testClasspath = sourceSets.test.get().runtimeClasspath
    val classpathFile = layout.buildDirectory.file("tmp/mutationTest/classpath.txt").get().asFile
    val reportDirectory = layout.buildDirectory.dir("reports/mutation").get().asFile
    inputs.files(testClasspath)
    mainClass = "org.pitest.mutationtest.commandline.MutationCoverageReport"
    classpath = mutationTool
    args(
        "--classPathFile", classpathFile,
        "--mutableCodePaths", mainClasses.joinToString(","),
        "--sourceDirs", file("src/main/kotlin"),
        "--reportDir", reportDirectory,
        "--targetClasses", changedMutationTargets.ifEmpty { mutationTargets }.joinToString(","),
        "--targetTests", mutationTargets.joinToString(","),
        // Kotlin이 자동으로 넣는 null 검사와 로그는 바꿔도 의미가 없어 뺍니다.
        "--avoidCallsTo", "kotlin.jvm.internal,org.slf4j",
        "--jvmArgs", "-Dspring.profiles.active=test,-Xmx1g",
        "--threads", 4,
        // 바꿀 곳이 없는 파일(데이터 클래스 등)만 고친 PR이 실패하지 않게 합니다.
        "--failWhenNoMutations", false,
        "--outputFormats", "XML,HTML",
        "--timestampedReports", false
    )
    doFirst {
        classpathFile.parentFile.mkdirs()
        classpathFile.writeText(testClasspath.files.filter { it.exists() }.joinToString("\n"))
    }
}
