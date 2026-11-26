plugins {
    id("essence.module-conventions")
    id("com.gradleup.shadow")
}

tasks {
    jar {
        archiveClassifier.set("unshaded")
    }
    shadowJar {
        archiveClassifier.set(null as String?)
    }
}

extensions.configure<EssenceModuleExtension> {
    archiveFile.set(tasks.shadowJar.flatMap { it.archiveFile })
}
