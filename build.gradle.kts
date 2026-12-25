import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType

plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.book-of-time"
version = "1.7.1"

java {
    toolchain {
        // IDEA 2026.3 platform classes are compiled for Java 25 (class file v69),
        // so the build must run on JDK 25 to read them
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Build against the locally installed IDEA to avoid downloading a full IDE
        local("D:/Program Files/idea-2026.3.2.win")
        // Java PSI and inspection APIs live in the bundled Java plugin
        bundledPlugin("com.intellij.java")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
            untilBuild = provider { null }
        }
    }
}
