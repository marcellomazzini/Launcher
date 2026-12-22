package com.mazzini.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.util.TypedValue

private const val REQ_ICON = 803

/** Painel > Todos os Aplicativos: nome, icone, mostrar ou ocultar, grupo e ordem de cada app. */
class AppsEditorActivity : Activity() {
    private lateinit var list: MutableList<AppPrefs.Entry>
    private lateinit var content: LinearLayout
    private var pendingKey: String? = null

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = AppPrefs.entries(this, loadLaunchableApps(this, includeSelf = false))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(content)
        })
        render()
    }

    private fun render() {
        content.removeAllViews()
        content.addView(TextView(this).apply {
            text = "Todos os Aplicativos"
            setTextColor(Color.WHITE)
            textSize = 20f
        })
        content.addView(TextView(this).apply {
            text = "Nome, ícone, mostrar ou ocultar, grupo (01, 02, 03) e ordem de cada app."
            setTextColor(0xFFB3B3B3.toInt())
            textSize = 14f
            setPadding(0, dp(6), 0, 0)
        })
        list.sortWith(compareBy({ it.group }, { it.order }))
        list.forEach { content.addView(row(it)) }
    }

    private fun row(e: AppPrefs.Entry): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(0xFF111111.toInt(), 0xFF262626.toInt(), 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(ImageView(this).apply {
            setImageDrawable(AppPrefs.iconDrawable(this@AppsEditorActivity, e))
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(0, 0, dp(10), 0) }
        })
        val name = EditText(this).apply {
            setText(e.label)
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
            background = box(Color.BLACK, 0xFF3A3A3A.toInt(), 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "Nome de ${e.baseLabel}"
        }
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val t = s?.toString()?.trim().orEmpty()
                e.label = if (t.isEmpty()) e.baseLabel else t
                AppPrefs.saveAll(this@AppsEditorActivity, list)
            }
        })
        top.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(top)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        }
        val show = CheckBox(this).apply {
            text = "Mostrar"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = !e.hidden
            setOnCheckedChangeListener { _, checked ->
                e.hidden = !checked
                AppPrefs.saveAll(this@AppsEditorActivity, list)
            }
        }
        actions.addView(show)
        actions.addView(small("Ícone") { pickIcon(e) }, weighted())
        actions.addView(small("Grupo ${e.group}") {
            e.group = e.group % 3 + 1
            e.order = Long.MAX_VALUE / 2
            commit()
        }, weighted())
        actions.addView(small("▲") { move(e, -1) }, fixed())
        actions.addView(small("▼") { move(e, +1) }, fixed())
        card.addView(actions)

        if (e.info.activityInfo.packageName != packageName) {
            card.addView(small("Desinstalar") { confirmUninstall(e) }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
                    .apply { topMargin = dp(8) }
            })
        }
        return card
    }

    private fun pickIcon(e: AppPrefs.Entry) {
        val names = ConfigServer.LIBRARY
        val opts = (listOf("Padrão", "Enviar imagem") + names.map { it.removePrefix("ic_") }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Ícone de ${e.label}")
            .setItems(opts) { _, w ->
                when (w) {
                    0 -> { e.icon = null; AppPrefs.deleteCustomIcon(this, e.key); commit() }
                    1 -> {
                        pendingKey = e.key
                        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_ICON)
                    }
                    else -> { e.icon = names[w - 2]; commit() }
                }
            }
            .show()
    }

    @Deprecated("Usa o fluxo padrao de Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_ICON || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val key = pendingKey ?: return
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            if (!AppPrefs.saveCustomIcon(this, key, bytes)) throw IllegalArgumentException()
            list.find { it.key == key }?.icon = "custom"
            commit()
        } catch (ex: Exception) {
            Toast.makeText(this, "Não foi possível usar essa imagem", Toast.LENGTH_SHORT).show()
        }
    }

    /** Sobe ou desce o app dentro do proprio grupo. */
    private fun move(e: AppPrefs.Entry, dir: Int) {
        AppPrefs.renumber(list)
        val same = list.filter { it.group == e.group }.sortedBy { it.order }
        val i = same.indexOf(e)
        val j = i + dir
        if (i < 0 || j !in same.indices) return
        val other = same[j]
        val tmp = e.order
        e.order = other.order
        other.order = tmp
        commit()
    }

    private fun confirmUninstall(e: AppPrefs.Entry) {
        AlertDialog.Builder(this)
            .setTitle("Desinstalar ${e.label}?")
            .setPositiveButton("Desinstalar") { _, _ -> AppPrefs.uninstall(this, e.info.activityInfo.packageName) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun commit() {
        AppPrefs.renumber(list)
        AppPrefs.saveAll(this, list)
        render()
    }

    private fun box(fill: Int, stroke: Int?, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun weighted() = LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
    private fun fixed() = LinearLayout.LayoutParams(dp(48), dp(44)).apply { setMargins(dp(3), 0, dp(3), 0) }

    private fun small(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 13f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = box(Color.TRANSPARENT, 0xFF4A4A4A.toInt(), 10)
        minimumHeight = dp(44)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { onClick() }
    }
}
