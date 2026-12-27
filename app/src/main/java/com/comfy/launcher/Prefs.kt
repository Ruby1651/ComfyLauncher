package com.comfy.launcher

import android.content.Context
import android.content.SharedPreferences
import kotlin.reflect.KProperty

class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("comfy", Context.MODE_PRIVATE)

    inner class IntP(private val k: String, private val d: Int) {
        operator fun getValue(t: Any?, p: KProperty<*>): Int = sp.getInt(k, d)
        operator fun setValue(t: Any?, p: KProperty<*>, v: Int) { sp.edit().putInt(k, v).apply() }
    }

    inner class BoolP(private val k: String, private val d: Boolean) {
        operator fun getValue(t: Any?, p: KProperty<*>): Boolean = sp.getBoolean(k, d)
        operator fun setValue(t: Any?, p: KProperty<*>, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    }

    // Bố cục
    var cols by IntP("cols", 5)
    var rows by IntP("rows", 5)
    var drawerCols by IntP("drawerCols", 5)
    var dockMax by IntP("dockMax", 5)
    var iconSize by IntP("iconSize", 52)
    var shape by IntP("shape", 0)
    var dim by IntP("dim", 0)

    // Hiển thị
    var labels by BoolP("labels", true)
    var drawerLabels by BoolP("drawerLabels", true)
    var dockBg by BoolP("dockBg", true)
    var dark by BoolP("dark", true)
    var feed by BoolP("feed", true)
    var showClock by BoolP("showClock", true)
    var showSearch by BoolP("showSearch", true)
    var hideStatus by BoolP("hideStatus", false)
    var lockLayout by BoolP("lockLayout", false)

    // Cử chỉ: mã hành động, xem Actions.names
    var gUp by IntP("gUp", 1)
    var gDown by IntP("gDown", 2)
    var gDouble by IntP("gDouble", 3)
    var gTwoUp by IntP("gTwoUp", 0)
    var gTwoDown by IntP("gTwoDown", 10)
    var gPinchIn by IntP("gPinchIn", 8)
    var gPinchOut by IntP("gPinchOut", 0)

    // Giao diện kiểu Microsoft Launcher
    var clockStyle by IntP("clockStyle", 0)      // 0 = 2 dòng, 1 = 1 dòng
    var labelSize by IntP("labelSize", 1)        // 0 nhỏ, 1 trung bình, 2 lớn
    var drawerSort by IntP("drawerSort", 0)      // 0 A–Z, 1 hay dùng
    var scrubLeft by BoolP("scrubLeft", false)
    var drawerRecent by BoolP("drawerRecent", true)
    var folderFull by BoolP("folderFull", true)
    var homePage by IntP("homePage", 0)
    var folderShape by IntP("folderShape", -1)   // -1 = giống hình biểu tượng
    var folderBg by IntP("folderBg", 0)          // 0 mờ sáng, 1 tối
    var autoGrouped by BoolP("autoGrouped6", false)
    var autoAddNew by BoolP("autoAddNew", true)
    var instantDark by BoolP("instantDark", true)
    var pill by BoolP("pill", true)
    var sysClockOn by BoolP("sysClockOn", false)
    var sysSearchOn by BoolP("sysSearchOn", false)

    var pages by IntP("pages", 1)
    /** 0 = hẹn giờ tắt màn hình (giữ vân tay, ngân hàng), 1 = quản trị thiết bị */
    var lockMethod by IntP("lockMethod", 0)

    var initialized by BoolP("init", false)

    var dots by BoolP("dots", true)

    var iconPack: String
        get() = sp.getString("iconPack", "") ?: ""
        set(v) { sp.edit().putString("iconPack", v).apply() }

    var pillNote: String
        get() = sp.getString("pillNote", "") ?: ""
        set(v) { sp.edit().putString("pillNote", v).apply() }

    var notes: String
        get() = sp.getString("notes", "") ?: ""
        set(v) { sp.edit().putString("notes", v).apply() }

    var hidden: Set<String>
        get() = (sp.getStringSet("hidden", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("hidden", HashSet(v)).apply() }

    fun list(name: String): MutableList<String> =
        (sp.getString(name, "") ?: "").split("\n").filter { it.isNotBlank() }.toMutableList()

    fun setList(name: String, l: List<String>) {
        sp.edit().putString(name, l.joinToString("\n")).apply()
    }

    fun customName(key: String): String? = sp.getString("name_$key", null)
    fun setCustomName(key: String, name: String?) {
        val e = sp.edit()
        if (name.isNullOrBlank()) e.remove("name_$key") else e.putString("name_$key", name.trim())
        e.apply()
    }

    fun folderName(id: String): String = sp.getString("fn_$id", null) ?: "Thư mục"
    fun setFolderName(id: String, n: String) { sp.edit().putString("fn_$id", n).apply() }

    /** Biểu tượng riêng cho từng app: "" = theo cài đặt chung, "-" = icon gốc, còn lại = gói icon. */
    fun iconFor(key: String): String = sp.getString("icon_$key", "") ?: ""
    fun setIconFor(key: String, pkg: String) {
        val e = sp.edit()
        if (pkg.isEmpty()) e.remove("icon_$key") else e.putString("icon_$key", pkg)
        e.apply()
    }

    fun pushRecent(key: String) {
        val l = list("recent")
        l.remove(key)
        l.add(0, key)
        setList("recent", l.take(10))
    }

    fun count(key: String) = sp.getInt("c_$key", 0)
    fun inc(key: String) { sp.edit().putInt("c_$key", count(key) + 1).apply() }

    /** Mỗi lần đổi cài đặt tăng "ver" để màn hình chính tự vẽ lại. */
    val ver: Int get() = sp.getInt("ver", 0)
    fun bump() { sp.edit().putInt("ver", ver + 1).apply() }
}

object Actions {
    val names = arrayOf(
        "Không làm gì",
        "Mở ngăn ứng dụng",
        "Mở thông báo",
        "Khóa màn hình",
        "Tìm ứng dụng",
        "Cài đặt COMFY",
        "Cài đặt điện thoại",
        "Mở cài đặt nhanh",
        "Chế độ tổng quan",
        "Thêm tiện ích (widget)",
        "Xem ứng dụng đã ẩn"
    )
}
