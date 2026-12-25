package pt.rasto.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

/** Checks the string resources of every language the app offers. */
class TranslationsTest {
    private val res = File("src/main/res")
    private val argument = Regex("%\\d\\$[a-z]")

    private fun Element.children() =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun root(path: String) =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File(res, path))
            .documentElement

    /** Every translatable text by name, and by quantity in plurals. */
    private fun texts(folder: String): Map<String, String> =
        root("$folder/strings.xml")
            .children()
            .filter { it.getAttribute("translatable") != "false" }
            .flatMap { e ->
                val name = e.getAttribute("name")
                if (e.tagName == "plurals")
                    e.children().map { "$name/${it.getAttribute("quantity")}" to it.textContent }
                else listOf(name to e.textContent)
            }
            .also { l -> assertEquals("repeated names", l.size, l.map { it.first }.toSet().size) }
            .toMap()

    @Test
    fun `every language has every text with the same arguments`() {
        val english = texts("values")
        val folders =
            res.list()!!.filter {
                it.startsWith("values-") && File(res, "$it/strings.xml").exists()
            }
        assertTrue(folders.isNotEmpty())
        folders.forEach { folder ->
            val other = texts(folder)
            assertEquals(folder, names(english), names(other))
            other.forEach { (key, text) ->
                val base = english[key] ?: english.getValue(key.substringBefore('/') + "/other")
                assertTrue("$folder: $key is empty", text.isNotBlank())
                assertEquals("$folder: $key", arguments(base), arguments(text))
            }
        }
    }

    @Test
    fun `android settings offer the translated languages`() {
        val offered =
            root("xml/locales_config.xml").children().map {
                it.getAttribute("android:name").substringBefore('-')
            }
        val translated =
            res.list()!!
                .filter { it.startsWith("values-") && File(res, "$it/strings.xml").exists() }
                .map { it.removePrefix("values-").substringBefore('-') }
        assertEquals((translated + "en").sorted(), offered.sorted())
    }

    @Test
    fun `cities have codes and both names`() {
        val rows = File("src/main/assets/cities.tsv").readLines().filterNot { it.startsWith("#") }
        rows.forEach { row ->
            val cells = row.split('\t')
            assertEquals(row, 3, cells.size)
            assertTrue(row, cells[0].split(' ').all { it.matches(Regex("[A-Z]{3}")) })
            assertTrue(row, cells.drop(1).all(String::isNotBlank))
        }
        val main = rows.map { it.take(3) }
        assertEquals(main.size, main.toSet().size)
    }

    private fun names(texts: Map<String, String>) =
        texts.keys.map { it.substringBefore('/') }.toSet()

    private fun arguments(text: String) = argument.findAll(text).map { it.value }.toSet()
}
