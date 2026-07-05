plugins {
    java
}

group = "au.com.addstar"
version = "1.0.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")       // Paper API
    maven("https://repo.xenondevs.xyz/releases/")                    // (transitive, harmless)
    maven("https://repo.codemc.io/repository/maven-public/")         // QuickShop-Hikari API
    maven("https://jitpack.io")
}

dependencies {
    // Paper API — target 1.21.10 (Survival)
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")

    // Slimefun fork — local jar (not published to a public repo)
    compileOnly(files("libs/Slimefun-5.0.4.jar"))

    // QuickShop-Hikari API — shop detection only
    compileOnly("com.ghostchu:quickshop-api:6.2.0.8")

    // GriefPrevention — local jar (claim enumeration for the claim sweeper).
    // No published API artifact for this build, so compile against the server jar.
    compileOnly(files("libs/GriefPrevention.jar"))
}

tasks.processResources {
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
}
