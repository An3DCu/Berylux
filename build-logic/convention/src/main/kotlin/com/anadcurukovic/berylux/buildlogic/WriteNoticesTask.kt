package com.anadcurukovic.berylux.buildlogic

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Writes one text file with the notices of everything that isn't the app's own: each library with
 * its license, the texts the libraries carry inside them, and the fonts. It fails on a license it
 * doesn't know, since each one asks for something different.
 */
@CacheableTask
abstract class WriteNoticesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraryFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val pomFiles: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apacheLicense: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val appNotice: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val fontLicenses: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    private enum class License(val title: String, val url: String) {
        APACHE("Apache License 2.0", "apache.org/licenses/LICENSE-2.0"),
        BSD("BSD 3-Clause License", "opensource.org/licenses/BSD-3-Clause"),
        ANDROID_SDK("Android Software Development Kit License", "developer.android.com/studio/terms.html"),
    }

    private class Library(val name: String, val license: License)

    @TaskAction
    fun write() {
        val libraries = pomFiles.map(::library).sortedBy { it.name }
        val apache = apacheLicense.get().asFile.readText()
        val texts = packedTexts(apache)
        val page = buildString {
            append(appNotice.get().asFile.readText())
            License.entries.forEach { license ->
                section("Libraries under the ${license.title}")
                libraries.filter { it.license == license }.forEach { appendLine("- ${it.name}") }
                appendLine("\nThe license: https://${license.url}")
            }
            section("The public suffix list, inside OkHttp")
            appendLine(PUBLIC_SUFFIX_LIST)
            section("The Apache License 2.0")
            appendLine(apache.trim('\r', '\n'))
            fontLicenses.sortedBy { it.name }.forEach { font ->
                section("licenses/fonts/${font.name}")
                appendLine(font.readText().trim())
            }
            texts.forEach { (text, names) ->
                section("From inside the libraries: ${names.sorted().joinToString()}")
                appendLine(text.trim())
            }
        }
        outputDirectory.get().file(FILE_NAME).asFile.writeText(page.replace("\r\n", "\n"))
    }

    private fun StringBuilder.section(title: String) {
        append("\n\n${"=".repeat(LINE)}\n$title\n${"=".repeat(LINE)}\n\n")
    }

    private fun library(pom: File): Library {
        val project = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom).documentElement
        val group = project.child("groupId") ?: project.children("parent").single().child("groupId")
        val version = project.child("version") ?: project.children("parent").single().child("version")
        val id = "$group:${project.child("artifactId")}"
        val urls = project.children("licenses").flatMap { it.children("license") }.mapNotNull { it.child("url") }
        val license = NOT_IN_THE_POM[id]?.let(License::valueOf)
            ?: License.entries.singleOrNull { known -> urls.isNotEmpty() && urls.all { known.url in it } }
            ?: throw GradleException("$id $version has a license the notices don't know: $urls (${pom.name})")
        return Library("$id $version", license)
    }

    private fun Element.children(name: String): List<Element> =
        (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>().filter { it.tagName == name }

    private fun Element.child(name: String): String? = children(name).firstOrNull()?.textContent?.trim()

    /** Each license and notice inside the libraries once, with the names of those that carry it. */
    private fun packedTexts(apache: String): Map<String, Set<String>> {
        val names = sortedMapOf<String, MutableSet<String>>()
        val texts = mutableMapOf<String, String>()
        libraryFiles.sortedBy { it.name }.forEach { library ->
            library.inputStream().use { textsIn(library.nameWithoutExtension, it) }.forEach { (name, text) ->
                val key = text.words()
                if (!key.isOnly(apache.words())) {
                    texts.putIfAbsent(key, text)
                    names.getOrPut(key) { sortedSetOf() } += name
                }
            }
        }
        return names.entries.associate { (key, users) -> texts.getValue(key) to users }
    }

    private fun String.words(): String = trim().replace(Regex("\\s+"), " ")

    /** True for a plain copy of the Apache License. Some copies leave out its appendix. */
    private fun String.isOnly(apache: String): Boolean = this == apache || this == apache.substringBefore(" APPENDIX:")

    private fun textsIn(library: String, stream: InputStream): List<Pair<String, String>> {
        val found = mutableListOf<Pair<String, String>>()
        var googleTexts = ByteArray(0)
        var googleIndex: String? = null
        val zip = ZipInputStream(stream)
        generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
            val file = entry.name.substringAfterLast('/')
            when {
                file == "classes.jar" -> found += textsIn(library, zip.readBytes().inputStream())
                file == "third_party_licenses.txt" -> googleTexts = zip.readBytes()
                file == "third_party_licenses.json" -> googleIndex = zip.readBytes().decodeToString()
                NOTICE_FILE.matches(file) -> found += library to zip.readBytes().decodeToString()
            }
        }
        // Google puts many licenses in one file, with an index of where each one starts.
        googleIndex?.let { index ->
            (JsonSlurper().parseText(index) as Map<*, *>).forEach { (name, place) ->
                val start = ((place as Map<*, *>)["start"] as Number).toInt()
                val end = start + (place["length"] as Number).toInt()
                found += "$name" to googleTexts.decodeToString(start, end)
            }
        }
        return found
    }

    private companion object {
        const val FILE_NAME = "THIRD-PARTY-NOTICES.txt"
        const val LINE = 80
        val NOTICE_FILE = Regex("(ADDITIONAL_)?(LICENSE|NOTICE|COPYING)(_INFO)?(\\.txt|\\.md)?", RegexOption.IGNORE_CASE)

        /** Its POM names no license. Its parent's does. */
        val NOT_IN_THE_POM = mapOf("com.google.guava:listenablefuture" to "APACHE")

        val PUBLIC_SUFFIX_LIST =
            """
            assets/PublicSuffixDatabase.list is made from the public suffix list. It's subject to the terms of the
            Mozilla Public License, v. 2.0: https://mozilla.org/MPL/2.0/
            The list in its source form: https://publicsuffix.org/list/public_suffix_list.dat
            """.trimIndent()
    }
}
