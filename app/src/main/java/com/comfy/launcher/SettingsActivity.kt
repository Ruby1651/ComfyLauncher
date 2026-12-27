package com.comfy.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

private const val M = ViewGroup.LayoutParams.MATCH_PARENT
private const val W = ViewGroup.LayoutParams.WRAP_CONTENT
private const val BLUE = 0xFF4F8CFF.toInt()
private const val REQ_EXPORT = 41
private const val REQ_IMPORT = 42

/** Cài đặt kiểu Microsoft Launcher: danh sách mục lớn, mỗi mục mở một trang con. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout
    private var scroll: ScrollView? = null
    private var screen = "main"
    private var sampleIcons: List<AppInfo> = emptyList()
    private var preview: LinearLayout? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }
    private val admin by lazy { ComponentName(this, LockAdmin::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        Thread {
            val l = try { AppRepo.load(this, 0, 0).take(12) } catch (e: Exception) { emptyList() }
            runOnUiThread { sampleIcons = l; updatePreview() }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        build(keepScroll = true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen != "main") { screen = "main"; build(false) } else super.onBackPressed()
    }

    private fun isDefaultLauncher(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val r = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == packageName
    }

    private fun open(s: String) { screen = s; build(false) }

    private fun build(keepScroll: Boolean) {
        val keepY = if (keepScroll) scroll?.scrollY ?: 0 else 0
        preview = null
        val rootBox = LinearLayout(this)
        rootBox.orientation = LinearLayout.VERTICAL
        rootBox.setBackgroundColor(0xF2121316.toInt())
        rootBox.fitsSystemWindows = true

        // Thanh tiêu đề
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(10), dp(16), dp(10))
        val back = ImageView(this)
        back.setImageDrawable(LineIcon("back", Color.WHITE))
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { onBackPressed() }
        bar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val title = TextView(this)
        title.textSize = 20f
        title.setTextColor(Color.WHITE)
        title.text = when (screen) {
            "home" -> "Màn hình chính"
            "icons" -> "Biểu tượng và thư mục"
            "dock" -> "Đế"
            "drawer" -> "Ngăn ứng dụng"
            "gestures" -> "Cử chỉ"
            "theme" -> "Hình nền và chủ đề"
            "feed" -> "Chấm thông báo"
            "backup" -> "Sao lưu và khôi phục"
            else -> "Cài đặt COMFY Launcher"
        }
        bar.addView(title)
        rootBox.addView(bar)

        val sv = ScrollView(this)
        scroll = sv
        col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(4), dp(14), dp(40))
        sv.addView(col)
        rootBox.addView(sv, LinearLayout.LayoutParams(M, 0, 1f))

        when (screen) {
            "home" -> buildHome()
            "icons" -> buildIcons()
            "dock" -> buildDock()
            "drawer" -> buildDrawer()
            "gestures" -> buildGestures()
            "theme" -> buildTheme()
            "feed" -> buildFeed()
            "backup" -> buildBackup()
            else -> buildMain()
        }
        setContentView(rootBox)
        sv.post { sv.scrollTo(0, keepY) }
    }

    // ---------------------------------------------------------------- trang chính

    private fun buildMain() {
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(4), dp(8), 0, dp(12))
        val icon = ImageView(this)
        icon.setImageDrawable(applicationInfo.loadIcon(packageManager))
        head.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        val name = TextView(this)
        name.text = "COMFY Launcher\nPhiên bản V15"
        name.textSize = 16f
        name.setTextColor(Color.WHITE)
        name.setPadding(dp(14), 0, 0, 0)
        head.addView(name)
        col.addView(head)

        val isDef = isDefaultLauncher()
        if (!isDef) item("android", 0, "Đặt COMFY làm launcher mặc định", "Chọn COMFY Launcher → Luôn luôn") {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        item("phone", 0, "Cài đặt hệ thống", "Mở cài đặt của điện thoại") {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e: Exception) {}
        }
        section("Cá nhân hóa")
        item("image", 0, "Hình nền và chủ đề", "Hình nền, sáng / tối, độ tối") { open("theme") }
        item("homescreen", 0, "Màn hình chính", "Bố cục hàng × cột, đồng hồ, thanh tìm kiếm") { open("home") }
        item("shapes", 0, "Biểu tượng và thư mục", "Kích thước, hình dạng, gói biểu tượng, cỡ chữ") { open("icons") }
        item("dock", 0, "Đế", "Số ô, nền, kéo app vào/ra đế") { open("dock") }
        item("grid", 0, "Ngăn ứng dụng", "Bố cục, chữ cái, app gần đây, ứng dụng ẩn") { open("drawer") }
        section("Hoạt động")
        item("swipe", 0, "Cử chỉ", "Vuốt, nhấn đúp, hai ngón, chụm, tắt màn hình") { open("gestures") }
        item("bell", 0, "Chấm thông báo", "Hiện chấm trên biểu tượng có thông báo") { open("feed") }
        item("backup", 0, "Sao lưu và khôi phục", "Lưu bố cục ra file hoặc khôi phục lại") { open("backup") }
        item("info", 0, "Giới thiệu", "COMFY Launcher V15") {
            AlertDialog.Builder(this).setTitle("COMFY Launcher V15")
                .setMessage("Launcher do bạn tự làm, lấy cảm hứng từ Microsoft Launcher và Nova Launcher.\n\nMã nguồn: github.com/Ruby1651/ComfyLauncher")
                .setPositiveButton("OK", null).show()
        }
    }

    // ---------------------------------------------------------------- màn hình chính

    private fun buildHome() {
        buildPreview()
        section("Bố cục")
        slider("Số cột", 3, 8, prefs.cols, { "$it" }, live = { prefs.cols = it; updatePreview() }) { prefs.cols = it }
        slider("Số hàng", 3, 10, prefs.rows, { "$it" }) { prefs.rows = it }
        note("Mỗi trang có ${prefs.rows * prefs.cols} ô. Nhấn giữ icon rồi kéo vào ô nào cũng được; thả chồng lên icon khác để tạo thư mục.")
        toggle("Hiện tên ứng dụng và thư mục", prefs.labels) { prefs.labels = it; updatePreview() }
        toggle("Thêm app mới tải về vào màn hình chính", prefs.autoAddNew) { prefs.autoAddNew = it }
        toggle("Khóa bố cục (không cho kéo, thêm, gỡ)", prefs.lockLayout) { prefs.lockLayout = it }
        section("Đồng hồ và tìm kiếm")
        toggle("Hiện đồng hồ", prefs.showClock) { prefs.showClock = it }
        choice("Kiểu đồng hồ", arrayOf("Hai dòng (giống Microsoft Launcher)", "Một dòng"), prefs.clockStyle) { prefs.clockStyle = it }
        toggle("Hiện thanh tìm kiếm", prefs.showSearch) { prefs.showSearch = it }
        toggle("Pill (Dynamic Island) ở đầu màn hình — nhạc, pin, điều khiển nhanh", prefs.pill) { prefs.pill = it }
        note("Trang chính khi bấm phím Home: nhấn giữ chỗ trống → Trang chính.")
    }

    // ---------------------------------------------------------------- biểu tượng

    private fun buildIcons() {
        buildPreview()
        section("Kích thước")
        slider("Cỡ biểu tượng", 32, 80, prefs.iconSize, { "$it" }, live = { prefs.iconSize = it; updatePreview() }) { prefs.iconSize = it }
        choice("Cỡ chữ", arrayOf("Nhỏ", "Trung bình", "Lớn"), prefs.labelSize) { prefs.labelSize = it }
        section("Hình dạng")
        shapePicker()
        section("Thư mục")
        val fNames = arrayOf("Giống hình biểu tượng") + Icons.names.drop(1).toTypedArray()
        choice("Hình dạng thư mục", fNames, if (prefs.folderShape <= 0) 0 else prefs.folderShape) { w ->
            prefs.folderShape = if (w == 0) -1 else w
        }
        choice("Nền thư mục", arrayOf("Kính mờ sáng", "Tối sang trọng"), prefs.folderBg) { prefs.folderBg = it }
        section("Gói biểu tượng")
        val packs = IconPack.installed(this)
        val packNames = arrayOf("Mặc định (không dùng gói)") + packs.map { it.second }.toTypedArray()
        val curPack = packs.indexOfFirst { it.first == prefs.iconPack }.let { if (it < 0) 0 else it + 1 }
        choice("Gói biểu tượng (icon pack)", packNames, curPack) { w ->
            prefs.iconPack = if (w == 0) "" else packs[w - 1].first
        }
        if (packs.isEmpty()) note("Chưa có gói biểu tượng nào. Tải một icon pack hỗ trợ Nova Launcher trên CH Play rồi chọn ở đây.")
        note("Đổi biểu tượng riêng cho một app: nhấn giữ app → ✏️ Sửa → Đổi biểu tượng.")
    }

    private fun shapePicker() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(6), 0, dp(6))
        val names = arrayOf("Máy", "Tròn", "Bo góc", "Góc nhọn", "Squircle", "Giọt nước")
        for (i in names.indices) {
            val b = LinearLayout(this)
            b.orientation = LinearLayout.VERTICAL
            b.gravity = Gravity.CENTER
            b.setPadding(dp(2), dp(8), dp(2), dp(8))
            if (i == prefs.shape) b.background = GradientDrawable().apply {
                setColor(0x334F8CFF); cornerRadius = dp(12).toFloat(); setStroke(dp(1), BLUE)
            }
            val img = ImageView(this)
            val base = applicationInfo.loadIcon(packageManager)
            img.setImageDrawable(try { Icons.shaped(resources, base, i, dp(40)) } catch (e: Exception) { base })
            b.addView(img, LinearLayout.LayoutParams(dp(40), dp(40)))
            val t = TextView(this)
            t.text = names[i]
            t.textSize = 10f
            t.setTextColor(Color.WHITE)
            t.gravity = Gravity.CENTER
            b.addView(t, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(4) })
            b.setOnClickListener { prefs.shape = i; changed() }
            row.addView(b, LinearLayout.LayoutParams(0, W, 1f))
        }
        col.addView(row, LinearLayout.LayoutParams(M, W))
    }

    // ---------------------------------------------------------------- xem trước trực tiếp

    private fun buildPreview() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = GradientDrawable().apply {
            setColor(0x00000000); cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x44FFFFFF)
        }
        box.setPadding(dp(8), dp(14), dp(8), dp(14))
        col.addView(box, LinearLayout.LayoutParams(M, W).apply { bottomMargin = dp(6) })
        preview = box
        updatePreview()
    }

    private fun updatePreview() {
        val box = preview ?: return
        box.removeAllViews()
        val cols = prefs.cols
        val size = dp(prefs.iconSize)
        for (r in 0 until 2) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (c in 0 until cols) {
                val cell = LinearLayout(this)
                cell.orientation = LinearLayout.VERTICAL
                cell.gravity = Gravity.CENTER
                val a = sampleIcons.getOrNull(r * cols + c)
                val img = ImageView(this)
                if (a != null) img.setImageDrawable(try { Icons.shaped(resources, a.icon, prefs.shape, size) } catch (e: Exception) { a.icon })
                cell.addView(img, LinearLayout.LayoutParams(size.coerceAtMost(dp(64)), size.coerceAtMost(dp(64))))
                if (prefs.labels && a != null) {
                    val t = TextView(this)
                    t.text = a.label
                    t.textSize = 10f
                    t.maxLines = 1
                    t.setTextColor(Color.WHITE)
                    t.gravity = Gravity.CENTER
                    t.setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
                    cell.addView(t, LinearLayout.LayoutParams(M, W))
                }
                row.addView(cell, LinearLayout.LayoutParams(0, W, 1f).apply { topMargin = dp(6) })
            }
            box.addView(row, LinearLayout.LayoutParams(M, W))
        }
    }

    // ---------------------------------------------------------------- đế

    private fun buildDock() {
        note("Số ô trên đế bằng số cột của màn hình chính, để icon đế thẳng hàng với icon ở trên.")
        toggle("Nền mờ cho đế", prefs.dockBg) { prefs.dockBg = it }
        note("Kéo app từ màn hình chính hoặc ngăn ứng dụng thả xuống đế để thêm; kéo app trên đế ra màn hình chính để bỏ ra.")
    }

    // ---------------------------------------------------------------- ngăn ứng dụng

    private fun buildDrawer() {
        slider("Số cột", 3, 7, prefs.drawerCols, { "$it cột" }) { prefs.drawerCols = it }
        toggle("Hiện tên ứng dụng", prefs.drawerLabels) { prefs.drawerLabels = it }
        toggle("Hiện hàng ứng dụng gần đây", prefs.drawerRecent) { prefs.drawerRecent = it }
        choice("Sắp xếp", arrayOf("Theo tên (A–Z)", "Hay dùng nhất"), prefs.drawerSort) { prefs.drawerSort = it }
        choice("Thanh chữ cái", arrayOf("Bên phải (giống Microsoft)", "Bên trái"), if (prefs.scrubLeft) 1 else 0) { prefs.scrubLeft = it == 1 }
        section("Ứng dụng ẩn")
        item("eyeoff", 0, "Ứng dụng đã ẩn", "${prefs.hidden.size} ứng dụng — chạm để chọn") { hiddenDialog() }
        item("refresh", 0, "Xóa thống kê \"hay dùng\" và \"gần đây\"", "Làm mới danh sách") {
            val e = prefs.sp.edit()
            prefs.sp.all.keys.filter { it.startsWith("c_") }.forEach { e.remove(it) }
            e.remove("recent")
            e.apply(); prefs.bump(); toast("Đã xóa")
        }
    }

    // ---------------------------------------------------------------- cử chỉ

    private fun buildGestures() {
        choice("Trượt nhanh lên trên", Actions.names, prefs.gUp) { prefs.gUp = it }
        choice("Trượt nhanh xuống", Actions.names, prefs.gDown) { prefs.gDown = it }
        choice("Nhấn đúp", Actions.names, prefs.gDouble) { prefs.gDouble = it }
        choice("Trượt lên bằng hai ngón tay", Actions.names, prefs.gTwoUp) { prefs.gTwoUp = it }
        choice("Trượt xuống bằng hai ngón tay", Actions.names, prefs.gTwoDown) { prefs.gTwoDown = it }
        choice("Chụm vào", Actions.names, prefs.gPinchIn) { prefs.gPinchIn = it }
        choice("Kéo ra (mở hai ngón)", Actions.names, prefs.gPinchOut) { prefs.gPinchOut = it }

        section("Tắt màn hình")
        val methods = arrayOf(
            "Hẹn giờ (chậm vài giây · giữ vân tay · an toàn cho ngân hàng)",
            "Quản trị thiết bị (tắt ngay · có thể phải nhập PIN thay vân tay)",
            "Trợ năng (tắt ngay · giữ vân tay · vài app ngân hàng có thể chặn)"
        )
        choice("Cách tắt màn hình", methods, prefs.lockMethod) {
            prefs.lockMethod = it
            // Bỏ cách Trợ năng → COMFY tự tắt dịch vụ để app ngân hàng không còn thấy
            if (it != 2 && android.os.Build.VERSION.SDK_INT >= 24) try { LockService.instance?.disableSelf() } catch (e: Exception) {}
        }
        if (prefs.lockMethod == 2) {
            val on = LockService.instance != null
            item(if (on) "check" else "lock", 0, "Trợ năng COMFY: " + if (on) "Đang bật" else "Chưa bật",
                if (on) "Chạm 2 lần là màn hình tắt ngay, mở lại bằng vân tay" else "Chạm để mở Hỗ trợ tiếp cận → COMFY Launcher → Bật") {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) {}
            }
            note("Lưu ý: Techcombank và một số app ngân hàng chặn mọi app Trợ năng không tải từ CH Play. Khi đó hãy chọn lại \"Hẹn giờ\" — COMFY tự tắt Trợ năng.")
            note("Nếu nút bật bị mờ: Thông tin ứng dụng COMFY → ⋮ → \"Cho phép cài đặt bị hạn chế\". Nếu app ngân hàng báo lỗi, chọn lại cách \"Hẹn giờ\" — COMFY sẽ tự tắt Trợ năng.")
            item("info", 0, "Mở Thông tin ứng dụng COMFY", "Dùng khi gặp \"Cài đặt bị hạn chế\"") {
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (e: Exception) {}
            }
        }
        if (prefs.lockMethod == 0) {
            toggle("Tối màn hình ngay khi chạm 2 lần", prefs.instantDark) { prefs.instantDark = it }
            note("Màn hình tối hẳn ngay lập tức, rồi máy tự tắt và khóa như bình thường — mở lại bằng vân tay, app ngân hàng không bị ảnh hưởng.")
            val can = Settings.System.canWrite(this)
            item(if (can) "check" else "lock", 0,
                "Quyền \"Sửa đổi cài đặt hệ thống\": " + if (can) "Đã bật" else "Chưa bật",
                if (can) "Máy tự tắt màn hình sau vài giây khi chạm 2 lần" else "Chạm để bật — không phải Trợ năng") {
                try { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
                catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
        }
        val on = try { dpm.isAdminActive(admin) } catch (e: Exception) { false }
        if (on) {
            item("lock", 0, "Quản trị thiết bị: Đang bật", "Chạm để tắt (cần tắt trước khi gỡ COMFY)") {
                try { dpm.removeActiveAdmin(admin) } catch (e: Exception) {}
                toast("Đã tắt quyền")
                window.decorView.postDelayed({ build(true) }, 400)
            }
        } else if (prefs.lockMethod == 1) {
            item("lock", 0, "Quản trị thiết bị: Chưa bật", "Chạm để bật") {
                try {
                    startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "COMFY chỉ dùng quyền này để tắt màn hình khi bạn chạm 2 lần."))
                } catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
        }
        note("Nhấn giữ chỗ trống hoặc chụm 2 ngón để vào chế độ tổng quan: thêm/xóa trang, đặt trang chính, thêm tiện ích, đổi hình nền.")
    }

    // ---------------------------------------------------------------- chủ đề

    private fun buildTheme() {
        item("image", 0, "Chọn hình nền", "Ảnh của bạn hoặc hình nền hệ thống") {
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền")) } catch (e: Exception) {}
        }
        slider("Làm tối hình nền", 0, 80, prefs.dim, { "$it%" }) { prefs.dim = it }
        section("Chủ đề")
        choice("Chế độ", arrayOf("Tối", "Sáng"), if (prefs.dark) 0 else 1) { prefs.dark = it == 0 }
        toggle("Ẩn thanh trạng thái", prefs.hideStatus) { prefs.hideStatus = it }
    }

    // ---------------------------------------------------------------- nguồn cấp

    private fun buildFeed() {
        toggle("Hiện chấm thông báo trên biểu tượng", prefs.dots) { prefs.dots = it }
        val nOn = NotifService.enabled(this)
        item("bell", 0, "Quyền đọc thông báo: " + if (nOn) "Đã bật" else "Chưa bật",
            "COMFY chỉ đếm số thông báo, không đọc nội dung") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (e: Exception) {}
        }
    }

    // ---------------------------------------------------------------- sao lưu

    private fun buildBackup() {
        item("backup", 0, "Sao lưu", "Lưu toàn bộ bố cục và cài đặt ra một file") {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, "COMFY-backup-V15.json"), REQ_EXPORT)
            } catch (e: Exception) { toast("Máy không hỗ trợ") }
        }
        item("restore", 0, "Khôi phục", "Chọn file sao lưu để khôi phục bố cục") {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"), REQ_IMPORT)
            } catch (e: Exception) { toast("Máy không hỗ trợ") }
        }
        note("Widget không khôi phục được (Android cấp lại mã mới) — bạn chỉ cần thêm lại widget sau khi khôi phục.")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            if (requestCode == REQ_EXPORT) {
                val js = JSONObject()
                for ((k, v) in prefs.sp.all) {
                    if (k == "savedTimeout") continue
                    val o = JSONObject()
                    when (v) {
                        is Int -> { o.put("t", "i"); o.put("v", v) }
                        is Boolean -> { o.put("t", "b"); o.put("v", v) }
                        is String -> { o.put("t", "s"); o.put("v", v) }
                        is Long -> { o.put("t", "l"); o.put("v", v) }
                        is Float -> { o.put("t", "f"); o.put("v", v.toDouble()) }
                        is Set<*> -> { o.put("t", "set"); o.put("v", JSONArray(v.map { it.toString() })) }
                        else -> continue
                    }
                    js.put(k, o)
                }
                contentResolver.openOutputStream(uri)?.use { it.write(js.toString(1).toByteArray()) }
                toast("Đã sao lưu")
            } else if (requestCode == REQ_IMPORT) {
                val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
                val js = JSONObject(text)
                val e = prefs.sp.edit()
                e.clear()
                for (k in js.keys()) {
                    val o = js.getJSONObject(k)
                    when (o.getString("t")) {
                        "i" -> e.putInt(k, o.getInt("v"))
                        "b" -> e.putBoolean(k, o.getBoolean("v"))
                        "s" -> {
                            var s = o.getString("v")
                            // bỏ widget cũ (mã widget không còn hợp lệ)
                            if (k.startsWith("g_")) s = s.split("\n").filter { !it.contains("|w:") }.joinToString("\n")
                            e.putString(k, s)
                        }
                        "l" -> e.putLong(k, o.getLong("v"))
                        "f" -> e.putFloat(k, o.getDouble("v").toFloat())
                        "set" -> {
                            val a = o.getJSONArray("v")
                            e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toHashSet())
                        }
                    }
                }
                e.putInt("ver", (js.optJSONObject("ver")?.optInt("v") ?: 0) + 100)
                e.apply()
                toast("Đã khôi phục — bấm phím Home để xem")
            }
        } catch (ex: Exception) {
            toast("Không đọc/ghi được file")
        }
    }

    // ---------------------------------------------------------------- khối giao diện

    private fun changed() {
        prefs.bump()
        build(true)
    }

    private fun section(t: String) {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.setTextColor(BLUE)
        v.typeface = Typeface.DEFAULT_BOLD
        col.addView(v, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(20); bottomMargin = dp(4) })
    }

    private fun note(t: String) {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.setTextColor(Color.WHITE)
        v.alpha = 0.6f
        col.addView(v, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(6); bottomMargin = dp(6) })
    }

    private fun ripple(v: View) {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        v.background = a.getDrawable(0)
        a.recycle()
    }

    /** Một mục: icon nét mảnh trong vòng tròn mờ (đồng bộ toàn bộ) + tiêu đề + mô tả + mũi tên. */
    private fun item(icon: String, @Suppress("UNUSED_PARAMETER") color: Int, title: String, sub: String, click: () -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(dp(4), dp(12), dp(4), dp(12))
        ripple(box)
        val ic = ImageView(this)
        ic.setImageDrawable(LineIcon(icon, 0xFFE8EAED.toInt()))
        ic.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x1AFFFFFF) }
        ic.setPadding(dp(9), dp(9), dp(9), dp(9))
        box.addView(ic, LinearLayout.LayoutParams(dp(40), dp(40)))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(dp(16), 0, 0, 0)
        val t = TextView(this); t.text = title; t.textSize = 16f; t.setTextColor(Color.WHITE)
        val s = TextView(this); s.text = sub; s.textSize = 13f; s.setTextColor(Color.WHITE); s.alpha = 0.6f
        texts.addView(t); texts.addView(s)
        box.addView(texts, LinearLayout.LayoutParams(0, W, 1f))
        val ch = ImageView(this)
        ch.setImageDrawable(LineIcon("chevron", 0x66FFFFFF))
        box.addView(ch, LinearLayout.LayoutParams(dp(18), dp(18)))
        box.setOnClickListener { click() }
        col.addView(box, LinearLayout.LayoutParams(M, W))
    }

    private fun row(title: String, sub: String, click: () -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(4), dp(12), dp(4), dp(12))
        ripple(box)
        val t = TextView(this); t.text = title; t.textSize = 16f; t.setTextColor(Color.WHITE)
        val s = TextView(this); s.text = sub; s.textSize = 13f; s.setTextColor(BLUE)
        box.addView(t); box.addView(s)
        box.setOnClickListener { click() }
        col.addView(box, LinearLayout.LayoutParams(M, W))
    }

    private fun toggle(title: String, value: Boolean, set: (Boolean) -> Unit) {
        val sw = Switch(this)
        sw.text = title
        sw.textSize = 16f
        sw.setTextColor(Color.WHITE)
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
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        val t = TextView(this)
        t.textSize = 16f
        t.setTextColor(Color.WHITE)
        t.text = title
        val v = TextView(this)
        v.textSize = 15f
        v.setTextColor(BLUE)
        v.text = fmt(value)
        head.addView(t, LinearLayout.LayoutParams(0, W, 1f))
        head.addView(v)
        val sb = SeekBar(this)
        sb.min = min
        sb.max = max
        sb.progress = value.coerceIn(min, max)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                v.text = fmt(p)
                if (fromUser) live?.invoke(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                set(s?.progress ?: value)
                prefs.bump()
            }
        })
        box.addView(head)
        box.addView(sb, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(6) })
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
