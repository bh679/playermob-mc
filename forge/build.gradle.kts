@file:Suppress("UnstableApiUsage")

import java.util.jar.JarFile

plugins {
    id("dev.architectury.loom")
    id("architectury-plugin")
    id("com.gradleup.shadow")
}

val loader = prop("loom.platform")!!
val mc = stonecutter.current.version
val common: Project = requireNotNull(stonecutter.node.sibling("")?.project) {
    "No common project for $project"
}

val forgeVersion = when (mc) {
    "1.20.1" -> "1.20.1-47.4.20"
    else     -> "1.21.1-52.1.14"
}
// mods.toml metadata ranges, per MC version.
val minecraftRange = when (mc) {
    "1.20.1" -> "[1.20.1]"
    else     -> "[1.21.1]"
}
val forgeLoaderRange = when (mc) {
    "1.20.1" -> "[47,)"
    else     -> "[51,)"
}

val MIXIN_CONFIG = "playermob.mixins.json"

version = "${common.mod.version}+$mc"
base {
    archivesName.set("${common.mod.id}-$loader")
}
architectury {
    platformSetupLoomIde()
    forge()
}

// Accept the Mojang mappings license before officialMojangMappings() finalizes it.
loom {
    silentMojangMappingsLicense()
}

repositories {
    mavenCentral()
    // Intermediary mappings only live on maven.fabricmc.net. Without this Gradle asks Maven
    // Central (incl. the copy Loom registers) first, and Central's rate limit (HTTP 429) on
    // shared CI runners fails the build instead of falling through to the Fabric maven.
    // exclusiveContent pins the module to one repo across ALL of the project's repositories.
    exclusiveContent {
        forRepository { maven("https://maven.fabricmc.net/") }
        filter { includeModule("net.fabricmc", "intermediary") }
    }
    maven("https://maven.minecraftforge.net/")
}

val commonBundle: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
val shadowBundle: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

configurations {
    compileClasspath.get().extendsFrom(commonBundle)
    runtimeClasspath.get().extendsFrom(commonBundle)
    get("developmentForge").extendsFrom(commonBundle)
}

// Architectury Loom 1.13's Forge dev launch pulls in net.fabricmc:fabric-log4j-util
// (a shaded copy of terminalconsoleappender) via dev-launch-injector. Forge already
// bundles terminalconsoleappender, so both modules end up on the module path and JPMS
// rejects the configuration. Exclude the Fabric copy.
configurations.all {
    exclude(group = "net.fabricmc", module = "fabric-log4j-util")
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    "forge"("net.minecraftforge:forge:$forgeVersion")

    commonBundle(project(common.path, "namedElements")) { isTransitive = false }
    shadowBundle(project(common.path, "transformProductionForge")) { isTransitive = false }

}

loom {
    forge {
        convertAccessWideners = true
        // Forge (47 for 1.20.1, 52 for 1.21.1) only loads mixin configs listed in the jar
        // manifest's `MixinConfigs` attribute — it ignores the `[[mixins]]` mods.toml block
        // that NeoForge reads. Without this every PlayerMob mixin (natural spawning included)
        // is silently inactive on Forge. Loom writes the manifest entry + dev run args.
        mixinConfig(MIXIN_CONFIG)
    }
    runConfigs.all {
        isIdeConfigGenerated = true
        runDir = "../../../run/$loader"
    }
}

java {
    withSourcesJar()
    val javaVersion = if (stonecutter.eval(mc, ">=1.20.5")) JavaVersion.VERSION_21 else JavaVersion.VERSION_17
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.shadowJar {
    exclude("fabric.mod.json", "architectury.common.json")
    configurations = listOf(shadowBundle)
    archiveClassifier = "dev-shadow"
}

tasks.remapJar {
    input = tasks.shadowJar.get().archiveFile
    archiveClassifier = null
    dependsOn(tasks.shadowJar)
    // Guard: a Forge jar whose manifest doesn't register the mixin config loads with every
    // mixin off and no error — fail the build instead of shipping that again.
    doLast {
        val jar = archiveFile.get().asFile
        val configs = JarFile(jar).use { it.manifest?.mainAttributes?.getValue("MixinConfigs") }
        if (configs == null || MIXIN_CONFIG !in configs.split(",").map { it.trim() }) {
            throw GradleException("${jar.name}: manifest MixinConfigs is '$configs' — missing $MIXIN_CONFIG")
        }
    }
}

tasks.jar {
    archiveClassifier = "dev"
}

tasks.processResources {
    expandProps(listOf("META-INF/mods.toml"),
        "version" to common.mod.version,
        "forge_version" to forgeVersion,
        "minecraft_range" to minecraftRange,
        "forge_loader_range" to forgeLoaderRange,
        "mod_license" to common.mod.license,
        "mod_name" to common.mod.name,
        "mod_description" to common.mod.description,
        "mod_authors" to common.mod.authors,
    )
}

tasks.build {
    group = "versioned"
    description = "Must run through 'chiseledBuild'"
}

tasks.register<Copy>("buildAndCollect") {
    group = "versioned"
    description = "Must run through 'chiseledBuild'"
    from(tasks.remapJar.get().archiveFile, tasks.remapSourcesJar.get().archiveFile)
    into(rootProject.layout.buildDirectory.dir("libs/${common.mod.version}/$loader"))
    dependsOn("build")
}
