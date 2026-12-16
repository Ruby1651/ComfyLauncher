package com.comfy.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

private const val M = ViewGroup.LayoutParams.MATCH_PARENT
private const val W = ViewGroup.LayoutParams.WRAP_CONTENT
private const val BLUE = 0xFF4F8CFF.toInt()

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        title = "Cài đặt COMFY"
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun isDefaultLauncher(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val r = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == packageName
    }

    private fun build() {
        val scroll = ScrollView(this)
        col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(16), dp(16), dp(32))
        scroll.addView(col)

        // Đầu trang
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val icon = ImageView(this)
        icon.setImageDrawable(applicationInfo.loadIcon(packageManager))
        head.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        val name = TextView(this)
        name.text = "COMFY Launcher\nPhiên bản V1"
        name.textSize = 18f
        name.setPadding(dp(14), 0, 0, 0)
        head.addView(name)
        col.addView(head)

        val isDef = isDefaultLauncher()
        row(
            if (isDef) "✅ COMFY đang là launcher mặc định" else "👉 Đặt COMFY làm launcher mặc định",
            if (isDef) "Bấm phím Home để về COMFY" else "Chọn COMFY Launcher → Luôn luôn"
        ) {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            catch (e: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }

        section("Giao diện")
        row("Số cột ứng dụng", "${prefs.cols} cột") {
            prefs.cols = when (prefs.cols) { 4 -> 5; 5 -> 6; else -> 4 }; changed()
        }
        row("Cỡ biểu tượng", when (prefs.iconSize) { 44 -> "Nhỏ"; 60 -> "Lớn"; else -> "Vừa" }) {
            prefs.iconSize = when (prefs.iconSize) { 44 -> 52; 52 -> 60; else -> 44 }; changed()
        }
        row("Làm tối hình nền", "${prefs.dim}%") {
            prefs.dim = when (prefs.dim) { 0 -> 20; 20 -> 40; else -> 0 }; changed()
        }
        toggle("Hiện tên ứng dụng ở màn hình chính", prefs.labels) { prefs.labels = it }
        toggle("Giao diện tối (ngăn ứng dụng, thẻ tin)", prefs.dark) { prefs.dark = it }
        toggle("Trang Tin tức (vuốt sang phải)", prefs.feed) { prefs.feed = it }

        section("Hình nền")
        row("Chọn hình nền", "Ảnh của bạn hoặc hình nền hệ thống") {
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền")) }
            catch (e: Exception) {}
        }
        row("Hình nền Bing hôm nay", "Ảnh đẹp mới mỗi ngày từ Bing") {
            toast("Đang tải hình nền Bing…")
            Tools.bingWallpaper(this) { ok -> toast(if (ok) "Đã đổi hình nền" else "Không tải được, kiểm tra mạng") }
        }

        section("Cử chỉ")
        toggle("Vuốt xuống để mở thông báo", prefs.swipeDown) { prefs.swipeDown = it }
        toggle("Chạm 2 lần để khóa màn hình", prefs.doubleTapLock) { prefs.doubleTapLock = it }
        if (Build.VERSION.SDK_INT >= 28) {
            row("Quyền khóa màn hình",
                if (LockService.instance != null) "Đã bật" else "Chưa bật — chạm để bật trong Hỗ trợ tiếp cận") {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) {}
            }
        }
        note("Vuốt lên: mở ngăn ứng dụng • Nhấn giữ chỗ trống: menu nhanh")

        section("Ứng dụng")
        row("Ứng dụng đã ẩn", "${prefs.hidden.size} ứng dụng — chạm để chọn") { hiddenDialog() }
        row("Xóa thống kê \"hay dùng\"", "Làm mới danh sách ứng dụng hay dùng") {
            val e = prefs.sp.edit()
            prefs.sp.all.keys.filter { it.startsWith("c_") }.forEach { e.remove(it) }
            e.apply(); changed(); toast("Đã xóa")
        }

        setContentView(scroll)
    }

    private fun changed() {
        prefs.bump()
        build()
    }

    private fun section(t: String) {
        val v = TextView(this)
        v.text = t.uppercase()
        v.textSize = 13f
        v.setTextColor(BLUE)
        v.typeface = Typeface.DEFAULT_BOLD
        col.addView(v, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(24); bottomMargin = dp(4) })
    }

    private fun note(t: String) {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.alpha = 0.7f
        col.addView(v, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(6) })
    }

    private fun ripple(v: View) {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        v.background = a.getDrawable(0)
        a.recycle()
    }

    private fun row(title: String, sub: String, click: () -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(4), dp(12), dp(4), dp(12))
        ripple(box)
        val t = TextView(this); t.text = title; t.textSize = 16f
        val s = TextView(this); s.text = sub; s.textSize = 13f; s.alpha = 0.7f
        box.addView(t); box.addView(s)
        box.setOnClickListener { click() }
        col.addView(box, LinearLayout.LayoutParams(M, W))
    }

    private fun toggle(title: String, value: Boolean, set: (Boolean) -> Unit) {
        val sw = Switch(this)
        sw.text = title
        sw.textSize = 16f
        sw.isChecked = value
        sw.setPadding(dp(4), dp(12), dp(4), dp(12))
        sw.setOnCheckedChangeListener { _, c -> set(c); prefs.bump() }
        col.addView(sw, LinearLayout.LayoutParams(M, W))
    }

    private fun hiddenDialog() {
        Thread {
            val apps = AppRepo.load(this)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val hidden = prefs.hidden.toMutableSet()
                val labels = apps.map { it.label }.toTypedArray()
                val checked = apps.map { it.key in hidden }.toBooleanArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn ứng dụng cần ẩn")
                    .setMultiChoiceItems(labels, checked) { _, i, c ->
                        if (c) hidden.add(apps[i].key) else hidden.remove(apps[i].key)
                    }
                    .setPositiveButton("Lưu") { _, _ -> prefs.hidden = hidden; changed() }
                    .setNegativeButton("Hủy", null)
                    .show()
            }
        }.start()
    }
}
