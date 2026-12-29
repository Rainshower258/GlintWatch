package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.AppText
import com.glintwatch.i18n.Strings
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** JVM tests use the same translations as the APK without an Android runtime. */
abstract class LocalizedTest {
    companion object {
        private fun read(directory: String): Map<Int, String> {
            val xml = File("src/main/res/$directory/strings.xml")
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xml).getElementsByTagName("string")
            return (0 until nodes.length).associate { index ->
                val item = nodes.item(index) as Element
                val id = R.string::class.java.getField(item.getAttribute("name")).getInt(null)
                id to item.textContent.removeSurrounding("\"").replace("\\n", "\n").replace("\\'", "'")
            }
        }
        val zh = read("values-zh")
        val en = read("values")
        private val chinese = Strings(Locale.SIMPLIFIED_CHINESE, (en + zh)::getValue)
        private val english = Strings(Locale.ENGLISH, en::getValue)
    }

    init {
        AppText.install(chinese, english, Locale.SIMPLIFIED_CHINESE)
    }
}
