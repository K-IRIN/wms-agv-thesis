import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    java
}

allprojects {
    group = "com.wmssim"
    version = "0.1.0-SNAPSHOT"

    repositories {
        // 本机离线的兜底：~/.m2 已有 Spring Boot / JUnit。
        // CI 的 m2 是空的，会自然回落到 Maven Central。
        mavenLocal()
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "java")

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-Xlint:all")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

// README 承诺 `./gradlew run`；转发到 app 模块。
tasks.register("run") {
    group = "application"
    description = "启动 wms-sim 服务（转发到 :app:run）"
    dependsOn(":app:run")
}
