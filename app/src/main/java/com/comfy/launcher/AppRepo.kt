package com.comfy.launcher

import android.content.ComponentName
import android.content.Context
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
    val key: String
) {
    val search: String = AppRepo.normalize(label)
}

object AppRepo {
    private val marks = Regex("\\p{Mn}+")

    /** Bỏ dấu tiếng Việt để tìm "zalo" ra "Zalo", "tin nhan" ra "Tin nhắn". */
    fun normalize(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return n.replace(marks, "").replace('đ', 'd')
    }

    fun load(ctx: Context): List<AppInfo> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val um = ctx.getSystemService(UserManager::class.java)
        val me = Process.myUserHandle()
        val out = ArrayList<AppInfo>()
        val profiles: List<UserHandle> = try { la.profiles } catch (e: Exception) { listOf(me) }
        for (user in profiles) {
            val serial = try { um.getSerialNumberForUser(user) } catch (e: Exception) { 0L }
            val list = try { la.getActivityList(null, user) } catch (e: Exception) { emptyList() }
            for (a in list) {
                val key = a.componentName.flattenToString() + if (user == me) "" else "#$serial"
                val icon = try { a.getBadgedIcon(0) } catch (e: Exception) { a.getIcon(0) }
                out.add(AppInfo(a.label.toString(), a.componentName, user, icon, key))
            }
        }
        val col = Collator.getInstance(Locale("vi"))
        out.sortWith { x, y -> col.compare(x.label, y.label) }
        return out
    }
}
