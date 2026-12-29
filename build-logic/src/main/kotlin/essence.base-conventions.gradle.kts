import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    id("java")
    id("net.kyori.indra")
    id("net.kyori.indra.checkstyle")
    id("net.kyori.indra.publishing")
}

val baseExtension = extensions.create<EssenceBaseExtension>("essence", project)

val checkstyleVersion = "8.36.2"
val paperVersion = baseExtension.paperVersion
val paperTestVersion = "1.21.8-R0.1-SNAPSHOT"
val junit5Version = "5.12.2"
val junitPlatformVersion = "1.12.2"
val mockitoVersion = "5.18.0"

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:${junit5Version}")
    testImplementation("org.junit.platform:junit-platform-launcher:${junitPlatformVersion}")
    testImplementation("org.mockito:mockito-core:${mockitoVersion}")
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.76.1") {
        exclude(module = "paper-api")
        exclude(module = "spigot-api")
    }

    constraints {
        implementation("org.yaml:snakeyaml:1.28") {
            because("Bukkit API ships old versions, Configurate requires modern versions")
        }
    }
}

tasks.test {
    useJUnitPlatform()
    // The suite calls MockBukkit.load(Essence.class) 83 times in one JVM, and every one of those is a
    // full plugin startup whose config, locale, item DB and scheduler stay reachable for the rest of the
    // run. Gradle's 512 MB default heap is not enough for that: it ran out mid-suite on 2026-12-17 at
    // WorldSettingsTest (958 tests in, main at 7802086e) and at PermissionManagerMock (970 tests in,
    // d1898213), and both were green on a rerun. Measured against the same 980-test suite that day: a
    // 1024 MB cap passed but used 962 MB of it, so 2048 MB is roughly twice the live set and leaves room
    // for about twice the plugin loads we have. The key-screen classes pushed the suite past that on
    // 2026-12-29: main at 79d27aaf3 (run 52436109520) died at PermissibleBase.java:172 with
    // OutOfMemoryError: Java heap space, and a pull-request build of the same day died in Gradle Test
    // Executor 6. 4096 MB carries the grown suite; the next time this is reached the answer is to unload
    // what a test loaded.
    maxHeapSize = "4096m"
    testLogging {
        events("PASSED", "SKIPPED", "FAILED")
    }

    val testTmp = rootProject.layout.projectDirectory.dir("test-tmp").asFile
    doFirst {
        testTmp.mkdirs()
    }
    systemProperty("java.io.tmpdir", testTmp.absolutePath)
}

afterEvaluate {
    if (baseExtension.injectBukkitApi.get()) {
        dependencies {
            api("io.papermc.paper:paper-api:${paperVersion}")
            testImplementation("io.papermc.paper:paper-api:${paperTestVersion}")
        }

        configurations {
            testCompileClasspath {
                resolutionStrategy {
                    dependencySubstitution {
                        substitute( module("io.papermc.paper:paper-api"))
                            .using(module("io.papermc.paper:paper-api:$paperTestVersion"))
                    }
                }
            }
            testRuntimeClasspath {
                resolutionStrategy {
                    dependencySubstitution {
                        substitute( module("io.papermc.paper:paper-api"))
                            .using(module("io.papermc.paper:paper-api:$paperTestVersion"))
                    }
                }
            }
        }

        java {
            disableAutoTargetJvm()
        }
    }
    if (baseExtension.injectBstats.get()) {
        dependencies {
            implementation("org.bstats:bstats-bukkit:2.2.1")
        }
    }
}

tasks {
    // Version Injection
    processResources {
        // Always process resources if version string or git branch changes
        val fullVersion = rootProject.ext["FULL_VERSION"] as String
        val gitBranch = rootProject.ext["GIT_BRANCH"] as String
        inputs.property("fullVersion", fullVersion)
        inputs.property("gitBranch", gitBranch)
        filter<ReplaceTokens>(
            "beginToken" to "\${",
            "endToken" to "}",
            "tokens" to mapOf(
                "full.version" to fullVersion,
                "git.branch" to gitBranch
            )
        )
    }
    compileJava {
        options.compilerArgs.add("-Xlint:-deprecation")
    }
    javadoc {
        title = "${project.name} API (v${rootProject.ext["FULL_VERSION"]})"
        val options = options as? StandardJavadocDocletOptions ?: return@javadoc
        // No external link: javadoc fails the whole task when it cannot fetch a link's package list, and
        // https://hub.spigotmc.org/javadocs/spigot/ answered HTTP 522 on 2026-12-19 and took :Essence,
        // :EssenceDiscord and :EssenceXMPP javadoc down with it — on a tree whose tests were green, whose earlier run
        // had read three of those tasks from the build cache. Cross-references into Spigot's own classes are not
        // needed by this suite, so the link is gone rather than wrapped in a check that would need the network at
        // configuration time. The module's own doc errors still fail the task.
        options.addBooleanOption("Xdoclint:none", true)
    }
    withType<Jar> {
        archiveVersion.set(rootProject.ext["FULL_VERSION"] as String)
        manifest {
            attributes("paperweight-mappings-namespace" to "mojang")
        }
    }
    withType<Sign> {
        onlyIf { project.hasProperty("forceSign") }
    }
}

// Dependency caching
configurations.all {
    resolutionStrategy.cacheChangingModulesFor(5, "minutes")
}

// Select Paper in-dev adventure versions (for snapshot/pre-releases) when available
configurations.configureEach {
    resolutionStrategy.capabilitiesResolution.all {
        if (candidates.size >= 2) {
            val unstable = candidates.find { c -> c.id.displayName.startsWith("io.papermc") }
            val stable = candidates.find { c -> c.id.displayName.startsWith("net.kyori") }
            if (unstable != null && stable != null) {
                select(unstable)
            }
        }
    }
}

indra {
    checkstyle(checkstyleVersion)

    github("Essence", "Essence")
    gpl3OnlyLicense()

    publishReleasesTo("essx", "https://repo.essentialsx.net/releases/")
    publishSnapshotsTo("essx", "https://repo.example.com/essence/snapshots/")

    configurePublications {
        pom {
            description.set("The essential plugin suite for Minecraft servers.")
            url.set("https://example.com/essence")
            developers {
                developer {
                    id.set("mdcfe")
                    name.set("MD")
                    email.set("md@n3fs.co.uk")
                }
                developer {
                    id.set("pop4959")
                }
                developer {
                    id.set("JRoy")
                    name.set("Josh Roy")
                }
            }
            ciManagement {
                system.set("Jenkins")
                url.set("https://ci.ender.zone/job/Essence")
            }
        }
    }

    javaVersions {
        target(8)
        minimumToolchain(25)
        // Don't enforce running tests on Java 8; we only care about the release for compiling, not running tests
        strictVersions(false)
    }
}

// undo https://github.com/KyoriPowered/indra/blob/master/indra-common/src/main/kotlin/net/kyori/indra/IndraPlugin.kt#L57
extensions.getByType<BasePluginExtension>().archivesName.set(project.name)
