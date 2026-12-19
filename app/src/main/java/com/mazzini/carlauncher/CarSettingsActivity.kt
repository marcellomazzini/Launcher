package com.mazzini.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

/**
 * Ajustes dentro da central: nome, cidade, fotos e, por item, mostrar/ocultar, nome, icone (biblioteca),
 * app (para atalhos de app) e ordem. Itens de sistema mudam so nome e icone.
 * Os mesmos dados ficam no painel do iPhone.
 */
class CarSettingsActivity : Activity() {
    private lateinit var cfg: LauncherConfig
    private lateinit var driverEdit: EditText
    private lateinit var cityEdit: EditText
    private lateinit var editor: LinearLayout
    private val nameEdits = mutableListOf<Pair<LauncherConfig.Item, EditText>>()
    private val visChecks = mutableListOf<Pair<LauncherConfig.Item, CheckBox>>()
    private var pendingKind: String? = null
    private var pendingSlot: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = LauncherStore.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(20), dp(32), dp(24))
            setBackgroundColor(Color.BLACK)
        }
        root.addView(heading("Ajustes do Car Launcher"))

        root.addView(label("Nome do motorista"))
        driverEdit = edit(cfg.driver)
        root.addView(driverEdit)

        root.addView(label("Cidade (para o clima)"))
        cityEdit = edit(cfg.city)
        root.addView(cityEdit)

        root.addView(heading("Topo, lateral e rodapé"))
        editor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(editor)
        renderEditor()

        root.addView(heading("Fotos"))
        root.addView(button("Trocar foto do carro") { pick("car") })
        root.addView(button("Trocar logo") { pick("logo") })

        root.addView(button("Salvar") { save() })

        val ip = ConfigServer.localIp() ?: "IP-da-central"
        root.addView(label("Também dá para ajustar no painel do iPhone: http://$ip:8080"))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    // ---------- Lista de itens ----------

    private fun renderEditor() {
        editor.removeAllViews()
        nameEdits.clear()
        visChecks.clear()
        section("Topo", cfg.top)
        section("Lateral", cfg.side)
        section("Rodapé", cfg.bottom)
    }

    private fun section(title: String, items: List<LauncherConfig.Item>) {
        editor.addView(label(title))
        items.sortedBy { it.order }.forEach { item -> editor.addView(itemRow(item)) }
    }

    private fun itemRow(item: LauncherConfig.Item): View {
        val movable = item.id !in SYS_IDS
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameEdit = edit(item.label)
        nameEdits.add(item to nameEdit)
        top.addView(nameEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (movable) {
            val cb = CheckBox(this).apply {
                text = "Mostrar"
                setTextColor(Color.WHITE)
                isChecked = item.visible
            }
            visChecks.add(item to cb)
            top.addView(cb)
        }
        box.addView(top)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        actions.addView(smallButton("Ícone: ${iconLabel(item)}") { pickIcon(item) }, weighted())
        if (item.type == "app" || item.id == "screen_off") {
            actions.addView(smallButton("App: ${appLabel(item)}") { pickApp(item) }, weighted())
        }
        if (movable) {
            actions.addView(smallButton("▲") { move(item, -1) }, fixed())
            actions.addView(smallButton("▼") { move(item, +1) }, fixed())
        }
        box.addView(actions)
        return box
    }

    /** Guarda o que foi digitado/marcado antes de redesenhar a lista. */
    private fun captureEdits() {
        nameEdits.forEach { (item, e) ->
            val t = e.text.toString().trim()
            if (t.isNotEmpty()) item.label = t
        }
        visChecks.forEach { (item, cb) -> item.visible = cb.isChecked }
    }

    private fun move(item: LauncherConfig.Item, dir: Int) {
        captureEdits()
        val group = if (cfg.side.any { it.id == item.id }) cfg.side else cfg.bottom
        // Só troca de lugar com outro item movel do mesmo grupo
        val movable = group.filter { it.id !in SYS_IDS }.sortedBy { it.order }
        val idx = movable.indexOfFirst { it.id == item.id }
        val other = movable.getOrNull(idx + dir) ?: return
        val tmp = item.order
        item.order = other.order
        other.order = tmp
        renderEditor()
    }

    private fun iconLabel(item: LauncherConfig.Item): String =
        if (item.icon.startsWith("lib:")) item.icon.removePrefix("lib:").removePrefix("ic_") else "padrão"

    private fun pickIcon(item: LauncherConfig.Item) {
        captureEdits()
        val names = ConfigServer.LIBRARY
        val options = (listOf("Padrão") + names.map { it.removePrefix("ic_") }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Ícone de ${item.label}")
            .setItems(options) { _, which ->
                item.icon = if (which == 0) "default" else "lib:${names[which - 1]}"
                renderEditor()
            }
            .show()
    }

    private fun pickApp(item: LauncherConfig.Item) {
        captureEdits()
        pendingSlot = item.id
        startActivityForResult(
            Intent(this, AppPickerActivity::class.java).putExtra("slot", item.id),
            REQ_APP
        )
    }

    private fun appLabel(item: LauncherConfig.Item): String {
        val target = item.target ?: return "escolher"
        return try {
            val cn = ComponentName.unflattenFromString(target)
            if (cn != null) packageManager.getActivityInfo(cn, 0).loadLabel(packageManager).toString()
            else target
        } catch (e: Exception) {
            target
        }
    }

    // ---------- Fotos ----------

    private fun pick(kind: String) {
        pendingKind = kind
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PICK)
    }

    @Deprecated("Usa o fluxo padrao de Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_APP) {
            if (resultCode != RESULT_OK) return
            val target = data?.getStringExtra("target") ?: return
            val slot = pendingSlot ?: return
            cfg.all().find { it.id == slot }?.let {
                it.target = target
                it.type = "app"
            }
            renderEditor()
            return
        }
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val kind = pendingKind ?: return
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            val bmp: Bitmap = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return
            val name = if (kind == "car") "car.png" else "logo.png"
            FileOutputStream(File(filesDir, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Toast.makeText(this, "Imagem salva", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível usar essa imagem", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Salvar ----------

    private fun save() {
        captureEdits()
        cfg.driver = driverEdit.text.toString().trim()
        val newCity = cityEdit.text.toString().trim()
        val cityChanged = newCity != cfg.city
        cfg.city = newCity
        if (cityChanged) {
            cfg.lat = null
            cfg.lon = null
        }
        LauncherStore.save(this, cfg)

        if (cityChanged && newCity.isNotEmpty()) {
            Thread {
                val geo = Geo.lookup(newCity)
                val c = LauncherStore.load(this)
                if (geo != null) {
                    c.lat = geo.first
                    c.lon = geo.second
                    LauncherStore.save(this, c)
                }
                runOnUiThread {
                    if (geo == null) toast("Cidade salva. Sem internet ou nome não encontrado: o clima tenta de novo depois.")
                    else toast("Salvo")
                    finish()
                }
            }.start()
        } else {
            toast("Salvo")
            finish()
        }
    }

    // ---------- Helpers de tela ----------

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun weighted() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    private fun fixed() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 20f
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(0xFFAAAAAA.toInt())
        textSize = 14f
        setPadding(0, dp(10), 0, dp(4))
    }

    private fun edit(value: String) = EditText(this).apply {
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF666666.toInt())
        textSize = 18f
        setSingleLine(true)
        imeOptions = EditorInfo.IME_ACTION_DONE
        setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                // OK do teclado: fecha o teclado e tira o foco do campo
                clearFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 16f
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }
    }

    private fun smallButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 13f
        setOnClickListener { onClick() }
    }

    companion object {
        private const val REQ_PICK = 701
        private const val REQ_APP = 702
        private val SYS_IDS = setOf(
            "wifi", "bluetooth", "launcher_settings",
            "vol_minus", "volume_level", "vol_plus", "settings", "all_apps"
        )
    }
}
