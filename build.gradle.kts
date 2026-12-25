subprojects {
    apply(plugin = "java-library")
    group = "me.ihqqq"
    version = rootProject.version

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://maven.enginehub.org/repo/")
        maven("https://repo.codemc.io/repository/maven-releases/") { content { includeGroup("com.github.retrooper") } }
        maven("https://jitpack.io") { content { includeGroup("com.github.GriefPrevention") } }
    }

    val release = providers.gradleProperty("javaRelease").get().toInt()
    tasks.withType<JavaCompile>().configureEach {
        options.release.set(release)
        options.encoding = "UTF-8"
    }
    tasks.withType<Test>().configureEach { useJUnitPlatform() }
}
