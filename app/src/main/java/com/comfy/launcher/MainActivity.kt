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
import android.app.ActivityManager
import android.app.AlarmManager
import java.text.SimpleDateFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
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
import android.graphics.RectF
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
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val ACCENT = 0xFF4F8CFF.toInt()
private const val REQ_LOC = 7
private const val REQ_BIND = 21
private const val REQ_CONFIG = 22
private const val REQ_VOICE = 23
private const val HOST_ID = 0x434F4D

/** Thông tin khi đang kéo. fromFolder = id thư mục nguồn (nếu kéo ra từ thư mục). */
class DragInfo(
    val keys: List<String>, val fromDrawer: Boolean, val fromDock: Boolean, val fromFolder: String?,
    val sx: Float, val sy: Float, val spanX: Int, val spanY: Int,
    val provider: AppWidgetProviderInfo? = null
)

/** Một ô icon: khung, ảnh, tên, chấm thông báo. */
class IconCell(val box: LinearLayout, val img: ImageView, val txt: TextView, val dot: View)

/** Bộ tính toán nhỏ cho ô tìm kiếm (cộng trừ nhân chia, ngoặc, %). */
class Calc(private val t: String) {
    private var i = 0
    private fun peek() = if (i < t.length) t[i] else ' '
    fun done() = i == t.length
    private fun num(): Double {
        if (peek() == '(') { i++; val v = expr(); if (peek() == ')') i++; return v }
        if (peek() == '-') { i++; return -num() }
        val st = i
        while (i < t.length && (t[i].isDigit() || t[i] == '.')) i++
        var v = t.substring(st, i).toDoubleOrNull() ?: throw IllegalArgumentException()
        if (peek() == '%') { i++; v /= 100.0 }
        return v
    }
    private fun term(): Double {
        var v = num()
        while (peek() == '*' || peek() == '/') { val op = t[i++]; val r = num(); v = if (op == '*') v * r else v / r }
        return v
    }
    fun expr(): Double {
        var v = term()
        while (peek() == '+' || peek() == '-') { val op = t[i++]; val r = term(); v = if (op == '+') v + r else v - r }
        return v
    }
}

