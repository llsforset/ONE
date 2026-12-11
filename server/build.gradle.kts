plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.lensen.one"
version = "0.1.0"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    // ORM：MyBatis-Plus（含租户隔离插件；3.5.9+ 拆分模块，拦截器需单独引入）
    implementation("com.baomidou:mybatis-plus-spring-boot3-starter:3.5.19")
    implementation("com.baomidou:mybatis-plus-extension:3.5.19")
    implementation("com.baomidou:mybatis-plus-jsqlparser:3.5.19")
    runtimeOnly("com.mysql:mysql-connector-j")

    // 数据库版本管理
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-mysql")

    // JWT（双 Token 方案）
    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

    // 接口限流（登录防爆破）
    implementation("com.bucket4j:bucket4j_jdk17-core:8.23.0")

    // 阿里云 EMAS 移动推送的服务端 SDK：调它的「高级推送」接口给设备发通知、发透传消息（见 push/EmasPushService）
    implementation("com.aliyun:push20160801:2.1.10")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}
