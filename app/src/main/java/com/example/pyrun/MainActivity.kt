package com.example.pyrun

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.CountDownLatch

private const val SAMPLE = """# Selamat datang di PyRun
nama = input("Siapa namamu? ")
print("Halo,", nama)
"""

private class HlSpan(c: Int) : ForegroundColorSpan(c)

class Bridge(private val a: MainActivity) {
    @Volatile private var latch: CountDownLatch? = null
    @Volatile private var answer: String? = null

    fun write(s: String, err: Boolean) = a.appendOut(s, err)

    fun ask(prompt: String): String? {
        val l = CountDownLatch(1)
        latch = l
        answer = null
        a.runOnUiThread { a.showInput(prompt) { t -> answer = t; l.countDown() } }
        l.await()
        return answer
    }

    fun cancelAsk() {
        answer = null
        latch?.countDown()
    }
}

class MainActivity : Activity() {

    private class Th(
        val bg: Int, val bar: Int, val btn: Int, val fg: Int, val kw: Int, val bi: Int,
        val str: Int, val com: Int, val num: Int, val outBg: Int, val err: Int
    )

    private val dark = Th(
        0xFF1E1E2E.toInt(), 0xFF181825.toInt(), 0xFF313244.toInt(), 0xFFCDD6F4.toInt(),
        0xFFCBA6F7.toInt(), 0xFF89B4FA.toInt(), 0xFFA6E3A1.toInt(), 0xFF7F849C.toInt(),
        0xFFFAB387.toInt(), 0xFF11111B.toInt(), 0xFFF38BA8.toInt()
    )
    private val light = Th(
        0xFFFFFFFF.toInt(), 0xFFE9ECEF.toInt(), 0xFFCED4DA.toInt(), 0xFF212529.toInt(),
        0xFF7B2CBF.toInt(), 0xFF1D4ED8.toInt(), 0xFF15803D.toInt(), 0xFF868E96.toInt(),
        0xFFC2410C.toInt(), 0xFFF1F3F5.toInt(), 0xFFDC2626.toInt()
    )

    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("pyrun", Context.MODE_PRIVATE) }
    private lateinit var th: Th
    private lateinit var root: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var keys: LinearLayout
    private lateinit var title: TextView
    private lateinit var editor: EditText
    private lateinit var out: TextView
    private lateinit var outScroll: ScrollView
    private lateinit var runBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var bridge: Bridge
    private val buttons = ArrayList<Button>()
    private var current = "main.py"
    private var dirty = false
    private var loading = false
    private var running = false
    private var fontSize = 14f
    private val undo = ArrayList<String>()
    private val redo = ArrayList<String>()
    private val pending = ArrayList<Pair<String, Boolean>>()
    private var flushPosted = false
    private val hlTask = Runnable { highlight() }
    private val undoTask = Runnable { pushUndo() }

    private val scriptDir: File get() = File(filesDir, "scripts")

    private val reKw = Regex(
        "\\b(and|as|assert|async|await|break|class|continue|def|del|elif|else|except|finally|" +
            "for|from|global|if|import|in|is|lambda|nonlocal|not|or|pass|raise|return|try|" +
            "while|with|yield|None|True|False)\\b"
    )
    private val reBi = Regex(
        "\\b(print|input|len|range|int|str|float|bool|list|dict|set|tuple|open|sum|min|max|" +
            "abs|round|sorted|enumerate|zip|map|filter|type|isinstance|self)\\b"
    )
    private val reNum = Regex("\\b\\d+(\\.\\d+)?\\b")
    private val reStr = Regex(
        "\"\"\"[\\s\\S]*?\"\"\"" + "|" + "'''[\\s\\S]*?'''" + "|" +
            "\"(?:\\\\.|[^\"\\\\\\n])*\"" + "|" + "'(?:\\\\.|[^'\\\\\\n])*'"
    )
    private val reCom = Regex("#[^\\n]*")

    private val examples = linkedMapOf(
        "Halo dunia" to """
            nama = input("Siapa namamu? ")
            print(f"Halo, {nama}!")
        """.trimIndent(),
        "Kalkulator" to """
            a = float(input("Angka pertama: "))
            op = input("Operator (+ - * /): ")
            b = float(input("Angka kedua: "))
            hasil = {"+": a + b, "-": a - b, "*": a * b, "/": a / b if b else "tak terhingga"}
            print("Hasil:", hasil.get(op, "operator salah"))
        """.trimIndent(),
        "Fibonacci" to """
            def fib(n):
                a, b = 0, 1
                for _ in range(n):
                    yield a
                    a, b = b, a + b

            print(list(fib(15)))
        """.trimIndent(),
        "Tebak angka" to """
            import random
            rahasia = random.randint(1, 20)
            while True:
                t = int(input("Tebak angka 1-20: "))
                if t == rahasia:
                    print("Benar!")
                    break
                print("Terlalu kecil" if t < rahasia else "Terlalu besar")
        """.trimIndent(),
        "Internet requests" to """
            import requests
            r = requests.get("https://api.github.com", timeout=10)
            print("Status:", r.status_code)
            print(r.json()["current_user_url"])
        """.trimIndent(),
        "Numpy" to """
            import numpy as np
            a = np.arange(1, 10).reshape(3, 3)
            print(a)
            print("Jumlah:", a.sum(), "Rata-rata:", a.mean())
            print(a @ a.T)
        """.trimIndent(),
        "Class OOP" to """
            class Hewan:
                def __init__(self, nama):
                    self.nama = nama

                def suara(self):
                    return "..."

            class Kucing(Hewan):
                def suara(self):
                    return "Meong"

            for h in (Hewan("Umum"), Kucing("Tom")):
                print(h.nama, "->", h.suara())
        """.trimIndent(),
        "Baca tulis file" to """
            with open("catatan.txt", "w", encoding="utf-8") as f:
                f.write("Halo dari PyRun\n")
            with open("catatan.txt", encoding="utf-8") as f:
                print(f.read())
        """.trimIndent(),
        "Loop (tes Stop)" to """
            import time
            i = 0
            while True:
                i += 1
                print("Detik ke", i)
                time.sleep(1)
        """.trimIndent()
    )

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scriptDir.mkdirs()
        bridge = Bridge(this)
        th = if (prefs.getBoolean("dark", true)) dark else light
        fontSize = prefs.getFloat("font", 14f)
        buildUi()
        applyTheme()
        current = prefs.getString("cur", "main.py") ?: "main.py"
        if (!File(scriptDir, current).exists()) {
            val first = names().firstOrNull()
            if (first != null) {
                current = first
            } else {
                current = "main.py"
                File(scriptDir, current).writeText(SAMPLE)
            }
        }
        loadFile(current)
    }

    override fun onPause() {
        super.onPause()
        saveFile(true)
    }

    @Synchronized
    private fun py(): Python {
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        return Python.getInstance()
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun tb(label: String, onClick: (View) -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.textSize = 13f
        b.setPadding(dp(10), dp(6), dp(10), dp(6))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(dp(3), 0, dp(3), 0)
        b.layoutParams = lp
        b.setOnClickListener { onClick(it) }
        buttons.add(b)
        return b
    }

    private fun buildUi() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(6), dp(6))
        }
        title = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        runBtn = tb("▶ Jalankan") { runCode() }
        stopBtn = tb("■ Stop") { stopCode() }
        val menuBtn = tb("⋮") { showMenu(it) }
        bar.addView(runBtn)
        bar.addView(stopBtn)
        bar.addView(menuBtn)
        root.addView(bar)

        editor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setHorizontallyScrolling(false)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minLines = 10
            textSize = fontSize
            filters = arrayOf(InputFilter { source, _, _, dest, dstart, _ ->
                if (source.length == 1 && source[0] == '\n') {
                    val line = dest.subSequence(0, dstart).toString().substringAfterLast('\n')
                    var ind = line.takeWhile { c -> c == ' ' || c == '\t' }
                    if (line.trimEnd().endsWith(":")) ind += "    "
                    "\n" + ind
                } else null
            })
        }
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                dirty = true
                updateTitle()
                ui.removeCallbacks(hlTask)
                ui.postDelayed(hlTask, 200)
                ui.removeCallbacks(undoTask)
                ui.postDelayed(undoTask, 500)
            }
        })
        val edScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(editor)
        }
        root.addView(edScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 3f))

        keys = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        val syms = listOf(
            Triple("Tab", "    ", 0), Triple("()", "()", 1), Triple("[]", "[]", 1),
            Triple("{}", "{}", 1), Triple("\"\"", "\"\"", 1), Triple("''", "''", 1),
            Triple(":", ":", 0), Triple("=", "=", 0), Triple("#", "#", 0), Triple("_", "_", 0),
            Triple("+", "+", 0), Triple("-", "-", 0), Triple("*", "*", 0), Triple("/", "/", 0),
            Triple("<", "<", 0), Triple(">", ">", 0), Triple(".", ".", 0), Triple(",", ",", 0),
            Triple("\\", "\\", 0)
        )
        keys.addView(tb("↶") { doUndo() })
        keys.addView(tb("↷") { doRedo() })
        for ((lbl, txt, back) in syms) keys.addView(tb(lbl) { insert(txt, back) })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(keys)
        })

        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = fontSize - 1
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setTextIsSelectable(true)
        }
        outScroll = ScrollView(this).apply { addView(out) }
        root.addView(outScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f))

        setContentView(root)
        updateRunUi()
    }

    private fun applyTheme() {
        root.setBackgroundColor(th.bg)
        bar.setBackgroundColor(th.bar)
        keys.setBackgroundColor(th.bar)
        title.setTextColor(th.fg)
        editor.setBackgroundColor(th.bg)
        editor.setTextColor(th.fg)
        out.setTextColor(th.fg)
        outScroll.setBackgroundColor(th.outBg)
        for (b in buttons) {
            b.setTextColor(th.fg)
            b.background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(th.btn)
            }
        }
        highlight()
    }

    private fun updateRunUi() {
        runBtn.isEnabled = !running
        stopBtn.isEnabled = running
        runBtn.alpha = if (running) 0.4f else 1f
        stopBtn.alpha = if (running) 1f else 0.4f
    }

    private fun updateTitle() {
        title.text = current + if (dirty) " •" else ""
    }

    // ---------------------------------------------------------------- editor

    private fun highlight() {
        val t = editor.text
        if (t.length > 80000) return
        for (s in t.getSpans(0, t.length, HlSpan::class.java)) t.removeSpan(s)
        val s = t.toString()
        fun paint(re: Regex, c: Int) {
            for (m in re.findAll(s)) {
                t.setSpan(HlSpan(c), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        paint(reKw, th.kw)
        paint(reBi, th.bi)
        paint(reNum, th.num)
        paint(reStr, th.str)
        paint(reCom, th.com)
    }

    private fun setEditorText(s: String, keepUndo: Boolean) {
        val sel = editor.selectionStart.coerceAtLeast(0)
        loading = true
        editor.setText(s)
        editor.setSelection(minOf(sel, s.length))
        loading = false
        if (!keepUndo) {
            undo.clear()
            redo.clear()
            undo.add(s)
        }
        highlight()
    }

    private fun pushUndo() {
        val s = editor.text.toString()
        if (undo.isEmpty() || undo.last() != s) {
            undo.add(s)
            if (undo.size > 100) undo.removeAt(0)
            redo.clear()
        }
    }

    private fun doUndo() {
        pushUndo()
        if (undo.size < 2) return
        redo.add(undo.removeAt(undo.size - 1))
        setEditorText(undo.last(), true)
        dirty = true
        updateTitle()
    }

    private fun doRedo() {
        if (redo.isEmpty()) return
        val s = redo.removeAt(redo.size - 1)
        undo.add(s)
        setEditorText(s, true)
        dirty = true
        updateTitle()
    }

    private fun insert(s: String, back: Int) {
        val a = editor.selectionStart.coerceAtLeast(0)
        val b = editor.selectionEnd.coerceAtLeast(0)
        val st = minOf(a, b)
        editor.text.replace(st, maxOf(a, b), s)
        editor.setSelection(st + s.length - back)
    }

    // ---------------------------------------------------------------- run / output

    private fun runCode() {
        if (running) return
        saveFile(true)
        out.text = ""
        running = true
        updateRunUi()
        val code = editor.text.toString()
        val name = current
        Thread {
            try {
                py().getModule("runner").callAttr("run", bridge, code, scriptDir.absolutePath, name)
            } catch (e: Throwable) {
                appendOut("\n$e\n", true)
            }
            runOnUiThread {
                running = false
                updateRunUi()
            }
        }.start()
    }

    private fun stopCode() {
        bridge.cancelAsk()
        Thread {
            try {
                py().getModule("runner").callAttr("stop")
            } catch (_: Throwable) {
            }
        }.start()
    }

    fun appendOut(s: String, err: Boolean) {
        synchronized(pending) {
            pending.add(Pair(s, err))
            if (!flushPosted) {
                flushPosted = true
                ui.postDelayed({ flushOut() }, 40)
            }
        }
    }

    private fun flushOut() {
        val items = synchronized(pending) {
            val c = ArrayList(pending)
            pending.clear()
            flushPosted = false
            c
        }
        val sb = SpannableStringBuilder()
        for ((s, e) in items) {
            val st = sb.length
            sb.append(s)
            if (e && sb.length > st) {
                sb.setSpan(ForegroundColorSpan(th.err), st, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        out.append(sb)
        val ed = out.editableText
        if (ed != null && ed.length > 300000) ed.delete(0, 100000)
        outScroll.post { outScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun showInput(prompt: String, cb: (String?) -> Unit) {
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_TEXT
        et.setSingleLine(true)
        var done = false
        val fin = { v: String? ->
            if (!done) {
                done = true
                cb(v)
            }
        }
        val d = AlertDialog.Builder(this)
            .setTitle("input()")
            .setMessage(if (prompt.isBlank()) "Masukkan nilai:" else prompt)
            .setView(et)
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> fin(et.text.toString()) }
            .setNegativeButton("Batal") { _, _ -> fin(null) }
            .create()
        d.setOnDismissListener { fin(null) }
        d.show()
    }

    // ---------------------------------------------------------------- files

    private fun names(): List<String> =
        (scriptDir.listFiles() ?: emptyArray<File>()).filter { it.isFile }
            .map { it.name }.sortedBy { it.lowercase() }

    private fun clean(n: String): String {
        var s = n.trim().replace(Regex("[^A-Za-z0-9_.-]"), "_")
        if (s.isEmpty()) return ""
        if (!s.endsWith(".py")) s += ".py"
        return s
    }

    private fun saveFile(silent: Boolean = false) {
        try {
            File(scriptDir, current).writeText(editor.text.toString())
            prefs.edit().putString("cur", current).apply()
            dirty = false
            updateTitle()
            if (!silent) toast("Tersimpan: $current")
        } catch (e: Exception) {
            toast("Gagal simpan: ${e.message}")
        }
    }

    private fun loadFile(n: String) {
        current = n
        prefs.edit().putString("cur", n).apply()
        val f = File(scriptDir, n)
        setEditorText(if (f.exists()) f.readText() else "", false)
        dirty = false
        updateTitle()
    }

    private fun askText(title: String, initial: String, cb: (String) -> Unit) {
        val et = EditText(this)
        et.setSingleLine(true)
        et.setText(initial)
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("OK") { _, _ -> cb(et.text.toString()) }
            .setNegativeButton("Batal", null).show()
    }

    private fun newFile() {
        askText("File baru", "baru.py") { n ->
            val name = clean(n)
            if (name.isNotEmpty()) {
                saveFile(true)
                val f = File(scriptDir, name)
                if (!f.exists()) f.writeText("# $name\n")
                loadFile(name)
            }
        }
    }

    private fun openFile() {
        val list = names()
        if (list.isEmpty()) {
            toast("Belum ada file")
            return
        }
        AlertDialog.Builder(this).setTitle("Buka file")
            .setItems(list.toTypedArray()) { _, i ->
                saveFile(true)
                loadFile(list[i])
            }.show()
    }

    private fun renameFile() {
        askText("Ganti nama", current) { n ->
            val name = clean(n)
            if (name.isNotEmpty() && name != current) {
                saveFile(true)
                val target = File(scriptDir, name)
                if (target.exists()) {
                    toast("Nama sudah dipakai")
                } else {
                    File(scriptDir, current).renameTo(target)
                    loadFile(name)
                }
            }
        }
    }

    private fun deleteFile() {
        AlertDialog.Builder(this).setMessage("Hapus $current?")
            .setPositiveButton("Hapus") { _, _ ->
                File(scriptDir, current).delete()
                val rest = names()
                if (rest.isEmpty()) {
                    File(scriptDir, "main.py").writeText(SAMPLE)
                    loadFile("main.py")
                } else {
                    loadFile(rest[0])
                }
            }.setNegativeButton("Batal", null).show()
    }

    private fun pickImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.type = "*/*"
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(i, 11)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 11 && resultCode == RESULT_OK && data != null) {
            val list = ArrayList<Uri>()
            val cd = data.clipData
            if (cd != null) {
                for (i in 0 until cd.itemCount) list.add(cd.getItemAt(i).uri)
            } else {
                data.data?.let { list.add(it) }
            }
            importUris(list)
        }
    }

    private fun queryName(u: Uri): String {
        var n = "import.py"
        contentResolver.query(u, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) n = c.getString(i)
            }
        }
        return n
    }

    private fun importUris(uris: List<Uri>) {
        var last: String? = null
        for (u in uris) {
            val n = clean(queryName(u))
            if (n.isEmpty()) continue
            contentResolver.openInputStream(u)?.use { ins ->
                File(scriptDir, n).outputStream().use { o -> ins.copyTo(o) }
            }
            last = n
        }
        if (last != null) {
            saveFile(true)
            loadFile(last)
            toast("Diimpor: $last")
        }
    }

    private fun shareCode() {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_SUBJECT, current)
        i.putExtra(Intent.EXTRA_TEXT, editor.text.toString())
        startActivity(Intent.createChooser(i, "Bagikan kode"))
    }

    private fun showExamples() {
        val ex = examples.keys.toList()
        AlertDialog.Builder(this).setTitle("Contoh kode")
            .setItems(ex.toTypedArray()) { _, i ->
                saveFile(true)
                val n = clean("contoh_" + ex[i].lowercase().replace(" ", "_"))
                File(scriptDir, n).writeText(examples[ex[i]] ?: "")
                loadFile(n)
            }.show()
    }

    private fun copyOutput() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("output", out.text))
        toast("Output disalin")
    }

    private fun findReplace() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val f = EditText(this).apply { hint = "Cari" }
        val r = EditText(this).apply { hint = "Ganti dengan" }
        box.addView(f)
        box.addView(r)
        AlertDialog.Builder(this).setTitle("Cari & ganti").setView(box)
            .setPositiveButton("Cari") { _, _ ->
                val q = f.text.toString()
                if (q.isNotEmpty()) {
                    val txt = editor.text.toString()
                    var i = txt.indexOf(q, editor.selectionEnd.coerceAtLeast(0))
                    if (i < 0) i = txt.indexOf(q)
                    if (i >= 0) {
                        editor.requestFocus()
                        editor.setSelection(i, i + q.length)
                    } else {
                        toast("Tidak ditemukan")
                    }
                }
            }
            .setNeutralButton("Ganti semua") { _, _ ->
                val q = f.text.toString()
                if (q.isNotEmpty()) {
                    val txt = editor.text.toString()
                    val n = txt.split(q).size - 1
                    setEditorText(txt.replace(q, r.text.toString()), true)
                    pushUndo()
                    dirty = true
                    updateTitle()
                    toast("$n diganti")
                }
            }
            .setNegativeButton("Tutup", null).show()
    }

    private fun showPackages() {
        Thread {
            val txt = try {
                py().getModule("runner").callAttr("packages").toString()
            } catch (e: Throwable) {
                "Gagal: $e"
            }
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("Python & paket")
                    .setMessage(txt).setPositiveButton("OK", null).show()
            }
        }.start()
    }

    private fun adjustFont(d: Float) {
        fontSize = (fontSize + d).coerceIn(9f, 28f)
        prefs.edit().putFloat("font", fontSize).apply()
        editor.textSize = fontSize
        out.textSize = fontSize - 1
    }

    private fun toggleTheme() {
        th = if (th === dark) light else dark
        prefs.edit().putBoolean("dark", th === dark).apply()
        applyTheme()
    }

    private fun showMenu(v: View) {
        val items = listOf(
            "File baru", "Buka file", "Simpan", "Ganti nama", "Hapus file", "Import file .py",
            "Bagikan kode", "Contoh kode", "Cari & ganti", "Salin output", "Hapus output",
            "Python & paket", "Font +", "Font −", "Tema gelap/terang"
        )
        val pm = PopupMenu(this, v)
        items.forEachIndexed { i, s -> pm.menu.add(0, i, i, s) }
        pm.setOnMenuItemClickListener { m ->
            when (m.itemId) {
                0 -> newFile()
                1 -> openFile()
                2 -> saveFile()
                3 -> renameFile()
                4 -> deleteFile()
                5 -> pickImport()
                6 -> shareCode()
                7 -> showExamples()
                8 -> findReplace()
                9 -> copyOutput()
                10 -> out.text = ""
                11 -> showPackages()
                12 -> adjustFont(1f)
                13 -> adjustFont(-1f)
                14 -> toggleTheme()
            }
            true
        }
        pm.show()
    }
}
