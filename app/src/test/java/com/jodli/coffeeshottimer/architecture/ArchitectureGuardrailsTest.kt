package com.jodli.coffeeshottimer.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Fast source-level guardrails enforcing Clean Architecture boundaries,
 * ViewModel/DI conventions, and coroutine scope hygiene across production code.
 */
class ArchitectureGuardrailsTest {

    private val mainSourceRoot: File by lazy {
        val candidates = listOf(
            File("src/main/java/com/jodli/coffeeshottimer"),
            File("app/src/main/java/com/jodli/coffeeshottimer")
        )
        candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate main source root from ${File(".").absolutePath}")
    }

    private fun kotlinFilesUnder(relativePath: String = ""): List<File> {
        val root = if (relativePath.isEmpty()) mainSourceRoot else File(mainSourceRoot, relativePath)
        assertTrue("Expected directory to exist: ${root.path}", root.isDirectory)
        return root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
    }

    private fun File.relativeSourcePath(): String =
        relativeTo(mainSourceRoot).path.replace('\\', '/')

    private fun File.imports(): List<String> =
        readLines()
            .map { it.trim() }
            .filter { it.startsWith("import ") }
            .map { it.removePrefix("import ").substringBefore(" as ").trim() }

    @Test
    fun `domain layer does not import ui layer`() {
        val violations = kotlinFilesUnder("domain").flatMap { file ->
            file.imports()
                .filter { it.startsWith("com.jodli.coffeeshottimer.ui.") }
                .map { "${file.relativeSourcePath()} imports $it" }
        }

        assertTrue(
            "Domain layer must not import UI layer:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `domain layer does not introduce android framework imports`() {
        val legacyAndroidImports = setOf(
            "domain/usecase/AddPhotoToBeanUseCase.kt" to "android.net.Uri",
            "domain/usecase/CheckPhotoCapabilityUseCase.kt" to "android.content.Context",
            "domain/usecase/RecordShotUseCase.kt" to "android.os.SystemClock"
        )

        val actualAndroidImports = kotlinFilesUnder("domain").flatMap { file ->
            val relPath = file.relativeSourcePath()
            file.imports()
                .filter { it.startsWith("android.") }
                .map { relPath to it }
        }.toSet()

        val unexpectedViolations = actualAndroidImports - legacyAndroidImports
        assertTrue(
            "Domain layer must not add android.* imports:\n" +
                unexpectedViolations.joinToString("\n") { (path, imp) -> "$path imports $imp" },
            unexpectedViolations.isEmpty()
        )

        val staleAllowlistEntries = legacyAndroidImports - actualAndroidImports
        assertTrue(
            "Remove cleaned-up entries from legacyAndroidImports allowlist: $staleAllowlistEntries",
            staleAllowlistEntries.isEmpty()
        )
    }

    @Test
    fun `ui layer does not import data dao layer`() {
        val violations = kotlinFilesUnder("ui").flatMap { file ->
            file.imports()
                .filter { it.startsWith("com.jodli.coffeeshottimer.data.dao.") }
                .map { "${file.relativeSourcePath()} imports $it" }
        }

        assertTrue(
            "UI layer must not import data.dao.* directly:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `all ViewModels live in ui viewmodel and use HiltViewModel`() {
        val viewModelClassPattern = Regex("""\bclass\s+(\w+ViewModel)\b""")
        val foundViewModels = mutableListOf<String>()
        val violations = mutableListOf<String>()

        for (file in kotlinFilesUnder()) {
            val lines = file.readLines()
            val relPath = file.relativeSourcePath()
            val packageLine = lines.map { it.trim() }.firstOrNull { it.startsWith("package ") }

            lines.forEachIndexed { index, line ->
                val trimmed = line.trim()
                val isComment = trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
                if (isComment) return@forEachIndexed

                val match = viewModelClassPattern.find(line) ?: return@forEachIndexed
                val className = match.groupValues[1]
                foundViewModels += "$relPath:$className"

                if (packageLine != "package com.jodli.coffeeshottimer.ui.viewmodel") {
                    violations += "$relPath ($className) must be in package com.jodli.coffeeshottimer.ui.viewmodel " +
                        "(found: $packageLine)"
                }

                // Walk backwards over contiguous annotation lines directly above this class declaration
                val hasHiltViewModel = hasPrecedingHiltViewModelAnnotation(lines, index)
                if (!hasHiltViewModel) {
                    violations += "$relPath ($className) must be annotated with @HiltViewModel"
                }
            }
        }

        assertTrue("Expected to find at least one ViewModel in production code", foundViewModels.isNotEmpty())
        assertTrue(
            "ViewModel convention violations:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    private fun hasPrecedingHiltViewModelAnnotation(lines: List<String>, classLineIndex: Int): Boolean {
        val precedingHeader = (classLineIndex - 1 downTo 0)
            .map { lines[it].trim() }
            .takeWhile { it.startsWith("@") || it.isEmpty() }
        return lines[classLineIndex].contains("@HiltViewModel") ||
            precedingHeader.any { it.contains("@HiltViewModel") }
    }

    @Test
    fun `production code does not use GlobalScope`() {
        val globalScopePattern = Regex("""\bGlobalScope\b""")
        val violations = kotlinFilesUnder().flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val trimmed = line.trim()
                val isComment = trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
                if (!isComment && globalScopePattern.containsMatchIn(line)) {
                    "${file.relativeSourcePath()}:${index + 1}: $trimmed"
                } else {
                    null
                }
            }
        }

        assertTrue(
            "Production code must not use GlobalScope:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}
