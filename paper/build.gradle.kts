plugins {
    id("com.gradleup.shadow") version "9.0.0"
    id("xyz.jpenilla.run-paper") version "3.0.2"
}

dependencies {
    implementation(project(":core"))
    implementation(project(":api"))
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paperApi").get()}")
    // Chỉ cần API lõi. Tắt transitive để WorldEdit không ép Guava/Gson/fastutil cũ hơn Paper.
    compileOnly("com.sk89q.worldedit:worldedit-core:7.3.9") { isTransitive = false }
    // Adapter WorldGuard; cũng tắt transitive vì lý do trên
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:7.3.9") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-core:7.0.9") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:7.0.9") { isTransitive = false }
    compileOnly("com.github.GriefPrevention:GriefPrevention:16.18.2") { isTransitive = false }
    compileOnly("com.github.retrooper:packetevents-api:2.14.0") { isTransitive = false }
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0") { isTransitive = false }
    // Server tự tải lúc chạy, xem "libraries" trong plugin.yml
    compileOnly("com.zaxxer:HikariCP:5.1.0") { isTransitive = false }

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filesMatching("plugin.yml") { expand(props) }
    }
    shadowJar {
        archiveBaseName.set("GhostBuild")
        archiveClassifier.set("")
    }
    build { dependsOn(shadowJar) }
    runServer { minecraftVersion(providers.gradleProperty("runMinecraft").get()) }
}
