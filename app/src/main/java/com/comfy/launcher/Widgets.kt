package com.comfy.launcher

import android.app.WallpaperManager
import android.appwidget.AppWidgetHostView
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Khung nhận cử chỉ: vuốt lên/xuống (có thể "theo ngón tay"), chạm 1 lần, chạm 2 lần,
 * nhấn giữ chỗ trống, vuốt 2 ngón lên/xuống, chụm vào / mở ra.
 */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    var swipeUpAction: (() -> Unit)? = null
    var swipeDownAction: (() -> Unit)? = null
    var doubleTapAction: (() -> Unit)? = null
    var longPressAction: (() -> Unit)? = null
    var tapAction: (() -> Unit)? = null
    var downAction: (() -> Unit)? = null
    var twoUpAction: (() -> Unit)? = null
    var twoDownAction: (() -> Unit)? = null
    var pinchInAction: (() -> Unit)? = null
    var pinchOutAction: (() -> Unit)? = null
    var doubleTapAllowed: () -> Boolean = { true }
    var interceptUp: () -> Boolean = { true }
    var interceptDown: () -> Boolean = { true }

    /** Theo ngón tay: bật cho hướng lên/xuống; trackMove nhận độ dời dy từ lúc chạm; trackEnd nhận vận tốc. */
    var trackUpEnabled: () -> Boolean = { false }
    var trackDownEnabled: () -> Boolean = { false }
    var trackMove: ((Float) -> Unit)? = null
    var trackEnd: ((Float) -> Unit)? = null

    private var downX = 0f
    private var downY = 0f
    /** Vị trí chạm ban đầu trên màn hình (để ngăn ứng dụng bám đúng ngón tay). */
    var downRawY = 0f
        private set
    private var fired = false
    private var tracking = false
    private var multi = false
    private var twoStartY = 0f
    private var twoFired = false
    private var scaleAcc = 1f
    private var vt: VelocityTracker? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2f

    private val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (multi || !doubleTapAllowed()) return false
            doubleTapAction?.invoke()
            return doubleTapAction != null
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            tapAction?.invoke()
            return tapAction != null
        }
        override fun onLongPress(e: MotionEvent) {
            if (!fired && !multi) longPressAction?.invoke()
        }
    })

    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            scaleAcc = 1f
            return pinchInAction != null || pinchOutAction != null
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            scaleAcc *= d.scaleFactor
            if (!twoFired) {
                if (scaleAcc < 0.72f) { twoFired = true; pinchInAction?.invoke() }
                else if (scaleAcc > 1.4f) { twoFired = true; pinchOutAction?.invoke() }
            }
            return true
        }
    })

    private fun hasMulti() = twoUpAction != null || twoDownAction != null || pinchInAction != null || pinchOutAction != null

    private fun avgY(ev: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until ev.pointerCount) sum += ev.getY(i)
        return sum / ev.pointerCount
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = ev.rawY
                downAction?.invoke()
                vt?.recycle()
                vt = VelocityTracker.obtain()
                multi = false; twoFired = false; tracking = false; scaleAcc = 1f
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount == 2 && hasMulti()) {
                multi = true
                twoStartY = avgY(ev)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
        }
        vt?.addMovement(ev)
        detector.onTouchEvent(ev)
        if (hasMulti()) scaleDet.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun checkTwo(ev: MotionEvent): Boolean {
        if (twoFired || ev.pointerCount < 2) return true
        val d = avgY(ev) - twoStartY
        if (abs(scaleAcc - 1f) < 0.12f && abs(d) > slop * 2.5f) {
            twoFired = true
            if (d < 0) twoUpAction?.invoke() else twoDownAction?.invoke()
        }
        return true
    }

    private fun check(ev: MotionEvent): Boolean {
        if (multi) return checkTwo(ev)
        if (tracking) return true
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (!fired && abs(dy) > slop && abs(dy) > abs(dx) * 1.3f) {
            if (dy < 0 && interceptUp()) {
                if (trackMove != null && trackUpEnabled()) { fired = true; tracking = true; parent?.requestDisallowInterceptTouchEvent(true); return true }
                if (swipeUpAction != null) { fired = true; swipeUpAction?.invoke(); return true }
            }
            if (dy > 0 && interceptDown()) {
                if (trackMove != null && trackDownEnabled()) { fired = true; tracking = true; parent?.requestDisallowInterceptTouchEvent(true); return true }
                if (swipeDownAction != null) { fired = true; swipeDownAction?.invoke(); return true }
            }
        }
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; fired = false }
            MotionEvent.ACTION_POINTER_DOWN -> return multi
            MotionEvent.ACTION_MOVE -> return check(ev)
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; fired = false }
            MotionEvent.ACTION_MOVE -> {
                if (tracking) trackMove?.invoke(ev.y - downY) else check(ev)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (tracking) {
                    vt?.computeCurrentVelocity(1000)
                    trackEnd?.invoke(vt?.yVelocity ?: 0f)
                    tracking = false
                }
            }
        }
        return true
    }
}

