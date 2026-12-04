plugins {
    kotlin("jvm") version "2.4.20"
    id("maven-publish")
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

group = "io.terslenk.dialoGui"
version = "1.0-SNAPSHOT"
description = "A Kotlin DSL, runtime, and visual web editor for layered resource-pack-backed Paper dialogs."

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.xenondevs.xyz/releases")
}

dependencies {
    paperweight.paperDevBundle("26.3.build.241-stable")
    implementation("xyz.xenondevs.tessera:tessera:0.1.3")
    testImplementation(kotlin("test"))
}

java {
    withSourcesJar()
    withJavadocJar()
}

kotlin {
    jvmToolchain(25)
}

configurations.matching { it.isCanBeResolved }.all {
    attributes {
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.withType<Javadoc>().configureEach {
    (options as? StandardJavadocDocletOptions)?.addStringOption("Xdoclint:none", "-quiet")
}

// Include the baseline pack textures/fonts in the JAR so DialoGuiPack.create() and the
// demo plugin work out of the box without an external resourcepack directory.
tasks.processResources {
    from(layout.projectDirectory.dir("resourcepack")) {
        into("dialo_gui/demo-pack")
    }
}

// Library-only JAR excluding the Paper demo plugin descriptor, plugin loader, and demo commands.
// Useful when shading DialoGui into another Paper plugin via shadowJar.
val libraryJar = tasks.register<Jar>("libraryJar") {
    archiveClassifier.set("library")
    from(sourceSets.main.get().output)
    exclude(
        "paper-plugin.yml",
        "io/terslenk/dialoGui/DialoGuiPluginLoader*.class",
        "io/terslenk/dialoGui/demo/**",
        "dialo_gui/demo-layout/**"
    )
}

tasks.assemble {
    dependsOn(libraryJar)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifact(libraryJar)

            pom {
                name.set("DialoGui")
                description.set(project.description)
                url.set("https://github.com/TerslenK/DialoGui")

                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }

                developers {
                    developer {
                        id.set("TerslenK")
                        name.set("TerslenK")
                    }
                }

                scm {
                    connection.set("scm:git:git://github.com/TerslenK/DialoGui.git")
                    developerConnection.set("scm:git:ssh://github.com/TerslenK/DialoGui.git")
                    url.set("https://github.com/TerslenK/DialoGui")
                }
            }
        }
    }
}
