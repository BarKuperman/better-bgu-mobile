package com.betterbgu.app.core.bgu4u

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import java.io.ByteArrayOutputStream
import java.util.Locale

data class DistributionSharePayload(
    val courseTitle: String,
    val courseCode: String,
    val semesterLabel: String,
    val displayTitle: String,
    val sourceSubtitle: String,
    val isExamGrade: Boolean,
    val buckets: List<GradeDistributionBucket>,
    val totalExaminees: Int,
    val mean: Double?,
    val stdDev: Double?,
    val passRatePercent: Double?,
    val examDate: String?,
)

/**
 * Renders a privacy-safe, high-DPI Hebrew RTL PNG summary card for a BGU4U grade distribution
 * (omitting personal student grade, highlight, percentile, and any student PII).
 */
object Bgu4uDistributionShareRenderer {

    private const val WIDTH_PX = 1080
    private const val HEIGHT_PX = 1060

    fun renderPngBytes(payload: DistributionSharePayload): ByteArray {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgColor = Color.parseColor("#111318")
        val cardColor = Color.parseColor("#1A1E28")
        val tileColor = Color.parseColor("#222735")
        val borderColor = Color.parseColor("#2E3547")
        val textPrimary = Color.parseColor("#F4F6FB")
        val textMuted = Color.parseColor("#9BA4B8")

        val accentColor = if (payload.isExamGrade) {
            Color.parseColor("#7DD3FC")
        } else {
            Color.parseColor("#FF944D")
        }
        val accentContainer = if (payload.isExamGrade) {
            Color.parseColor("#1D3446")
        } else {
            Color.parseColor("#3B2518")
        }
        val accentText = if (payload.isExamGrade) {
            Color.parseColor("#BAE6FD")
        } else {
            Color.parseColor("#FFC8A2")
        }

        // Background
        canvas.drawColor(bgColor)

        val pad = 56f
        val contentWidth = (WIDTH_PX - pad * 2).toInt()
        var y = 60f

        // Course Title (RTL BiDi-safe StaticLayout)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        y = drawRtlText(canvas, payload.courseTitle, titlePaint, pad, y, contentWidth, maxLines = 2)
        y += 8f

        // Course Code + Semester Subtitle
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 28f
            typeface = Typeface.DEFAULT
        }
        val metaLine = "${payload.courseCode} · ${payload.semesterLabel}"
        y = drawRtlText(canvas, metaLine, subtitlePaint, pad, y, contentWidth, maxLines = 1)
        y += 28f

        // Source & Type Banner Pill
        val bannerHeight = 76f
        val bannerRect = RectF(pad, y, WIDTH_PX - pad, y + bannerHeight)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentContainer
        }
        canvas.drawRoundRect(bannerRect, 22f, 22f, fillPaint)

        // Accent dot on RTL start (right side)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        canvas.drawCircle(WIDTH_PX - pad - 30f, y + bannerHeight / 2f, 9f, dotPaint)

        val bannerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentText
            textSize = 27f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        drawRtlText(
            canvas = canvas,
            text = Bgu4uRules.formatShareBannerText(payload.displayTitle, payload.sourceSubtitle),
            paint = bannerTextPaint,
            left = pad + 24f,
            top = y + 20f,
            width = contentWidth - 76,
            maxLines = 1,
        )
        y += bannerHeight + 28f

        // Chart Card Container
        val chartCardHeight = 470f
        val chartRect = RectF(pad, y, WIDTH_PX - pad, y + chartCardHeight)
        fillPaint.color = cardColor
        canvas.drawRoundRect(chartRect, 28f, 28f, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = borderColor
        }
        canvas.drawRoundRect(chartRect, 28f, 28f, strokePaint)

        // Chart title inside card
        val chartHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        drawRtlText(canvas, "התפלגות לפי טווח ציונים", chartHeaderPaint, pad + 28f, y + 24f, contentWidth - 56, maxLines = 1)

        // Draw 10 LTR histogram bars
        val buckets = payload.buckets
        val maxCount = buckets.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
        val plotLeft = pad + 32f
        val plotRight = WIDTH_PX - pad - 32f
        val plotBottom = y + chartCardHeight - 64f
        val maxBarHeight = 290f
        val slotWidth = (plotRight - plotLeft) / buckets.size.coerceAtLeast(1)
        val barWidth = slotWidth * 0.64f

        val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 23f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bucketLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 22f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT
        }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        val emptyBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = borderColor
        }

        // Baseline
        val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            strokeWidth = 2f
        }
        canvas.drawLine(plotLeft, plotBottom + 2f, plotRight, plotBottom + 2f, baselinePaint)

        buckets.forEachIndexed { idx, bucket ->
            val centerX = plotLeft + slotWidth * (idx + 0.5f)
            val fraction = bucket.count.toFloat() / maxCount.toFloat()
            val barHeight = if (bucket.count == 0) 6f else (fraction * maxBarHeight).coerceAtLeast(18f)
            val barRect = RectF(
                centerX - barWidth / 2f,
                plotBottom - barHeight,
                centerX + barWidth / 2f,
                plotBottom,
            )
            canvas.drawRoundRect(barRect, 10f, 10f, if (bucket.count == 0) emptyBarPaint else barPaint)

            if (bucket.count > 0) {
                canvas.drawText(bucket.count.toString(), centerX, barRect.top - 12f, countPaint)
            } else {
                val zeroPaint = Paint(countPaint).apply { color = textMuted; typeface = Typeface.DEFAULT }
                canvas.drawText("0", centerX, barRect.top - 10f, zeroPaint)
            }

            val shortLabel = Bgu4uRules.formatBucketShortLabel(bucket.label)
            canvas.drawText(shortLabel, centerX, plotBottom + 36f, bucketLabelPaint)
        }

        y += chartCardHeight + 28f

        // 4-Column Metric Tiles (ordered RTL right-to-left: ממוצע, סטיית תקן, נבחנים, עוברים)
        val metrics = listOf(
            "עוברים" to (payload.passRatePercent?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "—"),
            "נבחנים" to payload.totalExaminees.toString(),
            "סטיית תקן" to (payload.stdDev?.let { String.format(Locale.US, "%.2f", it) } ?: "—"),
            "ממוצע" to (payload.mean?.let { String.format(Locale.US, "%.2f", it) } ?: "—"),
        )
        val tileGap = 18f
        val tileWidth = (contentWidth - tileGap * 3) / 4f
        val tileHeight = 136f

        val tileLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val tileValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 38f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        metrics.forEachIndexed { idx, (label, value) ->
            val left = pad + idx * (tileWidth + tileGap)
            val rect = RectF(left, y, left + tileWidth, y + tileHeight)
            fillPaint.color = tileColor
            canvas.drawRoundRect(rect, 22f, 22f, fillPaint)
            canvas.drawRoundRect(rect, 22f, 22f, strokePaint)

            val cx = left + tileWidth / 2f
            canvas.drawText(label, cx, y + 48f, tileLabelPaint)
            canvas.drawText(value, cx, y + 104f, tileValuePaint)
        }

        y += tileHeight + 36f

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 23f
            textAlign = Paint.Align.CENTER
        }
        val footerText = if (!payload.examDate.isNullOrBlank()) {
            "Better BGU · תאריך בחינה: ${payload.examDate}"
        } else {
            "Better BGU"
        }
        canvas.drawText(footerText, WIDTH_PX / 2f, y + 20f, footerPaint)

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun drawRtlText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        left: Float,
        top: Float,
        width: Int,
        maxLines: Int,
    ): Float {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(maxLines)
            .build()
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
        return top + layout.height
    }
}
