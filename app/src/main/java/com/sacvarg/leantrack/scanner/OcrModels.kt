package com.sacvarg.leantrack.scanner

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Axis-aligned OCR bounding box in image pixels. */
data class OcrRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun verticalOverlap(other: OcrRect): Float {
        val overlap = min(bottom, other.bottom) - max(top, other.top)
        return max(0f, overlap)
    }

    fun horizontalGap(other: OcrRect): Float = max(other.left - right, left - other.right)

    fun union(other: OcrRect): OcrRect = OcrRect(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    fun expanded(fractionX: Float, fractionY: Float = fractionX): OcrRect {
        val dx = width * fractionX
        val dy = height * fractionY
        return OcrRect(left - dx, top - dy, right + dx, bottom + dy)
    }

    fun isUsable(): Boolean = width > 0f && height > 0f
}

/** A recognised word/token with its position. Confidence is null when the OCR engine does not expose it. */
data class OcrElement(
    val text: String,
    val box: OcrRect? = null,
    val confidence: Float? = null,
)

/** A visual OCR line. Elements are ordered left-to-right when boxes are available. */
data class OcrLine(
    val text: String,
    val box: OcrRect? = null,
    val elements: List<OcrElement> = emptyList(),
    val confidence: Float? = null,
) {
    fun orderedElements(): List<OcrElement> {
        if (elements.isEmpty()) return listOf(OcrElement(text, box, confidence))
        val withBoxes = elements.filter { it.box != null }
        if (withBoxes.size == elements.size) return elements.sortedBy { it.box!!.left }
        val indexed = elements.withIndex().sortedBy { it.value.box?.left ?: it.index.toFloat() }
        return indexed.map { it.value }
    }
}

/** A group of OCR lines as returned by ML Kit. */
data class OcrBlock(
    val text: String,
    val box: OcrRect? = null,
    val lines: List<OcrLine> = emptyList(),
)

/**
 * Structured OCR output. Keeping boxes and element ordering is what makes spatial nutrition-table
 * parsing possible; flattened text alone loses the column structure.
 */
data class OcrLayout(
    val blocks: List<OcrBlock> = emptyList(),
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val variant: String = "original",
    val fullText: String = "",
) {
    fun allLines(): List<OcrLine> = blocks.flatMap { it.lines }.ifEmpty {
        if (fullText.isNotBlank()) OcrLayout.fromText(fullText, variant).blocks.flatMap { it.lines } else emptyList()
    }

    fun text(): String =
        fullText.ifBlank { allLines().joinToString("\n") { it.text } }

    fun withVariant(name: String): OcrLayout = copy(variant = name)

    companion object {
        private const val SYNTHETIC_CHAR_WIDTH = 10f
        private const val SYNTHETIC_LINE_HEIGHT = 20f

        /**
         * Builds a spatial layout from plain text. Cells separated by tabs or two-plus spaces are
         * treated as separate elements with x positions proportional to their character offsets,
         * which also preserves dual-column raw OCR text used by existing callers and tests.
         */
        fun fromText(raw: String, variant: String = "text"): OcrLayout {
            val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
                .split('\n')
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
            if (lines.isEmpty()) return OcrLayout(variant = variant, fullText = raw)
            var maxWidth = 1f
            val ocrLines = lines.mapIndexed { index, line ->
                val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                val trimmed = line.trim()
                val cells = splitCells(trimmed)
                val elements = cells.map { cell ->
                    val x = (indent + cell.start).coerceAtLeast(0) * SYNTHETIC_CHAR_WIDTH
                    OcrElement(
                        text = cell.text,
                        box = OcrRect(
                            left = x,
                            top = index * SYNTHETIC_LINE_HEIGHT,
                            right = x + max(1, cell.text.length) * SYNTHETIC_CHAR_WIDTH,
                            bottom = (index + 1) * SYNTHETIC_LINE_HEIGHT,
                        ),
                    )
                }
                val width = (indent + trimmed.length) * SYNTHETIC_CHAR_WIDTH
                maxWidth = max(maxWidth, width)
                OcrLine(
                    text = trimmed,
                    box = OcrRect(
                        left = indent * SYNTHETIC_CHAR_WIDTH,
                        top = index * SYNTHETIC_LINE_HEIGHT,
                        right = max(width, 1f),
                        bottom = (index + 1) * SYNTHETIC_LINE_HEIGHT,
                    ),
                    elements = elements,
                )
            }
            return OcrLayout(
                blocks = listOf(
                    OcrBlock(
                        text = lines.joinToString("\n") { it.trim() },
                        box = OcrRect(0f, 0f, maxWidth, ocrLines.size * SYNTHETIC_LINE_HEIGHT),
                        lines = ocrLines,
                    )
                ),
                imageWidth = maxWidth.toInt(),
                imageHeight = (ocrLines.size * SYNTHETIC_LINE_HEIGHT).toInt(),
                variant = variant,
                fullText = raw,
            )
        }

        private data class Cell(val text: String, val start: Int)

        private fun splitCells(line: String): List<Cell> {
            if (line.contains('\t')) {
                val out = mutableListOf<Cell>()
                var start = 0
                var pos = 0
                for (part in line.split('\t')) {
                    val text = part.trim()
                    if (text.isNotEmpty()) {
                        val local = part.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                        out += Cell(text, pos + local)
                    }
                    pos += part.length + 1
                    start = pos
                }
                return out
            }
            val matches = Regex("\\s{2,}").findAll(line).toList()
            if (matches.isEmpty()) return listOf(Cell(line.trim(), line.indexOf(line.trim()).coerceAtLeast(0)))
            val out = mutableListOf<Cell>()
            var cursor = 0
            for (m in matches) {
                addCell(line, cursor, m.range.first, out)
                cursor = m.range.last + 1
            }
            addCell(line, cursor, line.length, out)
            return out.ifEmpty { listOf(Cell(line.trim(), 0)) }
        }

        private fun addCell(line: String, from: Int, to: Int, out: MutableList<Cell>) {
            if (from >= to) return
            val piece = line.substring(from, to)
            val text = piece.trim()
            if (text.isEmpty()) return
            val leading = piece.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            out += Cell(text, from + leading)
        }
    }
}

internal fun OcrRect?.safeWidth(): Float = this?.width ?: 0f

internal fun OcrRect?.verticalCenter(): Float? = this?.centerY

internal fun roughlyEqual(a: Double, b: Double, tolerance: Double): Boolean {
    val scale = max(1.0, max(abs(a), abs(b)))
    return abs(a - b) <= max(tolerance, scale * 0.02)
}
