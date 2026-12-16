package com.comfy.launcher

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.view.DragEvent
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
import kotlin.math.ceil
import kotlin.math.hypot

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val ACCENT = 0xFF4F8CFF.toInt()
private const val REQ_LOC = 7
private const val REQ_BIND = 21
private const val REQ_CONFIG = 22
private const val HOST_ID = 0x434F4D

/** Thông tin khi đang kéo. */
class DragInfo(val keys: List<String>, val fromDrawer: Boolean, val sx: Float, val sy: Float, val spanX: Int, val spanY: Int)

/** Một ô icon: khung, ảnh, tên, chấm thông báo. */
class IconCell(val box: LinearLayout, val img: ImageView, val txt: TextView, val dot: View)

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var model: HomeModel
    private val la by lazy { getSystemService(LauncherApps::class.java) }
    private val awm by lazy { AppWidgetManager.getInstance(this) }
    private val host by lazy { AppWidgetHost(applicationContext, HOST_ID) }
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var apps: List<AppInfo> = emptyList()
    private val appMap = HashMap<String, AppInfo>()
    private val folderMap = HashMap<String, AppInfo>()
    private val widgetViews = HashMap<Int, WidgetFrame>()
    private var loadedVer = -1
    private var iconsVer = ""
    private var lastIconLongPress = 0L
    private var weatherAt = 0L
    private var dark = true
    private var fg = Color.WHITE
    private var cardBg = 0
    private var touchOnWidget = false

    private lateinit var root: FrameLayout
    private lateinit var pager: ViewPager2
    private lateinit var pagesAdapter: PagesAdapter
    private var homeStart = 0
    private val pageGrids = ArrayList<CellGrid>()
    private var homeHint: TextView? = null
    private lateinit var dots: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var selectBar: LinearLayout
    private lateinit var selectCount: TextView
    private lateinit var drawer: GestureFrame
    private lateinit var drawerList: RecyclerView
    private lateinit var search: EditText
    private lateinit var webRow: TextView
    private lateinit var sideBar: LinearLayout
    private lateinit var bubble: TextView
    private var letters: List<Pair<String, Int>> = emptyList()
    private var drawerAdapter: AppAdapter? = null
    private var folderDialog: AlertDialog? = null
    private var frequentRow: LinearLayout? = null
    private var todoBox: LinearLayout? = null
    private var weatherText: TextView? = null
    private var airText: TextView? = null
    private val badgeViews = ArrayList<Pair<AppInfo, View>>()

    // chọn nhiều
    private var selecting = false
    private val selected = LinkedHashSet<String>()

    // kéo thả
    private var dragPopup: PopupMenu? = null
    private var dragMoved = false
    private var flipDir = 0
    private val flipRunnable = Runnable { flipPage() }

    // widget đang thêm
    private var pendingWidget = -1
    private var pendingPage = 0

    // tắt màn hình hẹn giờ
    private var screenOffReceiver: BroadcastReceiver? = null
    private val restoreRunnable = Runnable { restoreTimeout() }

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
        model = HomeModel(prefs)
        model.migrate()
        model.fixSize()
        restoreTimeout()
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        buildUi(0)
        try { la.registerCallback(pkgCallback) } catch (e: Exception) {}
        NotifService.onChange = { refreshBadges() }
        reload()
    }

    override fun onStart() {
        super.onStart()
        try { host.startListening() } catch (e: Exception) {}
    }

    override fun onStop() {
        super.onStop()
        try { host.stopListening() } catch (e: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        restoreTimeout()
        if (prefs.ver != loadedVer) {
            model.fixSize()
            buildUi(currentPage())
            if (iconsVer != iconKey()) reload() else bindApps()
        } else refreshBadges()
        if (prefs.feed && SystemClock.elapsedRealtime() - weatherAt > 30 * 60 * 1000L) requestWeather(false)
    }

    override fun onDestroy() {
        restoreTimeout()
        NotifService.onChange = null
        try { la.unregisterCallback(pkgCallback) } catch (e: Exception) {}
        io.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Intent.ACTION_MAIN == intent.action) {
            folderDialog?.dismiss()
            when {
                selecting -> exitSelect()
                drawer.visibility == View.VISIBLE -> closeDrawer()
                else -> pager.setCurrentItem(homeStart, true)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            selecting -> exitSelect()
            drawer.visibility == View.VISIBLE -> closeDrawer()
            pager.currentItem != homeStart -> pager.setCurrentItem(homeStart, true)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC) requestWeather(false)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = pendingWidget
        if (id < 0) return
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrPlace(id) else cancelWidget(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK) placeWidget(id) else cancelWidget(id)
        }
    }

    // ---------------------------------------------------------------- tiện ích

    fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun round(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    fun ripple(): Drawable? {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val d = a.getDrawable(0)
        a.recycle()
        return d
    }

    fun selectedBg(): Drawable = round(0x664F8CFF, 16)

    private fun shadow(t: TextView) = t.setShadowLayer(8f, 0f, 2f, 0x99000000.toInt())

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun iconKey() = "${prefs.shape}_${prefs.iconSize}_${prefs.iconPack}"

    fun markIconLongPress() { lastIconLongPress = SystemClock.uptimeMillis() }

    fun iconCell(showLabel: Boolean, labelColor: Int): IconCell {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(2), dp(4), dp(2), dp(4))
        box.background = ripple()
        val s = dp(prefs.iconSize)
        val wrap = FrameLayout(this)
        val img = ImageView(this)
        wrap.addView(img, FrameLayout.LayoutParams(s, s))
        val dot = View(this)
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFFF4D4F.toInt())
            setStroke(dp(2), Color.WHITE)
        }
        dot.visibility = View.GONE
        wrap.addView(dot, FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP or Gravity.END))
        box.addView(wrap, LinearLayout.LayoutParams(s, s))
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
        return IconCell(box, img, t, dot)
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

    // ---------------------------------------------------------------- chấm thông báo

    fun hasBadge(a: AppInfo): Boolean {
        if (!prefs.dots) return false
        val c = NotifService.counts
        if (c.isEmpty()) return false
        val fid = a.folderId
        if (fid != null) return prefs.list("fa_$fid").any { k -> appMap[k]?.let { (c[it.component.packageName] ?: 0) > 0 } == true }
        return (c[a.component.packageName] ?: 0) > 0
    }

    private fun refreshBadges() {
        for ((a, dot) in badgeViews) dot.visibility = if (hasBadge(a)) View.VISIBLE else View.GONE
        drawerAdapter?.notifyDataSetChanged()
    }

    // ---------------------------------------------------------------- dữ liệu

    private fun currentPage(): Int =
        if (::pager.isInitialized) (pager.currentItem - homeStart).coerceIn(0, model.pageCount() - 1) else 0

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
        for (k in model.allKeys()) {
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
        badgeViews.clear()
        if (appMap.isEmpty()) {
            bindDock(); filterDrawer(); return
        }
        buildFolders()
        for (p in pageGrids.indices) bindPage(p)
        homeHint?.visibility = if (model.load(0).isEmpty()) View.VISIBLE else View.GONE
        bindDock()
        buildDots()
        filterDrawer()
        refreshFrequent()
    }

    private fun bindPage(p: Int) {
        val grid = pageGrids.getOrNull(p) ?: return
        grid.rows = prefs.rows
        grid.cols = prefs.cols
        grid.removeAllViews()
        for (cell in model.load(p)) {
            val v = viewFor(cell) ?: continue
            (v.parent as? ViewGroup)?.removeView(v)
            grid.addView(v, CellGrid.LP(cell.r, cell.c, cell.sx, cell.sy))
        }
        grid.requestLayout()
    }

    private fun viewFor(cell: Cell): View? {
        val key = cell.key
        if (key.startsWith("w:")) {
            val id = key.removePrefix("w:").toIntOrNull() ?: return null
            return widgetView(id, key)
        }
        val a = item(key) ?: return null
        val ic = iconCell(prefs.labels, Color.WHITE)
        ic.img.setImageDrawable(a.icon)
        ic.txt.text = a.label
        ic.box.contentDescription = a.label
        if (isSelected(a.key)) ic.box.background = selectedBg()
        ic.dot.visibility = if (hasBadge(a)) View.VISIBLE else View.GONE
        badgeViews.add(a to ic.dot)
        ic.box.setOnClickListener { onIconClick(a, ic.img, true) }
        ic.box.setOnLongClickListener {
            markIconLongPress()
            if (selecting) {
                selected.add(a.key)
                ic.box.background = selectedBg()
                updateSelectCount()
                startDrag(listOf(a.key), ic.box, false)
            } else {
                if (!prefs.lockLayout) startDrag(listOf(a.key), ic.box, false)
                showAppMenu(a, ic.box)
            }
            true
        }
        return ic.box
    }

    private fun widgetView(id: Int, key: String): View? {
        widgetViews[id]?.let { return it }
        val info = try { awm.getAppWidgetInfo(id) } catch (e: Exception) { null } ?: return null
        val hv = try { host.createView(applicationContext, id, info) } catch (e: Exception) { null } ?: return null
        val f = WidgetFrame(this, hv)
        f.onDown = { touchOnWidget = true }
        f.onLong = {
            markIconLongPress()
            if (!prefs.lockLayout) startDrag(listOf(key), f, false)
            showWidgetMenu(id, key, f)
        }
        widgetViews[id] = f
        return f
    }

    private fun bindDock() {
        dock.removeAllViews()
        val items = prefs.list("dock").mapNotNull { appMap[it] }.take(prefs.dockMax)
        for (a in items) {
            val ic = iconCell(false, Color.WHITE)
            ic.img.setImageDrawable(a.icon)
            ic.box.contentDescription = a.label
            ic.dot.visibility = if (hasBadge(a)) View.VISIBLE else View.GONE
            badgeViews.add(a to ic.dot)
            ic.box.setOnClickListener { launch(a, ic.img) }
            ic.box.setOnLongClickListener { markIconLongPress(); showAppMenu(a, ic.box); true }
            dock.addView(ic.box, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        for (i in items.size until prefs.dockMax) dock.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        dock.visibility = if (selecting) View.GONE else if (items.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun buildDots() {
        if (!::dots.isInitialized) return
        dots.removeAllViews()
        val n = model.pageCount()
        dots.visibility = if (n > 1) View.VISIBLE else View.INVISIBLE
        val curp = pager.currentItem - homeStart
        for (i in 0 until n) {
            val d = View(this)
            d.background = round(if (i == curp) Color.WHITE else 0x66FFFFFF, 4)
            dots.addView(d, LinearLayout.LayoutParams(dp(if (i == curp) 16 else 7), dp(7)).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            })
        }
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

    fun isSelected(key: String) = selecting && key in selected

    fun onIconClick(a: AppInfo, img: View, selectable: Boolean) {
        if (selecting && selectable) {
            if (!selected.remove(a.key)) selected.add(a.key)
            bindApps()
            updateSelectCount()
            return
        }
        launch(a, img)
    }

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

    // ---------------------------------------------------------------- tắt màn hình

    private fun lockScreen() {
        if (prefs.lockMethod == 1) lockByAdmin() else lockByTimeout()
    }

    /** Tạm hạ thời gian chờ tắt màn hình để máy TỰ tắt — giữ vân tay và app ngân hàng. */
    private fun lockByTimeout() {
        if (!Settings.System.canWrite(this)) {
            AlertDialog.Builder(this)
                .setTitle("Chạm 2 lần để tắt màn hình")
                .setMessage("Cần cho COMFY quyền \"Sửa đổi cài đặt hệ thống\" một lần. Quyền này chỉ để tạm đổi thời gian tự tắt màn hình — không phải Trợ năng hay Quản trị, nên vân tay và app ngân hàng vẫn dùng bình thường.")
                .setPositiveButton("Cấp quyền") { _, _ ->
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) { toast("Máy không hỗ trợ") }
                }
                .setNegativeButton("Để sau", null)
                .show()
            return
        }
        val cr = contentResolver
        try {
            if (!prefs.sp.contains("savedTimeout")) {
                val c = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30000)
                prefs.sp.edit().putInt("savedTimeout", if (c < 5000) 30000 else c).commit()
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 1000)
        } catch (e: Exception) {
            restoreTimeout()
            toast("Không tắt được màn hình")
            return
        }
        if (screenOffReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) { restoreTimeout() }
            }
            try {
                registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF))
                screenOffReceiver = r
            } catch (e: Exception) {}
        }
        main.removeCallbacks(restoreRunnable)
        main.postDelayed(restoreRunnable, 20000)
    }

    private fun restoreTimeout() {
        main.removeCallbacks(restoreRunnable)
        screenOffReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) {} }
        screenOffReceiver = null
        val saved = prefs.sp.getInt("savedTimeout", -1)
        if (saved <= 0) return
        try {
            if (Settings.System.canWrite(this)) {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, saved)
            }
        } catch (e: Exception) {}
        prefs.sp.edit().remove("savedTimeout").apply()
    }

    private fun lockByAdmin() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(this, LockAdmin::class.java)
        if (dpm.isAdminActive(admin)) {
            try { dpm.lockNow() } catch (e: Exception) { toast("Không khóa được màn hình") }
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Tắt ngay bằng Quản trị thiết bị")
            .setMessage("Cách này tắt màn hình ngay nhưng lần mở khóa kế tiếp có thể phải nhập mã PIN thay vì vân tay. Muốn giữ vân tay, hãy chọn \"Hẹn giờ tắt màn hình\" trong Cài đặt COMFY → Cử chỉ.")
            .setPositiveButton("Vẫn bật") { _, _ ->
                try {
                    startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "COMFY chỉ dùng quyền này để tắt màn hình khi bạn chạm 2 lần."))
                } catch (e: Exception) { toast("Máy không hỗ trợ") }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ---------------------------------------------------------------- giao diện

    private fun buildUi(startPage: Int) {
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

        val mainCol = LinearLayout(this)
        mainCol.orientation = LinearLayout.VERTICAL

        pageGrids.clear()
        homeHint = null
        val pages = ArrayList<View>()
        if (prefs.feed) pages.add(buildFeed()) else { frequentRow = null; todoBox = null; weatherText = null; airText = null }
        homeStart = pages.size
        for (i in 0 until model.pageCount()) pages.add(buildHomePage(i))

        pager = ViewPager2(this)
        pagesAdapter = PagesAdapter(pages)
        pager.adapter = pagesAdapter
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                buildDots()
                if (position < homeStart) refreshFrequent()
            }
        })
        mainCol.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))

        dots = LinearLayout(this)
        dots.orientation = LinearLayout.HORIZONTAL
        dots.gravity = Gravity.CENTER
        mainCol.addView(dots, LinearLayout.LayoutParams(MATCH, dp(18)))

        val bottom = FrameLayout(this)
        dock = LinearLayout(this)
        dock.orientation = LinearLayout.HORIZONTAL
        dock.gravity = Gravity.CENTER_VERTICAL
        if (prefs.dockBg) dock.background = round(0x40FFFFFF, 28)
        dock.setPadding(dp(6), dp(2), dp(6), dp(2))
        bottom.addView(dock, FrameLayout.LayoutParams(MATCH, WRAP))
        selectBar = buildSelectBar()
        bottom.addView(selectBar, FrameLayout.LayoutParams(MATCH, WRAP))
        mainCol.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(6)
        })
        root.addView(mainCol, FrameLayout.LayoutParams(MATCH, MATCH))

        drawer = buildDrawer()
        drawer.visibility = View.GONE
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))

        root.setOnDragListener { _, e -> onDrag(e) }
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val top = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bot = ins.systemWindowInsetBottom
            mainCol.setPadding(0, top, 0, bot)
            drawer.setPadding(0, top, 0, bot)
            ins
        }
        setContentView(root)
        root.requestApplyInsets()
        pager.setCurrentItem(homeStart + startPage.coerceIn(0, model.pageCount() - 1), false)
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
    }

    private fun gesture(code: Int): (() -> Unit)? = if (code == 0) null else ({ doAction(code) })

    private fun buildHomePage(index: Int): View {
        val g = GestureFrame(this)
        g.swipeUpAction = gesture(prefs.gUp)
        g.swipeDownAction = gesture(prefs.gDown)
        g.doubleTapAction = gesture(prefs.gDouble)
        g.downAction = { touchOnWidget = false }
        g.interceptUp = { !touchOnWidget }
        g.interceptDown = { !touchOnWidget }
        g.doubleTapAllowed = { !touchOnWidget }
        g.longPressAction = {
            main.postDelayed({
                if (!touchOnWidget && SystemClock.uptimeMillis() - lastIconLongPress > 700) showHomeMenu()
            }, 120)
        }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(8), dp(12), dp(8), 0)

        if (index == 0 && prefs.showClock) {
            val clock = TextClock(this)
            clock.format24Hour = "HH:mm"
            clock.format12Hour = "h:mm"
            clock.textSize = 56f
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

        if (index == 0 && prefs.showSearch) {
            val bar = TextView(this)
            bar.text = "🔍   Tìm ứng dụng"
            bar.textSize = 15f
            bar.setTextColor(0xFF5F6368.toInt())
            bar.background = round(0xF2FFFFFF.toInt(), 24)
            bar.setPadding(dp(18), dp(12), dp(18), dp(12))
            bar.setOnClickListener { openDrawer(true) }
            col.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(14); leftMargin = dp(8); rightMargin = dp(8)
            })
        }

        val gridBox = FrameLayout(this)
        val grid = CellGrid(this, prefs.rows, prefs.cols)
        gridBox.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        if (index == 0) {
            val hint = TextView(this)
            hint.text = "Vuốt lên để mở danh sách ứng dụng.\nNhấn giữ một ứng dụng rồi kéo vào ô bất kỳ."
            hint.setTextColor(Color.WHITE)
            hint.gravity = Gravity.CENTER
            hint.textSize = 14f
            shadow(hint)
            gridBox.addView(hint, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            homeHint = hint
        }
        col.addView(gridBox, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(10) })
        pageGrids.add(grid)

        g.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        return g
    }

    private fun addPageView(): Int {
        val n = model.addPage()
        if (n < 0) { toast("Tối đa ${HomeModel.MAX_PAGES} trang"); return -1 }
        pagesAdapter.add(buildHomePage(n))
        buildDots()
        return n
    }

    /** Thêm view cho các trang mới mà mô hình vừa tạo (ví dụ khi đặt app vào trang mới). */
    private fun syncPages() {
        while (model.pageCount() > pageGrids.size) pagesAdapter.add(buildHomePage(pageGrids.size))
    }

    private fun barButton(text: String, click: () -> Unit): TextView {
        val b = TextView(this)
        b.text = text
        b.textSize = 13f
        b.gravity = Gravity.CENTER
        b.setTextColor(Color.WHITE)
        b.background = round(0x33FFFFFF, 16)
        b.setPadding(dp(6), dp(10), dp(6), dp(10))
        b.setOnClickListener { click() }
        return b
    }

    private fun buildSelectBar(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.VERTICAL
        bar.background = round(0xE61C1D22.toInt(), 22)
        bar.setPadding(dp(10), dp(8), dp(10), dp(10))
        selectCount = TextView(this)
        selectCount.setTextColor(Color.WHITE)
        selectCount.textSize = 13f
        selectCount.gravity = Gravity.CENTER
        bar.addView(selectCount, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(6) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val lp = { LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) } }
        row.addView(barButton("📄 Chuyển trang") { moveSelectedDialog() }, lp())
        row.addView(barButton("📁 Gom thư mục") { folderSelectedDialog() }, lp())
        row.addView(barButton("✖ Gỡ") {
            model.removeEverywhere(selected.toList()); exitSelect()
        }, lp())
        row.addView(barButton("✓ Xong") { exitSelect() }, lp())
        bar.addView(row)
        bar.visibility = View.GONE
        return bar
    }

    private fun enterSelect(first: String?) {
        if (prefs.lockLayout) { toast("Bố cục đang khóa. Mở khóa trong Cài đặt COMFY."); return }
        selecting = true
        selected.clear()
        if (first != null) selected.add(first)
        selectBar.visibility = View.VISIBLE
        dock.visibility = View.GONE
        bindApps()
        updateSelectCount()
    }

    private fun exitSelect() {
        selecting = false
        selected.clear()
        selectBar.visibility = View.GONE
        bindApps()
    }

    private fun updateSelectCount() {
        selectCount.text = "Đã chọn ${selected.size} • chạm icon để chọn, nhấn giữ để kéo cả nhóm"
    }

    private fun moveSelectedDialog() {
        if (selected.isEmpty()) { toast("Chưa chọn mục nào"); return }
        val n = model.pageCount()
        val names = (1..n).map { "Trang $it" } + "➕  Trang mới"
        AlertDialog.Builder(this)
            .setTitle("Chuyển ${selected.size} mục sang")
            .setItems(names.toTypedArray()) { _, w ->
                val target = if (w < n) w else addPageView()
                if (target < 0) return@setItems
                if (placeGroup(selected.toList(), target, 0, 0)) {
                    exitSelect()
                    pager.setCurrentItem(homeStart + target, true)
                }
            }
            .show()
    }

    private fun folderSelectedDialog() {
        val appKeys = selected.filter { !it.startsWith("f:") && !it.startsWith("w:") }
        if (appKeys.isEmpty()) { toast("Hãy chọn ít nhất 1 ứng dụng"); return }
        chooseFolder("Gom ${appKeys.size} ứng dụng vào") { id ->
            if (id == null) createFolder(appKeys, appKeys.firstOrNull { model.findPage(it) >= 0 })
            else addKeysToFolder(id, appKeys)
            exitSelect()
        }
    }

    /** Đặt nhóm mục 1×1 vào trang [page], bắt đầu từ ô (r, c), các mục sau vào ô trống kế tiếp. */
    private fun placeGroup(keys: List<String>, page: Int, r: Int, c: Int): Boolean {
        val except = keys.toSet()
        val l = model.load(page).filter { it.key !in except }.toMutableList()
        val placed = ArrayList<Cell>()
        var start = r * prefs.cols + c
        for (k in keys) {
            val pos = model.firstFree(l + placed, 1, 1, emptySet(), start)
            if (pos == null) {
                toast("Trang ${page + 1} không đủ ô trống. Tăng hàng/cột hoặc chọn trang khác.")
                return false
            }
            placed.add(Cell(pos.first, pos.second, 1, 1, k))
            start = pos.first * prefs.cols + pos.second + 1
        }
        model.removeEverywhere(keys)
        val fresh = model.load(page)
        fresh.addAll(placed)
        model.save(page, fresh)
        bindApps()
        return true
    }

    // ---------------------------------------------------------------- ngăn ứng dụng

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

        val tip = TextView(this)
        tip.text = "Nhấn giữ rồi kéo app ra màn hình chính"
        tip.textSize = 12f
        tip.setTextColor(if (dark) 0x80FFFFFF.toInt() else 0x80000000.toInt())
        tip.setPadding(dp(30), dp(6), 0, 0)
        col.addView(tip)

        webRow = TextView(this)
        webRow.textSize = 15f
        webRow.setTextColor(ACCENT)
        webRow.setPadding(dp(12), dp(16), dp(12), dp(16))
        webRow.visibility = View.GONE
        webRow.setOnClickListener { webSearch() }
        col.addView(webRow, LinearLayout.LayoutParams(MATCH, WRAP))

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
        val da = AppAdapter(this, prefs.drawerLabels, fg, false) { a, v ->
            if (!prefs.lockLayout) startDrag(listOf(a.key), v, true)
            showAppMenu(a, v)
        }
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
        if (selecting) exitSelect()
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

    // ---------------------------------------------------------------- kéo thả theo ô

    private fun startDrag(keys0: List<String>, v: View, fromDrawer: Boolean) {
        val first = keys0.first()
        val keys = if (!fromDrawer && selecting && first in selected) selected.toList() else keys0
        var spanX = 1
        var spanY = 1
        if (keys.size == 1 && !fromDrawer) model.findCell(first)?.second?.let { spanX = it.sx; spanY = it.sy }
        val vl = IntArray(2)
        v.getLocationOnScreen(vl)
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        val info = DragInfo(keys, fromDrawer,
            (vl[0] - rl[0] + v.width / 2).toFloat(), (vl[1] - rl[1] + v.height / 2).toFloat(), spanX, spanY)
        dragMoved = false
        try {
            v.startDragAndDrop(ClipData.newPlainText("comfy", first), View.DragShadowBuilder(v), info, 0)
        } catch (e: Exception) {}
    }

    private fun onDrag(e: DragEvent): Boolean {
        val info = e.localState as? DragInfo ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return true
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (!dragMoved && hypot(e.x - info.sx, e.y - info.sy) > dp(30)) {
                    dragMoved = true
                    dragPopup?.dismiss()
                    dragPopup = null
                    if (info.fromDrawer) closeDrawer(false)
                    if (pager.currentItem < homeStart) pager.setCurrentItem(homeStart, true)
                }
                if (dragMoved) {
                    edgeCheck(e.x)
                    hover(info, e.x, e.y)
                }
            }
            DragEvent.ACTION_DROP -> if (dragMoved) drop(info, e.x, e.y)
            DragEvent.ACTION_DRAG_ENDED -> {
                main.removeCallbacks(flipRunnable)
                flipDir = 0
                pageGrids.forEach { it.highlight = null }
                if (dragMoved) {
                    dragMoved = false
                    if (selecting) exitSelect() else bindApps()
                }
            }
        }
        return true
    }

    private fun edgeCheck(x: Float) {
        val edge = dp(28)
        val dir = when {
            x < edge -> -1
            x > root.width - edge -> 1
            else -> 0
        }
        if (dir != flipDir) {
            flipDir = dir
            main.removeCallbacks(flipRunnable)
            if (dir != 0) main.postDelayed(flipRunnable, 550)
        }
    }

    /** Giữ ở mép màn hình để sang trang khác; mép phải của trang cuối tạo trang mới. */
    private fun flipPage() {
        if (flipDir == 0) return
        val c = pager.currentItem - homeStart
        if (c < 0) return
        var target = c + flipDir
        if (target < 0) return
        if (target >= model.pageCount()) {
            target = addPageView()
            if (target < 0) return
        }
        pager.setCurrentItem(homeStart + target, true)
        main.postDelayed(flipRunnable, 1000)
    }

    private fun currentGrid(): CellGrid? {
        val p = pager.currentItem - homeStart
        return if (p < 0) null else pageGrids.getOrNull(p)
    }

    private fun toGrid(g: View, x: Float, y: Float): Pair<Float, Float> {
        val gl = IntArray(2)
        g.getLocationOnScreen(gl)
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        return Pair(x + rl[0] - gl[0], y + rl[1] - gl[1])
    }

    /** Ô đích (đã căn để widget lớn không tràn ra ngoài lưới). */
    private fun targetCell(g: CellGrid, info: DragInfo, x: Float, y: Float): Pair<Int, Int> {
        val (gx, gy) = toGrid(g, x, y)
        val (r, c) = g.cellAt(gx, gy)
        return r.coerceAtMost(prefs.rows - info.spanY).coerceAtLeast(0) to
            c.coerceAtMost(prefs.cols - info.spanX).coerceAtLeast(0)
    }

    private fun hover(info: DragInfo, x: Float, y: Float) {
        val g = currentGrid()
        pageGrids.forEach { if (it !== g) it.highlight = null }
        if (g == null) return
        val (r, c) = targetCell(g, info, x, y)
        val page = pager.currentItem - homeStart
        val l = model.load(page)
        val except = info.keys.toSet()
        val occ = model.occupant(l, r, c, except)
        g.highlightColor = when {
            info.spanX == 1 && info.spanY == 1 && occ != null && !occ.key.startsWith("w:") -> 0x664CAF50
            model.fits(l, r, c, info.spanX, info.spanY, except) -> 0x554F8CFF
            info.keys.size > 1 -> 0x554F8CFF
            else -> 0x55FF4D4F
        }
        g.highlight = Rect(c, r, c + info.spanX, r + info.spanY)
    }

    private fun drop(info: DragInfo, x: Float, y: Float) {
        val page = pager.currentItem - homeStart
        if (page < 0) return
        val g = pageGrids.getOrNull(page) ?: return
        val (r, c) = targetCell(g, info, x, y)
        val keys = info.keys
        val except = keys.toSet()
        val l = model.load(page)
        val occ = model.occupant(l, r, c, except)
        val appKeys = keys.filter { !it.startsWith("f:") && !it.startsWith("w:") }

        // Thả chồng lên một icon → gom thành thư mục
        if (occ != null && !occ.key.startsWith("w:") && info.spanX == 1 && info.spanY == 1) {
            if (appKeys.isEmpty()) { toast("Không thể bỏ thư mục vào thư mục"); return }
            if (occ.key.startsWith("f:")) {
                val id = occ.key.removePrefix("f:")
                addKeysToFolder(id, appKeys)
                toast("Đã thêm vào thư mục ${prefs.folderName(id)}")
            } else {
                createFolder(listOf(occ.key) + appKeys, occ.key)
            }
            return
        }

        if (keys.size > 1) { placeGroup(keys, page, r, c); return }

        val key = keys.first()
        if (!model.fits(l, r, c, info.spanX, info.spanY, except)) {
            toast("Ô này đã có mục khác")
            return
        }
        model.removeEverywhere(keys)
        val fresh = model.load(page)
        fresh.add(Cell(r, c, info.spanX, info.spanY, key))
        model.save(page, fresh)
        bindApps()
    }

    // ---------------------------------------------------------------- widget

    private fun pickWidget(page: Int) {
        val pm = packageManager
        val list: List<AppWidgetProviderInfo> = try { awm.installedProviders } catch (e: Exception) { emptyList() }
        if (list.isEmpty()) { toast("Không tìm thấy widget nào"); return }
        val labelled = list.map { info ->
            val app = try { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }
                catch (e: Exception) { info.provider.packageName }
            val span = spanFor(info)
            Triple(info, "$app — ${info.loadLabel(pm)}  (${span.first}×${span.second})", app.lowercase())
        }.sortedBy { it.third + "\u0000" + it.second }
        AlertDialog.Builder(this)
            .setTitle("Thêm widget")
            .setItems(labelled.map { it.second }.toTypedArray()) { _, w -> bindWidget(labelled[w].first, page) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun spanFor(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val g = pageGrids.firstOrNull()
        val cw = if (g != null && g.width > 0) g.cellW() else resources.displayMetrics.widthPixels / prefs.cols.toFloat()
        val ch = if (g != null && g.height > 0) g.cellH() else cw
        val sx = if (android.os.Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0) info.targetCellWidth
            else ceil(info.minWidth / cw).toInt()
        val sy = if (android.os.Build.VERSION.SDK_INT >= 31 && info.targetCellHeight > 0) info.targetCellHeight
            else ceil(info.minHeight / ch).toInt()
        return sx.coerceIn(1, prefs.cols) to sy.coerceIn(1, prefs.rows)
    }

    private fun bindWidget(info: AppWidgetProviderInfo, page: Int) {
        val id = try { host.allocateAppWidgetId() } catch (e: Exception) { toast("Không thêm được widget"); return }
        pendingWidget = id
        pendingPage = page
        val ok = try { awm.bindAppWidgetIdIfAllowed(id, info.provider) } catch (e: Exception) { false }
        if (ok) configureOrPlace(id)
        else {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider), REQ_BIND)
            } catch (e: Exception) { cancelWidget(id) }
        }
    }

    private fun configureOrPlace(id: Int) {
        val info = try { awm.getAppWidgetInfo(id) } catch (e: Exception) { null }
        if (info?.configure != null) {
            try {
                host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null)
                return
            } catch (e: Exception) {}
        }
        placeWidget(id)
    }

    private fun placeWidget(id: Int) {
        pendingWidget = -1
        val info = try { awm.getAppWidgetInfo(id) } catch (e: Exception) { null }
        if (info == null) { cancelWidget(id); return }
        val span = spanFor(info)
        val p = model.place("w:$id", span.first, span.second, pendingPage)
        if (p < 0) { toast("Không còn chỗ trống cho widget"); cancelWidget(id); return }
        syncPages()
        bindApps()
        pager.setCurrentItem(homeStart + p, true)
    }

    private fun cancelWidget(id: Int) {
        pendingWidget = -1
        try { host.deleteAppWidgetId(id) } catch (e: Exception) {}
    }

    private fun removeWidget(id: Int, key: String) {
        model.removeEverywhere(listOf(key))
        widgetViews.remove(id)
        try { host.deleteAppWidgetId(id) } catch (e: Exception) {}
        bindApps()
    }

    private fun showWidgetMenu(id: Int, key: String, anchor: View) {
        val pm = PopupMenu(this, anchor)
        dragPopup = pm
        pm.setOnDismissListener { if (dragPopup === pm) dragPopup = null }
        if (!prefs.lockLayout) pm.menu.add(0, 1, 0, "Đổi kích thước")
        pm.menu.add(0, 2, 1, "Xóa widget")
        pm.setOnMenuItemClickListener { mi ->
            when (mi.itemId) {
                1 -> resizeWidget(key)
                2 -> removeWidget(id, key)
            }
            true
        }
        pm.show()
    }

    private fun resizeWidget(key: String) {
        val found = model.findCell(key) ?: return
        val page = found.first
        val cell = found.second
        val widths = (1..prefs.cols).map { "Rộng $it ô" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Chiều rộng").setItems(widths) { _, wi ->
            val heights = (1..prefs.rows).map { "Cao $it ô" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Chiều cao").setItems(heights) { _, hi ->
                val nx = wi + 1
                val ny = hi + 1
                val l = model.load(page)
                val r = cell.r.coerceAtMost(prefs.rows - ny)
                val c = cell.c.coerceAtMost(prefs.cols - nx)
                if (!model.fits(l, r, c, nx, ny, setOf(key))) {
                    toast("Không đủ chỗ — dời bớt icon xung quanh trước")
                } else {
                    val me = l.firstOrNull { it.key == key }
                    if (me != null) {
                        me.r = r; me.c = c; me.sx = nx; me.sy = ny
                        model.save(page, l)
                        bindApps()
                    }
                }
            }.show()
        }.show()
    }

    // ---------------------------------------------------------------- thư mục

    private fun newFolderId() = SystemClock.elapsedRealtime().toString(36) + (0..999).random()

    private fun allFolders(): List<String> = model.allKeys().filter { it.startsWith("f:") }

    private fun chooseFolder(title: String, done: (String?) -> Unit) {
        val folders = allFolders()
        val names = folders.map { prefs.folderName(it.removePrefix("f:")) } + "➕  Thư mục mới"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(names.toTypedArray()) { _, w ->
                done(if (w < folders.size) folders[w].removePrefix("f:") else null)
            }
            .show()
    }

    private fun addKeysToFolder(id: String, keys: List<String>) {
        val l = prefs.list("fa_$id")
        for (k in keys) if (k !in l) l.add(k)
        prefs.setList("fa_$id", l)
        model.removeEverywhere(keys)
        bindApps()
    }

    /** Tạo thư mục chứa [members], đặt đúng vào ô của [atKey] nếu có, không thì vào ô trống. */
    private fun createFolder(members: List<String>, atKey: String?, name: String = "Thư mục") {
        val id = newFolderId()
        prefs.setFolderName(id, name)
        prefs.setList("fa_$id", members.distinct())
        val found = if (atKey != null) model.findCell(atKey) else null
        if (found != null) {
            val p = found.first
            val l = model.load(p)
            l.firstOrNull { it.key == atKey }?.key = "f:$id"
            model.save(p, l)
            model.removeEverywhere(members.filter { it != atKey })
        } else {
            model.removeEverywhere(members)
            model.place("f:$id", 1, 1, currentPage())
            syncPages()
        }
        bindApps()
        toast("Đã tạo thư mục — nhấn giữ thư mục để đổi tên")
    }

    private fun addToFolder(a: AppInfo) {
        chooseFolder("Thêm ${a.label} vào thư mục") { id ->
            if (id == null) {
                prompt("Tên thư mục", "Thư mục") { n ->
                    createFolder(listOf(a.key), if (model.findPage(a.key) >= 0) a.key else null, n.ifBlank { "Thư mục" })
                }
            } else addKeysToFolder(id, listOf(a.key))
        }
    }

    private fun openFolder(id: String) {
        val keys = prefs.list("fa_$id")
        val items = keys.mapNotNull { appMap[it] }
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, 4)
        rv.setPadding(dp(8), dp(8), dp(8), dp(8))
        val ad = AppAdapter(this, true, Color.WHITE, false) { a, v ->
            val pm = PopupMenu(this, v)
            pm.menu.add(0, 1, 0, "Đưa ra màn hình chính")
            pm.menu.add(0, 3, 1, "Bỏ khỏi thư mục")
            pm.menu.add(0, 2, 2, "Thông tin ứng dụng")
            pm.setOnMenuItemClickListener { mi ->
                when (mi.itemId) {
                    1, 3 -> {
                        val l = prefs.list("fa_$id")
                        l.remove(a.key)
                        prefs.setList("fa_$id", l)
                        if (mi.itemId == 1) {
                            val p = model.findPage("f:$id").coerceAtLeast(0)
                            if (model.place(a.key, 1, 1, p) < 0) toast("Không còn chỗ trống")
                            syncPages()
                        }
                        folderDialog?.dismiss()
                        if (l.isEmpty()) deleteFolder(id, false)
                        bindApps()
                    }
                    2 -> try { la.startAppDetailsActivity(a.component, a.user, null, null) } catch (e: Exception) {}
                }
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
            .setNegativeButton("Thêm app") { _, _ -> addAppsToFolderDialog(id) }
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun addAppsToFolderDialog(id: String) {
        val current = prefs.list("fa_$id").toMutableSet()
        val list = apps.filter { it.key !in prefs.hidden }
        val labels = list.map { it.label }.toTypedArray()
        val checked = list.map { it.key in current }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn ứng dụng cho \"${prefs.folderName(id)}\"")
            .setMultiChoiceItems(labels, checked) { _, i, c ->
                if (c) current.add(list[i].key) else current.remove(list[i].key)
            }
            .setPositiveButton("Lưu") { _, _ ->
                val keep = prefs.list("fa_$id").filter { it in current }.toMutableList()
                for (a in list) if (a.key in current && a.key !in keep) keep.add(a.key)
                prefs.setList("fa_$id", keep)
                model.removeEverywhere(keep)
                if (keep.isEmpty()) deleteFolder(id, false)
                bindApps()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun renameFolder(id: String) {
        prompt("Đổi tên thư mục", prefs.folderName(id)) { n ->
            prefs.setFolderName(id, n.ifBlank { "Thư mục" })
            bindApps()
        }
    }

    /** Xóa thư mục; nếu giữ app thì app đầu ở đúng ô thư mục, các app còn lại vào ô trống. */
    private fun deleteFolder(id: String, keepApps: Boolean) {
        val key = "f:$id"
        val found = model.findCell(key)
        val members = prefs.list("fa_$id")
        if (found != null) {
            val p = found.first
            val cell = found.second
            val l = model.load(p)
            l.removeAll { it.key == key }
            if (keepApps && members.isNotEmpty()) l.add(Cell(cell.r, cell.c, 1, 1, members[0]))
            model.save(p, l)
            if (keepApps) for (k in members.drop(1)) model.place(k, 1, 1, p)
        }
        prefs.sp.edit().remove("fa_$id").remove("fn_$id").apply()
        syncPages()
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

        val tip = hintText("Mẹo: nhấn giữ icon rồi kéo vào ô bất kỳ • thả chồng lên icon khác để tạo thư mục • giữ ở mép màn hình để sang trang")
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
        val n = prefs.cols.coerceAtMost(6)
        val top = apps.filter { prefs.count(it.key) > 0 && it.key !in hidden }
            .sortedByDescending { prefs.count(it.key) }
            .take(n)
        if (top.isEmpty()) {
            row.addView(hintText("Ứng dụng bạn mở nhiều sẽ hiện ở đây."))
            return
        }
        for (a in top) {
            val ic = iconCell(true, fg)
            ic.img.setImageDrawable(a.icon)
            ic.txt.text = a.label
            ic.box.setOnClickListener { launch(a, ic.img) }
            row.addView(ic.box, LinearLayout.LayoutParams(0, WRAP, 1f))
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
                val curj = w.getJSONObject("current")
                val daily = w.getJSONObject("daily")
                val t = Math.round(curj.getDouble("temperature_2m"))
                val hum = Math.round(curj.optDouble("relative_humidity_2m", 0.0))
                val code = curj.optInt("weather_code", -1)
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

    private fun moveInDock(key: String, delta: Int) {
        val l = prefs.list("dock")
        val i = l.indexOf(key)
        val j = i + delta
        if (i < 0 || j < 0 || j >= l.size) return
        l.removeAt(i)
        l.add(j, key)
        prefs.setList("dock", l)
    }

    fun showAppMenu(a: AppInfo, anchor: View) {
        val pm = PopupMenu(this, anchor)
        dragPopup = pm
        pm.setOnDismissListener { if (dragPopup === pm) dragPopup = null }
        val m = pm.menu
        val dockL = prefs.list("dock")
        val locked = prefs.lockLayout
        val fid = a.folderId
        val onHome = model.findPage(a.key) >= 0

        if (fid != null) {
            m.add(0, 50, 0, "Mở thư mục")
            if (!locked) {
                m.add(0, 53, 1, "Thêm app vào thư mục…")
                m.add(0, 51, 2, "Đổi tên thư mục")
                m.add(0, 14, 3, "Chọn nhiều")
                m.add(0, 52, 4, "Bỏ thư mục (giữ ứng dụng)")
            }
            pm.setOnMenuItemClickListener { item -> onMenu(item.itemId, a, emptyList()) }
            pm.show()
            return
        }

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

        if (!locked) {
            if (onHome) {
                m.add(0, 14, 10, "Chọn nhiều")
                m.add(0, 1, 11, "Gỡ khỏi màn hình chính")
            } else {
                m.add(0, 2, 10, "Thêm vào màn hình chính")
            }
            m.add(0, 12, 14, "Thêm vào thư mục…")
            if (a.key in dockL) {
                m.add(0, 3, 15, "Gỡ khỏi thanh dock")
                m.add(0, 10, 16, "Dời trong dock sang trái")
                m.add(0, 11, 17, "Dời trong dock sang phải")
            } else if (dockL.size < prefs.dockMax) {
                m.add(0, 4, 15, "Thêm vào thanh dock")
            }
        }
        m.add(0, 13, 19, "Đổi tên")
        m.add(0, 5, 20, "Ẩn ứng dụng")
        m.add(0, 6, 21, "Thông tin ứng dụng")
        m.add(0, 7, 22, "Gỡ cài đặt")
        pm.setOnMenuItemClickListener { item -> onMenu(item.itemId, a, shortcuts) }
        pm.show()
    }

    private fun onMenu(id: Int, a: AppInfo, shortcuts: List<ShortcutInfo>): Boolean {
        val dockL = prefs.list("dock")
        val fid = a.folderId
        when {
            id >= 100 -> try {
                la.startShortcut(shortcuts[id - 100], null, null)
                closeDrawer(false)
            } catch (e: Exception) { toast("Không mở được lối tắt") }
            id == 1 -> model.removeEverywhere(listOf(a.key))
            id == 2 -> {
                val p = model.place(a.key, 1, 1, currentPage())
                if (p < 0) toast("Không còn chỗ trống")
                else {
                    syncPages()
                    toast("Đã thêm ${a.label} vào trang ${p + 1}")
                }
            }
            id == 3 -> { dockL.remove(a.key); prefs.setList("dock", dockL) }
            id == 4 -> { dockL.add(a.key); prefs.setList("dock", dockL) }
            id == 10 -> moveInDock(a.key, -1)
            id == 11 -> moveInDock(a.key, 1)
            id == 12 -> { addToFolder(a); return true }
            id == 14 -> { if (drawer.visibility == View.VISIBLE) closeDrawer(false); enterSelect(a.key); return true }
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
            id == 53 && fid != null -> { addAppsToFolderDialog(fid); return true }
            id == 52 && fid != null -> deleteFolder(fid, true)
        }
        bindApps()
        return true
    }

    private fun showHomeMenu() {
        val page = currentPage()
        val items = arrayOf(
            "🧩  Thêm widget",
            "☑️  Chọn nhiều ứng dụng",
            "📁  Tạo thư mục mới",
            "➕  Thêm trang mới",
            "🗑  Xóa trang này (trang ${page + 1})",
            "🖼  Đổi hình nền",
            "🌄  Hình nền Bing hôm nay",
            "⚙️  Cài đặt COMFY",
            "📱  Cài đặt điện thoại"
        )
        AlertDialog.Builder(this)
            .setItems(items) { _, w ->
                when (w) {
                    0 -> pickWidget(page)
                    1 -> enterSelect(null)
                    2 -> prompt("Tên thư mục", "Thư mục") { n ->
                        val id = newFolderId()
                        prefs.setFolderName(id, n.ifBlank { "Thư mục" })
                        prefs.setList("fa_$id", emptyList())
                        val p = model.place("f:$id", 1, 1, page)
                        if (p < 0) toast("Không còn chỗ trống")
                        else {
                            syncPages()
                            bindApps()
                            addAppsToFolderDialog(id)
                        }
                    }
                    3 -> {
                        val p = addPageView()
                        if (p >= 0) pager.setCurrentItem(homeStart + p, true)
                    }
                    4 -> AlertDialog.Builder(this)
                        .setMessage("Xóa trang ${page + 1}? Ứng dụng trên trang này chỉ bị gỡ khỏi màn hình chính, vẫn còn trong ngăn ứng dụng.")
                        .setPositiveButton("Xóa") { _, _ -> deletePage(page) }
                        .setNegativeButton("Hủy", null)
                        .show()
                    5 -> try {
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền"))
                    } catch (e: Exception) {}
                    6 -> {
                        toast("Đang tải hình nền Bing…")
                        Tools.bingWallpaper(this) { ok -> toast(if (ok) "Đã đổi hình nền" else "Không tải được hình nền") }
                    }
                    7 -> startActivity(Intent(this, SettingsActivity::class.java))
                    8 -> openSystemSettings()
                }
            }
            .show()
    }

    private fun deletePage(page: Int) {
        if (model.pageCount() <= 1) { toast("Cần giữ ít nhất 1 trang"); return }
        for (k in model.deletePage(page)) {
            val wid = k.removePrefix("w:").toIntOrNull() ?: continue
            widgetViews.remove(wid)
            try { host.deleteAppWidgetId(wid) } catch (e: Exception) {}
        }
        buildUi((page - 1).coerceAtLeast(0))
        bindApps()
    }
}

class AppAdapter(
    private val act: MainActivity,
    private val showLabel: Boolean,
    private val labelColor: Int,
    private val selectable: Boolean,
    private val onLong: (AppInfo, View) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    var items: List<AppInfo> = emptyList()
        set(v) {
            field = v
            notifyDataSetChanged()
        }

    class VH(val cell: IconCell) : RecyclerView.ViewHolder(cell.box)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(act.iconCell(showLabel, labelColor))

    override fun onBindViewHolder(h: VH, position: Int) {
        val a = items[position]
        val c = h.cell
        c.box.background = if (selectable && act.isSelected(a.key)) act.selectedBg() else act.ripple()
        c.img.setImageDrawable(a.icon)
        c.txt.text = a.label
        c.box.contentDescription = a.label
        c.dot.visibility = if (act.hasBadge(a)) View.VISIBLE else View.GONE
        c.box.setOnClickListener { act.onIconClick(a, c.img, selectable) }
        c.box.setOnLongClickListener {
            act.markIconLongPress()
            onLong(a, c.box)
            true
        }
    }

    override fun getItemCount() = items.size
}
