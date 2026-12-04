package ua.dvoie.chat.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/** Усі іконки «Аврори» мають розбиратися без помилок (інакше екран впаде під час показу). */
class LucideTest {
    @Test fun allIconsParse() {
        val icons = Lu::class.java.declaredMethods.filter { it.name.startsWith("get") && it.parameterCount == 0 }
        assertTrue(icons.size >= 30)
        icons.forEach { m ->
            m.isAccessible = true
            val v = m.invoke(Lu) as androidx.compose.ui.graphics.vector.ImageVector
            assertTrue(m.name, v.root.size > 0)
        }
    }
}
