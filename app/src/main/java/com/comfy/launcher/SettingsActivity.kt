package com.comfy.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

private const val M = ViewGroup.LayoutParams.MATCH_PARENT
private const val W = ViewGroup.LayoutParams.WRAP_CONTENT
private const val BLUE = 0xFF4F8CFF.toInt()

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout
    private var scroll: ScrollView? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }
    private val admin by lazy { ComponentName(this, LockAdmin::class.java) }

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
        val keepY = scroll?.scrollY ?: 0
        val sv = ScrollView(this)
        scroll = sv
        col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(16), dp(16), dp(40))
        sv.addView(col)

        // Đầu trang
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val icon = ImageView(this)
        icon.setImageDrawable(applicationInfo.loadIcon(packageManager))
        head.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        val name = TextView(this)
        name.text = "COMFY Launcher\nPhiên bản V4"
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
        row("⚙️ Cài đặt hệ thống", "Mở Cài đặt của điện thoại") {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e: Exception) {}
        }

        section("Bố cục màn hình chính")
        slider("Số cột", 3, 8, prefs.cols, { "$it cột" }) { prefs.cols = it }
        slider("Số hàng", 3, 9, prefs.rows, { "$it hàng" }) { prefs.rows = it }
        note("Mỗi trang có ${prefs.rows * prefs.cols} ô (${prefs.rows} hàng × ${prefs.cols} cột). Nhấn giữ icon rồi kéo vào ô nào cũng được; thả chồng lên icon khác để tạo thư mục.")
        slider("Số ô trên thanh dock", 3, 7, prefs.dockMax, { "$it ô" }) { prefs.dockMax = it }
        toggle("Nền mờ cho thanh dock", prefs.dockBg) { prefs.dockBg = it }
        toggle("Hiện đồng hồ và ngày", prefs.showClock) { prefs.showClock = it }
        toggle("Hiện thanh tìm kiếm", prefs.showSearch) { prefs.showSearch = it }
        toggle("Hiện tên ứng dụng ở màn hình chính", prefs.labels) { prefs.labels = it }
        toggle("Khóa bố cục (không cho thêm, gỡ, dời icon)", prefs.lockLayout) { prefs.lockLayout = it }

        section("Biểu tượng")
        val preview = ImageView(this)
        preview.setImageDrawable(applicationInfo.loadIcon(packageManager))
        val pvBox = LinearLayout(this)
        pvBox.gravity = Gravity.CENTER
        pvBox.addView(preview, LinearLayout.LayoutParams(dp(prefs.iconSize), dp(prefs.iconSize)))
        col.addView(pvBox, LinearLayout.LayoutParams(M, dp(96)))
        slider("Cỡ biểu tượng", 32, 80, prefs.iconSize, { "$it" }, live = { v ->
            preview.layoutParams = LinearLayout.LayoutParams(dp(v), dp(v))
        }) { prefs.iconSize = it }
        choice("Hình dạng biểu tượng", Icons.names, prefs.shape) { prefs.shape = it }
        val packs = IconPack.installed(this)
        val packNames = arrayOf("Mặc định (không dùng gói)") + packs.map { it.second }.toTypedArray()
        val curPack = packs.indexOfFirst { it.first == prefs.iconPack }.let { if (it < 0) 0 else it + 1 }
        choice("Gói biểu tượng (icon pack)", packNames, curPack) { w ->
            prefs.iconPack = if (w == 0) "" else packs[w - 1].first
        }
        if (packs.isEmpty()) note("Chưa có gói biểu tượng nào. Tải một icon pack hỗ trợ Nova Launcher trên CH Play rồi chọn ở đây.")

        section("Chấm thông báo")
        toggle("Hiện chấm thông báo trên icon", prefs.dots) { prefs.dots = it }
        val nOn = NotifService.enabled(this)
        row(if (nOn) "✅ Quyền đọc thông báo: Đã bật" else "👉 Quyền đọc thông báo: Chưa bật",
            if (nOn) "Chấm đỏ hiện khi app có thông báo chưa đọc" else "Chạm để bật — COMFY chỉ đếm số thông báo, không đọc nội dung") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (e: Exception) {}
        }

        section("Ngăn ứng dụng")
        slider("Số cột trong ngăn ứng dụng", 3, 7, prefs.drawerCols, { "$it cột" }) { prefs.drawerCols = it }
        toggle("Hiện tên ứng dụng trong ngăn", prefs.drawerLabels) { prefs.drawerLabels = it }
        note("Thanh chữ cái A–Z nằm bên trái ngăn ứng dụng: chạm hoặc kéo để nhảy tới ứng dụng theo tên.")

        section("Giao diện")
        toggle("Giao diện tối (ngăn ứng dụng, thẻ tin)", prefs.dark) { prefs.dark = it }
        toggle("Trang Tin tức (vuốt sang phải)", prefs.feed) { prefs.feed = it }
        toggle("Ẩn thanh trạng thái", prefs.hideStatus) { prefs.hideStatus = it }
        slider("Làm tối hình nền", 0, 80, prefs.dim, { "$it%" }) { prefs.dim = it }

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
        choice("Vuốt lên", Actions.names, prefs.gUp) { prefs.gUp = it }
        choice("Vuốt xuống", Actions.names, prefs.gDown) { prefs.gDown = it }
        choice("Chạm 2 lần", Actions.names, prefs.gDouble) { prefs.gDouble = it }
        val methods = arrayOf(
            "Hẹn giờ tắt màn hình (giữ vân tay, app ngân hàng) — khuyên dùng",
            "Quản trị thiết bị (tắt ngay, có thể mất vân tay lần mở kế tiếp)"
        )
        choice("Cách tắt màn hình khi chạm 2 lần", methods, prefs.lockMethod) { prefs.lockMethod = it }
        if (prefs.lockMethod == 0) {
            val can = Settings.System.canWrite(this)
            row(if (can) "✅ Quyền \"Sửa đổi cài đặt hệ thống\": Đã bật" else "👉 Quyền \"Sửa đổi cài đặt hệ thống\": Chưa bật",
                if (can) "Máy sẽ tự tắt màn hình sau vài giây khi bạn chạm 2 lần" else "Chạm để bật — không phải Trợ năng, không ảnh hưởng ngân hàng") {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:$packageName")))
                } catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
            note("Màn hình tắt theo kiểu \"hết thời gian chờ\" nên thường mất 1–10 giây tùy máy. Mở khóa bằng vân tay như bình thường.")
        }
        val on = try { dpm.isAdminActive(admin) } catch (e: Exception) { false }
        if (on) {
            row("🔒 Quyền Quản trị thiết bị: Đang bật", "Chạm để tắt (cần tắt trước khi gỡ COMFY)") {
                try { dpm.removeActiveAdmin(admin) } catch (e: Exception) {}
                toast("Đã tắt quyền")
                window.decorView.postDelayed({ build() }, 400)
            }
        } else if (prefs.lockMethod == 1) {
            row("🔒 Quyền Quản trị thiết bị: Chưa bật", "Chạm để bật") {
                try {
                    startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "COMFY chỉ dùng quyền này để tắt màn hình khi bạn chạm 2 lần."))
                } catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
        }
        note("Nhấn giữ chỗ trống: menu nhanh (chọn nhiều, tạo thư mục, thêm/xóa trang). Nhấn giữ icon rồi kéo để di chuyển, giữ ở mép màn hình để sang trang khác, thả vào giữa icon khác để tạo thư mục.")

        section("Ứng dụng")
        row("Ứng dụng đã ẩn", "${prefs.hidden.size} ứng dụng — chạm để chọn") { hiddenDialog() }
        row("Xóa thống kê \"hay dùng\"", "Làm mới danh sách ứng dụng hay dùng") {
            val e = prefs.sp.edit()
            prefs.sp.all.keys.filter { it.startsWith("c_") }.forEach { e.remove(it) }
            e.apply(); prefs.bump(); toast("Đã xóa")
        }

        setContentView(sv)
        sv.post { sv.scrollTo(0, keepY) }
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
        col.addView(v, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(6); bottomMargin = dp(6) })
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

    private fun slider(
        title: String, min: Int, max: Int, value: Int, fmt: (Int) -> String,
        live: ((Int) -> Unit)? = null, set: (Int) -> Unit
    ) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(4), dp(10), dp(4), dp(6))
        val t = TextView(this)
        t.textSize = 16f
        t.text = "$title: ${fmt(value)}"
        val sb = SeekBar(this)
        sb.min = min
        sb.max = max
        sb.progress = value.coerceIn(min, max)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                t.text = "$title: ${fmt(p)}"
                live?.invoke(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                set(s?.progress ?: value)
                prefs.bump()
            }
        })
        box.addView(t)
        box.addView(sb, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(4) })
        col.addView(box, LinearLayout.LayoutParams(M, W))
    }

    private fun choice(title: String, options: Array<String>, current: Int, set: (Int) -> Unit) {
        row(title, options.getOrElse(current) { options[0] }) {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(options, current) { d, w ->
                    set(w)
                    d.dismiss()
                    changed()
                }
                .setNegativeButton("Hủy", null)
                .show()
        }
    }

    private fun hiddenDialog() {
        Thread {
            val apps = AppRepo.load(this, 0, 0)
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
