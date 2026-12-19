package com.promptpix.ai

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDiffusionTest {
    private fun style(title: String, category: String) =
        Effect(title, title, category, Icons.Rounded.Palette, listOf(Color.Black), "", "", "Apply a transformation to the photograph.")

    @Test fun promptDescribesThePictureInsteadOfGivingInstructions() {
        val prompt = DiffusionPrompt.build("  red   scarf ", "woman", listOf(style("Watercolour", "Art & Illustration")))
        assertEquals("watercolour artwork, woman, red scarf, highly detailed", prompt)
        assertFalse(prompt.contains("Apply"))
    }

    @Test fun sizesAreValidForTheModelAndKeepOrientation() {
        assertEquals(384 to 512, GenerationSize.forPhoto(3000, 4000))
        assertEquals(512 to 384, GenerationSize.forPhoto(4000, 3000))
        listOf(1 to 5000, 5000 to 1, 1000 to 1000, 1080 to 2400, 1920 to 1080).forEach { (w, h) ->
            val (gw, gh) = GenerationSize.forPhoto(w, h)
            assertTrue(gw % 64 == 0 && gh % 64 == 0 && gw in 256..640 && gh in 256..640)
            assertTrue((gw >= gh) == (w >= h))
        }
    }

    @Test fun pixelsSurviveTheRoundTrip() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF8001FE.toInt())
        assertArrayEquals(pixels, PixelBytes.toArgb(PixelBytes.toRgb(pixels)))
    }

    @Test fun cpuCheckNeedsEveryCoreToSupportTheEngine() {
        val modern = "processor : 0\nFeatures\t: fp asimd fphp asimdhp asimddp\n"
        assertTrue(NativeDiffusion.cpuSupported(modern + modern))
        assertFalse(NativeDiffusion.cpuSupported(modern + "Features\t: fp asimd\n"))
        assertFalse(NativeDiffusion.cpuSupported(""))
    }

    @Test fun modelSizeShownMatchesTheFiles() {
        assertEquals("1.8", "%.1f".format(java.util.Locale.US, DiffusionModel.totalBytes / 1e9))
    }
}
