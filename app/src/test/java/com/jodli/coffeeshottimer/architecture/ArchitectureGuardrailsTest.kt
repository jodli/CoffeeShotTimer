package com.jodli.coffeeshottimer.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Fast source-level guardrails enforcing Clean Architecture boundaries,
 * ViewModel/DI conventions, and coroutine scope hygiene across production code.
 */
class ArchitectureGuardrailsTest {

    private val appModuleRoot: File by lazy {
        val candidates = listOf(File("."), File("app"))
        candidates.firstOrNull { File(it, "src/main/java/com/jodli/coffeeshottimer").isDirectory }
            ?: error("Could not locate app module root from ${File(".").absolutePath}")
    }

    private val mainSourceRoot: File by lazy {
        File(appModuleRoot, "src/main/java/com/jodli/coffeeshottimer")
    }

    private val testSourceRoot: File by lazy {
        File(appModuleRoot, "src/test/java/com/jodli/coffeeshottimer")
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

    @Test
    fun `robolectric default sdk is enabled in gradle`() {
        val propsFile = File(appModuleRoot, "src/test/resources/robolectric.properties")
        assertTrue("Expected ${propsFile.path} to exist", propsFile.isFile)
        val defaultSdk = propsFile.readLines()
            .map { it.trim() }
            .firstOrNull { it.startsWith("sdk=") }
            ?.removePrefix("sdk=")
            ?.trim()
            ?.toIntOrNull()
        assertTrue("Expected numeric sdk=<N> in robolectric.properties", defaultSdk != null)

        val gradleFile = File(appModuleRoot, "build.gradle.kts")
        assertTrue("Expected ${gradleFile.path} to exist", gradleFile.isFile)
        val enabledMatch = Regex("""robolectric\.enabledSdks"\s*,\s*"([^"]+)"""").find(gradleFile.readText())
        assertTrue("Expected robolectric.enabledSdks in app/build.gradle.kts", enabledMatch != null)

        val enabledSdks = enabledMatch!!.groupValues[1]
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
        assertTrue(
            "robolectric.properties sdk=$defaultSdk is not in robolectric.enabledSdks ($enabledSdks); " +
                "Robolectric tests without @Config(sdk=...) would be silently skipped",
            defaultSdk in enabledSdks
        )
    }

    @Test
    fun `text overflow tests use native graphics mode`() {
        val textLayoutPattern = Regex("""\b(GetTextLayoutResult|isLineEllipsized)\b""")
        val nativeGraphicsPattern = Regex("""@GraphicsMode\s*\(\s*(GraphicsMode\.Mode\.)?NATIVE\s*\)""")

        val violations = testSourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "ArchitectureGuardrailsTest.kt" }
            .sortedBy { it.path }
            .mapNotNull { file ->
                val text = file.readText()
                if (textLayoutPattern.containsMatchIn(text) && !nativeGraphicsPattern.containsMatchIn(text)) {
                    file.relativeTo(testSourceRoot).path.replace('\\', '/')
                } else {
                    null
                }
            }
            .toList()

        assertTrue(
            "Compose tests asserting text layout/ellipsis must use @GraphicsMode(GraphicsMode.Mode.NATIVE) " +
                "so text is measured realistically:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}
