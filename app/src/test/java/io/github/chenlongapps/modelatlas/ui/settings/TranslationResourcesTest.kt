package io.github.chenlongapps.modelatlas.ui.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList

class TranslationResourcesTest {
    @Test fun mainEnglishResourcesMatchDefaultResources() = checkTranslations("main")

    @Test fun debugEnglishResourcesMatchDefaultResources() = checkTranslations("debug")

    private fun checkTranslations(sourceSet: String) {
        val res = File("src/$sourceSet/res")
        val defaults = readResources(res.resolve("values"))
            .filterValues { it.getAttribute("translatable") != "false" }
        val english = readResources(res.resolve("values-en"))
        assertTrue("$sourceSet should contain translatable resources", defaults.isNotEmpty())
        assertEquals("Missing English resources in $sourceSet", emptySet<String>(), defaults.keys - english.keys)
        assertEquals("Unexpected English resources in $sourceSet", emptySet<String>(), english.keys - defaults.keys)
        defaults.forEach { (name, original) ->
            val translated = english.getValue(name)
            assertEquals(name, original.tagName, translated.tagName)
            when (original.tagName) {
                "plurals" -> {
                    val englishForms = translated.getElementsByTagName("item").elements()
                        .associateBy { it.getAttribute("quantity") }
                    assertEquals(name, setOf("one", "other"), englishForms.keys)
                    val defaultForm = original.getElementsByTagName("item").elements()
                        .single { it.getAttribute("quantity") == "other" }
                    englishForms.values.forEach { checkText(name, defaultForm, it) }
                }
                "string-array" -> {
                    val defaultItems = original.getElementsByTagName("item").elements()
                    val englishItems = translated.getElementsByTagName("item").elements()
                    assertEquals(name, defaultItems.size, englishItems.size)
                    defaultItems.zip(englishItems).forEach { (a, b) -> checkText(name, a, b) }
                }
                else -> checkText(name, original, translated)
            }
        }
    }

    private fun readResources(directory: File): Map<String, Element> = buildMap {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        directory.listFiles { file -> file.extension == "xml" }.orEmpty().sorted().forEach { file ->
            parser.parse(file).documentElement.childNodes.elements()
                .filter { it.tagName in setOf("string", "plurals", "string-array") }
                .forEach {
                    val name = it.getAttribute("name")
                    check(put(name, it) == null) { "Duplicate resource $name in $directory" }
                }
        }
    }

    private fun checkText(name: String, original: Element, translated: Element) {
        assertTrue("$name is empty", translated.textContent.isNotBlank())
        fun placeholders(text: String) =
            Regex("""%(?:\d+\$)?[dsf]""").findAll(text).map { it.value }.sorted().toList()
        assertEquals(name, placeholders(original.textContent), placeholders(translated.textContent))
    }

    private fun NodeList.elements(): List<Element> = (0 until length).mapNotNull { item(it) as? Element }
}