/** Bộ chứa các trang (Tin tức | Màn hình chính) cho ViewPager2. */
class PagesAdapter(private val pages: MutableList<View>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = pages.size
    override fun getItemViewType(position: Int) = position
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val v = pages[viewType]
        (v.parent as? ViewGroup)?.removeView(v)
        v.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return object : RecyclerView.ViewHolder(v) {}
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
    fun add(v: View) {
        pages.add(v)
        notifyItemInserted(pages.size - 1)
    }

    fun viewAt(i: Int): View? = pages.getOrNull(i)
}

/** Hình dạng biểu tượng giống Nova Launcher. */
object Icons {
    val names = arrayOf(
        "Mặc định của máy",
        "Hình tròn",
        "Vuông bo góc",
        "Vuông góc nhọn",
        "Squircle (giữa vuông và tròn)",
        "Giọt nước"
    )

    fun path(shape: Int, s: Float): Path {
        val p = Path()
        when (shape) {
            1 -> p.addCircle(s / 2f, s / 2f, s / 2f, Path.Direction.CW)
            3 -> p.addRect(0f, 0f, s, s, Path.Direction.CW)
            4 -> {
                // Siêu elip |x|^4 + |y|^4 = 1
                val r = s / 2.0
                val n = 120
                for (i in 0 until n) {
                    val t = 2.0 * PI * i / n
                    val c = cos(t)
                    val sn = sin(t)
                    val x = (r + r * sign(c) * abs(c).pow(0.5)).toFloat()
                    val y = (r + r * sign(sn) * abs(sn).pow(0.5)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            5 -> {
                val big = s / 2f
                val small = s * 0.12f
                // trái-trên, phải-trên, phải-dưới (nhọn), trái-dưới
                p.addRoundRect(RectF(0f, 0f, s, s),
                    floatArrayOf(big, big, big, big, small, small, big, big), Path.Direction.CW)
            }
            else -> {
                val r = s * 0.22f
                p.addRoundRect(RectF(0f, 0f, s, s), r, r, Path.Direction.CW)
            }
        }
        return p
    }

    /** Vẽ lại icon theo hình đã chọn. shape = 0 giữ nguyên icon gốc. */
    fun shaped(res: Resources, d: Drawable, shape: Int, px: Int): Drawable {
        if (shape == 0 || px <= 0) return d
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.clipPath(path(shape, px.toFloat()))
        if (d is AdaptiveIconDrawable) {
            val o = px / 4 // lớp nền/tiền cảnh lớn hơn vùng hiển thị 50%
            d.background?.let { it.setBounds(-o, -o, px + o, px + o); it.draw(c) }
            d.foreground?.let { it.setBounds(-o, -o, px + o, px + o); it.draw(c) }
        } else {
            c.drawColor(Color.WHITE)
            val ins = (px * 0.16f).toInt()
            d.setBounds(ins, ins, px - ins, px - ins)
            d.draw(c)
        }
        return BitmapDrawable(res, bmp)
    }
}

object Tools {
    fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "COMFY-Launcher")
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Hình nền Bing hôm nay (giống Microsoft Launcher), ảnh dọc 1080x1920. */
    fun bingWallpaper(ctx: Context, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val ok = try {
                val js = JSONObject(httpGet("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=1&mkt=vi-VN"))
                val base = js.getJSONArray("images").getJSONObject(0).getString("urlbase")
                val conn = URL("https://www.bing.com${base}_1080x1920.jpg").openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 30000
                conn.inputStream.use { WallpaperManager.getInstance(app).setStream(it) }
                conn.disconnect()
                true
            } catch (e: Exception) {
                false
            }
            Handler(Looper.getMainLooper()).post { done(ok) }
        }.start()
    }

    fun weatherText(code: Int): String = when (code) {
        0 -> "Trời quang"
        1, 2 -> "Ít mây"
        3 -> "Nhiều mây"
        45, 48 -> "Sương mù"
        in 51..57 -> "Mưa phùn"
        in 61..67 -> "Mưa"
        in 71..77 -> "Tuyết"
        in 80..82 -> "Mưa rào"
        in 95..99 -> "Dông"
        else -> "—"
    }

    fun aqiText(aqi: Int): String = when {
        aqi < 0 -> "—"
        aqi <= 50 -> "Tốt"
        aqi <= 100 -> "Trung bình"
        aqi <= 150 -> "Kém với người nhạy cảm"
        aqi <= 200 -> "Kém"
        aqi <= 300 -> "Rất kém"
        else -> "Nguy hại"
    }
}


/** Lưới ô cố định hàng × cột; mỗi con có vị trí (r, c) và kích thước sx × sy ô. */
class CellGrid(ctx: Context, var rows: Int, var cols: Int) : ViewGroup(ctx) {
    class LP(var r: Int, var c: Int, var sx: Int, var sy: Int) : ViewGroup.LayoutParams(0, 0)

