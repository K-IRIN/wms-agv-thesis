plugins {
    `java-library`
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

/**
 * 依赖方向守卫：kernel 是零框架的纯 Java 模块。
 * 一旦有人把 Spring / 数据库驱动加进 classpath，`./gradlew build` 直接失败。
 */
val verifyNoForbiddenDeps = tasks.register("verifyNoForbiddenDeps") {
    group = "verification"
    description = "kernel 禁止 Spring / JDBC / 存储驱动依赖"

    doLast {
        val forbiddenPrefixes = listOf(
            "org.springframework",
            "org.flywaydb",
            "org.xerial",
            "com.h2database",
            "org.postgresql",
            "com.mysql",
        )
        val runtime = configurations.getByName("runtimeClasspath")
        val offenders = runtime.resolvedConfiguration.resolvedArtifacts
            .map { it.moduleVersion.id.toString() }
            .filter { id -> forbiddenPrefixes.any { prefix -> id.startsWith(prefix) } }

        check(offenders.isEmpty()) {
            "kernel 必须保持零框架、零存储依赖，发现禁用依赖: $offenders"
        }
    }
}

tasks.named("check") {
    dependsOn(verifyNoForbiddenDeps)
}
