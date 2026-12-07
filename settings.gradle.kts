plugins {
    // Lets Gradle download a JDK 21 if the machine has none (keeps the repo buildable anywhere).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "ghana-minerals-geodata"

include("event-contracts", "enforcement-service", "notification-service", "vessel-tracking-service")
