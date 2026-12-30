package org.jabref.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import org.gradle.process.ExecSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URISyntaxException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.util.Properties
import javax.inject.Inject

val Project.javafxPrRepository: File
    get() = File(gradle.gradleUserHomeDir, "caches/jabref/javafx-pr/repository")

/**
 * Builds JavaFX from an [openjdk/jfx](https://github.com/openjdk/jfx) pull request, publishes it to a dedicated repository,
 * and returns the published version. Enabled by `-PjavafxPr=<PR link or number>` (see `versions/build.gradle.kts`).
 *
 * Online resolution fetches the PR head; offline resolution reuses the last complete local publication.
 */
abstract class JavaFxFromPr : ValueSource<String, JavaFxFromPr.Params> {
    interface Params : ValueSourceParameters {
        /** PR link (`https://github.com/openjdk/jfx/pull/2369`) or number (`2369`). */
        val pr: Property<String>

        /** JDK used to run the JavaFX build. */
        val javaHome: Property<String>

        val macosArtifactRenameScript: RegularFileProperty

        val repository: DirectoryProperty

        val offline: Property<Boolean>
    }

    @get:Inject
    abstract val exec: ExecOperations

    override fun obtain(): String {
        val number = parseJavaFxPrNumber(parameters.pr.get())
        val cache = parameters.repository.get().asFile.parentFile
        val publications = File(cache, "publications/$number")
        publications.mkdirs()
        val lockDirectory = File(cache, "checkouts")
        lockDirectory.mkdirs()
        val lockFile = File(lockDirectory, "$number.lock")
        // File locks coordinate processes; the monitor also serializes callers in the same JVM.
        return synchronized(lockFile.canonicalPath.intern()) {
            FileChannel.open(lockFile.toPath(), CREATE, WRITE).use { channel ->
                channel.lock().use {
                    if (parameters.offline.getOrElse(false)) {
                        return cachedVersion(number, listOf(publications, File(cache, "checkouts/$number/build")))
                    }
                    val dir = Files.createTempDirectory("jabref-javafx-pr-$number-").toFile()
                    try {
                        buildAndPublish(number, dir, publications)
                    } finally {
                        if (!dir.deleteRecursively()) {
                            System.err.println("Could not remove temporary JavaFX checkout at $dir")
                        }
                    }
                }
            }
        }
    }

    private fun cachedVersion(number: String, directories: List<File>): String =
        directories.flatMap { directory ->
            directory.listFiles { file -> file.name.startsWith("jabref-published-") }?.toList().orEmpty()
        }
            .sortedByDescending { it.lastModified() }
            .map { it.name.removePrefix("jabref-published-") }
            .firstOrNull { isPublicationComplete(it) }
            ?: throw GradleException("No complete cached JavaFX publication for PR $number is available offline. Run a task that consumes JavaFX with -PjavafxPr=$number without --offline first.")

    private fun buildAndPublish(number: String, dir: File, publications: File): String {
        if (!File(dir, ".git").isDirectory) {
            dir.mkdirs()
            run(dir, "git", "init", "-q")
        }
        run(dir, "git", "fetch", "--depth", "1", "https://github.com/openjdk/jfx.git", "pull/$number/head")
        run(dir, "git", "checkout", "-q", "--force", "FETCH_HEAD")
        val sha = run(dir, "git", "rev-parse", "--short", "HEAD")
        val major = Properties().apply { File(dir, "build.properties").reader().use { load(it) } }
            .getProperty("jfx.release.major.version")
        val version = "$major-pr$number-$sha"

        val marker = File(publications, "jabref-published-$version")
        val repository = parameters.repository.get().asFile
        if (!marker.exists() || !isPublicationComplete(version)) {
            val gradlew = javaFxPrWrapperCommand(dir, parameters.javaHome.get(), System.getProperty("os.name").startsWith("Windows"))
            exec.exec {
                workingDir = dir
                isolateGitRepository()
                environment("JAVA_HOME", parameters.javaHome.get())
                // Only the modules JabRef takes from the override; web (and media/jsobject it needs) stay unbuilt,
                // javafx-web is always taken from the default version.
                commandLine(
                    buildList {
                        addAll(
                            gradlew
                        )
                        addAll(
                            listOf("-Dmaven.repo.local=${repository.absolutePath}", "-PMAVEN_PUBLISH=true", "-PMAVEN_VERSION=$version", "-PCOMPILE_WEBKIT=false", "-PCOMPILE_MEDIA=false")
                        )
                        listOf("base", "graphics", "controls", "fxml", "swing", "incubator.input", "incubator.richtext").mapTo(
                            this
                        ) { ":$it:publishToMavenLocal" }
                        listOf("web", "media", "jsobject").flatMapTo(
                            this
                        ) { listOf("-x", ":$it:compileJava") }
                    }
                )
            }
        }
        if (System.getProperty("os.name").startsWith("Mac", ignoreCase = true) &&
            System.getProperty("os.arch").lowercase() in listOf("aarch64", "arm64")
        ) {
            exec.exec {
                commandLine("python3", parameters.macosArtifactRenameScript.get().asFile.absolutePath, version, "--repository", repository.absolutePath)
            }
        }
        if (!isPublicationComplete(version)) {
            throw GradleException("JavaFX PR $number did not publish all required POMs and platform jars to $repository.")
        }
        marker.createNewFile()
        marker.setLastModified(System.currentTimeMillis())
        return version
    }

