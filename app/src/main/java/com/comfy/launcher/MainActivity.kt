package com.comfy.launcher

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val ACCENT = 0xFF4F8CFF.toInt()
private const val REQ_LOC = 7

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val la by lazy { getSystemService(LauncherApps::class.java) }
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var apps: List<AppInfo> = emptyList()
    private val appMap = HashMap<String, AppInfo>()
    private val folderMap = HashMap<String, AppInfo>()
    private var loadedVer = -1
    private var iconsVer = ""
    private var lastIconLongPress = 0L
    private var weatherAt = 0L
    private var dark = true
    private var fg = Color.WHITE
    private var cardBg = 0

    private lateinit var root: FrameLayout
    private lateinit var pager: ViewPager2
    private var homeIndex = 0
    private lateinit var homeGrid: RecyclerView
    private lateinit var homeHint: TextView
    private lateinit var dock: LinearLayout
    private lateinit var drawer: GestureFrame
    private lateinit var drawerList: RecyclerView
    private lateinit var search: EditText
    private lateinit var webRow: TextView
    private lateinit var sideBar: LinearLayout
    private lateinit var bubble: TextView
    private var letters: List<Pair<String, Int>> = emptyList()
    private var homeAdapter: AppAdapter? = null
    private var drawerAdapter: AppAdapter? = null
    private var folderDialog: AlertDialog? = null
    private var frequentRow: LinearLayout? = null
    private var todoBox: LinearLayout? = null
    private var weatherText: TextView? = null
    private var airText: TextView? = null

    private val pkgCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
    }

    // ---------------------------------------------------------------- vòng đời

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        buildUi()
        try { la.registerCallback(pkgCallback) } catch (e: Exception) {}
        reload()
    }

    override fun onResume() {
        super.onResume()
        if (prefs.ver != loadedVer) {
            buildUi()
            if (iconsVer != iconKey()) reload() else bindApps()
        }
        if (prefs.feed && SystemClock.elapsedRealtime() - weatherAt > 30 * 60 * 1000L) requestWeather(false)
    }

    override fun onDestroy() {
        try { la.unregisterCallback(pkgCallback) } catch (e: Exception) {}
        io.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Intent.ACTION_MAIN == intent.action) {
            folderDialog?.dismiss()
            if (drawer.visibility == View.VISIBLE) closeDrawer()
            else pager.setCurrentItem(homeIndex, true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            drawer.visibility == View.VISIBLE -> closeDrawer()
            pager.currentItem != homeIndex -> pager.setCurrentItem(homeIndex, true)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC) requestWeather(false)
    }

    // ---------------------------------------------------------------- tiện ích

    fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun round(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private fun ripple(): Drawable? {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val d = a.getDrawable(0)
        a.recycle()
        return d
    }

    private fun shadow(t: TextView) = t.setShadowLayer(8f, 0f, 2f, 0x99000000.toInt())

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun iconKey() = "${prefs.shape}_${prefs.iconSize}"

    fun markIconLongPress() { lastIconLongPress = SystemClock.uptimeMillis() }

    fun iconCell(showLabel: Boolean, labelColor: Int): Triple<LinearLayout, ImageView, TextView> {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(2), dp(6), dp(2), dp(6))
        box.background = ripple()
        val img = ImageView(this)
        val s = dp(prefs.iconSize)
        box.addView(img, LinearLayout.LayoutParams(s, s))
        val t = TextView(this)
        t.setTextColor(labelColor)
        t.textSize = 12f
        t.maxLines = 1
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        t.gravity = Gravity.CENTER
        if (labelColor == Color.WHITE) shadow(t)
        t.visibility = if (showLabel) View.VISIBLE else View.GONE
        box.addView(t, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        box.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        return Triple(box, img, t)
    }

    private fun prompt(title: String, value: String, done: (String) -> Unit) {
        val e = EditText(this)
        e.setText(value)
        e.setSingleLine(true)
        e.setSelection(e.text.length)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(e)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Lưu") { _, _ -> done(e.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ---------------------------------------------------------------- dữ liệu

    private fun reload() {
        if (io.isShutdown) return
        val shape = prefs.shape
        val px = dp(prefs.iconSize)
        val key = iconKey()
        io.execute {
            val list = AppRepo.load(this, shape, px)
            main.post {
                apps = list
                iconsVer = key
                appMap.clear()
                list.forEach { appMap[it.key] = it }
                ensureDefaults()
                bindApps()
            }
        }
    }

    private fun pkgFor(intent: Intent): String? = try {
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (e: Exception) { null }

    /** Lần đầu chạy: đặt sẵn Điện thoại, Tin nhắn, Trình duyệt, Ảnh, Camera vào dock. */
    private fun ensureDefaults() {
        if (prefs.initialized || apps.isEmpty()) return
        val me = Process.myUserHandle()
        val wanted = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        )
        val dockKeys = ArrayList<String>()
        for (i in wanted) {
            val pkg = pkgFor(i) ?: continue
            val a = apps.firstOrNull { it.component.packageName == pkg && it.user == me } ?: continue
            if (a.key !in dockKeys) dockKeys.add(a.key)
        }
        prefs.setList("dock", dockKeys.take(5))
        prefs.initialized = true
    }

    private fun item(key: String): AppInfo? = if (key.startsWith("f:")) folderMap[key] else appMap[key]

    private fun buildFolders() {
        folderMap.clear()
        for (k in prefs.list("home")) {
            if (!k.startsWith("f:")) continue
            val id = k.removePrefix("f:")
            folderMap[k] = AppInfo(prefs.folderName(id), ComponentName(packageName, "folder.$id"),
                Process.myUserHandle(), folderIcon(prefs.list("fa_$id")), k, id)
        }
    }

    private fun folderIcon(keys: List<String>): Drawable {
        val px = dp(prefs.iconSize)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0x99FFFFFF.toInt()
        c.drawPath(Icons.path(if (prefs.shape == 0) 2 else prefs.shape, px.toFloat()), paint)
        val cell = px * 0.34f
        val gap = px * 0.07f
        val start = (px - cell * 2 - gap) / 2f
        keys.mapNotNull { appMap[it] }.take(4).forEachIndexed { i, a ->
            val x = start + (i % 2) * (cell + gap)
            val y = start + (i / 2) * (cell + gap)
            val d = a.icon.constantState?.newDrawable(resources)?.mutate() ?: return@forEachIndexed
            d.setBounds(x.toInt(), y.toInt(), (x + cell).toInt(), (y + cell).toInt())
            d.draw(c)
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun bindApps() {
        buildFolders()
        homeAdapter?.items = prefs.list("home").mapNotNull { item(it) }.take(prefs.rows * prefs.cols)
        homeHint.visibility = if (homeAdapter?.items.isNullOrEmpty()) View.VISIBLE else View.GONE
        bindDock()
        filterDrawer()
        refreshFrequent()
    }

    private fun bindDock() {
        dock.removeAllViews()
        val items = prefs.list("dock").mapNotNull { appMap[it] }.take(prefs.dockMax)
        dock.visibility = if (items.isEmpty()) View.INVISIBLE else View.VISIBLE
        for (a in items) {
            val (box, img, _) = iconCell(false, Color.WHITE)
            img.setImageDrawable(a.icon)
            box.contentDescription = a.label
            box.setOnClickListener { launch(a, img) }
            box.setOnLongClickListener { markIconLongPress(); showAppMenu(a, box); true }
            dock.addView(box, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        for (i in items.size until prefs.dockMax) dock.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    }

    private fun filterDrawer() {
        val ad = drawerAdapter ?: return
        val raw = search.text.toString().trim()
        val q = AppRepo.normalize(raw)
        val hidden = prefs.hidden
        val list = apps.filter { it.key !in hidden && (q.isEmpty() || it.search.contains(q)) }
        ad.items = list
        if (raw.isNotEmpty() && list.isEmpty()) {
            webRow.text = "🌐  Tìm trên web: \"$raw\""
            webRow.visibility = View.VISIBLE
        } else webRow.visibility = View.GONE
        buildSideBar(if (q.isEmpty()) list else emptyList())
    }

    // ---------------------------------------------------------------- thanh chữ cái A–Z

    private fun buildSideBar(list: List<AppInfo>) {
        val l = ArrayList<Pair<String, Int>>()
        list.forEachIndexed { i, a -> if (l.isEmpty() || l.last().first != a.letter) l.add(a.letter to i) }
        // gộp các nhóm trùng chữ (nếu sắp xếp có xen kẽ)
        letters = l.distinctBy { it.first }
        sideBar.removeAllViews()
        sideBar.visibility = if (letters.size > 1) View.VISIBLE else View.GONE
        for ((ch, _) in letters) {
            val t = TextView(this)
            t.text = ch
            t.textSize = 11f
            t.gravity = Gravity.CENTER
            t.typeface = Typeface.DEFAULT_BOLD
            t.setTextColor(if (dark) 0xCCFFFFFF.toInt() else 0xCC000000.toInt())
            sideBar.addView(t, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    private fun onSideTouch(v: View, e: MotionEvent): Boolean {
        v.parent?.requestDisallowInterceptTouchEvent(true)
        val n = letters.size
        if (n == 0) return true
        val i = ((e.y / v.height.coerceAtLeast(1)) * n).toInt().coerceIn(0, n - 1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                hideKeyboard()
                val (ch, pos) = letters[i]
                (drawerList.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(pos, 0)
                bubble.text = ch
                bubble.visibility = View.VISIBLE
                for (k in 0 until sideBar.childCount) {
                    (sideBar.getChildAt(k) as? TextView)?.setTextColor(
                        if (k == i) ACCENT else if (dark) 0xCCFFFFFF.toInt() else 0xCC000000.toInt())
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                bubble.visibility = View.GONE
                buildSideBar(drawerAdapter?.items ?: emptyList())
            }
        }
        return true
    }

    // ---------------------------------------------------------------- mở app & hành động

    fun launch(a: AppInfo, v: View?) {
        val fid = a.folderId
        if (fid != null) { openFolder(fid); return }
        try {
            var bounds: Rect? = null
            var opts: Bundle? = null
            if (v != null && v.width > 0) {
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                bounds = Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
                opts = ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height).toBundle()
            }
            la.startMainActivity(a.component, a.user, bounds, opts)
            prefs.inc(a.key)
            folderDialog?.dismiss()
            if (drawer.visibility == View.VISIBLE) main.postDelayed({ closeDrawer(false) }, 350)
        } catch (e: Exception) {
            toast("Không mở được ${a.label}")
        }
    }

    private fun doAction(code: Int) {
        when (code) {
            1 -> openDrawer(false)
            2 -> expandPanel("expandNotificationsPanel")
            3 -> lockScreen()
            4 -> openDrawer(true)
            5 -> startActivity(Intent(this, SettingsActivity::class.java))
            6 -> openSystemSettings()
            7 -> expandPanel("expandSettingsPanel")
        }
    }

    private fun openSystemSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { toast("Không mở được Cài đặt") }
    }

    private fun expandPanel(method: String) {
        try {
            val sb = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod(method).invoke(sb)
        } catch (e: Exception) {}
    }

    /** Tắt màn hình bằng quyền Quản trị thiết bị (không cần Trợ năng). */
    private fun lockScreen() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(this, LockAdmin::class.java)
        if (dpm.isAdminActive(admin)) {
            try { dpm.lockNow() } catch (e: Exception) { toast("Không khóa được màn hình") }
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Chạm 2 lần để tắt màn hình")
            .setMessage("Cần bật quyền \"Quản trị thiết bị\" cho COMFY một lần. Quyền này chỉ dùng để tắt màn hình, không cần Trợ năng.\n\nLưu ý: muốn gỡ COMFY sau này, hãy tắt quyền này trong Cài đặt COMFY trước.")
            .setPositiveButton("Bật ngay") { _, _ ->
                try {
                    startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "COMFY chỉ dùng quyền này để tắt màn hình khi bạn chạm 2 lần."))
                } catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
            .setNegativeButton("Để sau", null)
            .show()
    }

    // ---------------------------------------------------------------- giao diện

    private fun buildUi() {
        loadedVer = prefs.ver
        dark = prefs.dark
        fg = if (dark) Color.WHITE else 0xFF1F2024.toInt()
        cardBg = if (dark) 0xD91C1D22.toInt() else 0xF2FFFFFF.toInt()
        if (prefs.hideStatus) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        root = FrameLayout(this)
        val dimView = View(this)
        dimView.setBackgroundColor(Color.argb(prefs.dim * 255 / 100, 0, 0, 0))
        root.addView(dimView, FrameLayout.LayoutParams(MATCH, MATCH))

        val pages = ArrayList<View>()
        if (prefs.feed) pages.add(buildFeed()) else { frequentRow = null; todoBox = null; weatherText = null; airText = null }
        homeIndex = pages.size
        pages.add(buildHome())

        val pagerBox = FrameLayout(this)
        pager = ViewPager2(this)
        pager.adapter = PagesAdapter(pages)
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (position != homeIndex) refreshFrequent()
            }
        })
        pagerBox.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(pagerBox, FrameLayout.LayoutParams(MATCH, MATCH))

        drawer = buildDrawer()
        drawer.visibility = View.GONE
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))

        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val top = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bottom = ins.systemWindowInsetBottom
            pagerBox.setPadding(0, top, 0, bottom)
            drawer.setPadding(0, top, 0, bottom)
            ins
        }
        setContentView(root)
        root.requestApplyInsets()
        pager.setCurrentItem(homeIndex, false)
    }

    private fun gesture(code: Int): (() -> Unit)? = if (code == 0) null else ({ doAction(code) })

    private fun buildHome(): View {
        val g = GestureFrame(this)
        g.swipeUpAction = gesture(prefs.gUp)
        g.swipeDownAction = gesture(prefs.gDown)
        g.doubleTapAction = gesture(prefs.gDouble)
        g.longPressAction = {
            main.postDelayed({
                if (SystemClock.uptimeMillis() - lastIconLongPress > 700) showHomeMenu()
            }, 120)
        }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(10), dp(16), dp(10), dp(8))

        if (prefs.showClock) {
            val clock = TextClock(this)
            clock.format24Hour = "HH:mm"
            clock.format12Hour = "h:mm"
            clock.textSize = 60f
            clock.setTextColor(Color.WHITE)
            clock.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            clock.gravity = Gravity.CENTER_HORIZONTAL
            shadow(clock)
            clock.setOnClickListener {
                try { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) } catch (e: Exception) {}
            }
            col.addView(clock, LinearLayout.LayoutParams(MATCH, WRAP))

            val date = TextClock(this)
            date.format24Hour = "EEEE, d MMMM"
            date.format12Hour = "EEEE, d MMMM"
            date.textSize = 16f
            date.setTextColor(Color.WHITE)
            date.gravity = Gravity.CENTER_HORIZONTAL
            shadow(date)
            col.addView(date, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        if (prefs.showSearch) {
            val bar = TextView(this)
            bar.text = "🔍   Tìm ứng dụng"
            bar.textSize = 15f
            bar.setTextColor(0xFF5F6368.toInt())
            bar.background = round(0xF2FFFFFF.toInt(), 24)
            bar.setPadding(dp(18), dp(12), dp(18), dp(12))
            bar.setOnClickListener { openDrawer(true) }
            col.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(16); leftMargin = dp(8); rightMargin = dp(8)
            })
        }

        homeHint = TextView(this)
        homeHint.text = "Vuốt lên để mở danh sách ứng dụng.\nNhấn giữ một ứng dụng → \"Thêm vào màn hình chính\"."
        homeHint.setTextColor(Color.WHITE)
        homeHint.gravity = Gravity.CENTER
        homeHint.textSize = 14f
        shadow(homeHint)
        col.addView(homeHint, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(40) })

        homeGrid = RecyclerView(this)
        homeGrid.overScrollMode = View.OVER_SCROLL_NEVER
        homeGrid.layoutManager = object : GridLayoutManager(this@MainActivity, prefs.cols) {
            override fun canScrollVertically() = false
        }
        val ha = AppAdapter(this, prefs.labels, Color.WHITE) { a, v -> showAppMenu(a, v) }
        homeAdapter = ha
        homeGrid.adapter = ha
        // Chia đều chiều cao cho số hàng đã chọn
        homeGrid.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val h = bottom - top
            if (h > 0 && h != oldBottom - oldTop) {
                homeGrid.post { ha.cellH = h / prefs.rows.coerceAtLeast(1) }
            }
        }
        col.addView(homeGrid, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(12) })

        dock = LinearLayout(this)
        dock.orientation = LinearLayout.HORIZONTAL
        dock.gravity = Gravity.CENTER_VERTICAL
        if (prefs.dockBg) dock.background = round(0x40FFFFFF, 28)
        dock.setPadding(dp(6), dp(2), dp(6), dp(2))
        col.addView(dock, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4); bottomMargin = dp(6) })

        g.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        return g
    }

    private fun buildDrawer(): GestureFrame {
        val g = GestureFrame(this)
        g.setBackgroundColor(if (dark) 0xF2111216.toInt() else 0xF5F3F4F6.toInt())
        g.interceptUp = { false }
        g.interceptDown = { !drawerList.canScrollVertically(-1) }
        g.swipeUpAction = {}
        g.swipeDownAction = { closeDrawer() }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(8), dp(12), dp(10), 0)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL

        search = EditText(this)
        search.hint = "Tìm ứng dụng"
        search.setSingleLine(true)
        search.imeOptions = EditorInfo.IME_ACTION_GO
        search.textSize = 16f
        search.setTextColor(fg)
        search.setHintTextColor(if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt())
        search.background = round(if (dark) 0x26FFFFFF else 0x14000000, 24)
        search.setPadding(dp(18), dp(12), dp(18), dp(12))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { filterDrawer() }
        })
        search.setOnEditorActionListener { _, _, _ ->
            val first = drawerAdapter?.items?.firstOrNull()
            if (first != null) launch(first, null) else webSearch()
            true
        }
        head.addView(search, LinearLayout.LayoutParams(0, WRAP, 1f))

        val gear = TextView(this)
        gear.text = "⚙"
        gear.textSize = 22f
        gear.setTextColor(fg)
        gear.setPadding(dp(14), dp(6), dp(8), dp(6))
        gear.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        head.addView(gear, LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        webRow = TextView(this)
        webRow.textSize = 15f
        webRow.setTextColor(ACCENT)
        webRow.setPadding(dp(12), dp(16), dp(12), dp(16))
        webRow.visibility = View.GONE
        webRow.setOnClickListener { webSearch() }
        col.addView(webRow, LinearLayout.LayoutParams(MATCH, WRAP))

        // Hàng dưới: thanh chữ cái bên trái + danh sách ứng dụng
        val body = LinearLayout(this)
        body.orientation = LinearLayout.HORIZONTAL

        sideBar = LinearLayout(this)
        sideBar.orientation = LinearLayout.VERTICAL
        sideBar.setPadding(0, dp(8), 0, dp(8))
        sideBar.setOnTouchListener { v, e -> onSideTouch(v, e) }
        body.addView(sideBar, LinearLayout.LayoutParams(dp(26), MATCH))

        drawerList = RecyclerView(this)
        drawerList.layoutManager = GridLayoutManager(this, prefs.drawerCols)
        drawerList.clipToPadding = false
        drawerList.setPadding(0, dp(8), 0, dp(16))
        val da = AppAdapter(this, prefs.drawerLabels, fg) { a, v -> showAppMenu(a, v) }
        drawerAdapter = da
        drawerList.adapter = da
        drawerList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        body.addView(drawerList, LinearLayout.LayoutParams(0, MATCH, 1f))
        col.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))

        g.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        bubble = TextView(this)
        bubble.textSize = 40f
        bubble.typeface = Typeface.DEFAULT_BOLD
        bubble.setTextColor(Color.WHITE)
        bubble.gravity = Gravity.CENTER
        bubble.background = round(ACCENT, 40)
        bubble.visibility = View.GONE
        g.addView(bubble, FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER))
        return g
    }

    private fun webSearch() {
        val q = search.text.toString().trim()
        if (q.isEmpty()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8"))))
            main.postDelayed({ closeDrawer(false) }, 350)
        } catch (e: Exception) { toast("Không mở được trình duyệt") }
    }

    private fun openDrawer(focus: Boolean) {
        if (drawer.visibility == View.VISIBLE) return
        search.setText("")
        drawerList.scrollToPosition(0)
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = root.height * 0.25f
        drawer.animate().translationY(0f).alpha(1f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
        if (focus) {
            search.requestFocus()
            main.postDelayed({
                getSystemService(InputMethodManager::class.java).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
            }, 180)
        }
    }

    private fun closeDrawer(animate: Boolean = true) {
        if (drawer.visibility != View.VISIBLE) return
        hideKeyboard()
        search.clearFocus()
        bubble.visibility = View.GONE
        if (!animate) { drawer.visibility = View.GONE; return }
        drawer.animate().translationY(root.height * 0.25f).alpha(0f).setDuration(180)
            .withEndAction { drawer.visibility = View.GONE }.start()
    }

    // ---------------------------------------------------------------- thư mục

    private fun newFolderId() = SystemClock.elapsedRealtime().toString(36) + (0..999).random()

    private fun addToFolder(a: AppInfo) {
        val home = prefs.list("home")
        val folders = home.filter { it.startsWith("f:") }
        val names = folders.map { prefs.folderName(it.removePrefix("f:")) } + "➕  Thư mục mới"
        AlertDialog.Builder(this)
            .setTitle("Thêm ${a.label} vào thư mục")
            .setItems(names.toTypedArray()) { _, w ->
                val h = prefs.list("home")
                if (w < folders.size) {
                    val id = folders[w].removePrefix("f:")
                    val l = prefs.list("fa_$id")
                    if (a.key !in l) l.add(a.key)
                    prefs.setList("fa_$id", l)
                    h.remove(a.key)
                    prefs.setList("home", h)
                    bindApps()
                } else {
                    prompt("Tên thư mục", "Thư mục") { name ->
                        val id = newFolderId()
                        prefs.setFolderName(id, name.ifBlank { "Thư mục" })
                        prefs.setList("fa_$id", listOf(a.key))
                        val hh = prefs.list("home")
                        val pos = hh.indexOf(a.key)
                        if (pos >= 0) hh[pos] = "f:$id"
                        else if (hh.size < prefs.rows * prefs.cols) hh.add("f:$id")
                        else { toast("Màn hình chính đã đầy"); return@prompt }
                        prefs.setList("home", hh)
                        bindApps()
                    }
                }
            }
            .show()
    }

    private fun openFolder(id: String) {
        val keys = prefs.list("fa_$id")
        val items = keys.mapNotNull { appMap[it] }
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, 4)
        rv.setPadding(dp(8), dp(8), dp(8), dp(8))
        val ad = AppAdapter(this, true, Color.WHITE) { a, v ->
            val pm = PopupMenu(this, v)
            pm.menu.add(0, 1, 0, "Bỏ khỏi thư mục")
            pm.menu.add(0, 2, 1, "Thông tin ứng dụng")
            pm.setOnMenuItemClickListener { mi ->
                if (mi.itemId == 1) {
                    val l = prefs.list("fa_$id")
                    l.remove(a.key)
                    prefs.setList("fa_$id", l)
                    folderDialog?.dismiss()
                    if (l.isEmpty()) deleteFolder(id, false)
                    bindApps()
                } else try { la.startAppDetailsActivity(a.component, a.user, null, null) } catch (e: Exception) {}
                true
            }
            pm.show()
        }
        ad.items = items
        rv.adapter = ad
        folderDialog = AlertDialog.Builder(this)
            .setTitle(prefs.folderName(id))
            .setView(rv)
            .setNeutralButton("Đổi tên") { _, _ -> renameFolder(id) }
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun renameFolder(id: String) {
        prompt("Đổi tên thư mục", prefs.folderName(id)) { n ->
            prefs.setFolderName(id, n.ifBlank { "Thư mục" })
            bindApps()
        }
    }

    /** Xóa thư mục; nếu giữ app thì đưa các app ra lại màn hình chính đúng chỗ thư mục. */
    private fun deleteFolder(id: String, keepApps: Boolean) {
        val home = prefs.list("home")
        val pos = home.indexOf("f:$id")
        if (pos >= 0) {
            home.removeAt(pos)
            if (keepApps) home.addAll(pos, prefs.list("fa_$id").filter { it !in home })
        }
        prefs.setList("home", home.take(prefs.rows * prefs.cols))
        prefs.sp.edit().remove("fa_$id").remove("fn_$id").apply()
    }

    // ---------------------------------------------------------------- trang Tin tức (feed)

    private fun card(title: String): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = round(cardBg, 20)
        c.setPadding(dp(16), dp(14), dp(16), dp(14))
        val t = TextView(this)
        t.text = title
        t.textSize = 13f
        t.setTextColor(ACCENT)
        t.typeface = Typeface.DEFAULT_BOLD
        c.addView(t, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        return c
    }

    private fun hintText(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 13f
        t.setTextColor(if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt())
        return t
    }

    private fun buildFeed(): View {
        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(20), dp(16), dp(24))
        val gap = { LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) } }

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val hello = TextView(this)
        hello.text = when (hour) {
            in 4..10 -> "Chào buổi sáng ☀️"
            in 11..13 -> "Chào buổi trưa"
            in 14..17 -> "Chào buổi chiều"
            else -> "Chào buổi tối 🌙"
        }
        hello.textSize = 26f
        hello.setTextColor(Color.WHITE)
        hello.typeface = Typeface.DEFAULT_BOLD
        shadow(hello)
        col.addView(hello)

        val wc = card("THỜI TIẾT")
        val wt = TextView(this)
        wt.textSize = 17f
        wt.setTextColor(fg)
        wt.text = "Chạm để bật thời tiết theo vị trí"
        val at = TextView(this)
        at.textSize = 14f
        at.setTextColor(fg)
        wc.addView(wt)
        wc.addView(at, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        wc.setOnClickListener { requestWeather(true) }
        weatherText = wt
        airText = at
        col.addView(wc, gap())

        val fc = card("ỨNG DỤNG HAY DÙNG")
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        fc.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        frequentRow = row
        col.addView(fc, gap())

        val tc = card("VIỆC CẦN LÀM")
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        tc.addView(box)
        todoBox = box
        val addRow = LinearLayout(this)
        addRow.orientation = LinearLayout.HORIZONTAL
        addRow.gravity = Gravity.CENTER_VERTICAL
        val input = EditText(this)
        input.hint = "Thêm việc mới…"
        input.setSingleLine(true)
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setTextColor(fg)
        input.setHintTextColor(if (dark) 0x80FFFFFF.toInt() else 0x80000000.toInt())
        input.backgroundTintList = ColorStateList.valueOf(ACCENT)
        val add = Button(this)
        add.text = "Thêm"
        val doAdd = {
            val s = input.text.toString().trim()
            if (s.isNotEmpty()) {
                val l = prefs.list("todos"); l.add("0|$s"); prefs.setList("todos", l)
                input.setText("")
                renderTodos()
            }
        }
        add.setOnClickListener { doAdd() }
        input.setOnEditorActionListener { _, _, _ -> doAdd(); true }
        addRow.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        addRow.addView(add, LinearLayout.LayoutParams(WRAP, WRAP))
        tc.addView(addRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        col.addView(tc, gap())

        val nc = card("GHI CHÚ")
        val note = EditText(this)
        note.setText(prefs.notes)
        note.hint = "Viết ghi chú nhanh… (tự lưu)"
        note.minLines = 3
        note.gravity = Gravity.TOP or Gravity.START
        note.setTextColor(fg)
        note.setHintTextColor(if (dark) 0x80FFFFFF.toInt() else 0x80000000.toInt())
        note.background = null
        note.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { prefs.notes = s?.toString() ?: "" }
        })
        nc.addView(note, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(nc, gap())

        val tip = hintText("Mẹo: vuốt sang trái để về màn hình chính • vuốt lên để mở ứng dụng • chạm 2 lần để tắt màn hình")
        tip.setTextColor(0xCCFFFFFF.toInt())
        shadow(tip)
        col.addView(tip, gap())

        scroll.addView(col)
        renderTodos()
        if (prefs.sp.getString("lastLoc", null) != null) requestWeather(false)
        return scroll
    }

    private fun refreshFrequent() {
        val row = frequentRow ?: return
        row.removeAllViews()
        val hidden = prefs.hidden
        val n = prefs.cols
        val top = apps.filter { prefs.count(it.key) > 0 && it.key !in hidden }
            .sortedByDescending { prefs.count(it.key) }
            .take(n)
        if (top.isEmpty()) {
            row.addView(hintText("Ứng dụng bạn mở nhiều sẽ hiện ở đây."))
            return
        }
        for (a in top) {
            val (box, img, txt) = iconCell(true, fg)
            img.setImageDrawable(a.icon)
            txt.text = a.label
            box.setOnClickListener { launch(a, img) }
            row.addView(box, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        for (i in top.size until n) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    }

    private fun renderTodos() {
        val box = todoBox ?: return
        box.removeAllViews()
        val items = prefs.list("todos")
        items.forEachIndexed { i, line ->
            val done = line.startsWith("1|")
            val cb = CheckBox(this)
            cb.text = line.substringAfter("|")
            cb.textSize = 15f
            cb.setTextColor(fg)
            cb.buttonTintList = ColorStateList.valueOf(ACCENT)
            cb.isChecked = done
            cb.paintFlags = if (done) cb.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            else cb.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            cb.setOnCheckedChangeListener { _, checked ->
                val l = prefs.list("todos")
                if (i < l.size) {
                    l[i] = (if (checked) "1|" else "0|") + l[i].substringAfter("|")
                    prefs.setList("todos", l)
                }
                box.post { renderTodos() }
            }
            cb.setOnLongClickListener {
                val l = prefs.list("todos")
                if (i < l.size) { l.removeAt(i); prefs.setList("todos", l) }
                box.post { renderTodos() }
                toast("Đã xóa việc")
                true
            }
            box.addView(cb)
        }
        if (items.isEmpty()) box.addView(hintText("Chưa có việc nào. Nhấn giữ một việc để xóa."))
    }

    // ---------------------------------------------------------------- thời tiết

    private fun requestWeather(ask: Boolean) {
        if (weatherText == null) return
        val saved = prefs.sp.getString("lastLoc", null)
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (saved != null) { fetchSaved(saved); return }
            if (ask) requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOC)
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        var best: Location? = null
        try {
            for (p in lm.getProviders(true)) {
                val l = lm.getLastKnownLocation(p) ?: continue
                val b = best
                if (b == null || l.time > b.time) best = l
            }
        } catch (e: SecurityException) {}
        val found = best
        if (found != null) {
            fetchWeather(found.latitude, found.longitude)
            return
        }
        if (saved != null) fetchSaved(saved)
        else weatherText?.text = "Đang tìm vị trí…"
        try {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    lm.removeUpdates(this)
                    fetchWeather(location.latitude, location.longitude)
                }
            }, Looper.getMainLooper())
        } catch (e: Exception) {
            if (saved == null) weatherText?.text = "Không lấy được vị trí. Bật Vị trí rồi chạm lại."
        }
    }

    private fun fetchSaved(saved: String) {
        val p = saved.split(",")
        val lat = p.getOrNull(0)?.toDoubleOrNull() ?: return
        val lon = p.getOrNull(1)?.toDoubleOrNull() ?: return
        fetchWeather(lat, lon)
    }

    private fun fetchWeather(lat: Double, lon: Double) {
        prefs.sp.edit().putString("lastLoc", "$lat,$lon").apply()
        if (io.isShutdown) return
        io.execute {
            try {
                val w = JSONObject(Tools.httpGet(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,relative_humidity_2m,weather_code" +
                        "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"))
                val cur = w.getJSONObject("current")
                val daily = w.getJSONObject("daily")
                val t = Math.round(cur.getDouble("temperature_2m"))
                val hum = Math.round(cur.optDouble("relative_humidity_2m", 0.0))
                val code = cur.optInt("weather_code", -1)
                val hi = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0))
                val lo = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0))

                var place = ""
                try {
                    @Suppress("DEPRECATION")
                    val ad = Geocoder(this, Locale("vi")).getFromLocation(lat, lon, 1)?.firstOrNull()
                    if (ad != null) place = (ad.subAdminArea ?: ad.locality ?: ad.adminArea ?: "")
                } catch (e: Exception) {}

                var airLine = ""
                try {
                    val a = JSONObject(Tools.httpGet(
                        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=pm2_5,us_aqi"))
                        .getJSONObject("current")
                    val aqi = a.optInt("us_aqi", -1)
                    val pm = Math.round(a.optDouble("pm2_5", -1.0))
                    airLine = "Bụi mịn PM2.5: $pm µg/m³ · AQI $aqi (${Tools.aqiText(aqi)})"
                } catch (e: Exception) {}

                val head = "$t° · ${Tools.weatherText(code)}" + if (place.isNotEmpty()) " · $place" else ""
                val sub = "Cao $hi° / Thấp $lo° · Độ ẩm $hum%"
                main.post {
                    weatherAt = SystemClock.elapsedRealtime()
                    weatherText?.text = "$head\n$sub"
                    airText?.text = airLine
                }
            } catch (e: Exception) {
                main.post { weatherText?.text = "Không tải được thời tiết. Chạm để thử lại." }
            }
        }
    }

    // ---------------------------------------------------------------- menu

    private fun move(listName: String, key: String, delta: Int) {
        val l = prefs.list(listName)
        val i = l.indexOf(key)
        val j = i + delta
        if (i < 0 || j < 0 || j >= l.size) return
        l.removeAt(i)
        l.add(j, key)
        prefs.setList(listName, l)
    }

    fun showAppMenu(a: AppInfo, anchor: View) {
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        val home = prefs.list("home")
        val dockL = prefs.list("dock")
        val locked = prefs.lockLayout
        val fid = a.folderId

        if (fid != null) {
            m.add(0, 50, 0, "Mở thư mục")
            if (!locked) {
                m.add(0, 51, 1, "Đổi tên thư mục")
                m.add(0, 8, 2, "Dời sang trái")
                m.add(0, 9, 3, "Dời sang phải")
                m.add(0, 52, 4, "Bỏ thư mục (giữ ứng dụng)")
            }
        } else {
            // Lối tắt của ứng dụng (cần COMFY là launcher mặc định)
            val shortcuts = ArrayList<ShortcutInfo>()
            try {
                if (la.hasShortcutHostPermission()) {
                    val q = LauncherApps.ShortcutQuery()
                        .setPackage(a.component.packageName)
                        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                    val list = la.getShortcuts(q, a.user) ?: emptyList()
                    shortcuts.addAll(list.filter { it.isEnabled }.take(4))
                }
            } catch (e: Exception) {}
            shortcuts.forEachIndexed { i, s -> m.add(1, 100 + i, i, "↗  " + (s.shortLabel ?: s.id)) }
            pm.setOnMenuItemClickListener { item -> onMenu(item.itemId, a, shortcuts) }

            if (!locked) {
                if (a.key in home) {
                    m.add(0, 1, 10, "Gỡ khỏi màn hình chính")
                    m.add(0, 8, 11, "Dời sang trái")
                    m.add(0, 9, 12, "Dời sang phải")
                } else {
                    m.add(0, 2, 10, "Thêm vào màn hình chính")
                }
                m.add(0, 12, 13, "Thêm vào thư mục…")
                if (a.key in dockL) {
                    m.add(0, 3, 14, "Gỡ khỏi thanh dock")
                    m.add(0, 10, 15, "Dời trong dock sang trái")
                    m.add(0, 11, 16, "Dời trong dock sang phải")
                } else if (dockL.size < prefs.dockMax) {
                    m.add(0, 4, 14, "Thêm vào thanh dock")
                }
            }
            m.add(0, 13, 19, "Đổi tên")
            m.add(0, 5, 20, "Ẩn ứng dụng")
            m.add(0, 6, 21, "Thông tin ứng dụng")
            m.add(0, 7, 22, "Gỡ cài đặt")
            pm.show()
            return
        }
        pm.setOnMenuItemClickListener { item -> onMenu(item.itemId, a, emptyList()) }
        pm.show()
    }

    private fun onMenu(id: Int, a: AppInfo, shortcuts: List<ShortcutInfo>): Boolean {
        val home = prefs.list("home")
        val dockL = prefs.list("dock")
        val fid = a.folderId
        when {
            id >= 100 -> try {
                la.startShortcut(shortcuts[id - 100], null, null)
                closeDrawer(false)
            } catch (e: Exception) { toast("Không mở được lối tắt") }
            id == 1 -> { home.remove(a.key); prefs.setList("home", home) }
            id == 2 -> {
                val max = prefs.rows * prefs.cols
                if (home.size >= max) toast("Màn hình chính đã đầy ($max ô). Tăng số hàng/cột trong Cài đặt.")
                else { home.add(a.key); prefs.setList("home", home); toast("Đã thêm ${a.label}") }
            }
            id == 3 -> { dockL.remove(a.key); prefs.setList("dock", dockL) }
            id == 4 -> { dockL.add(a.key); prefs.setList("dock", dockL) }
            id == 8 -> move("home", a.key, -1)
            id == 9 -> move("home", a.key, 1)
            id == 10 -> move("dock", a.key, -1)
            id == 11 -> move("dock", a.key, 1)
            id == 12 -> { addToFolder(a); return true }
            id == 13 -> {
                prompt("Đổi tên ứng dụng (để trống = tên gốc)", a.label) { n ->
                    prefs.setCustomName(a.key, n)
                    reload()
                }
                return true
            }
            id == 5 -> {
                prefs.hidden = prefs.hidden + a.key
                toast("Đã ẩn ${a.label}. Bỏ ẩn trong Cài đặt COMFY.")
            }
            id == 6 -> try {
                la.startAppDetailsActivity(a.component, a.user, null, null)
            } catch (e: Exception) {}
            id == 7 -> try {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.component.packageName)))
            } catch (e: Exception) { toast("Không thể gỡ ứng dụng này") }
            id == 50 && fid != null -> { openFolder(fid); return true }
            id == 51 && fid != null -> { renameFolder(fid); return true }
            id == 52 && fid != null -> deleteFolder(fid, true)
        }
        bindApps()
        return true
    }

    private fun showHomeMenu() {
        val items = arrayOf("Đổi hình nền", "Hình nền Bing hôm nay", "Cài đặt COMFY", "Cài đặt điện thoại")
        AlertDialog.Builder(this)
            .setItems(items) { _, w ->
                when (w) {
                    0 -> try {
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền"))
                    } catch (e: Exception) {}
                    1 -> {
                        toast("Đang tải hình nền Bing…")
                        Tools.bingWallpaper(this) { ok -> toast(if (ok) "Đã đổi hình nền" else "Không tải được hình nền") }
                    }
                    2 -> startActivity(Intent(this, SettingsActivity::class.java))
                    3 -> openSystemSettings()
                }
            }
            .show()
    }
}

class AppAdapter(
    private val act: MainActivity,
    private val showLabel: Boolean,
    private val labelColor: Int,
    private val onLong: (AppInfo, View) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    var items: List<AppInfo> = emptyList()
        set(v) {
            field = v
            notifyDataSetChanged()
        }

    /** Chiều cao mỗi ô (màn hình chính chia theo số hàng). 0 = tự động. */
    var cellH: Int = 0
        set(v) {
            if (field != v) { field = v; notifyDataSetChanged() }
        }

    class VH(val box: LinearLayout, val img: ImageView, val txt: TextView) : RecyclerView.ViewHolder(box)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val (box, img, txt) = act.iconCell(showLabel, labelColor)
        return VH(box, img, txt)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val a = items[position]
        val lp = h.box.layoutParams
        lp.height = if (cellH > 0) cellH else ViewGroup.LayoutParams.WRAP_CONTENT
        h.box.layoutParams = lp
        h.img.setImageDrawable(a.icon)
        h.txt.text = a.label
        h.box.contentDescription = a.label
        h.box.setOnClickListener { act.launch(a, h.img) }
        h.box.setOnLongClickListener {
            act.markIconLongPress()
            onLong(a, h.box)
            true
        }
    }

    override fun getItemCount() = items.size
}
