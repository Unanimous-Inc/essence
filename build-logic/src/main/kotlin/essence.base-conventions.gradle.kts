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

val diagCap = "1024m"
val gcLog = layout.buildDirectory.file("heap-diag-gc.log")
val heapDiagReport = tasks.register("heapDiagReport") {
    doLast {
        val log = gcLog.get().asFile
        if (!log.exists()) {
            println("HeapDiag: no gc log written")
            return@doLast
        }
        val pattern = Regex("""(\d+)M->(\d+)M\((\d+)M\)""")
        var peakUsed = 0L
        var peakAfter = 0L
        var peakCapacity = 0L
        var collections = 0
        var fullCollections = 0
        log.readLines().forEach { line ->
            val match = pattern.find(line) ?: return@forEach
            collections++
            peakUsed = maxOf(peakUsed, match.groupValues[1].toLong())
            peakAfter = maxOf(peakAfter, match.groupValues[2].toLong())
            peakCapacity = maxOf(peakCapacity, match.groupValues[3].toLong())
            if (line.contains("Pause Full")) {
                fullCollections++
            }
        }
        println(
            "HeapDiag: cap=$diagCap peakUsed=${peakUsed}M maxPostGc=${peakAfter}M " +
                "peakCapacity=${peakCapacity}M collections=$collections full=$fullCollections"
        )
    }
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = diagCap
    jvmArgs("-Xlog:gc:file=${gcLog.get().asFile.absolutePath}")
    finalizedBy(heapDiagReport)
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
        options.links(
            "https://hub.spigotmc.org/javadocs/spigot/"
        )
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
