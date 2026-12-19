package com.promptpix.ai

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File

/** Pinned files for the on-device image model. */
object DiffusionModel {
    val main = LeanModelSpec(
        id = "sd15-lcm-q8",
        displayName = "Stable Diffusion 1.5 LCM",
        downloadUrl = "https://huggingface.co/mpastusiak/sd-1.5-lcm-merged-gguf/resolve/main/sd-1.5-lcm-merged-q8_0.gguf",
        expectedBytes = 1_801_604_880L,
        sha256 = "84dcd46827cf0d82efe6a440e635603c2482da47adcca8ebf563e33f0c7d524f",
        licenceName = "CreativeML OpenRAIL-M",
        licenceUrl = "https://huggingface.co/mpastusiak/sd-1.5-lcm-merged-gguf",
        fileName = "sd15-lcm-q8.gguf"
    )
    val decoder = LeanModelSpec(
        id = "taesd",
        displayName = "Tiny image decoder (TAESD)",
        downloadUrl = "https://huggingface.co/madebyollin/taesd/resolve/main/diffusion_pytorch_model.safetensors",
        expectedBytes = 9_793_292L,
        sha256 = "db169d69145ec4ff064e49d99c95fa05d3eb04ee453de35824a6d0f325513549",
        licenceName = "MIT",
        licenceUrl = "https://huggingface.co/madebyollin/taesd",
        fileName = "taesd.safetensors"
    )
    val files = listOf(decoder, main)
    val totalBytes = files.sumOf { it.expectedBytes }
    const val SIZE_TEXT = "1.8 GB"
    const val DISCLOSURE = "Stable Diffusion 1.5 with LCM. Licence: CreativeML OpenRAIL-M, which forbids illegal, harmful or deceptive use. Photos are processed on this phone and never uploaded."

    fun isInstalled(store: LeanModelPackStore) = files.all { store.installedModel(it) != null }

    suspend fun install(store: LeanModelPackStore, onProgress: (Float) -> Unit) {
        var finished = 0L
        files.forEach { spec ->
            store.install(spec) { done, _ -> onProgress(((finished + done).toDouble() / totalBytes).toFloat()) }
            finished += spec.expectedBytes
        }
    }

    fun remove(store: LeanModelPackStore): Boolean = files.map { store.remove(it) }.all { it }
}

/** JNI entry point; see src/main/cpp/jni_bridge.cpp. */
object NativeDiffusion {
    interface Listener { fun onProgress(stage: String, done: Long, total: Long) }

    external fun nativeGenerate(
        model: ByteArray, taesd: ByteArray, prompt: ByteArray, negative: ByteArray, rgb: ByteArray,
        width: Int, height: Int, steps: Int, strength: Float, seed: Long, threads: Int, listener: Listener
    ): ByteArray

    external fun nativeCancel()

    /** Null when this phone can run the engine, otherwise the reason it cannot. */
    val unsupportedReason: String? by lazy {
        try {
            if (!cpuSupported(File("/proc/cpuinfo").readText())) UNSUPPORTED
            else { System.loadLibrary("aurix_diffusion"); null }
        } catch (_: java.io.IOException) { UNSUPPORTED } catch (_: UnsatisfiedLinkError) { UNSUPPORTED }
    }

    /** The library is compiled for ARMv8.2 with dot product and FP16; older chips would crash. */
    fun cpuSupported(cpuInfo: String): Boolean {
        val features = cpuInfo.lineSequence().filter { it.startsWith("Features") }
            .map { it.substringAfter(':').trim().split(' ').toSet() }.toList()
        return features.isNotEmpty() && features.all { "asimddp" in it && "asimdhp" in it }
    }

    private const val UNSUPPORTED = "This phone's processor cannot run the on-device AI engine."
}

class LocalDiffusionEngine(private val context: Context, private val store: LeanModelPackStore) : LocalImageGenerationEngine {
    override suspend fun generate(request: GenerationRequest, onProgress: (Float) -> Unit): GenerationResult = coroutineScope {
        NativeDiffusion.unsupportedReason?.let { throw IllegalStateException(it) }
        val model = store.installedModel(DiffusionModel.main)
        val decoder = store.installedModel(DiffusionModel.decoder)
        if (model == null || decoder == null) throw ModelNotConfiguredException("Download the AI model first.")
        val device = V1DeviceManager.inspect(context)
        check(device.availableRamMb >= MIN_AVAILABLE_RAM_MB) {
            "Only ${device.availableRamMb} MB of memory is free. Close other apps and try again."
        }

        // The native call blocks, so cancellation is forwarded to it and this scope waits for it to stop.
        val work = async(Dispatchers.Default) { run(request, model, decoder, device.cpuCores, onProgress) }
        try {
            work.await()
        } catch (cancelled: CancellationException) {
            NativeDiffusion.nativeCancel()
            throw cancelled
        }
    }

    private fun run(request: GenerationRequest, model: File, decoder: File, cores: Int, onProgress: (Float) -> Unit): GenerationResult {
        onProgress(Float.NaN)
        val photo = V1ImageInput.decodeForInference(context, request.source, 1024)
        val (width, height) = GenerationSize.forPhoto(photo.width, photo.height)
        val input = V1ImageInput.cropTo(photo, width, height)
        val pixels = IntArray(width * height)
        input.getPixels(pixels, 0, width, 0, 0, width, height)

        val output = NativeDiffusion.nativeGenerate(
            model.absolutePath.toByteArray(), decoder.absolutePath.toByteArray(),
            request.diffusionPrompt.toByteArray(), DiffusionPrompt.NEGATIVE.toByteArray(),
            PixelBytes.toRgb(pixels), width, height, STEPS, request.denoisingStrength, request.seed,
            threads(cores),
            object : NativeDiffusion.Listener {
                override fun onProgress(stage: String, done: Long, total: Long) =
                    onProgress(if (stage == "sampling" && total > 0) done.toFloat() / total else Float.NaN)
            }
        )
        val image = Bitmap.createBitmap(PixelBytes.toArgb(output), width, height, Bitmap.Config.ARGB_8888)
        return GenerationResult(image, request.seed, width, height)
    }

    companion object {
        const val STEPS = 8
        private const val MIN_AVAILABLE_RAM_MB = 1_500L
        /** Leave some cores for the system so the phone stays usable. */
        fun threads(cores: Int) = (cores - 2).coerceIn(2, 6)
    }
}

object PixelBytes {
    fun toRgb(argb: IntArray): ByteArray {
        val rgb = ByteArray(argb.size * 3)
        argb.forEachIndexed { i, p ->
            rgb[i * 3] = (p shr 16).toByte(); rgb[i * 3 + 1] = (p shr 8).toByte(); rgb[i * 3 + 2] = p.toByte()
        }
        return rgb
    }

    fun toArgb(rgb: ByteArray): IntArray = IntArray(rgb.size / 3) { i ->
        fun at(offset: Int) = rgb[i * 3 + offset].toInt() and 0xFF
        (0xFF shl 24) or (at(0) shl 16) or (at(1) shl 8) or at(2)
    }
}
