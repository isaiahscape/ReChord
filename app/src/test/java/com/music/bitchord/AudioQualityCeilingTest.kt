package com.music.bitchord

import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.permits
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.data.sources.StreamRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a streaming ceiling asks a source for. It lowers the tier; it never
 * leaves an addon out, or a capped connection would play nothing at all.
 */
class AudioQualityCeilingTest {

    @Test
    fun `an addon may play at every quality`() {
        AudioQuality.entries.forEach { ceiling ->
            assertTrue("$ceiling refused an addon", ceiling.permits(SourceKind.ADDON))
        }
    }

    @Test
    fun `each ceiling asks for its own tier`() {
        val override = AppSettings.streamCeilingOverride.value
        val wifi = AppSettings.audioQualityWifi.value
        val metered = AppSettings.meteredConnection.value
        try {
            AppSettings.streamCeilingOverride.value = null
            AppSettings.meteredConnection.value = false
            val asked = AudioQuality.entries.associateWith { ceiling ->
                AppSettings.audioQualityWifi.value = ceiling
                SourceResolver.requestForNow()
            }
            assertEquals(StreamRequest.Lossless, asked.getValue(AudioQuality.LOSSLESS))
            for (capped in AudioQuality.entries.filter { it.maxKbps != Int.MAX_VALUE }) {
                assertEquals(StreamRequest.Capped(capped.maxKbps), asked.getValue(capped))
            }
        } finally {
            AppSettings.audioQualityWifi.value = wifi
            AppSettings.meteredConnection.value = metered
            AppSettings.streamCeilingOverride.value = override
        }
    }

    @Test
    fun `the watch override caps a lossless ceiling`() {
        val wifi = AppSettings.audioQualityWifi.value
        val metered = AppSettings.meteredConnection.value
        val override = AppSettings.streamCeilingOverride.value
        try {
            AppSettings.meteredConnection.value = false
            AppSettings.audioQualityWifi.value = AudioQuality.LOSSLESS
            AppSettings.streamCeilingOverride.value = AudioQuality.MEDIUM
            assertEquals(AudioQuality.MEDIUM, AppSettings.effectiveAudioQuality)
            AppSettings.audioQualityWifi.value = AudioQuality.LOW
            assertEquals(AudioQuality.LOW, AppSettings.effectiveAudioQuality)
        } finally {
            AppSettings.audioQualityWifi.value = wifi
            AppSettings.meteredConnection.value = metered
            AppSettings.streamCeilingOverride.value = override
        }
    }
}
