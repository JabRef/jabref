package org.jabref.gradle

import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider
import org.gradle.api.GradleException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.io.TempDir

class JavaFxFromPrTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            "2369",
            " 2369 ",
            "https://github.com/openjdk/jfx/pull/2369",
            "https://github.com/openjdk/jfx/pull/2369?diff=split",
            "https://github.com/openjdk/jfx/pull/2369#issuecomment-123",
            "https://github.com/openjdk/jfx/pull/2369?diff=split#issuecomment-123",
            "https://github.com/openjdk/jfx/pull/2369/files"
        ]
    )
    fun extractsPrNumber(
        value: String
    ) {
        assertEquals(
            "2369",
            parseJavaFxPrNumber(
                value
            )
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "2369/files",
            "http://github.com/openjdk/jfx/pull/2369",
            "https://example.com/openjdk/jfx/pull/2369",
            "https://github.com.example.com/openjdk/jfx/pull/2369",
            "https://github.com@evil.example/openjdk/jfx/pull/2369",
            "https://github.com/other/jfx/pull/2369",
            "https://github.com/openjdk/jfx/issues/2369",
            "https://github.com/openjdk/jfx/pull/2369suffix",
            "https://github.com/openjdk/jfx/pull/not-a-number",
            "https://github.com/openjdk/jfx/pull/2369?invalid=%"
        ]
    )
    fun rejectsInvalidPrReference(
        value: String
    ) {
        assertThrows(
            GradleException::class.java
        ) {
            parseJavaFxPrNumber(
                value
            )
        }
    }

    @Test
    fun windowsWrapperPreservesRepositoryPath(
        @TempDir temporaryDirectory: File
    ) {
        val directory =
            File(
                temporaryDirectory,
                "javafx wrapper & test"
            ).apply { mkdirs() }
        val source =
            File(
                directory,
                "GradleWrapperMain.java"
            )
        source.writeText(
            """
            package org.gradle.wrapper;
            public class GradleWrapperMain {
                public static void main(String[] args) {
                    System.out.print(args[0]);
                }
            }
            """.trimIndent()
        )
        assertEquals(
            0,
            ToolProvider.getSystemJavaCompiler()
                .run(
                    null,
                    null,
                    null,
                    "-d",
                    directory.absolutePath,
                    source.absolutePath
                )
        )
        val wrapperJar =
            File(
                directory,
                "gradle/wrapper/gradle-wrapper.jar"
            )
        wrapperJar.parentFile.mkdirs()
        JarOutputStream(
            wrapperJar.outputStream()
        ).use { jar ->
            jar.putNextEntry(
                JarEntry(
                    "org/gradle/wrapper/GradleWrapperMain.class"
                )
            )
            jar.write(
                File(
                    directory,
                    "org/gradle/wrapper/GradleWrapperMain.class"
                ).readBytes()
            )
            jar.closeEntry()
        }
        val javaHome =
            System.getProperty(
                "java.home"
            )
        val command =
            javaFxPrWrapperCommand(
                directory,
                javaHome,
                true
            )
        assertEquals(
            File(
                javaHome,
                "bin/java.exe"
            ).absolutePath,
            command.first()
        )
        val argument =
            "-Dmaven.repo.local=${
                File(
                    directory,
                    "Gradle user home & cache/repository"
                ).absolutePath
            }"
        // Use the host Java executable to exercise the Windows argument list on every OS.
        val executable =
            if (System.getProperty(
                    "os.name"
                )
                    .startsWith(
                        "Windows"
                    )
            ) "java.exe" else "java"
        val process =
            ProcessBuilder(
                listOf(
                    File(
                        javaHome,
                        "bin/$executable"
                    ).absolutePath
                ) + command.drop(
                    1
                ) + argument
            )
                .directory(
                    directory
                )
                .redirectErrorStream(
                    true
                )
                .start()
        val output =
            process.inputStream.bufferedReader()
                .use { it.readText() }
        assertEquals(
            0,
            process.waitFor(),
            output
        )
        assertEquals(
            argument,
            output
        )
    }
}