/** Một nút trong menu nổi. */
class PopAction(val icon: String, val label: String, val run: () -> Unit)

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
    private var insetTop = 0
    private var insetBottom = 0

    private lateinit var root: FrameLayout
    private lateinit var mainCol: LinearLayout
    private lateinit var pagerBox: FrameLayout
    private lateinit var pager: ViewPager2
    private lateinit var pagesAdapter: PagesAdapter
    private var homeStart = 0
    private val pageGrids = ArrayList<CellGrid>()
    private var homeHint: TextView? = null
    private lateinit var dots: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var selectBar: LinearLayout
    private lateinit var selectCount: TextView
    private lateinit var overviewTop: LinearLayout
    private lateinit var overviewBottom: LinearLayout
    private lateinit var overlay: FrameLayout
    private lateinit var pageStrip: RecyclerView
    private val stripOrder = ArrayList<Int>()
    private lateinit var dropBar: LinearLayout
    private lateinit var dropRemove: LinearLayout
    private lateinit var dropUninstall: LinearLayout
    private lateinit var drawer: GestureFrame
    private lateinit var drawerList: RecyclerView
    private lateinit var search: EditText
    private lateinit var webRow: TextView
    private lateinit var scrubber: LinearLayout
    private lateinit var bubble: TextView
    private var letters: List<Pair<String, Int>> = emptyList()
    private var rowAdapter: RowAdapter? = null
    private var frequentRow: LinearLayout? = null
    private var todoBox: LinearLayout? = null
    private var weatherText: TextView? = null
    private var airText: TextView? = null
    private val badgeViews = ArrayList<Pair<AppInfo, View>>()

    private var selecting = false
    private val selected = LinkedHashSet<String>()
    private var overview = false

    private var popupView: View? = null
    private var resizeView: View? = null
    private var folderView: View? = null
    private var openFolderId: String? = null
    private var dragMoved = false
    private var dragSource: View? = null
    private var flipDir = 0
    private val flipRunnable = Runnable { flipPage() }
    private var folderArmed = false
    private var folderHoverKey: String? = null
    private val folderArmRunnable = Runnable {
        folderArmed = true
        haptic()
        val g = currentGrid()
        if (g != null && g.highlight != null) { g.highlightColor = 0x664CAF50; g.invalidate() }
    }
    private fun clearFolderArm() {
        folderHoverKey = null
        folderArmed = false
        main.removeCallbacks(folderArmRunnable)
    }

    private var pendingWidget = -1
    private var pendingPage = 0
    private var pendingR = -1
    private var pendingC = -1
    private var widgetGalleryScrim: View? = null

    // Pill (Dynamic Island) — lấy ý tưởng từ repo "smooth"
    private var pill: LinearLayout? = null
    private var pillClock: TextClock? = null
    private var pillBatt: TextView? = null
    private var pillMedia: TextView? = null
    private var pillPanel: LinearLayout? = null
    private var pillPanelBody: LinearLayout? = null
    private var torchOn = false

    private var screenOffReceiver: BroadcastReceiver? = null
    private val restoreRunnable = Runnable { restoreTimeout() }

    private val pkgCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
    }

    // ================================================================ vòng đời

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        model = HomeModel(prefs)
        model.migrate()
        model.fixSize()
        restoreTimeout()
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        buildUi(prefs.homePage)
        try { la.registerCallback(pkgCallback) } catch (e: Exception) {}
        NotifService.onChange = { refreshBadges(); updatePill() }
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
        resumedNow = true
        restoreTimeout()
        if (prefs.ver != loadedVer) {
            model.fixSize()
            widgetViews.clear()
            buildUi(currentPage())
            if (iconsVer != iconKey()) reload() else bindApps()
        } else refreshBadges()
        updatePill()
    }

    override fun onDestroy() {
        restoreTimeout()
        NotifService.onChange = null
        try { la.unregisterCallback(pkgCallback) } catch (e: Exception) {}
        io.shutdown()
        super.onDestroy()
    }

    private var resumedNow = false

    override fun onPause() {
        resumedNow = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Intent.ACTION_MAIN == intent.action) {
            val alreadyHome = resumedNow && hasWindowFocus()
            if (!alreadyHome) {
                // vừa thoát một app ra: giữ nguyên trang đang xem
                dismissPopup(); closeResize(); closeFolder()
                if (drawer.visibility == View.VISIBLE) closeDrawer(false)
                return
            }
            when {
                resizeView != null -> closeResize()
                popupView != null -> dismissPopup()
                folderView != null -> closeFolder()
                selecting -> exitSelect()
                overview -> exitOverview()
                drawer.visibility == View.VISIBLE -> closeDrawer()
                else -> pager.setCurrentItem(homeStart + prefs.homePage.coerceIn(0, model.pageCount() - 1), true)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            resizeView != null -> closeResize()
            popupView != null -> dismissPopup()
            folderView != null -> closeFolder()
            selecting -> exitSelect()
            overview -> exitOverview()
            drawer.visibility == View.VISIBLE -> closeDrawer()
            pager.currentItem != homeStart + prefs.homePage -> pager.setCurrentItem(homeStart + prefs.homePage.coerceIn(0, model.pageCount() - 1), true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE) {
            val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (resultCode == RESULT_OK && t != null) {
                if (drawer.visibility != View.VISIBLE) openDrawer(false)
                search.setText(t)
                search.setSelection(t.length)
            }
            return
        }
        val id = pendingWidget
        if (id < 0) return
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrPlace(id) else cancelWidget(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK) placeWidget(id) else cancelWidget(id)
        }
    }

    // ================================================================ tiện ích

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

    private fun haptic(v: View? = null) {
        try { (v ?: root).performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) } catch (e: Exception) {}
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun iconKey() = "${prefs.shape}_${prefs.iconSize}_${prefs.iconPack}_${prefs.sp.getInt("iconEdits", 0)}"

    private fun labelSp() = when (prefs.labelSize) { 0 -> 11f; 2 -> 14f; else -> 12.5f }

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
        t.textSize = labelSp()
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

    // ================================================================ chấm thông báo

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
        rowAdapter?.notifyDataSetChanged()
    }

    // ================================================================ dữ liệu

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
                addNewApps()
                if (!prefs.autoGrouped) {
                    prefs.autoGrouped = true
                    val g = suggestGroups()
                    if (g.isNotEmpty()) {
                        applyGroups(g)
                        toast("Đã tự gom app liên quan thành ${g.size} thư mục. Nhấn giữ chỗ trống → Tự gom để làm lại.")
                    }
                }
            }
        }
    }

    /**
     * App mới tải về: so với danh sách app đã biết, app nào mới xuất hiện thì đặt ra ô trống
     * trên màn hình chính (ưu tiên trang chính). Lần chạy đầu chỉ ghi nhớ, không thêm gì.
     */
    private fun addNewApps() {
        val now = apps.map { it.key }.toSet()
        val known = prefs.sp.getStringSet("knownApps", null)
        prefs.sp.edit().putStringSet("knownApps", HashSet(now)).apply()
        if (known == null || !prefs.autoAddNew) return
        val fresh = apps.filter { it.key !in known }
        if (fresh.isEmpty()) return
        val onHome = model.allKeys().toSet()
        val inFolders = allFolders().flatMap { prefs.list("fa_" + it.removePrefix("f:")) }.toSet()
        val dockKeys = prefs.list("dock").toSet()
        val added = ArrayList<String>()
        var lastPage = -1
        for (a in fresh) {
            if (a.key in onHome || a.key in inFolders || a.key in dockKeys || a.key in prefs.hidden) continue
            val p = model.place(a.key, 1, 1, prefs.homePage.coerceIn(0, model.pageCount() - 1))
            if (p >= 0) { added.add(a.label); lastPage = p }
        }
        if (added.isEmpty()) return
        syncPages()
        bindApps()
        toast(if (added.size == 1) "Đã thêm ${added[0]} ra màn hình chính (trang ${lastPage + 1})"
            else "Đã thêm ${added.size} app mới ra màn hình chính")
    }

    private fun pkgFor(intent: Intent): String? = try {
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (e: Exception) { null }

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
        paint.color = if (prefs.folderBg == 1) 0xCC202227.toInt() else 0x55FFFFFF
        val fs = if (prefs.folderShape >= 1) prefs.folderShape else if (prefs.shape == 0) 2 else prefs.shape
        c.drawPath(Icons.path(fs, px.toFloat()), paint)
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
        syncSys()
        buildFolders()
        for (p in pageGrids.indices) bindPage(p)
        homeHint?.visibility = if (model.load(0).isEmpty()) View.VISIBLE else View.GONE
        bindDock()
        buildDots()
        filterDrawer()
    }

    private fun bindPage(p: Int) {
        val grid = pageGrids.getOrNull(p) ?: return
        grid.rows = prefs.rows
        grid.cols = prefs.cols
        grid.removeAllViews()
        for (cell in model.load(p)) {
            val v = viewFor(cell) ?: continue
            (v.parent as? ViewGroup)?.removeView(v)
            v.alpha = 1f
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
        if (key == "sys:clock") return sysClockView()
        if (key == "sys:search") return sysSearchView()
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
            haptic(ic.box)
            if (overview) exitOverview()
            if (selecting) {
                selected.add(a.key)
                ic.box.background = selectedBg()
                updateSelectCount()
                startDrag(listOf(a.key), ic.box, false, false, null)
            } else {
                if (!prefs.lockLayout) startDrag(listOf(a.key), ic.box, false, false, null)
                if (a.folderId != null) folderMenu(a, ic.box) else appMenu(a, ic.box, "home")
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
            haptic(f)
            if (!prefs.lockLayout) {
                startDrag(listOf(key), f, false, false, null)
                showResize(id, key)
            } else showPopup(f, emptyList(), listOf(PopAction("trash", "Xóa widget") { removeWidget(id, key) }))
        }
        widgetViews[id] = f
        return f
    }

    /** Số ô đế = số cột trên trang chính, để icon đế thẳng hàng với icon lưới. */
    private fun dockCount() = prefs.cols

    /** Đế gồm các ô cố định; "-" là ô trống (icon khác không dồn lại khi kéo 1 icon ra). */
    private fun dockSlots(): MutableList<String> {
        val raw = (prefs.sp.getString("dock", "") ?: "").split("\n").filter { it.isNotEmpty() }.toMutableList()
        val l = ArrayList<String>()
        val n = dockCount()
        for (k in raw) if (l.size < n) l.add(k)
        // nếu giảm số ô mà còn app bị tràn thì dồn vào ô trống
        for (k in raw.drop(n)) if (k != "-") { val e = l.indexOf("-"); if (e >= 0) l[e] = k }
        while (l.size < n) l.add("-")
        return l
    }

    private fun saveDock(l: List<String>) { prefs.sp.edit().putString("dock", l.joinToString("\n")).apply() }
    private fun dockKeys(): List<String> = dockSlots().filter { it != "-" }
    private fun dockRemove(keys: Collection<String>) {
        val l = dockSlots()
        for (i in l.indices) if (l[i] in keys) l[i] = "-"
        saveDock(l)
    }
    private fun dockAdd(key: String): Boolean {
        val l = dockSlots()
        if (key in l) return true
        val e = l.indexOf("-")
        if (e < 0) return false
        l[e] = key
        saveDock(l)
        return true
    }

    private fun bindDock() {
        dock.removeAllViews()
        for (slot in dockSlots()) {
            val a = appMap[slot]
            if (a == null) {
                dock.addView(View(this), LinearLayout.LayoutParams(0, dp(prefs.iconSize) + dp(8), 1f))
                continue
            }
            val ic = iconCell(false, Color.WHITE)
            ic.img.setImageDrawable(a.icon)
            ic.box.contentDescription = a.label
            ic.dot.visibility = if (hasBadge(a)) View.VISIBLE else View.GONE
            badgeViews.add(a to ic.dot)
            ic.box.setOnClickListener { launch(a, ic.img) }
            ic.box.setOnLongClickListener {
                markIconLongPress()
                haptic(ic.box)
                if (!prefs.lockLayout) startDrag(listOf(a.key), ic.box, false, true, null)
                appMenu(a, ic.box, "dock")
                true
            }
            dock.addView(ic.box, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        dock.visibility = if (selecting || overview) View.INVISIBLE else View.VISIBLE
    }

    private fun buildDots() {
        if (!::dots.isInitialized) return
        dots.removeAllViews()
        val n = model.pageCount()
        dots.visibility = if (n > 1 || overview) View.VISIBLE else View.INVISIBLE
        val curp = pager.currentItem - homeStart
        for (i in 0 until n) {
            val d = View(this)
            d.background = round(if (i == curp) Color.WHITE else 0x66FFFFFF, 4)
            dots.addView(d, LinearLayout.LayoutParams(dp(if (i == curp) 16 else 6), dp(6)).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            })
        }
    }

    // ================================================================ ngăn ứng dụng

    private fun drawerApps(q: String): List<AppInfo> {
        val hidden = prefs.hidden
        val l = apps.filter { it.key !in hidden && (q.isEmpty() || it.search.contains(q)) }
        return if (prefs.drawerSort == 1 && q.isEmpty()) l.sortedByDescending { prefs.count(it.key) } else l
    }

    private fun filterDrawer() {
        val ad = rowAdapter ?: return
        val raw = search.text.toString().trim()
        val q = AppRepo.normalize(raw)
        val list = drawerApps(q)
        val cols = prefs.drawerCols
        val rows = ArrayList<DRow>()
        val lets = ArrayList<Pair<String, Int>>()
        if (q.isEmpty() && prefs.drawerRecent) {
            val rec = prefs.list("recent").mapNotNull { appMap[it] }.filter { it.key !in prefs.hidden }.take(cols)
            if (rec.isNotEmpty()) rows.add(DRow("@recent", rec))
        }
        if (q.isNotEmpty() || prefs.drawerSort == 1) {
            list.chunked(cols).forEach { rows.add(DRow("", it)) }
        } else {
            var i = 0
            while (i < list.size) {
                val letter = list[i].letter
                var j = i
                while (j < list.size && list[j].letter == letter) j++
                lets.add(letter to rows.size)
                list.subList(i, j).chunked(cols).forEachIndexed { k, chunk -> rows.add(DRow(if (k == 0) letter else "", chunk)) }
                i = j
            }
        }
        ad.rows = rows
        val calc = calcOf(raw)
        if (calc != null) {
            webRow.text = "= $calc   (chạm để sao chép)"
            webRow.visibility = View.VISIBLE
            webRow.setOnClickListener {
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("kết quả", calc))
                toast("Đã sao chép $calc")
            }
        } else if (raw.isNotEmpty() && list.isEmpty()) {
            webRow.text = "Tìm trên web: \"$raw\""
            webRow.visibility = View.VISIBLE
            webRow.setOnClickListener { webSearch() }
        } else webRow.visibility = View.GONE
        letters = lets.distinctBy { it.first }
        buildScrubber()
    }

    /** Tính nhanh phép toán gõ trong ô tìm kiếm: 12*3+4, (5+5)/2, 15% … */
    private fun calcOf(raw: String): String? {
        val t = raw.replace(" ", "").replace("x", "*").replace("×", "*").replace("÷", "/").replace(",", ".")
        if (t.length < 3 || !t.matches(Regex("[0-9.+\\-*/()%]+")) || !t.any { it in "+-*/%" } || !t.any { it.isDigit() }) return null
        val calc = Calc(t)
        return try {
            val v = calc.expr()
            if (!calc.done() || v.isNaN() || v.isInfinite()) null
            else if (v == Math.floor(v) && abs(v) < 1e15) String.format(Locale.US, "%,.0f", v).replace(",", ".")
            else String.format(Locale.US, "%.6f", v).trimEnd('0').trimEnd('.').replace(".", ",")
        } catch (e: Exception) { null }
    }

    private fun firstDrawerApp(): AppInfo? = drawerApps(AppRepo.normalize(search.text.toString().trim())).firstOrNull()

    private fun buildScrubber() {
        scrubber.removeAllViews()
        scrubber.visibility = if (letters.size > 1) View.VISIBLE else View.GONE
        for ((ch, _) in letters) {
            val t = TextView(this)
            t.text = ch
            t.textSize = 10f
            t.gravity = Gravity.CENTER
            t.typeface = Typeface.DEFAULT_BOLD
            t.setTextColor(if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt())
            scrubber.addView(t, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    private fun onScrub(v: View, e: MotionEvent): Boolean {
        v.parent?.requestDisallowInterceptTouchEvent(true)
        val n = letters.size
        if (n == 0) return true
        val i = ((e.y / v.height.coerceAtLeast(1)) * n).toInt().coerceIn(0, n - 1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                hideKeyboard()
                val (ch, pos) = letters[i]
                (drawerList.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(pos, 0)
                if (bubble.text.toString() != ch) {
                    bubble.text = ch
                    try { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } catch (x: Exception) {}
                }
                bubble.visibility = View.VISIBLE
                for (k in 0 until scrubber.childCount) {
                    val t = scrubber.getChildAt(k) as? TextView ?: continue
                    t.setTextColor(if (k == i) ACCENT else if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt())
                    t.scaleX = if (k == i) 1.6f else 1f
                    t.scaleY = t.scaleX
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                bubble.visibility = View.GONE
                buildScrubber()
            }
        }
        return true
    }

    private fun buildDrawer(): GestureFrame {
        val g = GestureFrame(this)
        g.setBackgroundColor(if (dark) 0xE6101114.toInt() else 0xF0F3F4F6.toInt())
        g.interceptUp = { false }
        g.interceptDown = { !drawerList.canScrollVertically(-1) }
        g.trackDownEnabled = { true }
        g.trackMove = { dy -> dragDrawerClose(dy) }
        g.trackEnd = { vy -> settleDrawer(vy) }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(8), dp(10), dp(6), 0)

        // Thanh tìm kiếm kiểu Microsoft: kính lúp, mic, menu ⋮
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = round(if (dark) 0xFF2A2B30.toInt() else 0xFFFFFFFF.toInt(), 26)
        bar.setPadding(dp(14), 0, dp(4), 0)
        val mag = ImageView(this)
        mag.setImageDrawable(LineIcon("search", fg))
        mag.alpha = 0.8f
        bar.addView(mag, LinearLayout.LayoutParams(dp(20), dp(20)))
        search = EditText(this)
        search.hint = "Tìm kiếm"
        search.setSingleLine(true)
        search.imeOptions = EditorInfo.IME_ACTION_GO
        search.textSize = 16f
        search.setTextColor(fg)
        search.setHintTextColor(if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt())
        search.background = null
        search.setPadding(dp(10), dp(13), dp(6), dp(13))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { filterDrawer() }
        })
        search.setOnEditorActionListener { _, _, _ ->
            val first = firstDrawerApp()
            if (first != null) launch(first, null) else webSearch()
            true
        }
        bar.addView(search, LinearLayout.LayoutParams(0, WRAP, 1f))
        val mic = ImageView(this)
        mic.setImageDrawable(LineIcon("mic", fg))
        mic.setPadding(dp(10), dp(10), dp(10), dp(10))
        mic.setOnClickListener { voiceSearch() }
        bar.addView(mic, LinearLayout.LayoutParams(dp(42), dp(42)))
        val more = ImageView(this)
        more.setImageDrawable(LineIcon("more", fg))
        more.setPadding(dp(10), dp(10), dp(10), dp(10))
        more.setOnClickListener { drawerMenu(more) }
        bar.addView(more, LinearLayout.LayoutParams(dp(42), dp(42)))
        col.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { leftMargin = dp(4); rightMargin = dp(4) })

        webRow = TextView(this)
        webRow.textSize = 15f
        webRow.setTextColor(ACCENT)
        webRow.setPadding(dp(16), dp(16), dp(12), dp(16))
        webRow.visibility = View.GONE
        webRow.setOnClickListener { webSearch() }
        col.addView(webRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val body = LinearLayout(this)
        body.orientation = LinearLayout.HORIZONTAL

        scrubber = LinearLayout(this)
        scrubber.orientation = LinearLayout.VERTICAL
        scrubber.setPadding(0, dp(24), 0, dp(24))
        scrubber.setOnTouchListener { v, e -> onScrub(v, e) }

        drawerList = RecyclerView(this)
        drawerList.layoutManager = LinearLayoutManager(this)
        drawerList.clipToPadding = false
        drawerList.itemAnimator = null
        drawerList.setHasFixedSize(true)
        drawerList.setItemViewCacheSize(24)
        drawerList.setPadding(0, dp(6), 0, dp(24))
        val ra = RowAdapter(this, prefs.drawerCols, prefs.drawerLabels, fg) { a, v ->
            haptic(v)
            if (!prefs.lockLayout) startDrag(listOf(a.key), v, true, false, null)
            appMenu(a, v, "drawer")
        }
        rowAdapter = ra
        drawerList.adapter = ra
        drawerList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        if (prefs.scrubLeft) {
            body.addView(scrubber, LinearLayout.LayoutParams(dp(22), MATCH))
            body.addView(drawerList, LinearLayout.LayoutParams(0, MATCH, 1f))
        } else {
            body.addView(drawerList, LinearLayout.LayoutParams(0, MATCH, 1f))
            body.addView(scrubber, LinearLayout.LayoutParams(dp(22), MATCH))
        }
        col.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(6) })
        g.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        bubble = TextView(this)
        bubble.textSize = 38f
        bubble.typeface = Typeface.DEFAULT_BOLD
        bubble.setTextColor(Color.WHITE)
        bubble.gravity = Gravity.CENTER
        bubble.background = round(ACCENT, 40)
        bubble.visibility = View.GONE
        g.addView(bubble, FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER))
        return g
    }

    private fun drawerMenu(anchor: View) {
        showPopup(anchor, emptyList(), listOf(
            PopAction("sort", if (prefs.drawerSort == 0) "Hay dùng" else "A–Z") {
                prefs.drawerSort = if (prefs.drawerSort == 0) 1 else 0
                filterDrawer()
            },
            PopAction("eyeoff", "App ẩn") { hiddenAppsDialog() },
            PopAction("gear", "Cài đặt") { startActivity(Intent(this, SettingsActivity::class.java)) }
        ))
    }

    private fun voiceSearch() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói tên ứng dụng"), REQ_VOICE)
        } catch (e: Exception) { toast("Máy chưa có tìm kiếm bằng giọng nói") }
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

    private fun prepareDrawer() {
        if (selecting) exitSelect()
        if (overview) exitOverview()
        if (search.text.isNotEmpty()) search.setText("")
        drawerList.scrollToPosition(0)
    }

    /** Ngăn ứng dụng chạy theo ngón tay khi vuốt lên từ màn hình chính. */
    private var dragStartY = 0f
    private val drawerGuard = Runnable {
        if (::drawer.isInitialized && drawer.visibility == View.VISIBLE && drawer.translationY > 1f && drawer.translationY < root.height - 1f) {
            drawer.animate().translationY(0f).alpha(1f).setDuration(150).start()
        }
    }

    private fun dragDrawerOpen(dy: Float, rawDownY: Float) {
        val h = root.height.toFloat().coerceAtLeast(1f)
        if (drawer.visibility != View.VISIBLE) {
            prepareDrawer()
            drawer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            drawer.visibility = View.VISIBLE
            val rl = IntArray(2)
            root.getLocationOnScreen(rl)
            dragStartY = (rawDownY - rl[1]).coerceIn(h * 0.25f, h)
        }
        // Mép trên của ngăn đi đúng theo ngón tay: kéo tới đâu, ngăn lên tới đó
        val fingerY = dragStartY + dy
        val t = (h * (fingerY / dragStartY)).coerceIn(0f, h)
        drawer.translationY = t
        val p = 1f - t / h
        drawer.alpha = (p * 2.5f).coerceIn(0f, 1f)
    }

    private fun dragDrawerClose(dy: Float) {
        val h = root.height.toFloat().coerceAtLeast(1f)
        val t = dy.coerceIn(0f, h)
        drawer.translationY = t
        val p = 1f - t / h
        if (drawer.layerType != View.LAYER_TYPE_HARDWARE) drawer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        drawer.alpha = (p * 1.4f).coerceIn(0f, 1f)
        hideKeyboard()
    }

    private fun settleDrawer(vy: Float) {
        val h = root.height.toFloat()
        drawer.animate().cancel()
        mainCol.animate().cancel()
        val open = when {
            vy < -250f -> true            // đang đi lên → mở hẳn
            vy > 600f -> false            // vuốt xuống rõ ràng → đóng
            else -> drawer.translationY < h * 0.8f
        }
        if (open) {
            drawer.animate().translationY(0f).alpha(1f).setDuration(180)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { drawer.translationY = 0f; drawer.alpha = 1f; drawer.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
        } else {
            drawer.animate().translationY(h).alpha(0f).setDuration(180)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { drawer.visibility = View.INVISIBLE; drawer.translationY = 0f; drawer.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
        }
        // Lưới an toàn: nếu vì lý do gì ngăn còn dừng giữa chừng thì tự mở hẳn
        main.removeCallbacks(drawerGuard)
        main.postDelayed(drawerGuard, 400)
    }

    private fun openDrawer(focus: Boolean) {
        if (drawer.visibility == View.VISIBLE && drawer.translationY == 0f) return
        showPill(false)
        prepareDrawer()
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = root.height * 0.3f
        drawer.animate().translationY(0f).alpha(1f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).withLayer().start()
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
        mainCol.alpha = 1f
        if (!animate) { drawer.visibility = View.INVISIBLE; showPill(true); return }
        drawer.animate().translationY(root.height * 0.3f).alpha(0f).setDuration(180).withLayer()
            .withEndAction { drawer.visibility = View.INVISIBLE; showPill(true) }.start()
    }

    // ================================================================ mở app & hành động

    fun isSelected(key: String) = selecting && key in selected

    fun onIconClick(a: AppInfo, img: View, selectable: Boolean) {
        if (overview) { exitOverview(); return }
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
        if (fid != null) { openFolder(fid, v); return }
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
            prefs.pushRecent(a.key)
            if (folderView != null) main.postDelayed({ closeFolder() }, 300)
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
            8 -> enterOverview()
            9 -> pickWidget(currentPage())
            10 -> hiddenAppsDialog()
        }
    }

    private fun gesture(code: Int): (() -> Unit)? = if (code == 0) null else ({ doAction(code) })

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

    // ================================================================ Pill (Dynamic Island)

    private fun buildPill(): LinearLayout {
        val cap = LinearLayout(this)
        cap.orientation = LinearLayout.HORIZONTAL
        cap.gravity = Gravity.CENTER_VERTICAL
        cap.background = round(0xE6111419.toInt(), 24)
        cap.setPadding(dp(16), dp(7), dp(16), dp(7))
        val clock = TextClock(this)
        clock.format24Hour = "HH:mm"
        clock.format12Hour = "h:mm"
        clock.textSize = 14f
        clock.setTextColor(Color.WHITE)
        cap.addView(clock)
        val batt = TextView(this)
        batt.textSize = 14f
        batt.setTextColor(0xCCFFFFFF.toInt())
        batt.setPadding(dp(8), 0, 0, 0)
        cap.addView(batt)
        val media = TextView(this)
        media.textSize = 14f
        media.setTextColor(Color.WHITE)
        media.maxLines = 1
        media.ellipsize = android.text.TextUtils.TruncateAt.END
        media.maxWidth = dp(220)
        media.visibility = View.GONE
        cap.addView(media)
        cap.setOnClickListener { togglePill() }
        pill = cap; pillClock = clock; pillBatt = batt; pillMedia = media
        return cap
    }

    private fun buildPillPanel(): LinearLayout {
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = round(0xF2141820.toInt(), 24)
        panel.setPadding(dp(14), dp(14), dp(14), dp(14))
        panel.elevation = dp(12).toFloat()
        panel.visibility = View.GONE
        panel.isClickable = true
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        panel.addView(body, LinearLayout.LayoutParams(dp(300), WRAP))
        pillPanel = panel; pillPanelBody = body
        return panel
    }

    private fun togglePill() {
        val panel = pillPanel ?: return
        if (panel.visibility == View.VISIBLE) { panel.visibility = View.GONE; return }
        fillPillPanel()
        panel.visibility = View.VISIBLE
        panel.alpha = 0f; panel.scaleX = 0.9f; panel.scaleY = 0.9f
        panel.pivotY = 0f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
            .setInterpolator(OvershootInterpolator(1.1f)).start()
    }

    private fun showPill(show: Boolean) {
        pill?.visibility = if (show && prefs.pill) View.VISIBLE else View.GONE
        if (!show) pillPanel?.visibility = View.GONE
    }

    /** Lấy phiên phát nhạc đang hoạt động (dùng quyền đọc thông báo đã có sẵn). */
    private fun activeMedia(): MediaController? = try {
        val msm = getSystemService(MediaSessionManager::class.java)
        val list = msm.getActiveSessions(ComponentName(this, NotifService::class.java))
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
    } catch (e: Exception) { null }

    private fun mediaTitle(mc: MediaController?): String? =
        mc?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }

    private fun batteryInfo(): Pair<Int, Boolean> = try {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scl = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        (if (lvl >= 0 && scl > 0) lvl * 100 / scl else -1) to charging
    } catch (e: Exception) { -1 to false }
    private fun batteryPct(): Int = batteryInfo().first

    /** Báo thức kế tiếp người dùng đặt (không cần quyền). Trả "" nếu không có. */
    private fun nextAlarmText(): String = try {
        val next = getSystemService(AlarmManager::class.java)?.nextAlarmClock
        if (next == null) "" else {
            val t = next.triggerTime
            val now = java.util.Calendar.getInstance()
            val then = java.util.Calendar.getInstance().apply { timeInMillis = t }
            val same = now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR) &&
                now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)
            SimpleDateFormat(if (same) "HH:mm" else "EEE HH:mm", Locale.getDefault()).format(t)
        }
    } catch (e: Exception) { "" }

    private fun freeRam(): String = try {
        val am = getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
        String.format(Locale.US, "%.1f GB", mi.availMem / 1.0e9)
    } catch (e: Exception) { "—" }

    private fun toggleTorch() {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: run { toast("Máy không có đèn flash"); return }
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
        } catch (e: Exception) { torchOn = false; toast("Không bật được đèn pin") }
    }

    private fun updatePill() {
        val cap = pill ?: return
        if (!prefs.pill) { cap.visibility = View.GONE; return }
        val mc = activeMedia()
        val title = mediaTitle(mc)
        if (title != null) {
            pillClock?.visibility = View.GONE
            pillBatt?.visibility = View.GONE
            pillMedia?.visibility = View.VISIBLE
            val artist = mc?.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            val playing = mc?.playbackState?.state == PlaybackState.STATE_PLAYING
            pillMedia?.text = (if (playing) "♪ " else "॥ ") + title + (if (!artist.isNullOrBlank()) "  ·  $artist" else "")
        } else {
            pillMedia?.visibility = View.GONE
            pillClock?.visibility = View.VISIBLE
            pillBatt?.visibility = View.VISIBLE
            val (b, charging) = batteryInfo()
            pillBatt?.text = (if (b >= 0) "·  $b%" else "") + (if (charging) " ⚡" else "")
            pillBatt?.setTextColor(if (b in 0..14 && !charging) 0xFFFFB300.toInt() else 0xCCFFFFFF.toInt())
        }
        if (pillPanel?.visibility == View.VISIBLE) fillPillPanel()
        try { IslandWidget.refresh(this) } catch (e: Exception) {}
    }

    private fun pillChip(label: String, click: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.textSize = 13f
        t.gravity = Gravity.CENTER
        t.setTextColor(Color.WHITE)
        t.background = round(0x22FFFFFF, 16)
        t.setPadding(dp(10), dp(10), dp(10), dp(10))
        t.setOnClickListener { click() }
        return t
    }

    private fun mediaBtn(glyph: String, click: () -> Unit): TextView {
        val t = TextView(this)
        t.text = glyph
        t.textSize = 20f
        t.gravity = Gravity.CENTER
        t.setTextColor(Color.WHITE)
        t.setPadding(dp(14), dp(6), dp(14), dp(6))
        t.setOnClickListener { click() }
        return t
    }

    private fun fillPillPanel() {
        val body = pillPanelBody ?: return
        body.removeAllViews()
        val mc = activeMedia()
        val title = mediaTitle(mc)

        // Nhạc đang phát
        if (title != null) {
            val t = TextView(this)
            val artist = mc?.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            t.text = title + (if (!artist.isNullOrBlank()) "\n" + artist else "")
            t.setTextColor(Color.WHITE)
            t.textSize = 15f
            t.maxLines = 2
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            body.addView(t, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(6) })
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER
            val playing = mc?.playbackState?.state == PlaybackState.STATE_PLAYING
            row.addView(mediaBtn("⏮") { mc?.transportControls?.skipToPrevious(); main.postDelayed({ updatePill() }, 300) })
            row.addView(mediaBtn(if (playing) "⏸" else "▶") {
                if (playing) mc?.transportControls?.pause() else mc?.transportControls?.play()
                main.postDelayed({ updatePill() }, 300)
            })
            row.addView(mediaBtn("⏭") { mc?.transportControls?.skipToNext(); main.postDelayed({ updatePill() }, 300) })
            body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        } else {
            val t = TextView(this)
            t.text = "Không có nhạc đang phát"
            t.setTextColor(0x99FFFFFF.toInt())
            t.textSize = 13f
            body.addView(t, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        }

        // Pin + RAM
        val stat = TextView(this)
        val b = batteryPct()
        stat.text = (if (b >= 0) "Pin $b%     " else "") + "RAM trống ${freeRam()}"
        stat.setTextColor(0xCCFFFFFF.toInt())
        stat.textSize = 13f
        body.addView(stat, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(6) })

        val al = nextAlarmText()
        if (al.isNotEmpty()) {
            val av = TextView(this)
            av.text = "⏰  Báo thức: $al"
            av.setTextColor(0xCC4F8CFF.toInt())
            av.textSize = 13f
            body.addView(av, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        }

        // Công tắc nhanh
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        val lp = { LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) } }
        chips.addView(pillChip(if (torchOn) "Tắt đèn" else "Đèn pin") { toggleTorch(); fillPillPanel() }, lp())
        chips.addView(pillChip("Wi‑Fi") { openSettingsAction(android.provider.Settings.ACTION_WIFI_SETTINGS) }, lp())
        chips.addView(pillChip("Bluetooth") { openSettingsAction(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS) }, lp())
        chips.addView(pillChip("Nhanh") { expandPanel("expandSettingsPanel") }, lp())
        body.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        // Ghi chú nhanh
        val note = EditText(this)
        note.setText(prefs.pillNote)
        note.hint = "Ghi chú nhanh…"
        note.setTextColor(Color.WHITE)
        note.setHintTextColor(0x80FFFFFF.toInt())
        note.textSize = 14f
        note.background = round(0x14FFFFFF, 12)
        note.setPadding(dp(10), dp(8), dp(10), dp(8))
        note.minLines = 2
        note.gravity = Gravity.TOP or Gravity.START
        note.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, bb: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, bb: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { prefs.pillNote = s?.toString() ?: "" }
        })
        body.addView(note, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun openSettingsAction(action: String) {
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    private fun hiddenAppsDialog() {
        val hidden = apps.filter { it.key in prefs.hidden }
        if (hidden.isEmpty()) { toast("Chưa ẩn ứng dụng nào"); return }
        AlertDialog.Builder(this)
            .setTitle("Ứng dụng đã ẩn")
            .setItems(hidden.map { it.label }.toTypedArray()) { _, w -> launch(hidden[w], null) }
            .setNegativeButton("Đóng", null)
            .show()
    }

    // ================================================================ tắt màn hình

    private fun lockScreen() {
        when (prefs.lockMethod) {
            1 -> lockByAdmin()
            2 -> lockByAccessibility()
            else -> lockByTimeout()
        }
    }

    /** Tắt ngay bằng lệnh khóa của hệ thống (như nút nguồn) — mở lại vẫn dùng vân tay. */
    private fun lockByAccessibility() {
        val svc = LockService.instance
        if (svc != null && android.os.Build.VERSION.SDK_INT >= 28) {
            if (svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return
        }
        if (android.os.Build.VERSION.SDK_INT < 28) { toast("Cần Android 9 trở lên"); return }
        AlertDialog.Builder(this)
            .setTitle("Bật tắt màn hình tức thì")
            .setMessage("Vào Cài đặt → Hỗ trợ tiếp cận (Trợ năng) → Ứng dụng đã cài đặt → COMFY Launcher → Bật.\n\n" +
                "Nếu nút bật bị mờ (\"Cài đặt bị hạn chế\"): vào Thông tin ứng dụng COMFY → menu ⋮ góc trên → \"Cho phép cài đặt bị hạn chế\", rồi quay lại bật.\n\n" +
                "COMFY không đọc nội dung màn hình. Nếu app ngân hàng nào báo lỗi, đổi lại cách \"Hẹn giờ\" trong Cài đặt COMFY → Cử chỉ (COMFY sẽ tự tắt Trợ năng).")
            .setPositiveButton("Mở Trợ năng") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) {}
            }
            .setNeutralButton("Thông tin ứng dụng") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } catch (e: Exception) {}
            }
            .setNegativeButton("Để sau", null)
            .show()
    }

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
        if (prefs.instantDark) {
            val lp = window.attributes
            lp.screenBrightness = 0.004f
            window.attributes = lp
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
        try {
            val lp = window.attributes
            if (lp.screenBrightness >= 0f) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        } catch (e: Exception) {}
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

    // ================================================================ dựng giao diện

    private fun buildUi(startPage: Int) {
        loadedVer = prefs.ver
        dark = prefs.dark
        fg = if (dark) Color.WHITE else 0xFF1F2024.toInt()
        cardBg = if (dark) 0xD91C1D22.toInt() else 0xF2FFFFFF.toInt()
        overview = false
        popupView = null
        folderView = null
        resizeView = null
        openFolderId = null
        if (prefs.hideStatus) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        root = FrameLayout(this)
        val dimView = View(this)
        dimView.setBackgroundColor(Color.argb(prefs.dim * 255 / 100, 0, 0, 0))
        root.addView(dimView, FrameLayout.LayoutParams(MATCH, MATCH))

        mainCol = LinearLayout(this)
        mainCol.orientation = LinearLayout.VERTICAL

        pageGrids.clear()
        homeHint = null
        val pages = ArrayList<View>()
        homeStart = pages.size
        for (i in 0 until model.pageCount()) pages.add(buildHomePage(i))

        pagerBox = FrameLayout(this)
        pager = ViewPager2(this)
        pagesAdapter = PagesAdapter(pages)
        pager.adapter = pagesAdapter
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                buildDots()
                if (overview) pageStrip.adapter?.notifyDataSetChanged()
            }
        })
        pagerBox.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))
        mainCol.addView(pagerBox, LinearLayout.LayoutParams(MATCH, 0, 1f))

        dots = LinearLayout(this)
        dots.orientation = LinearLayout.HORIZONTAL
        dots.gravity = Gravity.CENTER
        mainCol.addView(dots, LinearLayout.LayoutParams(MATCH, dp(16)))

        val bottom = FrameLayout(this)
        dock = LinearLayout(this)
        dock.orientation = LinearLayout.HORIZONTAL
        dock.gravity = Gravity.CENTER_VERTICAL
        if (prefs.dockBg) dock.background = round(0x33FFFFFF, 28)
        dock.setPadding(0, dp(4), 0, dp(4))
        bottom.addView(dock, FrameLayout.LayoutParams(MATCH, WRAP))
        selectBar = buildSelectBar()
        bottom.addView(selectBar, FrameLayout.LayoutParams(MATCH, WRAP))
        mainCol.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            leftMargin = dp(6); rightMargin = dp(6); bottomMargin = dp(6)
        })
        root.addView(mainCol, FrameLayout.LayoutParams(MATCH, MATCH))

        if (prefs.pill) {
            val pv = buildPill()
            root.addView(pv, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            val pp = buildPillPanel()
            root.addView(pp, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }

        overviewTop = buildOverviewTop()
        root.addView(overviewTop, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        overviewBottom = buildOverviewBottom()
        root.addView(overviewBottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        pageStrip = buildPageStrip()
        root.addView(pageStrip, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        drawer = buildDrawer()
        drawer.visibility = View.INVISIBLE
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))

        dropBar = LinearLayout(this)
        dropBar.orientation = LinearLayout.HORIZONTAL
        dropBar.gravity = Gravity.CENTER
        dropRemove = dropZone("close", "Xóa")
        dropUninstall = dropZone("trash", "Gỡ cài đặt")
        dropBar.addView(dropRemove, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(12), 0, dp(6), 0) })
        dropBar.addView(dropUninstall, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(6), 0, dp(12), 0) })
        dropBar.visibility = View.GONE
        root.addView(dropBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        overlay = FrameLayout(this)
        overlay.visibility = View.GONE
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))

        root.setOnDragListener { _, e -> onDrag(e) }
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val it0 = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val ib0 = ins.systemWindowInsetBottom
            insetTop = it0
            insetBottom = ib0
            mainCol.setPadding(0, insetTop, 0, insetBottom)
            drawer.setPadding(0, insetTop, 0, insetBottom)
            overviewTop.setPadding(dp(16), insetTop + dp(10), dp(16), dp(10))
            dropBar.setPadding(0, insetTop + dp(8), 0, 0)
            (pill?.layoutParams as? FrameLayout.LayoutParams)?.let { it.topMargin = insetTop + dp(4); pill?.requestLayout() }
            (pillPanel?.layoutParams as? FrameLayout.LayoutParams)?.let { it.topMargin = insetTop + dp(50); pillPanel?.requestLayout() }
            overviewBottom.setPadding(dp(8), dp(10), dp(8), insetBottom + dp(14))
            (pageStrip.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.bottomMargin = insetBottom + dp(112)
                pageStrip.layoutParams = it
            }
            ins
        }
        setContentView(root)
        root.requestApplyInsets()
        pager.setCurrentItem(homeStart + startPage.coerceIn(0, model.pageCount() - 1), false)
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
        updatePill()
    }

    private fun buildHomePage(index: Int): View {
        val g = GestureFrame(this)
        g.swipeUpAction = gesture(prefs.gUp)
        g.swipeDownAction = gesture(prefs.gDown)
        g.doubleTapAction = gesture(prefs.gDouble)
        g.twoUpAction = gesture(prefs.gTwoUp)
        g.twoDownAction = gesture(prefs.gTwoDown)
        g.pinchInAction = gesture(prefs.gPinchIn)
        g.pinchOutAction = gesture(prefs.gPinchOut)
        g.tapAction = { if (overview) exitOverview() }
        g.downAction = { touchOnWidget = false }
        g.interceptUp = { !touchOnWidget && !overview }
        g.interceptDown = { !touchOnWidget && !overview }
        g.doubleTapAllowed = { !touchOnWidget && !overview }
        // Vuốt lên để mở ngăn ứng dụng: ngăn chạy theo ngón tay như Microsoft Launcher
        g.trackUpEnabled = { prefs.gUp == 1 && !selecting }
        g.trackMove = { dy -> if (dy < 0 || drawer.visibility == View.VISIBLE) dragDrawerOpen(dy.coerceAtMost(0f), g.downRawY) }
        g.trackEnd = { vy -> if (drawer.visibility == View.VISIBLE) settleDrawer(vy) }
        g.longPressAction = {
            main.postDelayed({
                if (!touchOnWidget && SystemClock.uptimeMillis() - lastIconLongPress > 700) {
                    haptic(g)
                    if (!overview) enterOverview()
                }
            }, 100)
        }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(6), dp(10), dp(6), 0)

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
        col.addView(gridBox, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8) })
        pageGrids.add(grid)

        g.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        return g
    }

    // ---- Đồng hồ & thanh tìm kiếm dạng "widget" có thể kéo di chuyển như các ô khác

    /** Đảm bảo có/không ô đồng hồ, ô tìm kiếm theo cài đặt (chỉ đổi khi bật/tắt, không tự thêm lại khi bị kéo bỏ). */
    private fun syncSys() {
        if (prefs.showClock != prefs.sysClockOn) {
            if (prefs.showClock) { model.place("sys:clock", prefs.cols, 2, prefs.homePage.coerceIn(0, model.pageCount() - 1)); syncPages() }
            else model.removeEverywhere(listOf("sys:clock"))
            prefs.sysClockOn = prefs.showClock
        }
        if (prefs.showSearch != prefs.sysSearchOn) {
            if (prefs.showSearch) { model.place("sys:search", prefs.cols, 1, prefs.homePage.coerceIn(0, model.pageCount() - 1)); syncPages() }
            else model.removeEverywhere(listOf("sys:search"))
            prefs.sysSearchOn = prefs.showSearch
        }
    }

    private fun sysLong(key: String, v: View) {
        markIconLongPress()
        haptic(v)
        if (overview) exitOverview()
        if (!prefs.lockLayout) startDrag(listOf(key), v, false, false, null)
        val acts = ArrayList<PopAction>()
        if (!prefs.lockLayout) acts.add(PopAction("resize", "Kích thước") { resizeWidget(key) })
        if (key == "sys:clock") acts.add(PopAction("clock", "Kiểu đồng hồ") {
            prefs.clockStyle = if (prefs.clockStyle == 0) 1 else 0; bindApps()
        })
        acts.add(PopAction("eyeoff", "Ẩn") {
            if (key == "sys:clock") { prefs.showClock = false; prefs.sysClockOn = false }
            else { prefs.showSearch = false; prefs.sysSearchOn = false }
            model.removeEverywhere(listOf(key)); bindApps()
        })
        showPopup(v, emptyList(), acts)
    }

    private fun sysClockView(): View {
        val f = FrameLayout(this)
        val box = buildClock()
        box.isLongClickable = true
        box.setOnLongClickListener { sysLong("sys:clock", box); true }
        f.addView(box, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        return f
    }

    private fun sysSearchView(): View {
        val f = FrameLayout(this)
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = round(0xE6FFFFFF.toInt(), 26)
        bar.setPadding(dp(16), dp(11), dp(10), dp(11))
        val sIc = ImageView(this)
        sIc.setImageDrawable(LineIcon("search", 0xFF5F6368.toInt()))
        bar.addView(sIc, LinearLayout.LayoutParams(dp(20), dp(20)))
        val t = TextView(this)
        t.text = "Tìm kiếm"
        t.textSize = 15f
        t.setTextColor(0xFF5F6368.toInt())
        t.setPadding(dp(12), 0, 0, 0)
        bar.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        val mic = ImageView(this)
        mic.setImageDrawable(LineIcon("mic", 0xFF5F6368.toInt()))
        mic.setPadding(dp(6), 0, dp(6), 0)
        mic.setOnClickListener { voiceSearch() }
        bar.addView(mic, LinearLayout.LayoutParams(dp(32), dp(22)))
        bar.setOnClickListener { openDrawer(true) }
        bar.isLongClickable = true
        bar.setOnLongClickListener { sysLong("sys:search", bar); true }
        f.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL).apply { setMargins(dp(6), dp(4), dp(6), dp(4)) })
        return f
    }

    /** Đồng hồ kiểu Microsoft Launcher: ngày ở trên, giờ và phút xếp 2 dòng. */
    private fun buildClock(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(0, dp(18), 0, dp(4))
        val date = TextClock(this)
        date.format24Hour = "EEEE, d 'thg' M"
        date.format12Hour = "EEEE, d 'thg' M"
        date.textSize = 15f
        date.setTextColor(Color.WHITE)
        shadow(date)
        box.addView(date)
        val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
        if (prefs.clockStyle == 0) {
            for (f in listOf("HH", "mm")) {
                val t = TextClock(this)
                t.format24Hour = f
                t.format12Hour = if (f == "HH") "hh" else f
                t.textSize = 76f
                t.typeface = light
                t.includeFontPadding = false
                t.setTextColor(Color.WHITE)
                shadow(t)
                box.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = -dp(6) })
            }
        } else {
            val t = TextClock(this)
            t.format24Hour = "HH:mm"
            t.format12Hour = "h:mm"
            t.textSize = 62f
            t.typeface = light
            t.setTextColor(Color.WHITE)
            shadow(t)
            box.addView(t)
        }
        box.setOnClickListener {
            try { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) } catch (e: Exception) {}
        }
        return box
    }

    private fun addPageView(): Int {
        val n = model.addPage()
        if (n < 0) { toast("Tối đa ${HomeModel.MAX_PAGES} trang"); return -1 }
        pagesAdapter.add(buildHomePage(n))
        buildDots()
        return n
    }

    private fun syncPages() {
        while (model.pageCount() > pageGrids.size) pagesAdapter.add(buildHomePage(pageGrids.size))
    }

    // ================================================================ menu nổi (kiểu Microsoft)

    private fun dismissPopup() {
        val v = popupView ?: return
        popupView = null
        v.animate().alpha(0f).setDuration(120).withEndAction {
            overlay.removeView(v)
            if (overlay.childCount == 0) overlay.visibility = View.GONE
        }.start()
    }

    /**
     * Menu nổi ngay trong launcher (không phải cửa sổ riêng) nên vẫn kéo được icon đi
     * trong lúc menu đang hiện — kéo là menu tự đóng.
     */
    private fun showPopup(anchor: View, shortcuts: List<Pair<String, () -> Unit>>, actions: List<PopAction>) {
        popupView?.let { overlay.removeView(it) }
        popupView = null
        val scrim = FrameLayout(this)
        scrim.isClickable = true
        scrim.setOnClickListener { dismissPopup() }

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = round(if (dark) 0xF2232428.toInt() else 0xF8FFFFFF.toInt(), 20)
        card.elevation = dp(10).toFloat()
        card.setPadding(dp(6), dp(6), dp(6), dp(6))
        card.isClickable = true
        for ((label, fn) in shortcuts) {
            val t = TextView(this)
            t.text = label
            val sc = LineIcon("shortcut", fg)
            sc.setBounds(0, 0, dp(18), dp(18))
            t.setCompoundDrawables(sc, null, null, null)
            t.compoundDrawablePadding = dp(12)
            t.textSize = 14f
            t.setTextColor(fg)
            t.maxLines = 1
            t.setPadding(dp(14), dp(11), dp(14), dp(11))
            t.background = ripple()
            t.setOnClickListener { dismissPopup(); fn() }
            card.addView(t, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        if (shortcuts.isNotEmpty() && actions.isNotEmpty()) {
            val div = View(this)
            div.setBackgroundColor(if (dark) 0x22FFFFFF else 0x22000000)
            card.addView(div, LinearLayout.LayoutParams(MATCH, 1).apply { topMargin = dp(4); bottomMargin = dp(4) })
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (a in actions) {
            val b = LinearLayout(this)
            b.orientation = LinearLayout.VERTICAL
            b.gravity = Gravity.CENTER
            b.background = ripple()
            b.setPadding(dp(4), dp(8), dp(4), dp(8))
            val ic = ImageView(this)
            ic.setImageDrawable(LineIcon(a.icon, fg))
            val lb = TextView(this)
            lb.text = a.label
            lb.textSize = 10.5f
            lb.gravity = Gravity.CENTER
            lb.maxLines = 2
            lb.setTextColor(fg)
            lb.alpha = 0.85f
            b.addView(ic, LinearLayout.LayoutParams(dp(22), dp(22)))
            b.addView(lb, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(5) })
            b.setOnClickListener { dismissPopup(); a.run() }
            row.addView(b, LinearLayout.LayoutParams(dp(66), WRAP))
        }
        card.addView(row)
        scrim.addView(card, FrameLayout.LayoutParams(WRAP, WRAP))
        overlay.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.visibility = View.VISIBLE
        popupView = scrim

        val maxW = (root.width - dp(16)).coerceAtLeast(dp(200))
        card.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
        val cw = card.measuredWidth
        val ch = card.measuredHeight
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        val ax = loc[0] - rl[0]
        val ay = loc[1] - rl[1]
        val x = (ax + anchor.width / 2 - cw / 2).coerceIn(dp(8), (root.width - cw - dp(8)).coerceAtLeast(dp(8)))
        var y = ay - ch - dp(8)
        val below = y < insetTop + dp(8)
        if (below) y = ay + anchor.height + dp(8)
        card.translationX = x.toFloat()
        card.translationY = y.toFloat().coerceAtMost((root.height - ch - insetBottom - dp(8)).toFloat())
        card.pivotX = (ax + anchor.width / 2 - x).toFloat()
        card.pivotY = if (below) 0f else ch.toFloat()
        card.alpha = 0f
        card.scaleX = 0.85f
        card.scaleY = 0.85f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160)
            .setInterpolator(OvershootInterpolator(1.2f)).start()
    }

    private fun shortcutsFor(a: AppInfo): List<Pair<String, () -> Unit>> {
        val out = ArrayList<Pair<String, () -> Unit>>()
        try {
            if (la.hasShortcutHostPermission()) {
                val q = LauncherApps.ShortcutQuery()
                    .setPackage(a.component.packageName)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                val list: List<ShortcutInfo> = la.getShortcuts(q, a.user) ?: emptyList()
                for (s in list.filter { it.isEnabled }.take(4)) {
                    out.add((s.shortLabel ?: s.id).toString() to {
                        try { la.startShortcut(s, null, null); closeDrawer(false) } catch (e: Exception) { toast("Không mở được lối tắt") }
                    })
                }
            }
        } catch (e: Exception) {}
        return out
    }

    /** Menu nhấn giữ app. where = "home" | "drawer" | "dock" | "folder:<id>" */
    private fun appMenu(a: AppInfo, anchor: View, where: String) {
        val locked = prefs.lockLayout
        val acts = ArrayList<PopAction>()
        acts.add(PopAction("trash", "Gỡ cài đặt") { uninstall(a) })
        if (where == "home" && !locked) acts.add(PopAction("select", "Chọn") { enterSelect(a.key) })
        acts.add(PopAction("edit", "Sửa") { editApp(a) })
        when {
            where == "home" && !locked -> acts.add(PopAction("close", "Bỏ khỏi MH") { model.removeEverywhere(listOf(a.key)); bindApps() })
            where == "drawer" && !locked -> acts.add(PopAction("addhome", "Ra MH chính") { addToHome(a) })
            where == "dock" && !locked -> acts.add(PopAction("close", "Bỏ khỏi đế") {
                dockRemove(listOf(a.key)); bindApps()
            })
            where.startsWith("folder:") -> acts.add(PopAction("out", "Bỏ ra") {
                val id = where.removePrefix("folder:")
                removeFromFolder(id, listOf(a.key), true)
            })
        }
        acts.add(PopAction("more", "Thêm") { moreMenu(a, where) })
        showPopup(anchor, shortcutsFor(a), acts)
    }

    private fun moreMenu(a: AppInfo, where: String) {
        val dockL = dockKeys()
        val labels = ArrayList<String>()
        val runs = ArrayList<() -> Unit>()
        fun add(l: String, r: () -> Unit) { labels.add(l); runs.add(r) }
        if (!prefs.lockLayout) {
            if (model.findPage(a.key) < 0 && !where.startsWith("folder:")) add("Thêm vào màn hình chính") { addToHome(a) }
            add("Thêm vào thư mục…") { addToFolder(a) }
            if (a.key in dockL) add("Bỏ khỏi đế") { dockRemove(listOf(a.key)); bindApps() }
            else if (dockL.size < dockCount()) add("Thêm vào đế") { dockAdd(a.key); bindApps() }
        }
        add("Ẩn ứng dụng") {
            prefs.hidden = prefs.hidden + a.key
            toast("Đã ẩn ${a.label}. Xem lại trong ngăn ứng dụng → ⋮ → App ẩn.")
            bindApps()
        }
        add("Thông tin ứng dụng") {
            try { la.startAppDetailsActivity(a.component, a.user, null, null) } catch (e: Exception) {}
        }
        AlertDialog.Builder(this)
            .setTitle(a.label)
            .setItems(labels.toTypedArray()) { _, w -> runs[w]() }
            .show()
    }

    private fun uninstall(a: AppInfo) {
        try {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.component.packageName)))
        } catch (e: Exception) { toast("Không thể gỡ ứng dụng này") }
    }

    private fun addToHome(a: AppInfo) {
        val p = model.place(a.key, 1, 1, currentPage())
        if (p < 0) { toast("Không còn chỗ trống"); return }
        syncPages()
        bindApps()
        toast("Đã thêm ${a.label} vào trang ${p + 1}")
    }

    /** Sửa app: đổi tên và đổi biểu tượng riêng (chọn từ gói icon). */
    private fun editApp(a: AppInfo) {
        AlertDialog.Builder(this)
            .setTitle("Sửa ${a.label}")
            .setItems(arrayOf("Đổi tên", "Đổi biểu tượng", "Khôi phục mặc định")) { _, w ->
                when (w) {
                    0 -> prompt("Đổi tên (để trống = tên gốc)", a.label) { n ->
                        prefs.setCustomName(a.key, n); reload()
                    }
                    1 -> pickIconFor(a)
                    2 -> {
                        prefs.setCustomName(a.key, null)
                        prefs.setIconFor(a.key, "")
                        bumpIcons()
                    }
                }
            }
            .show()
    }

    private fun bumpIcons() {
        prefs.sp.edit().putInt("iconEdits", prefs.sp.getInt("iconEdits", 0) + 1).apply()
        reload()
    }

    private fun pickIconFor(a: AppInfo) {
        Thread {
            val packs = IconPack.installed(this).filter {
                try { IconPack(this, it.first).icon(a.component) != null } catch (e: Exception) { false }
            }
            runOnUiThread {
                val names = arrayOf("Biểu tượng gốc của app") + packs.map { "Gói: " + it.second }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn biểu tượng mới")
                    .setItems(names) { _, w ->
                        prefs.setIconFor(a.key, if (w == 0) "-" else packs[w - 1].first)
                        bumpIcons()
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
                if (packs.isEmpty()) toast("Không có gói icon nào có biểu tượng cho app này")
            }
        }.start()
    }

    private fun folderMenu(a: AppInfo, anchor: View) {
        val id = a.folderId ?: return
        val acts = ArrayList<PopAction>()
        acts.add(PopAction("folder", "Mở") { openFolder(id, anchor) })
        if (!prefs.lockLayout) {
            acts.add(PopAction("plus", "Thêm app") { addAppsToFolderDialog(id) })
            acts.add(PopAction("edit", "Đổi tên") { renameFolder(id) })
            acts.add(PopAction("select", "Chọn") { enterSelect(a.key) })
            acts.add(PopAction("out", "Giải tán") { deleteFolder(id, true); bindApps() })
        }
        showPopup(anchor, emptyList(), acts)
    }

    // ================================================================ chế độ tổng quan (overview)

    private fun overviewButton(icon: String, label: String, click: () -> Unit): LinearLayout {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.gravity = Gravity.CENTER
        b.background = ripple()
        b.setPadding(dp(6), dp(8), dp(6), dp(8))
        val i = ImageView(this)
        i.setImageDrawable(LineIcon(icon, Color.WHITE))
        i.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
        i.setPadding(dp(13), dp(13), dp(13), dp(13))
        val t = TextView(this)
        t.text = label
        t.textSize = 12f
        t.gravity = Gravity.CENTER
        t.setTextColor(Color.WHITE)
        shadow(t)
        b.addView(i, LinearLayout.LayoutParams(dp(50), dp(50)))
        b.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        b.setOnClickListener { click() }
        return b
    }

    private fun buildOverviewTop(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        val lp = { LinearLayout.LayoutParams(0, WRAP, 1f) }
        bar.addView(overviewButton("home", "Trang chính") {
            prefs.homePage = currentPage()
            toast("Đã đặt trang ${currentPage() + 1} làm trang chính")
        }, lp())
        bar.addView(overviewButton("pages", "Thêm trang") {
            val p = addPageView()
            if (p >= 0) pager.setCurrentItem(homeStart + p, true)
        }, lp())
        bar.addView(overviewButton("trash", "Xóa trang") { confirmDeletePage(currentPage()) }, lp())
        bar.visibility = View.GONE
        return bar
    }

    private fun buildOverviewBottom(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        val lp = { LinearLayout.LayoutParams(0, WRAP, 1f) }
        bar.addView(overviewButton("widgets", "Tiện ích") { exitOverview(); pickWidget(currentPage()) }, lp())
        bar.addView(overviewButton("image", "Hình nền") { exitOverview(); wallpaperMenu() }, lp())
        bar.addView(overviewButton("folderplus", "Thư mục") { exitOverview(); newFolderDialog() }, lp())
        bar.addView(overviewButton("sparkle", "Tự gom") { exitOverview(); autoGroupDialog() }, lp())
        bar.addView(overviewButton("gear", "Cài đặt") {
            exitOverview(); startActivity(Intent(this, SettingsActivity::class.java))
        }, lp())
        bar.visibility = View.GONE
        return bar
    }

    private fun enterOverview() {
        if (overview || drawer.visibility == View.VISIBLE) return
        overview = true
        showPill(false)
        if (selecting) exitSelect()
        if (pager.currentItem < homeStart) pager.setCurrentItem(homeStart, false)
        pagerBox.foreground = GradientDrawable().apply {
            setStroke(dp(2), 0xCCFFFFFF.toInt()); cornerRadius = dp(24).toFloat()
        }
        pagerBox.pivotX = pagerBox.width / 2f
        pagerBox.pivotY = pagerBox.height * 0.32f
        pagerBox.animate().scaleX(0.7f).scaleY(0.7f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
        refreshStrip()
        pageStrip.alpha = 0f
        pageStrip.visibility = View.VISIBLE
        pageStrip.animate().alpha(1f).setDuration(220).start()
        dock.animate().alpha(0f).setDuration(160).start()
        for (v in listOf(overviewTop, overviewBottom)) {
            v.alpha = 0f
            v.visibility = View.VISIBLE
            v.animate().alpha(1f).setDuration(220).start()
        }
        buildDots()
    }

    private fun exitOverview() {
        if (!overview) return
        overview = false
        showPill(true)
        pagerBox.foreground = null
        pagerBox.animate().scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(DecelerateInterpolator()).start()
        pageStrip.animate().alpha(0f).setDuration(150).withEndAction { pageStrip.visibility = View.GONE }.start()
        dock.animate().alpha(1f).setDuration(200).start()
        for (v in listOf(overviewTop, overviewBottom)) {
            v.animate().alpha(0f).setDuration(160).withEndAction { v.visibility = View.GONE }.start()
        }
        buildDots()
    }

    // ================================================================ kéo đổi thứ tự trang

    private fun pageThumb(p: Int, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cw = w / prefs.cols.toFloat()
        val ch = h / prefs.rows.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0x55FFFFFF
        for (cell in model.load(p)) {
            val l = cell.c * cw
            val t = cell.r * ch
            if (cell.key.startsWith("w:")) {
                c.drawRoundRect(RectF(l + 2, t + 2, l + cell.sx * cw - 2, t + cell.sy * ch - 2), 8f, 8f, paint)
                continue
            }
            val a = item(cell.key) ?: continue
            val sz = minOf(cw, ch) * 0.7f
            val d = a.icon.constantState?.newDrawable(resources)?.mutate() ?: continue
            val x = l + (cw - sz) / 2f
            val y = t + (ch - sz) / 2f
            d.setBounds(x.toInt(), y.toInt(), (x + sz).toInt(), (y + sz).toInt())
            d.draw(c)
        }
        return bmp
    }

    private fun refreshStrip() {
        stripOrder.clear()
        for (i in 0 until model.pageCount()) stripOrder.add(i)
        pageStrip.adapter?.notifyDataSetChanged()
    }

    /** Dải ảnh thu nhỏ các trang trong chế độ tổng quan: chạm để tới trang, nhấn giữ rồi kéo để đổi thứ tự. */
    private fun buildPageStrip(): RecyclerView {
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rv.clipToPadding = false
        rv.setPadding(dp(16), 0, dp(16), 0)
        rv.overScrollMode = View.OVER_SCROLL_NEVER
        val cardW = dp(64)
        val cardH = (cardW * 1.55f).toInt()
        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = stripOrder.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val box = LinearLayout(this@MainActivity)
                box.orientation = LinearLayout.VERTICAL
                box.gravity = Gravity.CENTER_HORIZONTAL
                box.setPadding(dp(5), dp(4), dp(5), dp(4))
                val img = ImageView(this@MainActivity)
                img.id = View.generateViewId()
                img.setPadding(dp(4), dp(4), dp(4), dp(4))
                box.addView(img, LinearLayout.LayoutParams(cardW, cardH))
                val lab = TextView(this@MainActivity)
                lab.textSize = 11f
                lab.setTextColor(Color.WHITE)
                lab.gravity = Gravity.CENTER
                shadow(lab)
                box.addView(lab, LinearLayout.LayoutParams(cardW, WRAP).apply { topMargin = dp(4) })
                box.tag = img to lab
                return object : RecyclerView.ViewHolder(box) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                @Suppress("UNCHECKED_CAST")
                val tags = holder.itemView.tag as Pair<ImageView, TextView>
                val img = tags.first
                val lab = tags.second
                val page = stripOrder[position]
                val cur = page == currentPage()
                img.background = GradientDrawable().apply {
                    setColor(0x33FFFFFF); cornerRadius = dp(10).toFloat()
                    setStroke(dp(if (cur) 2 else 1), if (cur) Color.WHITE else 0x55FFFFFF)
                }
                img.setImageBitmap(pageThumb(page, cardW - dp(8), cardH - dp(8)))
                lab.text = (if (page == prefs.homePage) "⌂ " else "") + "Trang ${position + 1}"
                holder.itemView.setOnClickListener { pager.setCurrentItem(homeStart + page, true) }
            }
        }
        rv.adapter = adapter
        val cb = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
            override fun onMove(r: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val f = vh.bindingAdapterPosition
                val t = target.bindingAdapterPosition
                if (f < 0 || t < 0) return false
                java.util.Collections.swap(stripOrder, f, t)
                adapter.notifyItemMoved(f, t)
                haptic(r)
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                    haptic(vh.itemView)
                    vh.itemView.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
                }
            }
            override fun clearView(r: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(r, vh)
                vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                r.post { applyPageOrder() }
            }
        }
        ItemTouchHelper(cb).attachToRecyclerView(rv)
        rv.visibility = View.GONE
        return rv
    }

    private fun applyPageOrder() {
        if (stripOrder == (0 until stripOrder.size).toList()) return
        val order = ArrayList(stripOrder)
        val oldCur = currentPage()
        model.reorder(order)
        prefs.homePage = order.indexOf(prefs.homePage).coerceAtLeast(0)
        val newCur = order.indexOf(oldCur).coerceAtLeast(0)
        buildUi(newCur)
        bindApps()
        root.post { enterOverview() }
        toast("Đã đổi thứ tự trang")
    }

    private fun wallpaperMenu() {
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền"))
        } catch (e: Exception) { toast("Không mở được trình chọn hình nền") }
    }

    private fun confirmDeletePage(page: Int) {
        if (model.pageCount() <= 1) { toast("Cần giữ ít nhất 1 trang"); return }
        AlertDialog.Builder(this)
            .setMessage("Xóa trang ${page + 1}? Ứng dụng trên trang này chỉ bị gỡ khỏi màn hình chính, vẫn còn trong ngăn ứng dụng.")
            .setPositiveButton("Xóa") { _, _ ->
                for (k in model.deletePage(page)) {
                    val wid = k.removePrefix("w:").toIntOrNull() ?: continue
                    widgetViews.remove(wid)
                    try { host.deleteAppWidgetId(wid) } catch (e: Exception) {}
                }
                if (prefs.homePage >= model.pageCount()) prefs.homePage = 0
                buildUi((page - 1).coerceAtLeast(0))
                bindApps()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ================================================================ chọn nhiều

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
        row.addView(barButton("Chuyển trang") { moveSelectedDialog() }, lp())
        row.addView(barButton("Gom thư mục") { folderSelectedDialog() }, lp())
        row.addView(barButton("Gỡ") { model.removeEverywhere(selected.toList()); exitSelect() }, lp())
        row.addView(barButton("Xong") { exitSelect() }, lp())
        bar.addView(row)
        bar.visibility = View.GONE
        return bar
    }

    private fun enterSelect(first: String?) {
        if (prefs.lockLayout) { toast("Bố cục đang khóa. Mở khóa trong Cài đặt COMFY."); return }
        if (drawer.visibility == View.VISIBLE) closeDrawer(false)
        selecting = true
        selected.clear()
        if (first != null) selected.add(first)
        selectBar.visibility = View.VISIBLE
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
        val names = (1..n).map { "Trang $it" } + "+  Trang mới"
        AlertDialog.Builder(this)
            .setTitle("Chuyển ${selected.size} mục sang")
            .setItems(names.toTypedArray()) { _, w ->
                val target = if (w < n) w else addPageView()
                if (target < 0) return@setItems
                if (placeGroup(selected.toList(), target, 0, 0, null)) {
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

    private fun placeGroup(keys: List<String>, page: Int, r: Int, c: Int, info: DragInfo?): Boolean {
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
        if (info != null) detachSource(info) else model.removeEverywhere(keys)
        val fresh = model.load(page)
        fresh.addAll(placed)
        model.save(page, fresh)
        bindApps()
        return true
    }

    // ================================================================ kéo thả theo ô

    private fun startDrag(keys0: List<String>, v: View, fromDrawer: Boolean, fromDock: Boolean, fromFolder: String?) {
        val first = keys0.first()
        val keys = if (!fromDrawer && !fromDock && fromFolder == null && selecting && first in selected) selected.toList() else keys0
        var spanX = 1
        var spanY = 1
        if (keys.size == 1 && !fromDrawer && !fromDock && fromFolder == null) {
            model.findCell(first)?.second?.let { spanX = it.sx; spanY = it.sy }
        }
        val vl = IntArray(2)
        v.getLocationOnScreen(vl)
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        val info = DragInfo(keys, fromDrawer, fromDock, fromFolder,
            (vl[0] - rl[0] + v.width / 2).toFloat(), (vl[1] - rl[1] + v.height / 2).toFloat(), spanX, spanY)
        dragMoved = false
        dragSource = v
        try {
            v.startDragAndDrop(ClipData.newPlainText("comfy", first), View.DragShadowBuilder(v), info, 0)
        } catch (e: Exception) {}
    }

    private fun onDrag(e: DragEvent): Boolean {
        val info = e.localState as? DragInfo ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return true
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (!dragMoved && hypot(e.x - info.sx, e.y - info.sy) > dp(24)) {
                    dragMoved = true
                    dragSource?.animate()?.alpha(0.15f)?.setDuration(120)?.start()
                    dismissPopup()
                    closeResize()
                    if (info.provider != null) { widgetGalleryScrim?.let { closeOverlay(it) }; widgetGalleryScrim = null }
                    if (info.fromDrawer) closeDrawer(true)
                    if (info.fromFolder != null) closeFolder()
                    if (overview) exitOverview()
                    if (pager.currentItem < homeStart) pager.setCurrentItem(homeStart, true)
                    showDropBar(info)
                }
                if (dragMoved) {
                    if (hoverDropBar(e.x, e.y)) {
                        pageGrids.forEach { it.highlight = null }
                        clearFolderArm()
                    } else {
                        edgeCheck(e.x)
                        hover(info, e.x, e.y)
                    }
                }
            }
            DragEvent.ACTION_DROP -> if (dragMoved) drop(info, e.x, e.y)
            DragEvent.ACTION_DRAG_ENDED -> {
                dragSource?.animate()?.cancel()
                dragSource?.alpha = 1f
                dragSource = null
                main.removeCallbacks(flipRunnable)
                flipDir = 0
                pageGrids.forEach { it.highlight = null }
                dock.alpha = 1f
                dropBar.visibility = View.GONE
                widgetGalleryScrim = null
                clearFolderArm()
                if (dragMoved) {
                    dragMoved = false
                    if (selecting) exitSelect() else bindApps()
                }
            }
        }
        return true
    }

    private fun dropZone(icon: String, label: String): LinearLayout {
        val z = LinearLayout(this)
        z.orientation = LinearLayout.HORIZONTAL
        z.gravity = Gravity.CENTER
        z.background = round(0xCC202124.toInt(), 28)
        val i = ImageView(this)
        i.setImageDrawable(LineIcon(icon, Color.WHITE))
        z.addView(i, LinearLayout.LayoutParams(dp(20), dp(20)))
        val t = TextView(this)
        t.text = label
        t.textSize = 14f
        t.setTextColor(Color.WHITE)
        t.setPadding(dp(10), 0, 0, 0)
        z.addView(t)
        return z
    }

    private fun inView(v: View, x: Float, y: Float): Boolean {
        if (v.visibility != View.VISIBLE || v.width == 0) return false
        val (lx, ly) = toLocal(v, x, y)
        return lx >= 0 && ly >= 0 && lx <= v.width && ly <= v.height
    }

    private fun showDropBar(info: DragInfo) {
        val single = info.keys.size == 1 && info.provider == null && !info.keys[0].startsWith("f:") && !info.keys[0].startsWith("w:") && !info.keys[0].startsWith("sys:")
        dropUninstall.visibility = if (single) View.VISIBLE else View.GONE
        dropBar.alpha = 0f
        dropBar.visibility = View.VISIBLE
        dropBar.animate().alpha(1f).setDuration(150).start()
    }

    private fun hoverDropBar(x: Float, y: Float): Boolean {
        val onR = inView(dropRemove, x, y)
        val onU = inView(dropUninstall, x, y)
        dropRemove.background = round(if (onR) 0xE6E53935.toInt() else 0xCC202124.toInt(), 28)
        dropUninstall.background = round(if (onU) 0xE6E53935.toInt() else 0xCC202124.toInt(), 28)
        return onR || onU
    }

    private fun edgeCheck(x: Float) {
        val edge = dp(26)
        val dir = when {
            x < edge -> -1
            x > root.width - edge -> 1
            else -> 0
        }
        if (dir != flipDir) {
            flipDir = dir
            main.removeCallbacks(flipRunnable)
            if (dir != 0) main.postDelayed(flipRunnable, 500)
        }
    }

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
        haptic()
        pager.setCurrentItem(homeStart + target, true)
        main.postDelayed(flipRunnable, 900)
    }

    private fun currentGrid(): CellGrid? {
        val p = pager.currentItem - homeStart
        return if (p < 0) null else pageGrids.getOrNull(p)
    }

    private fun toLocal(g: View, x: Float, y: Float): Pair<Float, Float> {
        val gl = IntArray(2)
        g.getLocationOnScreen(gl)
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        return Pair(x + rl[0] - gl[0], y + rl[1] - gl[1])
    }

    private fun overDock(x: Float, y: Float): Boolean {
        if (dock.visibility != View.VISIBLE || dock.width == 0) return false
        val (lx, ly) = toLocal(dock, x, y)
        return lx >= 0 && ly >= -dp(10) && lx <= dock.width && ly <= dock.height + dp(10)
    }

    private fun targetCell(g: CellGrid, info: DragInfo, x: Float, y: Float): Pair<Int, Int> {
        val (gx0, gy0) = toLocal(g, x, y)
        // ngón tay nằm giữa widget → tính ô góc trên-trái từ tâm
        val gx = gx0 - (info.spanX - 1) * g.cellW() / 2f
        val gy = gy0 - (info.spanY - 1) * g.cellH() / 2f
        val (r, c) = g.cellAt(gx, gy)
        return r.coerceAtMost(prefs.rows - info.spanY).coerceAtLeast(0) to
            c.coerceAtMost(prefs.cols - info.spanX).coerceAtLeast(0)
    }

    private fun hover(info: DragInfo, x: Float, y: Float) {
        val g = currentGrid()
        pageGrids.forEach { if (it !== g) it.highlight = null }
        val isApps = info.keys.all { !it.startsWith("w:") && !it.startsWith("f:") && !it.startsWith("sys:") }
        if (isApps && overDock(x, y)) {
            g?.highlight = null
            dock.alpha = 0.6f
            return
        }
        dock.alpha = 1f
        if (g == null) return
        val (r, c) = targetCell(g, info, x, y)
        val page = pager.currentItem - homeStart
        val l = model.load(page)
        val except = info.keys.toSet()
        val occ = model.occupant(l, r, c, except)
        val isBig = info.keys.size == 1 && (info.keys[0].startsWith("w:") || info.keys[0].startsWith("sys:") || info.provider != null)
        val dragPureApp = info.keys.size == 1 && info.provider == null &&
            !info.keys[0].startsWith("w:") && !info.keys[0].startsWith("sys:") && !info.keys[0].startsWith("f:")
        // Chỉ gom thư mục khi GIỮ icon đứng yên một lúc (dwell) — tránh vừa kéo qua đã thành thư mục
        val canFold = dragPureApp && info.spanX == 1 && info.spanY == 1 && occ != null && !occ.key.startsWith("w:")
        if (canFold) {
            if (folderHoverKey != occ!!.key) {
                folderHoverKey = occ.key
                folderArmed = false
                main.removeCallbacks(folderArmRunnable)
                main.postDelayed(folderArmRunnable, 460)
            }
        } else clearFolderArm()
        g.highlightColor = when {
            canFold && folderArmed -> 0x664CAF50
            model.fits(l, r, c, info.spanX, info.spanY, except) -> 0x554F8CFF
            isBig && canPush(l, Cell(r, c, info.spanX, info.spanY, info.keys[0]), except) -> 0x554F8CFF
            canFold -> 0x554F8CFF
            info.keys.size > 1 -> 0x554F8CFF
            else -> 0x55FF4D4F
        }
        g.highlight = Rect(c, r, c + info.spanX, r + info.spanY)
    }

    /** Gỡ các mục đang kéo khỏi nơi chúng xuất phát (trang, đế, thư mục). */
    private fun detachSource(info: DragInfo) {
        val fid = info.fromFolder
        if (fid != null) removeFromFolder(fid, info.keys, false)
        if (info.fromDock) dockRemove(info.keys)
        model.removeEverywhere(info.keys)
    }

    private fun drop(info: DragInfo, x: Float, y: Float) {
        val keys = info.keys
        // Kéo widget từ kho ra: đặt đúng ô thả rồi mới gắn
        if (info.provider != null) {
            val page = pager.currentItem - homeStart
            if (page < 0) return
            val g = pageGrids.getOrNull(page) ?: return
            val (r, c) = targetCell(g, info, x, y)
            pendingR = r; pendingC = c
            bindWidget(info.provider, page)
            return
        }
        // Thả vào "Xóa" / "Gỡ cài đặt"
        if (inView(dropUninstall, x, y) && keys.size == 1 && !keys[0].startsWith("sys:")) {
            appMap[keys[0]]?.let { uninstall(it) }
            return
        }
        if (inView(dropRemove, x, y)) {
            if (info.fromDrawer) return
            for (k in keys) {
                if (k.startsWith("w:")) {
                    val wid = k.removePrefix("w:").toIntOrNull()
                    if (wid != null) { widgetViews.remove(wid); try { host.deleteAppWidgetId(wid) } catch (e: Exception) {} }
                }
                if (k == "sys:clock") { prefs.showClock = false; prefs.sysClockOn = false }
                if (k == "sys:search") { prefs.showSearch = false; prefs.sysSearchOn = false }
            }
            detachSource(info)
            bindApps()
            haptic()
            return
        }
        val appKeys = keys.filter { !it.startsWith("f:") && !it.startsWith("w:") }

        // Thả vào đế (dock)
        if (appKeys.size == keys.size && overDock(x, y)) {
            val slots = dockSlots()
            val (lx, _) = toLocal(dock, x, y)
            val idx = ((lx / dock.width.coerceAtLeast(1)) * dockCount()).toInt().coerceIn(0, dockCount() - 1)
            if (info.fromDock && keys.size == 1) {
                // đổi chỗ trong đế
                val cur = slots.indexOf(keys[0])
                if (cur >= 0) { slots[cur] = slots[idx]; slots[idx] = keys[0]; saveDock(slots); bindApps() }
                return
            }
            // chọn ô trống gần chỗ thả nhất
            val free = slots.indices.filter { slots[it] == "-" || slots[it] in keys }.sortedBy { abs(it - idx) }
            if (free.size < keys.size) { toast("Đế đã đầy (${dockCount()} ô)"); return }
            detachSource(info)
            val fresh = dockSlots()
            for (i in fresh.indices) if (fresh[i] in keys) fresh[i] = "-"
            keys.forEachIndexed { n, k -> fresh[free[n]] = k }
            saveDock(fresh)
            bindApps()
            return
        }

        val page = pager.currentItem - homeStart
        if (page < 0) return
        val g = pageGrids.getOrNull(page) ?: return
        val (r, c) = targetCell(g, info, x, y)
        val except = keys.toSet()
        val l = model.load(page)
        val occ = model.occupant(l, r, c, except)

        val isBig = keys.size == 1 && (keys[0].startsWith("w:") || keys[0].startsWith("sys:"))
        if (isBig) {
            if (model.fits(l, r, c, info.spanX, info.spanY, except)) {
                detachSource(info)
                val fresh = model.load(page)
                fresh.add(Cell(r, c, info.spanX, info.spanY, keys[0]))
                model.save(page, fresh)
                bindApps()
            } else if (canPush(l, Cell(r, c, info.spanX, info.spanY, keys[0]), except)) {
                detachSource(info)
                placeWithPush(page, keys[0], r, c, info.spanX, info.spanY)
            } else toast("Không đủ chỗ ở đây")
            return
        }

        // 1×1 thả lên ô đang có mục khác
        if (occ != null && !occ.key.startsWith("w:") && info.spanX == 1 && info.spanY == 1 && keys.size == 1) {
            val draggedIsApp = appKeys.isNotEmpty()
            // Chỉ gom thư mục khi người dùng cố ý GIỮ icon (ô đã sáng xanh lá)
            if (draggedIsApp && folderArmed && folderHoverKey == occ.key) {
                if (occ.key.startsWith("f:")) {
                    val id = occ.key.removePrefix("f:")
                    if (info.fromFolder == id) return
                    detachSource(info)
                    addKeysToFolder(id, appKeys)
                    toast("Đã thêm vào ${prefs.folderName(id)}")
                } else {
                    detachSource(info)
                    createFolder(listOf(occ.key) + appKeys, occ.key)
                }
                return
            }
            // Ngược lại: chỉ DI CHUYỂN, dồn các icon khác nhường chỗ (không tự tạo thư mục)
            moveWithReflow(info, page, keys.first(), r, c)
            return
        }

        if (keys.size > 1) { placeGroup(keys, page, r, c, info); return }

        if (!model.fits(l, r, c, info.spanX, info.spanY, except)) {
            moveWithReflow(info, page, keys.first(), r, c)
            return
        }
        detachSource(info)
        val fresh = model.load(page)
        fresh.add(Cell(r, c, info.spanX, info.spanY, keys.first()))
        model.save(page, fresh)
        bindApps()
    }

    /** Di chuyển một mục 1×1 tới ô (r,c) rồi dồn các icon khác nhường chỗ; hết chỗ thì tìm ô trống/trang khác. */
    private fun moveWithReflow(info: DragInfo, page: Int, key: String, r: Int, c: Int) {
        detachSource(info)
        if (!model.reflowInsert(page, key, r, c)) {
            if (model.place(key, 1, 1, page) < 0) toast("Trang đã đầy")
            syncPages()
        }
        bindApps()
    }

    // ================================================================ widget

    /** Kho tiện ích: nhóm theo app, có ảnh xem trước của từng widget và kích thước theo ô. */
    private fun pickWidget(page: Int) {
        val pm = packageManager
        val list: List<AppWidgetProviderInfo> = try { awm.installedProviders } catch (e: Exception) { emptyList() }
        if (list.isEmpty()) { toast("Không tìm thấy tiện ích nào"); return }
        dismissPopup()
        val groups = list.groupBy { it.provider.packageName }.map { (pkg, ws) ->
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
            Triple(pkg, label, ws)
        }.sortedBy { it.second.lowercase() }

        val scrim = FrameLayout(this)
        scrim.setBackgroundColor(if (dark) 0xF2101114.toInt() else 0xF5F3F4F6.toInt())
        scrim.isClickable = true
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, insetTop, 0, insetBottom)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(8), dp(8), dp(16), dp(8))
        val back = ImageView(this)
        back.setImageDrawable(LineIcon("back", fg))
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { closeOverlay(scrim) }
        head.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val title = TextView(this)
        title.text = "Tiện ích"
        title.textSize = 20f
        title.setTextColor(fg)
        title.setPadding(dp(8), 0, 0, 0)
        head.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(head)

        val sv = ScrollView(this)
        val listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        listBox.setPadding(dp(12), 0, dp(12), dp(24))
        sv.addView(listBox)
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scrim.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        val cellW = (resources.displayMetrics.widthPixels - dp(24)) / 2
        for ((pkg, label, ws) in groups) {
            val appHead = LinearLayout(this)
            appHead.orientation = LinearLayout.HORIZONTAL
            appHead.gravity = Gravity.CENTER_VERTICAL
            appHead.setPadding(dp(4), dp(18), 0, dp(8))
            val ai = ImageView(this)
            try { ai.setImageDrawable(pm.getApplicationIcon(pkg)) } catch (e: Exception) {}
            appHead.addView(ai, LinearLayout.LayoutParams(dp(26), dp(26)))
            val at = TextView(this)
            at.text = "$label  ·  ${ws.size}"
            at.textSize = 15f
            at.setTextColor(fg)
            at.typeface = Typeface.DEFAULT_BOLD
            at.setPadding(dp(12), 0, 0, 0)
            appHead.addView(at)
            listBox.addView(appHead)

            val hs = android.widget.HorizontalScrollView(this)
            hs.isHorizontalScrollBarEnabled = false
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            hs.addView(row)
            for (info in ws) {
                val span = spanFor(info)
                val card = LinearLayout(this)
                card.orientation = LinearLayout.VERTICAL
                card.background = round(if (dark) 0xFF1D1E23.toInt() else 0xFFFFFFFF.toInt(), 18)
                card.setPadding(dp(10), dp(10), dp(10), dp(10))
                val pv = FrameLayout(this)
                pv.background = round(if (dark) 0xFF2A2B31.toInt() else 0xFFEDEEF1.toInt(), 12)
                val img = ImageView(this)
                img.scaleType = ImageView.ScaleType.FIT_CENTER
                pv.addView(img, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
                card.addView(pv, LinearLayout.LayoutParams(cellW - dp(30), dp(120)))
                val nm = TextView(this)
                nm.text = info.loadLabel(pm)
                nm.textSize = 13f
                nm.maxLines = 1
                nm.setTextColor(fg)
                nm.setPadding(dp(2), dp(8), 0, 0)
                card.addView(nm, LinearLayout.LayoutParams(cellW - dp(30), WRAP))
                val sz = TextView(this)
                sz.text = "${span.first} × ${span.second} ô"
                sz.textSize = 11f
                sz.setTextColor(fg)
                sz.alpha = 0.6f
                sz.setPadding(dp(2), dp(2), 0, 0)
                card.addView(sz)
                card.setOnClickListener { closeOverlay(scrim); bindWidget(info, page) }
                card.setOnLongClickListener { startWidgetGalleryDrag(info, card, scrim); true }
                row.addView(card, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(10) })
                loadWidgetPreview(info, img, pv)
            }
            listBox.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        overlay.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.visibility = View.VISIBLE
        popupView = scrim
        scrim.alpha = 0f
        scrim.translationY = dp(40).toFloat()
        scrim.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }

    /** Nhấn giữ thẻ widget trong kho rồi kéo thẳng ra màn hình chính. */
    private fun startWidgetGalleryDrag(info: AppWidgetProviderInfo, card: View, scrim: View) {
        val span = spanFor(info)
        val vl = IntArray(2); card.getLocationOnScreen(vl)
        val rl = IntArray(2); root.getLocationOnScreen(rl)
        val di = DragInfo(listOf("w:new"), false, false, null,
            (vl[0] - rl[0] + card.width / 2).toFloat(), (vl[1] - rl[1] + card.height / 2).toFloat(),
            span.first, span.second, info)
        dragMoved = false
        dragSource = null
        widgetGalleryScrim = null
        haptic(card)
        try {
            if (card.startDragAndDrop(ClipData.newPlainText("comfy", "w"), View.DragShadowBuilder(card), di, 0)) {
                // đóng kho ngay để thấy màn hình chính mà thả; bóng widget đã được chụp lại
                closeOverlay(scrim)
            }
        } catch (e: Exception) {}
    }

    /** Ảnh xem trước của widget: ảnh do app cung cấp, hoặc bản xem trước dựng sẵn (Android 12+), hoặc icon app. */
    private fun loadWidgetPreview(info: AppWidgetProviderInfo, img: ImageView, box: FrameLayout) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0) {
            try {
                val rv = android.widget.RemoteViews(info.provider.packageName, info.previewLayout)
                val v = rv.apply(applicationContext, box)
                box.removeAllViews()
                box.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
                return
            } catch (e: Exception) {}
        }
        val density = resources.displayMetrics.densityDpi
        io.execute {
            val d = try { info.loadPreviewImage(this, density) } catch (e: Exception) { null }
                ?: try { info.loadIcon(this, density) } catch (e: Exception) { null }
            main.post { if (d != null) img.setImageDrawable(d) }
        }
    }

    private fun closeOverlay(v: View) {
        if (popupView === v) popupView = null
        v.animate().alpha(0f).setDuration(140).withEndAction {
            overlay.removeView(v)
            if (overlay.childCount == 0) overlay.visibility = View.GONE
        }.start()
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
        val tr = pendingR; val tc = pendingC
        pendingR = -1; pendingC = -1
        val p: Int
        if (tr >= 0) {
            p = pendingPage
            val l = model.load(p)
            val key = "w:$id"
            if (model.fits(l, tr, tc, span.first, span.second, emptySet())) {
                l.add(Cell(tr, tc, span.first, span.second, key)); model.save(p, l)
            } else if (!placeWithPush(p, key, tr, tc, span.first, span.second)) {
                if (model.place(key, span.first, span.second, p) < 0) { toast("Không còn chỗ trống cho widget"); cancelWidget(id); return }
            }
        } else {
            val pp = model.place("w:$id", span.first, span.second, pendingPage)
            if (pp < 0) { toast("Không còn chỗ trống cho widget"); cancelWidget(id); return }
            p = pp
        }
        syncPages()
        bindApps()
        pager.setCurrentItem(homeStart + p, true)
    }

    private fun cancelWidget(id: Int) {
        pendingWidget = -1
        pendingR = -1; pendingC = -1
        try { host.deleteAppWidgetId(id) } catch (e: Exception) {}
    }

    private fun removeWidget(id: Int, key: String) {
        model.removeEverywhere(listOf(key))
        widgetViews.remove(id)
        try { host.deleteAppWidgetId(id) } catch (e: Exception) {}
        bindApps()
    }

    private fun overlaps(a: Cell, b: Cell) =
        a.r < b.r + b.sy && b.r < a.r + a.sy && a.c < b.c + b.sx && b.c < a.c + a.sx

    /** Có thể đặt [t] bằng cách đẩy các app/thư mục bị đè sang chỗ khác không? (không được đè widget khác) */
    private fun canPush(l: List<Cell>, t: Cell, except: Set<String>): Boolean {
        if (t.r < 0 || t.c < 0 || t.r + t.sy > prefs.rows || t.c + t.sx > prefs.cols) return false
        return l.none { it.key !in except && it.key != t.key && it.key.startsWith("w:") && overlaps(it, t) }
    }

    /**
     * Đặt widget vào vùng (r, c, sx, sy) trên trang [p]; các app/thư mục bị đè tự nhảy sang ô trống
     * gần nhất (hết chỗ thì sang trang khác) để nhường chỗ.
     */
    private fun placeWithPush(p: Int, key: String, r: Int, c: Int, sx: Int, sy: Int): Boolean {
        val t = Cell(r, c, sx, sy, key)
        val l = model.load(p).filter { it.key != key }.toMutableList()
        val hit = l.filter { overlaps(it, t) }
        if (hit.any { it.key.startsWith("w:") }) { toast("Không thể đè lên widget khác"); return false }
        l.removeAll(hit.toSet())
        l.add(t)
        val overflow = ArrayList<Cell>()
        for (h in hit) {
            val pos = model.firstFree(l, h.sx, h.sy, emptySet(), h.r * prefs.cols + h.c)
            if (pos != null) l.add(Cell(pos.first, pos.second, h.sx, h.sy, h.key)) else overflow.add(h)
        }
        model.save(p, l)
        for (o in overflow) model.place(o.key, o.sx, o.sy, p)
        syncPages()
        bindApps()
        return true
    }

    private fun closeResize() {
        val v = resizeView ?: return
        resizeView = null
        overlay.removeView(v)
        if (overlay.childCount == 0) overlay.visibility = View.GONE
    }

    /**
     * Khung chỉnh cỡ widget kiểu Nova / Microsoft: kéo 4 cạnh, widget to nhỏ NGAY theo tay
     * (bắt dính từng ô), chỉ nở vào ô trống nên app xung quanh không bị xô lệch. Chạm ra ngoài để xong.
     */
    private fun showResize(id: Int, key: String) {
        dismissPopup()
        closeResize()
        val found = model.findCell(key) ?: return
        val page = found.first
        val grid = pageGrids.getOrNull(page) ?: return
        if (grid.width == 0 || grid.height == 0) return
        val rl = IntArray(2)
        root.getLocationOnScreen(rl)
        val gl = IntArray(2)
        grid.getLocationOnScreen(gl)
        val gx = (gl[0] - rl[0]).toFloat()
        val gy = (gl[1] - rl[1]).toFloat()
        val cw = grid.cellW()
        val ch = grid.cellH()
        // ô hiện tại của widget (cập nhật mỗi khi đổi cỡ)
        val cur = intArrayOf(found.second.r, found.second.c, found.second.sx, found.second.sy)
        val rect = FloatArray(4)
        fun rectFromCur() {
            rect[0] = gx + cur[1] * cw; rect[1] = gy + cur[0] * ch
            rect[2] = gx + (cur[1] + cur[2]) * cw; rect[3] = gy + (cur[0] + cur[3]) * ch
        }
        rectFromCur()

        val scrim = FrameLayout(this)
        scrim.isClickable = true
        scrim.setOnClickListener { closeResize() }
        val frame = View(this)
        frame.background = GradientDrawable().apply {
            setColor(0x1A4F8CFF); setStroke(dp(2), ACCENT); cornerRadius = dp(18).toFloat()
        }
        scrim.addView(frame, FrameLayout.LayoutParams(1, 1))
        val hs = dp(56)
        val handles = (0 until 4).map {
            val hv = FrameLayout(this)
            val dotV = View(this)
            dotV.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(3), ACCENT)
            }
            dotV.elevation = dp(4).toFloat()
            hv.addView(dotV, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            scrim.addView(hv, FrameLayout.LayoutParams(hs, hs))
            hv
        }
        val del = ImageView(this)
        del.setImageDrawable(LineIcon("trash", Color.WHITE))
        del.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6202124.toInt()) }
        del.setPadding(dp(9), dp(9), dp(9), dp(9))
        del.elevation = dp(4).toFloat()
        del.setOnClickListener { closeResize(); removeWidget(id, key) }
        scrim.addView(del, FrameLayout.LayoutParams(dp(40), dp(40)))
        val sizeTag = TextView(this)
        sizeTag.setTextColor(Color.WHITE)
        sizeTag.textSize = 12f
        sizeTag.background = round(0xE6202124.toInt(), 12)
        sizeTag.setPadding(dp(10), dp(4), dp(10), dp(4))
        scrim.addView(sizeTag, FrameLayout.LayoutParams(WRAP, WRAP))

        fun place() {
            frame.layoutParams = FrameLayout.LayoutParams((rect[2] - rect[0]).toInt().coerceAtLeast(1), (rect[3] - rect[1]).toInt().coerceAtLeast(1))
            frame.translationX = rect[0]
            frame.translationY = rect[1]
            val cx = (rect[0] + rect[2]) / 2
            val cy = (rect[1] + rect[3]) / 2
            val pts = listOf(rect[0] to cy, cx to rect[1], rect[2] to cy, cx to rect[3])
            for (i in 0 until 4) {
                handles[i].translationX = pts[i].first - hs / 2f
                handles[i].translationY = pts[i].second - hs / 2f
            }
            del.translationX = (rect[2] - dp(20)).coerceAtMost(root.width - dp(44).toFloat())
            del.translationY = (rect[1] - dp(52)).coerceAtLeast(insetTop.toFloat())
            sizeTag.text = "${cur[2]} × ${cur[3]}"
            sizeTag.translationX = rect[0]
            sizeTag.translationY = (rect[1] - dp(36)).coerceAtLeast(insetTop.toFloat())
        }
        place()

        /** Áp kích thước mới ngay lập tức nếu vùng ô còn trống. */
        fun tryApply(r: Int, c: Int, sx: Int, sy: Int): Boolean {
            if (r == cur[0] && c == cur[1] && sx == cur[2] && sy == cur[3]) return true
            val l = model.load(page)
            if (!model.fits(l, r, c, sx, sy, setOf(key))) return false
            val me = l.firstOrNull { it.key == key } ?: return false
            me.r = r; me.c = c; me.sx = sx; me.sy = sy
            model.save(page, l)
            cur[0] = r; cur[1] = c; cur[2] = sx; cur[3] = sy
            bindPage(page)
            try { grid.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } catch (e: Exception) {}
            return true
        }

        val maxR = gx + prefs.cols * cw
        val maxB = gy + prefs.rows * ch
        handles.forEachIndexed { i, hv ->
            var sx0 = 0f
            var sy0 = 0f
            val start = FloatArray(4)
            hv.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        sx0 = e.rawX; sy0 = e.rawY
                        rectFromCur()
                        System.arraycopy(rect, 0, start, 0, 4)
                        haptic(hv)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx0
                        val dy = e.rawY - sy0
                        when (i) {
                            0 -> rect[0] = (start[0] + dx).coerceIn(gx, maxOf(gx, rect[2] - cw * 0.6f))
                            1 -> rect[1] = (start[1] + dy).coerceIn(gy, maxOf(gy, rect[3] - ch * 0.6f))
                            2 -> rect[2] = (start[2] + dx).coerceIn(minOf(maxR, rect[0] + cw * 0.6f), maxR)
                            3 -> rect[3] = (start[3] + dy).coerceIn(minOf(maxB, rect[1] + ch * 0.6f), maxB)
                        }
                        // bắt dính ô theo cạnh đang kéo, các cạnh khác giữ nguyên
                        var r = cur[0]; var c = cur[1]; var w = cur[2]; var h = cur[3]
                        when (i) {
                            0 -> { val nc = Math.round((rect[0] - gx) / cw).coerceIn(0, cur[1] + cur[2] - 1); w = cur[1] + cur[2] - nc; c = nc }
                            1 -> { val nr = Math.round((rect[1] - gy) / ch).coerceIn(0, cur[0] + cur[3] - 1); h = cur[0] + cur[3] - nr; r = nr }
                            2 -> { val ec = Math.round((rect[2] - gx) / cw).coerceIn(cur[1] + 1, prefs.cols); w = ec - cur[1] }
                            3 -> { val er = Math.round((rect[3] - gy) / ch).coerceIn(cur[0] + 1, prefs.rows); h = er - cur[0] }
                        }
                        val ok = tryApply(r, c, w, h)
                        grid.highlightColor = if (ok) 0x334F8CFF else 0x55FF4D4F
                        grid.highlight = Rect(c, r, c + w, r + h)
                        place()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        grid.highlight = null
                        // khung trượt mượt về đúng ô của widget
                        val from = rect.copyOf()
                        rectFromCur()
                        val to = rect.copyOf()
                        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f)
                        anim.duration = 140
                        anim.addUpdateListener { va ->
                            val f = va.animatedValue as Float
                            for (k in 0 until 4) rect[k] = from[k] + (to[k] - from[k]) * f
                            place()
                        }
                        anim.start()
                    }
                }
                true
            }
        }
        overlay.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.visibility = View.VISIBLE
        resizeView = scrim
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

    // ================================================================ thư mục

    private fun newFolderId() = SystemClock.elapsedRealtime().toString(36) + (0..999).random()

    private fun allFolders(): List<String> = model.allKeys().filter { it.startsWith("f:") }

    private fun chooseFolder(title: String, done: (String?) -> Unit) {
        val folders = allFolders()
        val names = folders.map { prefs.folderName(it.removePrefix("f:")) } + "+  Thư mục mới"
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

    /** Bỏ app khỏi thư mục; toHome = đặt ra màn hình chính. Thư mục rỗng sẽ tự xóa. */
    private fun removeFromFolder(id: String, keys: List<String>, toHome: Boolean) {
        val l = prefs.list("fa_$id")
        l.removeAll(keys.toSet())
        prefs.setList("fa_$id", l)
        if (toHome) {
            val p = model.findPage("f:$id").coerceAtLeast(0)
            for (k in keys) if (model.place(k, 1, 1, p) < 0) toast("Không còn chỗ trống")
            syncPages()
        }
        if (l.isEmpty()) deleteFolder(id, false)
        if (openFolderId == id) closeFolder()
        bindApps()
    }

    private fun createFolder(members: List<String>, atKey: String?, name: String? = null) {
        val id = newFolderId()
        val auto = Categories.dominant(members.mapNotNull { appMap[it] })
        prefs.setFolderName(id, name ?: auto ?: "Thư mục")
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
        haptic()
        toast("Đã tạo thư mục \"${prefs.folderName(id)}\"")
        suggestForFolder(id)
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

    /** Gom các app cùng nhóm (ngân hàng, mạng xã hội, mua sắm…) thành thư mục đặt sẵn ra màn hình chính. */
    private fun suggestGroups(): List<Pair<String, List<AppInfo>>> {
        val inFolders = allFolders().flatMap { prefs.list("fa_" + it.removePrefix("f:")) }.toSet()
        val dockKeys = prefs.list("dock").toSet()
        return apps.filter { it.cat != null && it.key !in prefs.hidden && it.key !in inFolders && it.key !in dockKeys }
            .groupBy { it.cat!! }
            .filter { it.value.size >= 2 }
            .map { it.key to it.value }
            .sortedByDescending { it.second.size }
    }

    private fun autoGroupDialog() {
        val groups = suggestGroups()
        if (groups.isEmpty()) { toast("Không còn app nào để gom thêm"); return }
        val labels = groups.map { (cat, l) -> "$cat (${l.size}): " + l.take(4).joinToString(", ") { it.label } + if (l.size > 4) "…" else "" }
        val checked = BooleanArray(groups.size) { true }
        AlertDialog.Builder(this)
            .setTitle("Tự gom ứng dụng liên quan")
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Gom") { _, _ ->
                val chosen = groups.filterIndexed { i, _ -> checked[i] }
                applyGroups(chosen)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun applyGroups(groups: List<Pair<String, List<AppInfo>>>) {
        var made = 0
        for ((cat, l) in groups) {
            val id = newFolderId() + made
            prefs.setFolderName(id, cat)
            val keys = l.map { it.key }
            prefs.setList("fa_$id", keys)
            val firstOnHome = keys.firstOrNull { model.findPage(it) >= 0 }
            val found = if (firstOnHome != null) model.findCell(firstOnHome) else null
            if (found != null) {
                val pl = model.load(found.first)
                pl.firstOrNull { it.key == firstOnHome }?.key = "f:$id"
                model.save(found.first, pl)
                model.removeEverywhere(keys.filter { it != firstOnHome })
            } else {
                model.removeEverywhere(keys)
                model.place("f:$id", 1, 1, currentPage())
            }
            made++
        }
        syncPages()
        bindApps()
        if (made > 0) toast("Đã gom $made thư mục")
    }

    /** Khi tạo thư mục: đề xuất thêm các app cùng nhóm. */
    private fun suggestForFolder(id: String) {
        val members = prefs.list("fa_$id").mapNotNull { appMap[it] }
        val cat = Categories.dominant(members) ?: return
        val inFolder = members.map { it.key }.toSet()
        val cands = apps.filter { it.cat == cat && it.key !in inFolder && it.key !in prefs.hidden }
        if (cands.isEmpty()) return
        val checked = BooleanArray(cands.size) { true }
        AlertDialog.Builder(this)
            .setTitle("Thêm app cùng nhóm \"$cat\"?")
            .setMultiChoiceItems(cands.map { it.label }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Thêm") { _, _ ->
                val add = cands.filterIndexed { i, _ -> checked[i] }.map { it.key }
                if (add.isNotEmpty()) addKeysToFolder(id, add)
            }
            .setNegativeButton("Bỏ qua", null)
            .show()
    }

    private fun newFolderDialog() {
        prompt("Tên thư mục", "Thư mục") { n ->
            val id = newFolderId()
            prefs.setFolderName(id, n.ifBlank { "Thư mục" })
            prefs.setList("fa_$id", emptyList())
            val p = model.place("f:$id", 1, 1, currentPage())
            if (p < 0) toast("Không còn chỗ trống")
            else {
                syncPages()
                bindApps()
                addAppsToFolderDialog(id)
            }
        }
    }

    /** Thư mục kiểu Microsoft: nền tối, tên sửa ngay trên tiêu đề, nút + thêm app, kéo app ra ngoài được. */
    private fun openFolder(id: String, anchor: View?) {
        closeFolder()
        dismissPopup()
        val scrim = FrameLayout(this)
        scrim.setBackgroundColor(0xB3000000.toInt())
        scrim.isClickable = true
        scrim.setOnClickListener { closeFolder() }

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true
        panel.background = round(if (dark) 0xF01C1D22.toInt() else 0xF5FFFFFF.toInt(), 28)
        panel.setPadding(dp(16), dp(16), dp(16), dp(16))

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = EditText(this)
        title.setText(prefs.folderName(id))
        title.setSingleLine(true)
        title.textSize = 22f
        title.setTextColor(fg)
        title.background = null
        title.imeOptions = EditorInfo.IME_ACTION_DONE
        title.setOnEditorActionListener { _, _, _ ->
            prefs.setFolderName(id, title.text.toString().ifBlank { "Thư mục" })
            hideKeyboard(); title.clearFocus(); bindApps(); true
        }
        head.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        val plus = ImageView(this)
        plus.setImageDrawable(LineIcon("plus", fg, 2f))
        plus.setPadding(dp(8), dp(8), dp(8), dp(8))
        plus.setOnClickListener {
            prefs.setFolderName(id, title.text.toString().ifBlank { "Thư mục" })
            closeFolder(); addAppsToFolderDialog(id)
        }
        head.addView(plus, LinearLayout.LayoutParams(dp(40), dp(40)))
        panel.addView(head)
        val line = View(this)
        line.setBackgroundColor(if (dark) 0x33FFFFFF else 0x22000000)
        panel.addView(line, LinearLayout.LayoutParams(MATCH, 1).apply { topMargin = dp(4); bottomMargin = dp(10) })

        // Gợi ý app cùng nhóm: chạm để thêm nhanh
        val members = prefs.list("fa_$id").mapNotNull { appMap[it] }
        val cat = Categories.dominant(members)
        val cands = if (cat == null) emptyList() else
            apps.filter { it.cat == cat && it.key !in members.map { m -> m.key } && it.key !in prefs.hidden }.take(10)
        if (cands.isNotEmpty()) {
            val sl = TextView(this)
            sl.text = "Gợi ý cùng nhóm $cat"
            sl.textSize = 12f
            sl.setTextColor(fg)
            sl.alpha = 0.6f
            panel.addView(sl)
            val hs = android.widget.HorizontalScrollView(this)
            hs.isHorizontalScrollBarEnabled = false
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (c in cands) {
                val b = LinearLayout(this)
                b.orientation = LinearLayout.VERTICAL
                b.gravity = Gravity.CENTER
                b.setPadding(dp(6), dp(6), dp(6), dp(6))
                b.background = ripple()
                val im = ImageView(this)
                im.setImageDrawable(c.icon)
                im.alpha = 0.75f
                b.addView(im, LinearLayout.LayoutParams(dp(36), dp(36)))
                val tl = TextView(this)
                tl.text = "+ " + c.label
                tl.textSize = 10f
                tl.maxLines = 1
                tl.setTextColor(fg)
                b.addView(tl, LinearLayout.LayoutParams(dp(64), WRAP))
                b.setOnClickListener {
                    addKeysToFolder(id, listOf(c.key))
                    openFolder(id, null)
                }
                row.addView(b)
            }
            hs.addView(row)
            panel.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }

        // Kích thước nền thư mục tự co giãn theo số lượng app bên trong
        val memberApps = prefs.list("fa_$id").mapNotNull { appMap[it] }
        val count = memberApps.size.coerceAtLeast(1)
        val screenW = resources.displayMetrics.widthPixels
        val cellW = dp(prefs.iconSize) + dp(22)
        val cellH = dp(prefs.iconSize) + dp(34)
        val maxByW = ((screenW - dp(56)) / cellW).coerceAtLeast(2)
        val maxCols = minOf(prefs.cols, 5, maxByW).coerceAtLeast(2)
        val fcols = count.coerceIn(1, maxCols)
        val rowsNeeded = Math.ceil(count.toDouble() / fcols).toInt().coerceAtLeast(1)
        val shownRows = rowsNeeded.coerceAtMost(5)
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, fcols)
        rv.itemAnimator = null
        val ad = AppAdapter(this, true, fg, false) { a, v ->
            haptic(v)
            if (!prefs.lockLayout) startDrag(listOf(a.key), v, false, false, id)
            appMenu(a, v, "folder:$id")
        }
        ad.items = memberApps
        rv.adapter = ad
        if (memberApps.isEmpty()) {
            val e = TextView(this)
            e.text = "Thư mục trống — bấm ＋ để thêm ứng dụng"
            e.setTextColor(fg)
            e.alpha = 0.7f
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(24), 0, dp(24))
            panel.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
        } else {
            panel.addView(rv, LinearLayout.LayoutParams(fcols * cellW, shownRows * cellH).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        panel.minimumWidth = dp(240)

        val lp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER).apply {
            setMargins(dp(20), insetTop + dp(8), dp(20), insetBottom + dp(8))
        }
        scrim.addView(panel, lp)
        overlay.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.visibility = View.VISIBLE
        folderView = scrim
        openFolderId = id

        scrim.alpha = 0f
        panel.scaleX = 0.88f
        panel.scaleY = 0.88f
        if (anchor != null) {
            val loc = IntArray(2)
            anchor.getLocationOnScreen(loc)
            panel.pivotX = (loc[0] + anchor.width / 2).toFloat()
            panel.pivotY = (loc[1] + anchor.height / 2).toFloat() - insetTop
        }
        scrim.animate().alpha(1f).setDuration(180).start()
        panel.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        scrim.tag = title
    }

    private fun closeFolder() {
        val v = folderView ?: return
        val id = openFolderId
        (v.tag as? EditText)?.let { t ->
            if (id != null) {
                val n = t.text.toString().ifBlank { "Thư mục" }
                if (n != prefs.folderName(id)) { prefs.setFolderName(id, n); main.post { bindApps() } }
            }
        }
        hideKeyboard()
        folderView = null
        openFolderId = null
        v.animate().alpha(0f).setDuration(150).withEndAction {
            overlay.removeView(v)
            if (overlay.childCount == 0) overlay.visibility = View.GONE
        }.start()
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
