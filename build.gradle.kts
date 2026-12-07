// Root build: shared conventions only. Each service owns its own plugins and dependencies.
plugins {
    id("org.springframework.boot") version "4.2.0" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

subprojects {
    group = "com.zurigeo"
    version = "0.1.0"

    repositories { mavenCentral() }

    // Boot services ship one executable jar; skip the "-plain" jar so the Dockerfile glob is unambiguous.
    plugins.withId("org.springframework.boot") {
        tasks.named<Jar>("jar") { enabled = false }
    }

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain { languageVersion = JavaLanguageVersion.of(21) }
        }
        tasks.withType<JavaCompile>().configureEach {
            options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing,-serial"))
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}
