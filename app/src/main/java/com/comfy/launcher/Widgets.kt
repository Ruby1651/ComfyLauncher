package com.comfy.launcher

import android.app.WallpaperManager
import android.content.Context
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
import kotlin.math.abs

/** Khung nhận cử chỉ: vuốt lên, vuốt xuống, chạm 2 lần, nhấn giữ chỗ trống. */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    var swipeUpAction: (() -> Unit)? = null
    var swipeDownAction: (() -> Unit)? = null
    var doubleTapAction: (() -> Unit)? = null
    var longPressAction: (() -> Unit)? = null
    var interceptUp: () -> Boolean = { true }
    var interceptDown: () -> Boolean = { true }

    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2.5f

    private val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            doubleTapAction?.invoke()
            return doubleTapAction != null
        }
        override fun onLongPress(e: MotionEvent) {
            if (!fired) longPressAction?.invoke()
        }
    })

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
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
class PagesAdapter(private val pages: List<View>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = pages.size
    override fun getItemViewType(position: Int) = position
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val v = pages[viewType]
        (v.parent as? ViewGroup)?.removeView(v)
        v.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return object : RecyclerView.ViewHolder(v) {}
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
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
