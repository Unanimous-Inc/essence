import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.property

abstract class EssenceBaseExtension(private val project: Project) {
    val injectBukkitApi: Property<Boolean> = project.objects.property<Boolean>().convention(true)
    val injectBstats: Property<Boolean> = project.objects.property<Boolean>().convention(true)

    val paperVersion: String = "26.4.build.66-alpha"
}
