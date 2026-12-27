package com.comfy.launcher

/**
 * Mô hình màn hình chính dạng lưới ô (giống Nova): mỗi mục nằm ở hàng r, cột c
 * và chiếm sx × sy ô (app/thư mục = 1×1, widget có thể lớn hơn).
 * key: khóa app, "f:<id>" (thư mục) hoặc "w:<appWidgetId>" (widget).
 */
class Cell(var r: Int, var c: Int, var sx: Int, var sy: Int, var key: String) {
    fun covers(rr: Int, cc: Int) = rr >= r && rr < r + sy && cc >= c && cc < c + sx
    fun encode() = "$r,$c,$sx,$sy|$key"

    companion object {
        fun decode(s: String): Cell? {
            val i = s.indexOf('|')
            if (i < 0) return null
            val n = s.substring(0, i).split(",")
            if (n.size < 4) return null
            val r = n[0].toIntOrNull() ?: return null
            val c = n[1].toIntOrNull() ?: return null
            val sx = n[2].toIntOrNull() ?: return null
            val sy = n[3].toIntOrNull() ?: return null
            val key = s.substring(i + 1)
            if (key.isBlank()) return null
            return Cell(r, c, sx.coerceAtLeast(1), sy.coerceAtLeast(1), key)
        }
    }
}

class HomeModel(private val prefs: Prefs) {
    companion object { const val MAX_PAGES = 9 }

    val rows: Int get() = prefs.rows
    val cols: Int get() = prefs.cols

    fun pageCount() = prefs.pages.coerceIn(1, MAX_PAGES)

    fun load(p: Int): MutableList<Cell> = prefs.list("g_$p").mapNotNull { Cell.decode(it) }.toMutableList()
    fun save(p: Int, l: List<Cell>) = prefs.setList("g_$p", l.map { it.encode() })

    fun fits(l: List<Cell>, r: Int, c: Int, sx: Int, sy: Int, except: Set<String>): Boolean {
        if (r < 0 || c < 0 || r + sy > rows || c + sx > cols) return false
        for (cell in l) {
            if (cell.key in except) continue
            if (r < cell.r + cell.sy && cell.r < r + sy && c < cell.c + cell.sx && cell.c < c + sx) return false
        }
        return true
    }

    /** Ô trống đầu tiên (đọc từ trái sang phải, trên xuống dưới), bắt đầu từ vị trí [start]. */
    fun firstFree(l: List<Cell>, sx: Int, sy: Int, except: Set<String> = emptySet(), start: Int = 0): Pair<Int, Int>? {
        val total = rows * cols
        for (k in 0 until total) {
            val idx = (start + k) % total
            val r = idx / cols
            val c = idx % cols
            if (fits(l, r, c, sx, sy, except)) return r to c
        }
        return null
    }

    fun occupant(l: List<Cell>, r: Int, c: Int, except: Set<String>): Cell? =
        l.firstOrNull { it.key !in except && it.covers(r, c) }

    fun findCell(key: String): Pair<Int, Cell>? {
        for (p in 0 until pageCount()) {
            val cell = load(p).firstOrNull { it.key == key }
            if (cell != null) return p to cell
        }
        return null
    }

    fun findPage(key: String): Int = findCell(key)?.first ?: -1

    fun allKeys(): List<String> = (0 until pageCount()).flatMap { p -> load(p).map { it.key } }

    fun removeEverywhere(keys: Collection<String>) {
        val set = keys.toSet()
        for (p in 0 until pageCount()) {
            val l = load(p)
            if (l.removeAll { it.key in set }) save(p, l)
        }
    }

    fun addPage(): Int {
        val n = pageCount()
        if (n >= MAX_PAGES) return -1
        save(n, emptyList())
        prefs.pages = n + 1
        return n
    }

    /** Xóa trang i, trả về các khóa widget trên trang đó để giải phóng. */
    fun deletePage(i: Int): List<String> {
        val n = pageCount()
        if (n <= 1) return emptyList()
        val removed = load(i).map { it.key }.filter { it.startsWith("w:") }
        for (j in i until n - 1) save(j, load(j + 1))
        prefs.sp.edit().remove("g_${n - 1}").apply()
        prefs.pages = n - 1
        return removed
    }

