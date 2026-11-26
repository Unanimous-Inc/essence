plugins {
    id("essence.base-conventions")
    id("xyz.jpenilla.run-paper")
}

val moduleExtension = extensions.create<EssenceModuleExtension>("essenceModule", project)

tasks {
    runServer {
        minecraftVersion(RUN_PAPER_MINECRAFT_VERSION)
        runDirectory(rootProject.file("run"))
        javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
        if (project.name != "Essence") {
            pluginJars.from(rootProject.project(":Essence").the<EssenceModuleExtension>().archiveFile)
        }
    }
    jar {
        moduleExtension.archiveFile.set(archiveFile)
    }
    val copyJar = register<FileCopyTask>("copyJar") {
        fileToCopy.set(moduleExtension.archiveFile)
        destination.set(rootProject.layout.projectDirectory.dir(provider { "jars" }).flatMap {
            it.file(fileToCopy.map { file -> file.asFile.name })
        })
    }
    build {
        dependsOn(copyJar)
    }

    register<CommandDataTask>("commandData") {
        destination.set(rootProject.layout.projectDirectory.dir("generated").file("${project.name}-commands.json"))
        permissionDestination.set(rootProject.layout.projectDirectory.dir("generated").file("${project.name}-permissions.json"))
    }
}
