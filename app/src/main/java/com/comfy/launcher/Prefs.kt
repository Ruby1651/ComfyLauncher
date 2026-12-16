package com.comfy.launcher

import android.content.Context
import android.content.SharedPreferences

class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("comfy", Context.MODE_PRIVATE)

    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)

    var cols: Int
        get() = int("cols", 5)
        set(v) { sp.edit().putInt("cols", v).apply() }
    var iconSize: Int
        get() = int("iconSize", 52)
        set(v) { sp.edit().putInt("iconSize", v).apply() }
    var dim: Int
        get() = int("dim", 0)
        set(v) { sp.edit().putInt("dim", v).apply() }
    var labels: Boolean
        get() = bool("labels", true)
        set(v) { sp.edit().putBoolean("labels", v).apply() }
    var dark: Boolean
        get() = bool("dark", true)
        set(v) { sp.edit().putBoolean("dark", v).apply() }
    var feed: Boolean
        get() = bool("feed", true)
        set(v) { sp.edit().putBoolean("feed", v).apply() }
    var doubleTapLock: Boolean
        get() = bool("dtLock", true)
        set(v) { sp.edit().putBoolean("dtLock", v).apply() }
    var swipeDown: Boolean
        get() = bool("swipeDown", true)
        set(v) { sp.edit().putBoolean("swipeDown", v).apply() }
    var initialized: Boolean
        get() = bool("init", false)
        set(v) { sp.edit().putBoolean("init", v).apply() }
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

    fun count(key: String) = sp.getInt("c_$key", 0)
    fun inc(key: String) { sp.edit().putInt("c_$key", count(key) + 1).apply() }

    /** Mỗi lần đổi cài đặt tăng "ver" để màn hình chính tự vẽ lại. */
    val ver: Int get() = sp.getInt("ver", 0)
    fun bump() { sp.edit().putInt("ver", ver + 1).apply() }
}