    private fun isPublicationComplete(version: String): Boolean {
        val arm = System.getProperty("os.arch").lowercase() in listOf("aarch64", "arm64")
        val classifier = when {
            System.getProperty("os.name").startsWith("Windows") -> "win"
            System.getProperty("os.name").startsWith("Mac", ignoreCase = true) -> if (arm) "mac-aarch64" else "mac"
            else -> if (arm) "linux-aarch64" else "linux"
        }
        return listOf("javafx-base", "javafx-controls", "javafx-fxml", "javafx-graphics", "javafx-swing", "jfx-incubator-input", "jfx-incubator-richtext").all { module ->
            val directory = File(parameters.repository.get().asFile, "org/openjfx/$module/$version")
            File(directory, "$module-$version.pom").isFile && File(directory, "$module-$version-$classifier.jar").isFile
        }
    }

    private fun run(dir: File, vararg command: String): String {
        val out = ByteArrayOutputStream()
        exec.exec {
            workingDir = dir
            isolateGitRepository()
            commandLine(*command)
            standardOutput = out
        }
        return out.toString().trim()
    }

    private fun ExecSpec.isolateGitRepository() {
        // Repository overrides survive a working-directory change, including in the nested JavaFX build.
        setEnvironment(environment.filterKeys { it.uppercase() !in GIT_REPOSITORY_ENVIRONMENT })
    }

    companion object {
        // Repository-local variables reported by `git rev-parse --local-env-vars`, plus ref namespaces.
        private val GIT_REPOSITORY_ENVIRONMENT = setOf(
            "GIT_ALTERNATE_OBJECT_DIRECTORIES",
            "GIT_COMMON_DIR",
            "GIT_CONFIG",
            "GIT_CONFIG_COUNT",
            "GIT_CONFIG_PARAMETERS",
            "GIT_DIR",
            "GIT_GRAFT_FILE",
            "GIT_IMPLICIT_WORK_TREE",
            "GIT_INDEX_FILE",
            "GIT_NAMESPACE",
            "GIT_NO_REPLACE_OBJECTS",
            "GIT_OBJECT_DIRECTORY",
            "GIT_PREFIX",
            "GIT_REPLACE_REF_BASE",
            "GIT_SHALLOW_FILE",
            "GIT_WORK_TREE"
        )
    }
}

internal fun javaFxPrWrapperCommand(
    dir: File,
    javaHome: String,
    windows: Boolean
): List<String> =
    if (windows) {
        // Bypass batch parsing so paths containing shell metacharacters reach Gradle unchanged.
        listOf(
            File(
                javaHome,
                "bin/java.exe"
            ).absolutePath,
            "-classpath",
            File(
                dir,
                "gradle/wrapper/gradle-wrapper.jar"
            ).absolutePath,
            "org.gradle.wrapper.GradleWrapperMain"
        )
    } else {
        listOf(
            "sh",
            "gradlew"
        )
    }

private val JAVA_FX_PR_NUMBER =
    Regex(
        "[0-9]+"
    )
private val JAVA_FX_PR_PATH =
    Regex(
        "/openjdk/jfx/pull/([0-9]+)(?:/.*)?"
    )

internal fun parseJavaFxPrNumber(
    value: String
): String {
    val pr =
        value.trim()
    if (JAVA_FX_PR_NUMBER.matches(
            pr
        )
    ) {
        return pr
    }
    val message =
        "Invalid value '$pr' for property 'javafxPr'. Expected a link like https://github.com/openjdk/jfx/pull/2369 or a PR number."
    val uri =
        try {
            URI(pr)
        } catch (e: URISyntaxException) {
            throw GradleException(
                message,
                e
            )
        }
    if (!uri.scheme.equals(
            "https",
            ignoreCase = true
        ) || !uri.host.equals(
            "github.com",
            ignoreCase = true
        ) ||
        uri.rawUserInfo != null || uri.port !in listOf(
            -1,
            443
        )
    ) {
        throw GradleException(
            message
        )
    }
    return JAVA_FX_PR_PATH.matchEntire(
        uri.rawPath.orEmpty()
    )?.groupValues?.get(
        1
    )
        ?: throw GradleException(
            message
        )
}
