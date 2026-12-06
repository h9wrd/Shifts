plugins {
    java
    id("com.github.johnrengelman.shadow") version "8.1.1"
}

group = "com.weeklyevents"
version = "1.0.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
    maven("https://nexus.scarsz.me/content/groups/public/")
    maven("https://maven.maxhenkel.de/repository/public")
    maven("https://repo.codemc.io/repository/maven-public/")
    maven("https://nexus.neetgames.com/repository/maven-public/")
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly("com.github.NEZNAMY:TAB-API:5.0.3")
    compileOnly("com.discordsrv:discordsrv:1.30.5")
    compileOnly("com.gmail.nossr50.mcMMO:mcMMO:2.3.002") {
        isTransitive = false
    }
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.25")
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.shadowJar {
    archiveBaseName.set("Shifts")
    archiveVersion.set("1.0.0")
    archiveClassifier.set("")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}
