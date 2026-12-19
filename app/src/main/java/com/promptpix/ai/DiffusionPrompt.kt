package com.promptpix.ai

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Stable Diffusion reads a short description of the finished picture (about 75 tokens),
 * not instructions such as "Apply a transformation to the photo".
 */
object DiffusionPrompt {
    const val NEGATIVE = "blurry, low quality, deformed, extra limbs, watermark, text"
    private const val MAX_USER_LENGTH = 160

    fun build(userRequest: String, subject: String, styles: List<Effect>): String =
        (styles.map { describe(it) } + subject.clean() + userRequest.clean() + "highly detailed")
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .joinToString(", ")

    private fun describe(style: Effect): String {
        val name = style.title.lowercase()
        return when {
            style.category.startsWith("Art") -> "$name artwork"
            style.category.startsWith("Materials") -> "made of $name"
            style.category.startsWith("Colour") -> "$name colours, photograph"
            style.category.startsWith("Nature") -> "$name background"
            style.category.startsWith("Camera") -> "$name photograph"
            style.category.startsWith("Photography") -> name
            else -> "$name scene"
        }
    }

    private fun String.clean() = replace(Regex("\\s+"), " ").trim().take(MAX_USER_LENGTH)
}

/** Picks a size the model supports (multiples of 64) that keeps the photo's shape. */
object GenerationSize {
    private const val TARGET_AREA = 384 * 512

    fun forPhoto(width: Int, height: Int): Pair<Int, Int> {
        require(width > 0 && height > 0) { "Invalid photo size." }
        val ratio = (width.toDouble() / height).coerceIn(0.5, 2.0)
        fun snap(value: Double) = ((value / 64).roundToInt() * 64).coerceIn(256, 640)
        return snap(sqrt(TARGET_AREA * ratio)) to snap(sqrt(TARGET_AREA / ratio))
    }
}
