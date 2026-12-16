package com.comfy.launcher

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Một hàng trong ngăn ứng dụng kiểu Microsoft: chữ cái nhóm bên trái + các app. */
class DRow(val letter: String, val apps: List<AppInfo>)

class RowAdapter(
    private val act: MainActivity,
    private val cols: Int,
    private val showLabel: Boolean,
    private val fg: Int,
    private val onLong: (AppInfo, View) -> Unit
) : RecyclerView.Adapter<RowAdapter.VH>() {

    var rows: List<DRow> = emptyList()
        set(v) {
            field = v
            notifyDataSetChanged()
        }

    class VH(val root: LinearLayout, val letter: TextView, val cells: List<IconCell>) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.HORIZONTAL
        root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val letter = TextView(act)
        letter.textSize = 14f
        letter.setTextColor(fg)
        letter.alpha = 0.75f
        letter.gravity = Gravity.CENTER_HORIZONTAL
        letter.setPadding(0, act.dp(18), 0, 0)
        root.addView(letter, LinearLayout.LayoutParams(act.dp(26), ViewGroup.LayoutParams.WRAP_CONTENT))
        val cells = ArrayList<IconCell>()
        for (i in 0 until cols) {
            val c = act.iconCell(showLabel, fg)
            root.addView(c.box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cells.add(c)
        }
        return VH(root, letter, cells)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val row = rows[position]
        if (row.letter == "@recent") {
            h.letter.text = ""
            val d = LineIcon("clock", fg)
            d.setBounds(0, 0, act.dp(18), act.dp(18))
            h.letter.setCompoundDrawables(null, d, null, null)
        } else {
            h.letter.setCompoundDrawables(null, null, null, null)
            h.letter.text = row.letter
        }
        for (i in h.cells.indices) {
            val c = h.cells[i]
            val a = row.apps.getOrNull(i)
            if (a == null) {
                c.box.visibility = View.INVISIBLE
                c.box.setOnClickListener(null)
                c.box.setOnLongClickListener(null)
                continue
            }
            c.box.visibility = View.VISIBLE
            c.img.setImageDrawable(a.icon)
            c.txt.text = a.label
            c.box.contentDescription = a.label
            c.dot.visibility = if (act.hasBadge(a)) View.VISIBLE else View.GONE
            c.box.setOnClickListener { act.launch(a, c.img) }
            c.box.setOnLongClickListener {
                act.markIconLongPress()
                onLong(a, c.box)
                true
            }
        }
    }

    override fun getItemCount() = rows.size
}
