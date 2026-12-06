package com.example.pyrun

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.CountDownLatch

/** Jembatan Python -> Android (dipanggil dari runner.py). */
class Bridge(private val act: MainActivity) {
    @Volatile private var latch: CountDownLatch? = null
    @Volatile private var answer: String = ""

    fun write(s: String) {
        act.runOnUiThread { act.appendOut(s) }
    }

    fun ask(prompt: String): String {
        val l = CountDownLatch(1)
        latch = l
        answer = ""
        act.runOnUiThread {
            act.showInput(prompt) { text ->
                answer = text
                l.countDown()
            }
        }
        l.await()
        return answer
    }

    fun cancelAsk() {
        latch?.countDown()
    }
}

class MainActivity : Activity() {

    private lateinit var runner: PyObject
    private lateinit var bridge: Bridge
    private lateinit var editor: EditText
    private lateinit var output: TextView
    private lateinit var outScroll: ScrollView
    private lateinit var title: TextView
    private lateinit var runBtn: Button
    private var running = false
    private var curName: String? = null
    private var fontSize = 14f
    private var inputDialog: AlertDialog? = null

    private val REQ_IMPORT = 42
    private val prefs by lazy { getSharedPreferences("pyrun", MODE_PRIVATE) }
    private val scriptDir by lazy { File(filesDir, "scripts").apply { mkdirs() } }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        val py = Python.getInstance()
        runner = py.getModule("runner")
        // folder skrip: bisa di-import & jadi folder kerja (untuk open('data.csv'))
        py.getModule("sys").get("path")!!.callAttr("insert", 0, scriptDir.absolutePath)
        py.getModule("os").callAttr("chdir", scriptDir.absolutePath)
        bridge = Bridge(this)
        buildUi()
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().putString("code", editor.text.toString()).putString("name", curName).apply()
    }

    // ---------- UI ----------
    private fun buildUi() {
        val pad = dp(10)
        val mono = Typeface.MONOSPACE

        title = TextView(this).apply {
            textSize = 16f
            setTextColor(0xFF6CB6FF.toInt())
        }
        val menuBtn = Button(this).apply {
            text = "⋮"
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { showMenu(this) }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(menuBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }

        editor = EditText(this).apply {
            setText(prefs.getString("code", null) ?: "print('Halo dari Python di Android!')\n")
            typeface = mono
            textSize = fontSize
            setTextColor(0xFFE6E6E6.toInt())
            setBackgroundColor(0xFF2A2D34.toInt())
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(pad, pad, pad, pad)
        }
        curName = prefs.getString("name", null)

        // baris simbol
        val symbols = listOf("⇥", "(", ")", "[", "]", "{", "}", ":", "\"", "'", "=", "#", "_", "+", "-", "*", "/", "%", "<", ">", "\\", ".", ",")
        val symRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (s in symbols) {
            symRow.addView(Button(this).apply {
                text = s
                isAllCaps = false
                textSize = 15f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener { insert(if (s == "⇥") "    " else s) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
        }
        val symScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(symRow)
        }

        runBtn = Button(this).apply { text = "▶ Jalankan"; setOnClickListener { runCode() } }
        val clearBtn = Button(this).apply { text = "Hapus output"; setOnClickListener { output.text = "" } }
        val resetBtn = Button(this).apply {
            text = "Reset"
            setOnClickListener { runner.callAttr("reset"); toast("Variabel direset") }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            addView(runBtn, lp)
            addView(clearBtn, lp)
            addView(resetBtn, lp)
        }

        output = TextView(this).apply {
            typeface = mono
            textSize = fontSize - 1
            setTextColor(0xFF9EE493.toInt())
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
        }
        outScroll = ScrollView(this).apply {
            setBackgroundColor(0xFF15171C.toInt())
            addView(output)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1E1F24.toInt())
            setPadding(pad, pad, pad, pad)
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(symScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(outScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        updateTitle()
    }

    private fun updateTitle() {
        title.text = "PyRun  •  " + (curName ?: "tanpa nama")
    }

    private fun insert(t: String) {
        val s = editor.selectionStart.coerceAtLeast(0)
        val e = editor.selectionEnd.coerceAtLeast(0)
        editor.text.replace(minOf(s, e), maxOf(s, e), t)
    }

    // ---------- Output & input ----------
    fun appendOut(s: String) {
        output.append(s)
        if (output.length() > 200000) output.text = output.text.takeLast(100000)
        outScroll.post { outScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun showInput(prompt: String, cb: (String) -> Unit) {
        val et = EditText(this).apply { setSingleLine() }
        inputDialog = AlertDialog.Builder(this)
            .setTitle(if (prompt.isEmpty()) "input()" else prompt)
            .setView(et)
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ ->
                val t = et.text.toString()
                appendOut(t + "\n")
                cb(t)
            }
            .create()
        inputDialog?.show()
    }

    // ---------- Jalankan / Stop ----------
    private fun runCode() {
        if (running) {
            runner.callAttr("stop")
            inputDialog?.dismiss()
            bridge.cancelAsk()
            return
        }
        running = true
        runBtn.text = "■ Stop"
        output.text = ""
        val code = editor.text.toString()
        Thread {
            val status = try {
                runner.callAttr("run", code, bridge).toString()
            } catch (e: Exception) {
                "Error: " + e.message
            }
            runOnUiThread {
                appendOut("\n" + status + "\n")
                running = false
                runBtn.text = "▶ Jalankan"
            }
        }.start()
    }

    // ---------- Menu & file ----------
    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        val items = listOf("Baru", "Buka...", "Impor file...", "Simpan...", "Hapus...",
            "Contoh kode", "Bagikan kode", "Salin output", "Font +", "Font -")
        items.forEachIndexed { i, t -> m.menu.add(0, i, i, t) }
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> { editor.setText(""); curName = null; updateTitle() }
                1 -> openFile()
                2 -> pickImport()
                3 -> saveFile()
                4 -> deleteFile()
                5 -> showExamples()
                6 -> shareCode()
                7 -> copyOutput()
                8 -> setFont(fontSize + 2)
                9 -> setFont(fontSize - 2)
            }
            true
        }
        m.show()
    }

    private fun setFont(v: Float) {
        fontSize = v.coerceIn(9f, 28f)
        editor.textSize = fontSize
        output.textSize = fontSize - 1
    }

    private fun scriptNames(): List<String> =
        scriptDir.listFiles()?.filter { it.isFile && it.extension == "py" }?.map { it.name }?.sorted() ?: emptyList()

    private fun allNames(): List<String> =
        scriptDir.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted() ?: emptyList()

    private fun openFile() {
        val names = scriptNames()
        if (names.isEmpty()) { toast("Belum ada file tersimpan"); return }
        AlertDialog.Builder(this).setTitle("Buka")
            .setItems(names.toTypedArray()) { _, i ->
                editor.setText(File(scriptDir, names[i]).readText())
                curName = names[i]
                updateTitle()
            }.show()
    }

    // ---------- Impor file ----------
    private fun pickImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(i, REQ_IMPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        data.data?.let { uris.add(it) }
        importUris(uris.distinct())
    }

    private fun queryName(uri: Uri): String? =
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }

    private fun importUris(uris: List<Uri>) {
        var count = 0
        var lastPy: String? = null
        for (u in uris) {
            try {
                val name = (queryName(u) ?: "import_" + (count + 1) + ".py").replace("/", "_")
                val target = File(scriptDir, name)
                contentResolver.openInputStream(u)?.use { inp ->
                    target.outputStream().use { out -> inp.copyTo(out) }
                }
                count++
                if (name.endsWith(".py")) lastPy = name
            } catch (e: Exception) {
                toast("Gagal impor: " + e.message)
            }
        }
        if (count == 0) return
        lastPy?.let {
            editor.setText(File(scriptDir, it).readText())
            curName = it
            updateTitle()
        }
        toast(count.toString() + " file diimpor")
    }

    // ---------- Simpan / hapus / lainnya ----------
    private fun saveFile() {
        val et = EditText(this).apply { setSingleLine(); setText(curName ?: "skrip.py") }
        AlertDialog.Builder(this).setTitle("Simpan sebagai").setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                var n = et.text.toString().trim().ifEmpty { "skrip.py" }.replace("/", "_")
                if (!n.endsWith(".py")) n += ".py"
                File(scriptDir, n).writeText(editor.text.toString())
                curName = n
                updateTitle()
                toast("Tersimpan: " + n)
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun deleteFile() {
        val names = allNames()
        if (names.isEmpty()) { toast("Tidak ada file"); return }
        AlertDialog.Builder(this).setTitle("Hapus file")
            .setItems(names.toTypedArray()) { _, i ->
                File(scriptDir, names[i]).delete()
                if (curName == names[i]) { curName = null; updateTitle() }
                toast("Dihapus: " + names[i])
            }.show()
    }

    private fun shareCode() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, editor.text.toString())
        }
        startActivity(Intent.createChooser(i, "Bagikan kode"))
    }

    private fun copyOutput() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("output", output.text))
        toast("Output disalin")
    }

    private fun showExamples() {
        val ex = linkedMapOf(
            "Halo Dunia" to "print('Halo Dunia!')\n",
            "Input & hitung" to """
                nama = input('Nama kamu: ')
                umur = int(input('Umur: '))
                print('Halo', nama, '- tahun depan umurmu', umur + 1)
            """.trimIndent() + "\n",
            "Fungsi & loop" to """
                def fib(n):
                    a, b = 0, 1
                    for _ in range(n):
                        yield a
                        a, b = b, a + b

                print(list(fib(15)))
            """.trimIndent() + "\n",
            "Kelas" to """
                class Hewan:
                    def __init__(self, nama):
                        self.nama = nama

                    def suara(self):
                        return '...'

                class Kucing(Hewan):
                    def suara(self):
                        return 'Meong'

                k = Kucing('Mimi')
                print(k.nama, 'berkata', k.suara())
            """.trimIndent() + "\n",
            "Baca file impor" to """
                import os

                print('Folder kerja:', os.getcwd())
                print('Isi folder:', os.listdir('.'))
                # Contoh baca file data hasil impor:
                # print(open('data.txt').read())
            """.trimIndent() + "\n",
            "Ambil data web" to """
                import requests

                r = requests.get('https://api.github.com')
                print(r.status_code)
                print(r.headers['content-type'])
            """.trimIndent() + "\n"
        )
        val keys = ex.keys.toList()
        AlertDialog.Builder(this).setTitle("Contoh kode")
            .setItems(keys.toTypedArray()) { _, i -> editor.setText(ex[keys[i]]) }
            .show()
    }
}
