package com.example.pyrun

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        val runner = Python.getInstance().getModule("runner")

        val pad = (12 * resources.displayMetrics.density).toInt()
        val mono = Typeface.MONOSPACE

        val title = TextView(this).apply {
            text = "PyRun - Python di Android"
            textSize = 18f
            setTextColor(0xFF6CB6FF.toInt())
            setPadding(0, 0, 0, pad / 2)
        }

        val editor = EditText(this).apply {
            setText("print('Halo dari Python di Android!')\n\nimport sys\nprint(sys.version)\n\nfor i in range(3):\n    print('Baris', i)\n")
            typeface = mono
            textSize = 14f
            setTextColor(0xFFE6E6E6.toInt())
            setBackgroundColor(0xFF2A2D34.toInt())
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(pad, pad, pad, pad)
        }

        val output = TextView(this).apply {
            typeface = mono
            textSize = 13f
            setTextColor(0xFF9EE493.toInt())
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
        }
        val outScroll = ScrollView(this).apply {
            setBackgroundColor(0xFF15171C.toInt())
            addView(output)
        }

        val runBtn = Button(this).apply { text = "▶ Jalankan" }
        val clearBtn = Button(this).apply { text = "Hapus output" }
        val resetBtn = Button(this).apply { text = "Reset" }

        runBtn.setOnClickListener {
            val code = editor.text.toString()
            output.text = "Menjalankan..."
            Thread {
                val result = try {
                    runner.callAttr("run", code).toString()
                } catch (e: Exception) {
                    "Error: " + e.message
                }
                runOnUiThread {
                    output.text = if (result.isEmpty()) "(tidak ada output)" else result
                }
            }.start()
        }
        clearBtn.setOnClickListener { output.text = "" }
        resetBtn.setOnClickListener {
            runner.callAttr("reset")
            output.text = "Variabel direset."
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            addView(runBtn, lp)
            addView(clearBtn, lp)
            addView(resetBtn, lp)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1E1F24.toInt())
            setPadding(pad, pad, pad, pad)
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(outScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
    }
}
