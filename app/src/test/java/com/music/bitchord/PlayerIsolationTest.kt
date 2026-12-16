package com.music.bitchord

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Now Playing keeps its own look: nothing in it may be built from the parts the rest of the app is drawn with. */
class PlayerIsolationTest {

    private val root = listOf(File("."), File("..")).first { File(it, "sharedUi/src").isDirectory }

    private fun playerSources(): List<File> = listOf("app/src/main/java", "sharedUi/src")
        .flatMap { File(root, it).walkTopDown().filter { file -> file.extension == "kt" }.toList() }
        .filter { "/ui/player/" in it.invariantSeparatorsPath }

    @Test
    fun thePlayerUsesNoExpressiveParts() {
        val sources = playerSources()
        assertTrue("No player sources found under ${root.absolutePath}", sources.size > 20)
        val leaks = sources.flatMap { file ->
            val text = file.readText()
            FORBIDDEN.filter { it in text }.map { "${file.name}: $it" }
        }
        assertTrue("Now Playing must not use the app's expressive parts:\n" + leaks.joinToString("\n"), leaks.isEmpty())
    }

    private companion object {
        val FORBIDDEN = listOf("ui.expressive", "ExpressiveTheme", "GoogleSansFlex", "MotionScheme.expressive")
    }
}
