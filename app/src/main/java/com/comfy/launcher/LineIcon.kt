package com.comfy.launcher

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Bộ biểu tượng nét mảnh tự vẽ (lưới 24×24), cùng độ dày nét, bo tròn đầu nét —
 * dùng thống nhất cho cài đặt, menu nổi, chế độ tổng quan, thanh tìm kiếm.
 */
class LineIcon(private val kind: String, color: Int, private val weight: Float = 1.7f) : Drawable() {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        if (s <= 0f) return
        val (sp, fp) = paths(kind)
        canvas.save()
        canvas.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f)
        canvas.scale(s, s)
        stroke.strokeWidth = weight
        canvas.drawPath(sp, stroke)
        canvas.drawPath(fp, fill)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { stroke.alpha = alpha; fill.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) { stroke.colorFilter = cf; fill.colorFilter = cf; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = 72
    override fun getIntrinsicHeight(): Int = 72

    companion object {
        private val cache = HashMap<String, Pair<Path, Path>>()

        private fun rr(p: Path, l: Float, t: Float, r: Float, b: Float, rad: Float) =
            p.addRoundRect(RectF(l, t, r, b), rad, rad, Path.Direction.CW)

        private fun line(p: Path, vararg xy: Float) {
            p.moveTo(xy[0], xy[1])
            var i = 2
            while (i + 1 < xy.size) { p.lineTo(xy[i], xy[i + 1]); i += 2 }
        }

        private fun dot(p: Path, x: Float, y: Float, r: Float = 1.1f) = p.addCircle(x, y, r, Path.Direction.CW)

        fun paths(kind: String): Pair<Path, Path> = cache.getOrPut(kind) { build(kind) }

        private fun build(kind: String): Pair<Path, Path> {
            val s = Path()
            val f = Path()
            when (kind) {
                "home" -> {
                    line(s, 3.5f, 11f, 12f, 4f, 20.5f, 11f)
                    line(s, 6f, 9.5f, 6f, 20f, 18f, 20f, 18f, 9.5f)
                    line(s, 10f, 20f, 10f, 14.5f, 14f, 14.5f, 14f, 20f)
                }
                "plus" -> { line(s, 12f, 5f, 12f, 19f); line(s, 5f, 12f, 19f, 12f) }
                "trash" -> {
                    line(s, 4f, 7f, 20f, 7f)
                    line(s, 9.5f, 7f, 9.5f, 4.5f, 14.5f, 4.5f, 14.5f, 7f)
                    line(s, 6.2f, 7f, 7.2f, 20f, 16.8f, 20f, 17.8f, 7f)
                    line(s, 10.2f, 10.5f, 10.2f, 16.5f); line(s, 13.8f, 10.5f, 13.8f, 16.5f)
                }
                "widgets" -> {
                    rr(s, 4f, 4f, 10.5f, 10.5f, 2f); rr(s, 4f, 13.5f, 10.5f, 20f, 2f)
                    rr(s, 13.5f, 13.5f, 20f, 20f, 2f); s.addCircle(16.75f, 7.25f, 3.25f, Path.Direction.CW)
                }
                "image" -> {
                    rr(s, 3.5f, 5f, 20.5f, 19f, 2.5f)
                    s.addCircle(9f, 10f, 1.6f, Path.Direction.CW)
                    line(s, 3.8f, 17f, 9f, 12.5f, 13f, 16f, 16f, 13.5f, 20.2f, 17f)
                }
                "folder" -> line(s, 3.5f, 18.5f, 3.5f, 6f, 9.2f, 6f, 11.2f, 8.2f, 20.5f, 8.2f, 20.5f, 18.5f, 3.5f, 18.5f)
                "folderplus" -> {
                    line(s, 3.5f, 18.5f, 3.5f, 6f, 9.2f, 6f, 11.2f, 8.2f, 20.5f, 8.2f, 20.5f, 18.5f, 3.5f, 18.5f)
                    line(s, 12f, 10.8f, 12f, 16f); line(s, 9.4f, 13.4f, 14.6f, 13.4f)
                }
                "gear" -> {
                    s.addCircle(12f, 12f, 3f, Path.Direction.CW)
                    s.addCircle(12f, 12f, 6.6f, Path.Direction.CW)
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        val c = Math.cos(a).toFloat(); val n = Math.sin(a).toFloat()
                        line(s, 12f + c * 6.6f, 12f + n * 6.6f, 12f + c * 9f, 12f + n * 9f)
                    }
                }
                "phone" -> { rr(s, 7f, 3f, 17f, 21f, 2.6f); line(s, 10.8f, 18f, 13.2f, 18f) }
                "homescreen" -> {
                    rr(s, 6.5f, 2.5f, 17.5f, 21.5f, 2.6f)
                    rr(s, 8.8f, 6f, 11.3f, 8.5f, 0.7f); rr(s, 12.7f, 6f, 15.2f, 8.5f, 0.7f)
                    rr(s, 8.8f, 10f, 11.3f, 12.5f, 0.7f); rr(s, 12.7f, 10f, 15.2f, 12.5f, 0.7f)
                    line(s, 9f, 18.2f, 15f, 18.2f)
                }
                "shapes" -> {
                    s.addCircle(8f, 8f, 3.8f, Path.Direction.CW)
                    rr(s, 13f, 13f, 20f, 20f, 1.8f)
                    line(s, 16.5f, 3.8f, 20.5f, 10.2f, 12.5f, 10.2f, 16.5f, 3.8f)
                    line(s, 4.5f, 19.5f, 10.5f, 13.5f)
                }
                "dock" -> {
                    rr(s, 3f, 14.5f, 21f, 20.5f, 3f)
                    dot(f, 7.5f, 17.5f); dot(f, 12f, 17.5f); dot(f, 16.5f, 17.5f)
                    rr(s, 5f, 4f, 9.5f, 8.5f, 1.4f); rr(s, 14.5f, 4f, 19f, 8.5f, 1.4f)
                }
                "grid" -> for (x in listOf(6f, 12f, 18f)) for (y in listOf(6f, 12f, 18f)) dot(f, x, y, 1.6f)
                "swipe" -> {
                    s.addCircle(12f, 16.5f, 2.6f, Path.Direction.CW)
                    line(s, 12f, 12.5f, 12f, 4f); line(s, 8.8f, 7.2f, 12f, 4f, 15.2f, 7.2f)
                }
                "bell" -> {
                    s.moveTo(6.5f, 16.5f); s.lineTo(17.5f, 16.5f)
                    s.moveTo(7.3f, 16.5f); s.lineTo(7.3f, 11f)
                    s.cubicTo(7.3f, 7.6f, 9.4f, 5.6f, 12f, 5.6f)
                    s.cubicTo(14.6f, 5.6f, 16.7f, 7.6f, 16.7f, 11f); s.lineTo(16.7f, 16.5f)
                    line(s, 10.6f, 19.3f, 13.4f, 19.3f); line(s, 12f, 5.6f, 12f, 4f)
                }
                "backup" -> {
                    line(s, 4f, 15f, 4f, 19.5f, 20f, 19.5f, 20f, 15f)
                    line(s, 12f, 15f, 12f, 4.5f); line(s, 8f, 8.5f, 12f, 4.5f, 16f, 8.5f)
                }
                "restore" -> {
                    line(s, 4f, 15f, 4f, 19.5f, 20f, 19.5f, 20f, 15f)
                    line(s, 12f, 4.5f, 12f, 15f); line(s, 8f, 11f, 12f, 15f, 16f, 11f)
                }
                "info" -> { s.addCircle(12f, 12f, 8.5f, Path.Direction.CW); line(s, 12f, 11f, 12f, 16.5f); dot(f, 12f, 7.9f) }
                "lock" -> {
                    rr(s, 5.5f, 11f, 18.5f, 20.5f, 2.5f)
                    s.moveTo(8.5f, 11f); s.lineTo(8.5f, 8.5f); s.cubicTo(8.5f, 4f, 15.5f, 4f, 15.5f, 8.5f); s.lineTo(15.5f, 11f)
                }
                "eyeoff" -> {
                    s.moveTo(3f, 12f); s.cubicTo(6f, 6.5f, 18f, 6.5f, 21f, 12f); s.cubicTo(18f, 17.5f, 6f, 17.5f, 3f, 12f)
                    s.addCircle(12f, 12f, 2.6f, Path.Direction.CW); line(s, 4.5f, 4.5f, 19.5f, 19.5f)
                }
                "search" -> { s.addCircle(10.5f, 10.5f, 6f, Path.Direction.CW); line(s, 15f, 15f, 20f, 20f) }
                "mic" -> {
                    rr(s, 9.4f, 3.5f, 14.6f, 13.5f, 2.6f)
                    s.moveTo(6.5f, 11f); s.cubicTo(6.5f, 18.2f, 17.5f, 18.2f, 17.5f, 11f)
                    line(s, 12f, 16.4f, 12f, 20.5f); line(s, 9f, 20.5f, 15f, 20.5f)
                }
                "more" -> { dot(f, 12f, 5.5f, 1.5f); dot(f, 12f, 12f, 1.5f); dot(f, 12f, 18.5f, 1.5f) }
                "select" -> { s.addCircle(12f, 12f, 8.5f, Path.Direction.CW); line(s, 8.2f, 12.3f, 10.9f, 15f, 15.9f, 9.6f) }
                "edit" -> {
                    line(s, 4.5f, 19.5f, 5.3f, 15.7f, 15.6f, 5.4f, 18.6f, 8.4f, 8.3f, 18.7f, 4.5f, 19.5f)
                    line(s, 13.5f, 7.5f, 16.5f, 10.5f)
                }
                "close" -> { line(s, 6.5f, 6.5f, 17.5f, 17.5f); line(s, 17.5f, 6.5f, 6.5f, 17.5f) }
                "addhome" -> { rr(s, 4f, 4f, 20f, 20f, 4.5f); line(s, 12f, 8.5f, 12f, 15.5f); line(s, 8.5f, 12f, 15.5f, 12f) }
                "out" -> {
                    line(s, 10f, 4.5f, 4.5f, 4.5f, 4.5f, 19.5f, 19.5f, 19.5f, 19.5f, 14f)
                    line(s, 11f, 13f, 19.5f, 4.5f); line(s, 13.8f, 4.5f, 19.5f, 4.5f, 19.5f, 10.2f)
                }
                "resize" -> {
                    line(s, 5f, 19f, 19f, 5f)
                    line(s, 5f, 13f, 5f, 19f, 11f, 19f); line(s, 13f, 5f, 19f, 5f, 19f, 11f)
                }
                "sort" -> { line(s, 5f, 7f, 19f, 7f); line(s, 5f, 12f, 15f, 12f); line(s, 5f, 17f, 11f, 17f) }
                "clock" -> { s.addCircle(12f, 12f, 8.5f, Path.Direction.CW); line(s, 12f, 7.5f, 12f, 12f, 15.3f, 14f) }
                "moon" -> {
                    s.moveTo(19.5f, 14.2f); s.cubicTo(14f, 16.5f, 7.8f, 11.6f, 10.2f, 4.3f)
                    s.cubicTo(5.6f, 5.4f, 3.4f, 10f, 4.8f, 14.2f); s.cubicTo(6.8f, 19.8f, 15.4f, 20.8f, 19.5f, 14.2f)
                }
                "sparkle" -> {
                    s.moveTo(11f, 4f); s.cubicTo(11.5f, 9f, 13f, 10.5f, 18f, 11f)
                    s.cubicTo(13f, 11.5f, 11.5f, 13f, 11f, 18f); s.cubicTo(10.5f, 13f, 9f, 11.5f, 4f, 11f)
                    s.cubicTo(9f, 10.5f, 10.5f, 9f, 11f, 4f)
                    line(s, 18.5f, 15.5f, 18.5f, 20.5f); line(s, 16f, 18f, 21f, 18f)
                }
                "shortcut" -> { line(s, 7f, 17f, 17f, 7f); line(s, 9.5f, 7f, 17f, 7f, 17f, 14.5f) }
                "back" -> { line(s, 19f, 12f, 5f, 12f); line(s, 11f, 6f, 5f, 12f, 11f, 18f) }
                "chevron" -> line(s, 9.5f, 5.5f, 16f, 12f, 9.5f, 18.5f)
                "check" -> line(s, 5f, 12.5f, 10f, 17.5f, 19f, 7f)
                "pages" -> { rr(s, 7.5f, 3.5f, 19.5f, 16.5f, 2f); line(s, 4.5f, 7f, 4.5f, 20.5f, 16f, 20.5f) }
                "sun" -> {
                    s.addCircle(12f, 12f, 3.8f, Path.Direction.CW)
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        val c = Math.cos(a).toFloat(); val n = Math.sin(a).toFloat()
                        line(s, 12f + c * 6.5f, 12f + n * 6.5f, 12f + c * 8.6f, 12f + n * 8.6f)
                    }
                }
                "refresh" -> {
                    s.addArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), -60f, 300f)
                    line(s, 15.8f, 3.6f, 15.8f, 6.8f, 19f, 6.8f)
                }
                "android" -> {
                    rr(s, 4f, 4f, 20f, 20f, 4.5f)
                    line(s, 8.5f, 13f, 11f, 15.5f, 15.5f, 9.5f)
                }
                else -> rr(s, 4f, 4f, 20f, 20f, 4.5f)
            }
            return s to f
        }
    }
}
