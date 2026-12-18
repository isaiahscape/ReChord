package app.shift.player

import app.shift.player.data.ProfilePhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePhotoTest {

    @Test
    fun `a portrait photo is cropped to its centre square`() {
        val square = ProfilePhoto.centreSquare(width = 1000, height = 1600)
        assertEquals(ProfilePhoto.Square(left = 0, top = 300, side = 1000), square)
    }

    @Test
    fun `a landscape photo is cropped to its centre square`() {
        val square = ProfilePhoto.centreSquare(width = 1920, height = 1080)
        assertEquals(ProfilePhoto.Square(left = 420, top = 0, side = 1080), square)
    }

    @Test
    fun `a square photo keeps all of itself`() {
        assertEquals(ProfilePhoto.Square(0, 0, 512), ProfilePhoto.centreSquare(512, 512))
    }

    @Test
    fun `an oversize photo is decoded at or under the limit`() {
        listOf(8000 to 6000, 4000 to 3000, 2049 to 100, 100 to 9000).forEach { (w, h) ->
            val sample = ProfilePhoto.sampleSizeFor(w, h, ProfilePhoto.MAX_DECODE)
            assertTrue("$w×$h at 1/$sample", maxOf(w, h) / sample <= ProfilePhoto.MAX_DECODE)
            assertTrue("$w×$h not shrunk further than needed", maxOf(w, h) / (sample / 2).coerceAtLeast(1) > ProfilePhoto.MAX_DECODE || sample == 1)
        }
    }

    @Test
    fun `a small photo is decoded whole`() {
        assertEquals(1, ProfilePhoto.sampleSizeFor(640, 480, ProfilePhoto.MAX_DECODE))
        assertEquals(1, ProfilePhoto.sampleSizeFor(1024, 1024, ProfilePhoto.MAX_DECODE))
    }

    @Test
    fun `an empty size never divides by zero`() {
        assertEquals(1, ProfilePhoto.centreSquare(0, 0).side)
        assertEquals(1, ProfilePhoto.sampleSizeFor(0, 0, ProfilePhoto.MAX_DECODE))
    }
}
