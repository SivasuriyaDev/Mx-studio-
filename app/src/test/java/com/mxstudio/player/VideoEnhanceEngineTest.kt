package com.mxstudio.player

import com.mxstudio.player.model.VideoColorProfile
import com.mxstudio.player.model.VideoEnhancePreset
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.player.VideoEnhanceMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEnhanceEngineTest {

    @Test
    fun `computeOutputDimensions upscales 4by3 SD movie to 1440x1080`() {
        val (w, h) = VideoEnhanceMath.computeOutputDimensions(480, 360, upscaleTo1080p = true)
        assertEquals(1440, w)
        assertEquals(1080, h)
    }

    @Test
    fun `computeOutputDimensions upscales 16by9 360p stream to 1920x1080`() {
        val (w, h) = VideoEnhanceMath.computeOutputDimensions(640, 360, upscaleTo1080p = true)
        assertEquals(1920, w)
        assertEquals(1080, h)
    }

    @Test
    fun `computeOutputDimensions keeps 1080p untouched and ensures even dimensions`() {
        val (w1, h1) = VideoEnhanceMath.computeOutputDimensions(1920, 1080, upscaleTo1080p = true)
        assertEquals(1920, w1)
        assertEquals(1080, h1)

        val (w2, h2) = VideoEnhanceMath.computeOutputDimensions(481, 361, upscaleTo1080p = false)
        assertEquals(482, w2)
        assertEquals(362, h2)
    }

    @Test
    fun `old movie preset configures full HD remaster pipeline`() {
        val off = VideoPictureSettings()
        assertFalse(off.isEnhanced)
        assertFalse(off.needsGlPipeline)

        val remaster = VideoPictureSettings.fromPreset(
            preset = VideoEnhancePreset.OLD_MOVIE_HD,
            currentProfile = VideoColorProfile.CINEMA
        )
        assertTrue(remaster.isEnhanced)
        assertTrue(remaster.needsGlPipeline)
        assertTrue(remaster.upscale1080p)
        assertTrue(remaster.sharpness > 0.5f)
        assertTrue(remaster.denoise > 0.4f)
        assertEquals(VideoColorProfile.CINEMA, remaster.profile)
    }
}