    /** Đặt một mục vào ô trống: ưu tiên trang [prefer], rồi các trang khác, cuối cùng tạo trang mới. */
    fun place(key: String, sx: Int, sy: Int, prefer: Int): Int {
        val order = listOf(prefer) + (0 until pageCount()).filter { it != prefer }
        for (p in order) {
            if (p < 0 || p >= pageCount()) continue
            val l = load(p)
            val pos = firstFree(l, sx, sy) ?: continue
            l.add(Cell(pos.first, pos.second, sx, sy, key))
            save(p, l)
            return p
        }
        val np = addPage()
        if (np < 0) return -1
        save(np, listOf(Cell(0, 0, sx.coerceAtMost(cols), sy.coerceAtMost(rows), key)))
        return np
    }

    /**
     * Chèn một mục 1×1 [key] vào vị trí đọc (r,c) trên trang [page], dồn các mục 1×1 khác
     * (app, thư mục) quanh các widget cố định. Trả về false nếu trang không đủ chỗ.
     */
    fun reflowInsert(page: Int, key: String, r: Int, c: Int): Boolean {
        val l = load(page)
        val widgets = l.filter { it.key.startsWith("w:") }
        fun coveredByWidget(rr: Int, cc: Int) = widgets.any { it.covers(rr, cc) }
        val slots = ArrayList<Pair<Int, Int>>()
        for (rr in 0 until rows) for (cc in 0 until cols) if (!coveredByWidget(rr, cc)) slots.add(rr to cc)
        val items = l.filter { !it.key.startsWith("w:") && it.key != key }
            .sortedWith(compareBy({ it.r }, { it.c }))
            .map { it.key }.toMutableList()
        if (items.size + 1 > slots.size) return false
        var idx = slots.indexOfFirst { it.first == r && it.second == c }
        if (idx < 0) idx = items.size
        idx = idx.coerceIn(0, items.size)
        items.add(idx, key)
        val out = ArrayList<Cell>(widgets)
        for (i in items.indices) {
            val (rr, cc) = slots[i]
            out.add(Cell(rr, cc, 1, 1, items[i]))
        }
        save(page, out)
        return true
    }

    /** Đổi thứ tự trang: order[i] = trang cũ sẽ nằm ở vị trí i. */
    fun reorder(order: List<Int>) {
        val pages = order.map { load(it) }
        pages.forEachIndexed { i, l -> save(i, l) }
    }

    /** Chuyển dữ liệu từ bản V1–V3 (danh sách tuần tự) sang lưới ô. */
    fun migrate() {
        if (prefs.sp.contains("g_0")) return
        for (p in 0 until pageCount()) {
            val old = prefs.list(if (p == 0) "home" else "home_$p")
            val cells = ArrayList<Cell>()
            old.forEachIndexed { i, k -> cells.add(Cell(i / cols, i % cols, 1, 1, k)) }
            save(p, cells.filter { it.r < rows })
        }
        prefs.sp.edit().putString("gridSize", "${rows}x$cols").apply()
    }

    /** Khi đổi số hàng/cột: dời các mục bị tràn vào ô trống, hết chỗ thì sang trang sau. */
    fun fixSize() {
        val now = "${rows}x$cols"
        if (prefs.sp.getString("gridSize", null) == now) return
        val overflow = ArrayList<Cell>()
        for (p in 0 until pageCount()) {
            val l = load(p)
            val keep = ArrayList<Cell>()
            val moved = ArrayList<Cell>()
            for (cell in l) {
                cell.sx = cell.sx.coerceAtMost(cols)
                cell.sy = cell.sy.coerceAtMost(rows)
                if (fits(keep, cell.r, cell.c, cell.sx, cell.sy, emptySet())) keep.add(cell) else moved.add(cell)
            }
            for (cell in moved) {
                val pos = firstFree(keep, cell.sx, cell.sy)
                if (pos != null) { cell.r = pos.first; cell.c = pos.second; keep.add(cell) } else overflow.add(cell)
            }
            save(p, keep)
        }
        for (cell in overflow) place(cell.key, cell.sx, cell.sy, pageCount() - 1)
        prefs.sp.edit().putString("gridSize", now).apply()
    }
}
