package com.sacvarg.leantrack.scanner

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LabelScanOutcome(
    val parsed: ParsedLabel,
    val layout: OcrLayout,
    val text: String,
    val diagnostics: LabelScanDiagnostics,
)

/** One preprocessing variant plus whether the pipeline owns (should recycle) its bitmap. */
private data class PreparedVariant(
    val name: String,
    val bitmap: Bitmap,
    val owned: Boolean,
)

/**
 * On-device multi-pass label scanner: structured ML Kit OCR (blocks/lines/elements with boxes) over
 * a small, fixed set of preprocessing variants, spatial parsing, then conservative consistency-based
 * combination. The number of passes is bounded (original + enhanced, plus one tight-crop pass only
 * when the first two are weak), so scanning never enters an unbounded retry loop.
 */
object LabelScanPipeline {
    private const val MAX_OCR_DIM = 1700
    private const val MIN_OCR_DIM = 900

    suspend fun scan(bitmap: Bitmap): LabelScanOutcome = withContext(Dispatchers.Default) {
        val prepared = mutableListOf<PreparedVariant>()
        val results = mutableListOf<OcrVariantResult>()
        val variantDiagnostics = mutableListOf<VariantDiagnostics>()
        val layouts = mutableMapOf<String, OcrLayout>()

        fun cleanup(variant: PreparedVariant) {
            if (variant.owned && !variant.bitmap.isRecycled) runCatching { variant.bitmap.recycle() }
        }

        try {
            val original = prepareBase(bitmap, "original")
            prepared += original
            results += parseVariant(original.name, original.bitmap, layouts, variantDiagnostics)

            val enhancedBitmap = enhanceGrayContrastSharpen(prepared[0].bitmap)
            if (enhancedBitmap != null) {
                val enhanced = PreparedVariant("enhanced_gray", enhancedBitmap, true)
                prepared += enhanced
                results += parseVariant(enhanced.name, enhanced.bitmap, layouts, variantDiagnostics)
                cleanup(enhanced)
                prepared.remove(enhanced)
            }

            val bestSoFar = NutritionOcrCombiner.combine(results).parsed
            val weak = bestSoFar.confidence != "high" ||
                bestSoFar.fieldsFound < 5 ||
                bestSoFar.uncertainFields.isNotEmpty() ||
                bestSoFar.dualColumns ||
                bestSoFar.detectedBasis == LabelBasis.UNKNOWN
            if (weak) {
                val tightBitmap = tightCropEnhanced(prepared[0].bitmap)
                if (tightBitmap != null) {
                    val tight = PreparedVariant("tight_crop", tightBitmap, true)
                    prepared += tight
                    results += parseVariant(tight.name, tight.bitmap, layouts, variantDiagnostics)
                    cleanup(tight)
                    prepared.remove(tight)
                }
            }
        } finally {
            prepared.forEach { cleanup(it) }
        }

        val combined = NutritionOcrCombiner.combine(results)
        val selectedLayout = layouts[combined.selectedVariant] ?: layouts.values.firstOrNull() ?: OcrLayout()
        val parsed = combined.parsed
        val diagnostics = LabelScanDiagnosticsBuilder.build(
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            selectedVariant = combined.selectedVariant,
            variants = variantDiagnostics,
            parsed = parsed,
        )
        LabelScanOutcome(
            parsed = parsed,
            layout = selectedLayout,
            text = selectedLayout.text().ifBlank { parsed.rawText },
            diagnostics = diagnostics,
        )
    }

    private suspend fun parseVariant(
        name: String,
        bitmap: Bitmap,
        layouts: MutableMap<String, OcrLayout>,
        diagnostics: MutableList<VariantDiagnostics>,
    ): OcrVariantResult {
        val layout = recognizeLayout(bitmap, name)
        layouts[name] = layout
        val parsed = NutritionLabelParser.parse(layout, originalRawText = layout.text())
        diagnostics += LabelScanDiagnosticsBuilder.variantDiagnostics(name, layout, parsed)
        return OcrVariantResult(name, layout, parsed)
    }

