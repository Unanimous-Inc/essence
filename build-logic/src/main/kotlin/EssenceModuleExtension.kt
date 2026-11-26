import org.gradle.api.Project

abstract class EssenceModuleExtension(private val project: Project) {
    val archiveFile = project.objects.fileProperty()
}
