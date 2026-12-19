package com.promptpix.ai

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.CancellationException

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data class Preparing(val message: String = "Preparing image…") : GenerationUiState
    data class Running(val progress: Float?, val message: String) : GenerationUiState
    data class Success(val result: GenerationResult) : GenerationUiState
    data class Failed(val message: String, val modelMissing: Boolean = false) : GenerationUiState
}

/**
 * One orchestration point for Generate, Try Again and HD Enhance.
 * UI observes state; only actual engine callbacks can report determinate progress.
 */
class V1GenerationCoordinator(
    private val imageEngine: LocalImageGenerationEngine,
    private val upscaler: LocalSuperResolutionEngine
) {
    var state: GenerationUiState = GenerationUiState.Idle
        private set

    private var lastRequest: GenerationRequest? = null

    suspend fun generate(request: GenerationRequest, onState: (GenerationUiState) -> Unit = {}): GenerationUiState {
        lastRequest = request
        return run(request, onState)
    }

    suspend fun generateVariants(request: GenerationRequest, count: Int = 4, onState: (GenerationUiState) -> Unit = {}): List<GenerationResult> {
        require(count in 1..4) { "Variant count must be between one and four." }
        lastRequest = request
        val outputs = mutableListOf<GenerationResult>()
        repeat(count) { index ->
            val seed = if (index == 0) request.seed else V1Shuffle.nextSeed(outputs.last().seed).seed
            when (val outcome = run(request.copy(seed = seed), onState)) {
                is GenerationUiState.Success -> outputs += outcome.result
                is GenerationUiState.Failed -> throw IllegalStateException(outcome.message)
                else -> throw IllegalStateException("Variant generation did not complete.")
            }
        }
        return outputs
    }

    suspend fun shuffle(onState: (GenerationUiState) -> Unit = {}): GenerationUiState {
        val previous = lastRequest
            ?: return GenerationUiState.Failed("Generate an image before using Try Again.")
        val next = previous.copy(seed = V1Shuffle.nextSeed(previous.seed).seed)
        lastRequest = next
        return run(next, onState)
    }

    suspend fun enhanceHd(source: Bitmap): Bitmap {
        state = GenerationUiState.Preparing("Preparing HD enhancement…")
        return try {
            upscaler.upscale(SuperResolutionRequest(source, scale = 2))
        } catch (cancelled: CancellationException) {
            state = GenerationUiState.Idle
            throw cancelled
        } catch (error: Exception) {
            state = GenerationUiState.Failed(
                error.message ?: "HD enhancement failed.",
                error is ModelNotConfiguredException
            )
            throw error
        }
    }

    private suspend fun run(request: GenerationRequest, onState: (GenerationUiState) -> Unit = {}): GenerationUiState {
        state = GenerationUiState.Preparing()
        onState(state)
        return try {
            val result = imageEngine.generate(request) { raw ->
                // A callback of NaN or a negative value must not corrupt the UI.
                val progress = raw.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
                state = GenerationUiState.Running(progress, "Generating image…")
                onState(state)
            }
            require(!result.image.isRecycled) { "Inference returned an invalid image." }
            state = GenerationUiState.Success(result)
            onState(state)
            state
        } catch (cancelled: CancellationException) {
            state = GenerationUiState.Idle
            throw cancelled
        } catch (error: Exception) {
            state = GenerationUiState.Failed(
                error.message ?: "Image generation failed.",
                error is ModelNotConfiguredException
            )
            onState(state)
            state
        }
    }
}

/** Memory-bounded URI decode utility; never modifies or recycles the original source. */
object V1ImageInput {
    fun decodeForInference(context: android.content.Context, uri: Uri, maxEdge: Int): Bitmap {
        require(maxEdge >= 128) { "Inference edge must be at least 128 pixels." }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, bounds)
        } ?: throw IllegalArgumentException("Cannot open selected photo.")
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Selected file is not a decodable image." }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, options)
        } ?: throw IllegalArgumentException("Photo decoding failed.")
        val upright = applyOrientation(context, uri, decoded)
        val longest = maxOf(upright.width, upright.height)
        if (longest <= maxEdge) return upright
        val scale = maxEdge.toFloat() / longest
        val resized = Bitmap.createScaledBitmap(
            upright,
            (upright.width * scale).toInt().coerceAtLeast(1),
            (upright.height * scale).toInt().coerceAtLeast(1),
            true
        )
        if (resized !== upright) upright.recycle()
        return resized
    }

    /** Cameras often store photos sideways and record the rotation in EXIF, which BitmapFactory ignores. */
    private fun applyOrientation(context: android.content.Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: java.io.IOException) { null }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (upright !== bitmap) bitmap.recycle()
        return upright
    }

    /** Centre-crops and scales to exactly the size the model runs at. */
    fun cropTo(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        val scale = maxOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val cropWidth = (width / scale).toInt().coerceIn(1, bitmap.width)
        val cropHeight = (height / scale).toInt().coerceIn(1, bitmap.height)
        val cropped = Bitmap.createBitmap(bitmap, (bitmap.width - cropWidth) / 2, (bitmap.height - cropHeight) / 2, cropWidth, cropHeight)
        return Bitmap.createScaledBitmap(cropped, width, height, true)
    }
}
