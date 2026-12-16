package com.music.bitchord.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An old backup restores what is still here and nothing that was removed. */
class RetiredSettingsBackupTest {

    private val retired: Map<String, Any?> = RetiredSettings.KEYS.associateWith { key ->
        if (key == "spotify_spdc_token") "old-login" else true
    }

    @Test
    fun `an old backup cannot bring back a retired key or login`() {
        val plan = AppSettings.planImport(
            existing = emptyMap<String, Any?>(),
            values = retired + mapOf("theme_mode" to "AMOLED"),
        )
        assertEquals(mapOf<String, Any?>("theme_mode" to "AMOLED"), plan.merged)
        assertEquals(mapOf<String, Any?>("theme_mode" to "AMOLED"), plan.incoming)
        assertTrue(plan.kept.isEmpty())
    }

    @Test
    fun `a retired key still on the device does not survive an import`() {
        val plan = AppSettings.planImport(
            existing = retired,
            // Mismatched types, the case where an import keeps the device's own value.
            values = RetiredSettings.KEYS.associateWith { 7 },
        )
        assertTrue(plan.merged.isEmpty())
    }

    @Test
    fun `an import keeps this device's secrets and refuses the backup's`() {
        val plan = AppSettings.planImport(
            existing = mapOf("listenbrainz_token" to "mine", "crossfade_seconds" to 2),
            values = mapOf("listenbrainz_token" to "theirs", "crossfade_seconds" to 4),
        )
        assertEquals("mine", plan.merged["listenbrainz_token"])
        assertEquals(4, plan.merged["crossfade_seconds"])
        assertFalse("listenbrainz_token" in plan.incoming)
    }

    @Test
    fun `an import keeps the device's value over one of the wrong type`() {
        val plan = AppSettings.planImport(
            existing = mapOf("crossfade_seconds" to 2),
            values = mapOf("crossfade_seconds" to "four"),
        )
        assertEquals(2, plan.merged["crossfade_seconds"])
    }

    @Test
    fun `an export carries neither retired keys nor secrets`() {
        val exported = AppSettings.exportable(
            retired + mapOf("listenbrainz_token" to "mine", "theme_mode" to "DARK"),
        )
        assertEquals(mapOf<String, Any?>("theme_mode" to "DARK"), exported)
    }
}
