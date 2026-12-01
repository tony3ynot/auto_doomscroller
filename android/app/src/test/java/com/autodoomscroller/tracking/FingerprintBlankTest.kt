package com.autodoomscroller.tracking

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintBlankTest {
    private val width = 224
    private val height = 400

    private fun frame(shade: (x: Int, y: Int) -> Int) = IntArray(width * height) { i ->
        val grey = shade(i % width, i / width)
        (0xFF shl 24) or (grey shl 16) or (grey shl 8) or grey
    }

    @Test
    fun aSplashScreenIsBlank() {
        // White, with a small dark logo and a line of text.
        val splash = frame { x, y -> if ((x in 90..130 && y in 40..80) || (x in 80..140 && y in 330..340)) 20 else 255 }
        assertTrue(Fingerprint.isBlank(splash, width))
    }

    @Test
    fun aBlackScreenIsBlank() = assertTrue(Fingerprint.isBlank(frame { _, _ -> 0 }, width))

    @Test
    fun aPictureIsNotBlank() = assertFalse(Fingerprint.isBlank(frame { x, y -> (x + y) * 255 / (width + height) }, width))

    @Test
    fun aDarkSceneWithALitSubjectIsNotBlank() {
        val scene = frame { x, y -> if (x in 60..170 && y in 120..300) 150 + (x % 40) else 10 }
        assertFalse(Fingerprint.isBlank(scene, width))
    }
}
