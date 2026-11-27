import net.kyori.indra.git.IndraGitExtension
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.gradle.api.Project
import org.gradle.kotlin.dsl.findByType

object GitUtil {
    @JvmStatic
    fun commitsSinceLastTag(project: Project): Int? {
        val indraGit = project.extensions.findByType(IndraGitExtension::class)?.takeIf {
            it.isPresent && it.tags().isNotEmpty()
        } ?: return null
        val git = indraGit.git() ?: return null

        val tags = indraGit.tags()
        var depth = 0
        val walk = RevWalk(git.repository)
        try {
            var commit = walk.parseCommit(indraGit.commit())
            while (true) {
                for (tag in tags) {
                    if (walk.parseCommit(tag.leaf.objectId) == commit) {
                        return depth
                    }
                }
                // Shallow clones and unrelated tags can leave a root commit with
                // no matching tag. Never walk past the root or leak the RevWalk.
                if (commit.parents.isEmpty()) {
                    return depth
                }
                depth++
                commit = walk.parseCommit(commit.parents[0])
            }
        } finally {
            walk.dispose()
        }
    }

    @JvmStatic
    fun headBranchName(project: Project): String {
        System.getenv("GITHUB_HEAD_REF")?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        System.getenv("GITHUB_REF")?.takeIf { it.isNotEmpty() }
                ?.let { return it.replaceFirst("refs/heads/", "") }

        val indraGit = project.extensions.findByType(IndraGitExtension::class)
                ?.takeIf { it.isPresent }

        val ref = indraGit?.git()?.repository?.exactRef("HEAD")?.target
                ?: return "detached-head"

        return Repository.shortenRefName(ref.name)
    }
}