    /** Vùng ô được tô sáng khi kéo (left = cột, top = hàng, right/bottom = hết). */
    var highlight: Rect? = null
        set(v) { field = v; invalidate() }
    var highlightColor: Int = 0x554F8CFF

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { setWillNotDraw(false) }

    fun cellW(): Float = width / cols.toFloat().coerceAtLeast(1f)
    fun cellH(): Float = height / rows.toFloat().coerceAtLeast(1f)

    fun cellAt(x: Float, y: Float): Pair<Int, Int> {
        val r = (y / cellH()).toInt().coerceIn(0, rows - 1)
        val c = (x / cellW()).toInt().coerceIn(0, cols - 1)
        return r to c
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = w / cols.toFloat()
        val ch = h / rows.toFloat()
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val lp = v.layoutParams as? LP ?: continue
            v.measure(
                MeasureSpec.makeMeasureSpec((cw * lp.sx).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * lp.sy).toInt(), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = (r - l) / cols.toFloat()
        val ch = (b - t) / rows.toFloat()
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val lp = v.layoutParams as? LP ?: continue
            val x = (lp.c * cw).toInt()
            val y = (lp.r * ch).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            (v as? WidgetFrame)?.reportSize(v.measuredWidth, v.measuredHeight)
        }
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is LP
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LP(0, 0, 1, 1)

    override fun dispatchDraw(canvas: Canvas) {
        val h = highlight
        if (h != null) {
            val cw = cellW()
            val ch = cellH()
            val pad = 4 * resources.displayMetrics.density
            paint.style = Paint.Style.FILL
            paint.color = highlightColor
            canvas.drawRoundRect(RectF(h.left * cw + pad, h.top * ch + pad, h.right * cw - pad, h.bottom * ch - pad),
                pad * 4, pad * 4, paint)
        }
        super.dispatchDraw(canvas)
    }
}

/** Khung bọc widget: nhận nhấn giữ để kéo/menu mà không phá thao tác của widget. */
class WidgetFrame(ctx: Context, val hostView: AppWidgetHostView) : FrameLayout(ctx) {
    var onLong: (() -> Unit)? = null
    var onDown: (() -> Unit)? = null
    private var sx = 0f
    private var sy = 0f
    private var fired = false
    private var lastW = 0
    private var lastH = 0
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private val longRun = Runnable { fired = true; onLong?.invoke() }

    init {
        (hostView.parent as? ViewGroup)?.removeView(hostView)
        addView(hostView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun track(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = ev.x; sy = ev.y; fired = false
                onDown?.invoke()
                removeCallbacks(longRun)
                postDelayed(longRun, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - sx) > slop || abs(ev.y - sy) > slop) removeCallbacks(longRun)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longRun)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return fired
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) track(ev)
        return true
    }

    /** Báo kích thước thật cho widget để nó vẽ đúng (đơn vị dp). */
    fun reportSize(w: Int, h: Int) {
        if (w == lastW && h == lastH) return
        lastW = w; lastH = h
        val d = resources.displayMetrics.density
        val wd = (w / d).toInt()
        val hd = (h / d).toInt()
        try {
            @Suppress("DEPRECATION")
            hostView.updateAppWidgetSize(Bundle(), wd, hd, wd, hd)
        } catch (e: Exception) {}
    }
}