    private suspend fun recognizeLayout(bitmap: Bitmap, variant: String): OcrLayout =
        suspendCancellableCoroutine { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    runCatching { recognizer.close() }
                    val layout = runCatching { toLayout(result, bitmap.width, bitmap.height, variant) }
                        .getOrElse { OcrLayout(imageWidth = bitmap.width, imageHeight = bitmap.height, variant = variant) }
                    if (cont.isActive) cont.resume(layout)
                }
                .addOnFailureListener {
                    runCatching { recognizer.close() }
                    if (cont.isActive) {
                        cont.resume(OcrLayout(imageWidth = bitmap.width, imageHeight = bitmap.height, variant = variant))
                    }
                }
        }

    private fun toLayout(result: Text, width: Int, height: Int, variant: String): OcrLayout {
        fun boxOf(rect: android.graphics.Rect?): OcrRect? =
            rect?.let { if (it.width() > 0 && it.height() > 0) OcrRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) else null }

        val blocks = result.textBlocks.map { block ->
            val lines = block.lines.map { line ->
                val elements = line.elements.map { el ->
                    OcrElement(text = el.text, box = boxOf(el.boundingBox), confidence = null)
                }
                OcrLine(
                    text = line.text,
                    box = boxOf(line.boundingBox),
                    elements = elements,
                    confidence = null,
                )
            }
            OcrBlock(
                text = block.text,
                box = boxOf(block.boundingBox),
                lines = lines,
            )
        }
        return OcrLayout(
            blocks = blocks,
            imageWidth = width,
            imageHeight = height,
            variant = variant,
            fullText = result.text,
        )
    }

    // ---------------------------------------------------------------------------
    // Image preprocessing (memory-safe, on-device)
    // ---------------------------------------------------------------------------

    private fun prepareBase(source: Bitmap, name: String): PreparedVariant {
        val longest = max(source.width, source.height)
        val target = when {
            longest > MAX_OCR_DIM -> scaleToLongest(source, MAX_OCR_DIM)
            longest in 1 until MIN_OCR_DIM -> scaleToLongest(source, min(MAX_OCR_DIM, 1200))
            else -> source
        }
        return PreparedVariant(name, target, target !== source)
    }

    private fun scaleToLongest(source: Bitmap, longestTarget: Int): Bitmap {
        val longest = max(source.width, source.height).coerceAtLeast(1)
        val scale = longestTarget.toFloat() / longest
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    /**
     * Grayscale + auto-levels contrast + mild 3x3 sharpening. Works on a bounded-size bitmap and
     * always returns a new bitmap (caller owns it).
     */
    private fun enhanceGrayContrastSharpen(source: Bitmap): Bitmap? = runCatching {
        val working = if (max(source.width, source.height) > MAX_OCR_DIM) {
            scaleToLongest(source, MAX_OCR_DIM)
        } else source
        val w = working.width
        val h = working.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        val histogram = IntArray(256)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val y = ((r * 77 + g * 150 + b * 29) shr 8).coerceIn(0, 255)
            gray[i] = y
            histogram[y]++
        }
        val total = gray.size
        val lowTarget = (total * 0.02).toInt().coerceAtLeast(1)
        val highTarget = (total * 0.98).toInt().coerceAtMost(total - 1)
        var acc = 0
        var low = 0
        var high = 255
        for (v in 0..255) {
            acc += histogram[v]
            if (acc >= lowTarget) { low = v; break }
        }
        acc = 0
        for (v in 0..255) {
            acc += histogram[v]
            if (acc >= highTarget) { high = v; break }
        }
        if (high <= low + 4) { low = 0; high = 255 }
        val range = (high - low).coerceAtLeast(1)
        val leveled = IntArray(total)
        for (i in gray.indices) {
            leveled[i] = (((gray[i] - low) * 255) / range).coerceIn(0, 255)
        }
        val out = IntArray(total)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                val center = leveled[i]
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    out[i] = Color.rgb(center, center, center)
                    continue
                }
                val sharpened = (center * 5 - leveled[i - 1] - leveled[i + 1] - leveled[i - w] - leveled[i + w])
                val v = sharpened.coerceIn(0, 255)
                out[i] = Color.rgb(v, v, v)
            }
        }
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        if (working !== source) working.recycle()
        result
    }.getOrNull()

    /** Alternative crop focused on the table area (trims outer margins) then enhances it. */
    private fun tightCropEnhanced(source: Bitmap): Bitmap? = runCatching {
        val w = source.width
        val h = source.height
        if (w < 40 || h < 40) return null
        val marginX = (w * 0.06f).roundToInt().coerceAtMost(w / 4)
        val marginY = (h * 0.06f).roundToInt().coerceAtMost(h / 4)
        val cropW = (w - marginX * 2).coerceAtLeast(1)
        val cropH = (h - marginY * 2).coerceAtLeast(1)
        val cropped = Bitmap.createBitmap(source, marginX, marginY, cropW, cropH)
        val enhanced = enhanceGrayContrastSharpen(cropped)
        if (cropped !== source && !cropped.isRecycled) cropped.recycle()
        if (enhanced == null) return null
        val longest = max(enhanced.width, enhanced.height)
        if (longest < MIN_OCR_DIM) {
            val scaled = scaleToLongest(enhanced, 1200)
            enhanced.recycle()
            scaled
        } else enhanced
    }.getOrNull()
}
