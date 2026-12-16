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

/** Khung nhận cử chỉ: vuốt lên, vuốt xuống, chạm 2 lần, nhấn giữ chỗ trống. */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    var swipeUpAction: (() -> Unit)? = null
    var swipeDownAction: (() -> Unit)? = null
    var doubleTapAction: (() -> Unit)? = null
    var longPressAction: (() -> Unit)? = null
    var downAction: (() -> Unit)? = null
    var doubleTapAllowed: () -> Boolean = { true }
    var interceptUp: () -> Boolean = { true }
    var interceptDown: () -> Boolean = { true }

    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2.5f

    private val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!doubleTapAllowed()) return false
            doubleTapAction?.invoke()
            return doubleTapAction != null
        }
        override fun onLongPress(e: MotionEvent) {
            if (!fired) longPressAction?.invoke()
        }
    })

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) downAction?.invoke()
        detector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun check(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (!fired && abs(dy) > slop && abs(dy) > abs(dx) * 1.3f) {
            if (dy < 0 && swipeUpAction != null && interceptUp()) {
                fired = true; swipeUpAction?.invoke(); return true
            }
            if (dy > 0 && swipeDownAction != null && interceptDown()) {
                fired = true; swipeDownAction?.invoke(); return true
            }
        }
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; fired = false }
            MotionEvent.ACTION_MOVE -> return check(ev)
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; fired = false }
            MotionEvent.ACTION_MOVE -> check(ev)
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
