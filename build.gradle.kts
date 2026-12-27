import net.fabricmc.loom.configuration.IncludeConfigurations
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
    id("com.gradleup.shadow") version "9.4.2"
    id("maven-publish")
}

version = project.property("mod_version") as String
group = project.property("maven_group") as String

base {
    archivesName.set(project.property("archives_base_name") as String)
}

val targetJavaVersion = 25
java {
    toolchain.languageVersion = JavaLanguageVersion.of(targetJavaVersion)
    // Loom will automatically attach sourcesJar to a RemapSourcesJar task and to the "build" task
    // if it is present.
    // If you remove this line, sources will not be generated.
    withSourcesJar()
}

loom {
    
}

fabricApi {
    configureDataGeneration {
        client = true
    }
}

repositories {
    maven ("https://pkgs.dev.azure.com/djtheredstoner/DevAuth/_packaging/public/maven/v1") {
        content {
            includeGroup("me.djtheredstoner")
        }
    }

    maven("https://maven.teamresourceful.com/repository/maven-public/") {
        name = "Team Resourceful Maven"
        content {
            includeGroup("com.teamresourceful.resourcefulconfig")
            includeGroup("com.teamresourceful.resourcefulconfigkt")
        }
    }

    maven("https://maven.azureaaron.net/releases/") {
        name = "Aaron Maven (Render-Chest)"
        content {
            includeGroup("net.azureaaron")
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${project.property("minecraft_version")}")

    implementation("net.fabricmc:fabric-loader:${project.property("loader_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${project.property("kotlin_loader_version")}")

    implementation("net.fabricmc.fabric-api:fabric-api:${project.property("fabric_api_version")}")

    implementation("com.teamresourceful.resourcefulconfig:resourcefulconfig-fabric-${project.property("minecraft_version")}:${project.property("resourceful_config_version")}")
    val resourcefulConfigKt = "com.teamresourceful.resourcefulconfigkt:resourcefulconfigkt-26.1-rc-1:4.0.0-beta.1"
    implementation(resourcefulConfigKt)
    shadow(resourcefulConfigKt) { // TODO just use the dependency on the mod once (if) it becomes available on Modrinth
        isTransitive = false
    }

    val apiClient = "net.dungeon-hub.api:client:0.8.0"
    implementation(apiClient)
    shadow(apiClient) {
        isTransitive = true

        // Only swagger annotations (@Schema) use these, and they aren't needed at runtime
        exclude(group = "io.swagger.core.v3")
        exclude(group = "com.fasterxml.jackson.core")
        exclude(group = "com.fasterxml.jackson.dataformat")
        exclude(group = "com.fasterxml.jackson.datatype")
        exclude(group = "org.yaml")
        exclude(group = "jakarta.xml.bind")
        exclude(group = "jakarta.validation")
        exclude(group = "com.sun.activation")
        // Provided by Minecraft
        exclude(group = "org.apache.commons", module = "commons-lang3")
    }

    // Render Chest for Entity Glowing Mechanics: https://maven.azureaaron.net/#/releases/net/azureaaron/render-chest
    val renderChest = "net.azureaaron:render-chest:${project.property("render_chest_version")}"
    implementation(renderChest)
    include(renderChest)

    runtimeOnly("me.djtheredstoner:DevAuth-fabric:1.2.2")

    //Testing
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
    testImplementation(kotlin("test"))
}

tasks.processResources {
    inputs.property("version", project.version)
    inputs.property("minecraft_version", project.property("minecraft_version"))
    inputs.property("loader_version", project.property("loader_version"))
    filteringCharset = "UTF-8"

    filesMatching("fabric.mod.json") {
        expand(
            "version" to project.version,
            "minecraft_version" to project.property("minecraft_version")!!,
            "loader_version" to project.property("loader_version")!!,
            "kotlin_loader_version" to project.property("kotlin_loader_version")!!,
            "resourceful_config_version" to project.property("resourceful_config_version")!!
        )
    }
}

tasks.withType<JavaCompile>().configureEach {
    // ensure that the encoding is set to UTF-8, no matter what the system default is
    // this fixes some edge cases with special characters not displaying correctly
    // see http://yodaconditions.net/blog/fix-for-java-file-encoding-problems-with-gradle.html
    // If Javadoc is generated, this must be specified in that task too.
    options.encoding = "UTF-8"
    options.release.set(targetJavaVersion)
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.fromTarget(targetJavaVersion.toString()))
}

tasks.jar {
    from("LICENSE") {
        rename { "${it}_${project.base.archivesName.get()}" }
    }
}

// Configure shadow jar to bundle dependencies
tasks.shadowJar {
    archiveClassifier.set("") // No classifier so it becomes the main jar
    configurations = listOf(project.configurations.shadow.get())

    // Exclude ONLY libraries provided by fabric-language-kotlin
    exclude("org/jetbrains/kotlin/**")
    exclude("kotlin/**")
    exclude("kotlinx/coroutines/**")
    exclude("kotlinx/serialization/**")
    exclude("kotlinx/atomicfu/**")
    exclude("kotlinx/datetime/**")
    exclude("kotlinx/io/**")

    // Exclude unnecessary libraries
    exclude("io/swagger/**")
    exclude("org/jetbrains/annotations/**")
    exclude("org/intellij/**")
    exclude("com/google/errorprone/**")
    exclude("org/slf4j/**")

    // Relocate ALL other dependencies to avoid conflicts
    relocate("com.squareup.moshi", "net.dungeonhub.carryhelper.libs.moshi")
    relocate("com.squareup.okio", "net.dungeonhub.carryhelper.libs.okio")
    relocate("okio", "net.dungeonhub.carryhelper.libs.okio")
    relocate("okhttp3", "net.dungeonhub.carryhelper.libs.okhttp3")
    relocate("io.ktor", "net.dungeonhub.carryhelper.libs.ktor")
    relocate("com.hypercubetools", "net.dungeonhub.carryhelper.libs.hypercubetools")
    relocate("com.google.gson", "net.dungeonhub.carryhelper.libs.gson")
    relocate("com.fasterxml.jackson", "net.dungeonhub.carryhelper.libs.jackson")
    relocate("jakarta", "net.dungeonhub.carryhelper.libs.jakarta")
    relocate("org.apache.commons", "net.dungeonhub.carryhelper.libs.apache.commons")
    relocate("org.yaml.snakeyaml", "net.dungeonhub.carryhelper.libs.snakeyaml")
    relocate("dev.kord", "net.dungeonhub.carryhelper.libs.kord")
    relocate("dev.kordex.i18n", "net.dungeonhub.carryhelper.libs.kordex-i18n")
    relocate("io.github.oshai.kotlinlogging", "net.dungeonhub.carryhelper.libs.kotlinlogging")
    relocate("com.teamresourceful.resourcefulconfigkt", "net.dungeonhub.carryhelper.libs.resourcefulconfigkt")

    from("LICENSE") {
        rename { "${it}_${project.base.archivesName.get()}" }
    }

    archiveClassifier = project.property("minecraft_version").toString()
}

// Loom nests include() dependencies (JAR-in-JAR) via the default jar task, which is disabled
// here in favor of the shadow jar. Point Loom's own nesting at the shadow jar instead: it adds
// the jars to META-INF/jars and the matching "jars" entries to fabric.mod.json inside the jar.
IncludeConfigurations.nestJars(project, tasks.shadowJar, configurations.named("include"))

// Make jar task depend on shadowJar
tasks.jar {
    dependsOn(tasks.shadowJar)
    enabled = false // Disable regular jar, use shadow jar instead
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

// configure the maven publication
publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = project.property("archives_base_name") as String
            from(components["java"])
        }
    }

    // See https://docs.gradle.org/current/userguide/publishing_maven.html for information on how to set up publishing.
    repositories {
        // Add repositories to publish to here.
        // Notice: This block does NOT have the same function as the block in the top level.
        // The repositories here will be used for publishing your artifact, not for
        // retrieving dependencies.
    }
}
