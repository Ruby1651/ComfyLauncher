package com.comfy.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

class AppInfo(
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val icon: Drawable,
    val key: String,
    val folderId: String? = null,
    val cat: String? = null
) {
    val search: String = AppRepo.normalize(label)

    /** Chữ cái đầu cho thanh A–Z: "Đ" → D, số/ký hiệu → #. */
    val letter: String = search.firstOrNull()?.let {
        if (it in 'a'..'z') it.uppercaseChar().toString() else "#"
    } ?: "#"
}

object AppRepo {
    private val marks = Regex("\\p{Mn}+")

    /** Bỏ dấu tiếng Việt để tìm "zalo" ra "Zalo", "tin nhan" ra "Tin nhắn". */
    fun normalize(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return n.replace(marks, "").replace('đ', 'd')
    }

    fun load(ctx: Context, shape: Int, iconPx: Int): List<AppInfo> {
        val prefs = Prefs(ctx)
        val la = ctx.getSystemService(LauncherApps::class.java)
        val um = ctx.getSystemService(UserManager::class.java)
        val me = Process.myUserHandle()
        val out = ArrayList<AppInfo>()
        val pack = prefs.iconPack.let { p -> if (p.isEmpty()) null else try { IconPack(ctx, p) } catch (e: Exception) { null } }
        val packs = HashMap<String, IconPack>()
        val profiles: List<UserHandle> = try { la.profiles } catch (e: Exception) { listOf(me) }
        for (user in profiles) {
            val serial = try { um.getSerialNumberForUser(user) } catch (e: Exception) { 0L }
            val list = try { la.getActivityList(null, user) } catch (e: Exception) { emptyList() }
            for (a in list) {
                val key = a.componentName.flattenToString() + if (user == me) "" else "#$serial"
                val raw = try { a.getBadgedIcon(0) } catch (e: Exception) { a.getIcon(0) }
                val ov = prefs.iconFor(key)
                val packIcon = when {
                    ov == "-" -> null
                    ov.isNotEmpty() -> try { packs.getOrPut(ov) { IconPack(ctx, ov) }.icon(a.componentName) } catch (e: Exception) { null }
                        ?: pack?.icon(a.componentName)
                    else -> pack?.icon(a.componentName)
                }
                val icon = packIcon ?: try { Icons.shaped(ctx.resources, raw, shape, iconPx) } catch (e: Exception) { raw }
                val label = prefs.customName(key) ?: a.label.toString()
                val cat = try { Categories.of(a.componentName.packageName, label, a.applicationInfo) } catch (e: Exception) { null }
                out.add(AppInfo(label, a.componentName, user, icon, key, null, cat))
            }
        }
        val col = Collator.getInstance(Locale("vi"))
        out.sortWith { x, y -> col.compare(x.label, y.label) }
        return out
    }
}

/** Gói biểu tượng chuẩn Nova/ADW: đọc appfilter.xml của gói để thay icon. */
class IconPack(ctx: Context, private val pkg: String) {
    private val res = ctx.packageManager.getResourcesForApplication(pkg)
    private val map = HashMap<String, String>()

    init {
        try {
            val id = res.getIdentifier("appfilter", "xml", pkg)
            val parser: XmlPullParser = if (id != 0) res.getXml(id) else {
                val pp = Xml.newPullParser()
                pp.setInput(res.assets.open("appfilter.xml"), "utf-8")
                pp
            }
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val dr = parser.getAttributeValue(null, "drawable")
                    if (comp != null && dr != null && comp.startsWith("ComponentInfo{")) {
                        val inner = comp.removePrefix("ComponentInfo{").removeSuffix("}")
                        val slash = inner.indexOf('/')
                        if (slash > 0) {
                            val p = inner.substring(0, slash)
                            var cls = inner.substring(slash + 1)
                            if (cls.startsWith(".")) cls = p + cls
                            map["$p/$cls"] = dr
                        }
                    }
                }
                ev = parser.next()
            }
        } catch (e: Exception) {}
    }

    fun icon(cn: ComponentName): Drawable? {
        val name = map[cn.packageName + "/" + cn.className] ?: return null
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return try { res.getDrawable(id, null) } catch (e: Exception) { null }
    }

    companion object {
        private val actions = listOf(
            "org.adw.launcher.THEMES", "com.novalauncher.THEME",
            "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME", "com.teslacoilsw.launcher.THEME"
        )

        /** Danh sách gói biểu tượng đã cài: (tên gói, tên hiển thị). */
        fun installed(ctx: Context): List<Pair<String, String>> {
            val pm = ctx.packageManager
            val seen = LinkedHashMap<String, String>()
            for (a in actions) {
                try {
                    for (ri in pm.queryIntentActivities(Intent(a), 0)) {
                        val p = ri.activityInfo.packageName
                        if (p !in seen) seen[p] = ri.loadLabel(pm).toString()
                    }
                } catch (e: Exception) {}
            }
            return seen.entries.map { it.key to it.value }.sortedBy { it.second }
        }
    }
}
