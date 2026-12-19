package com.mazzini.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ImageView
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
    private lateinit var brandEdit: EditText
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
            setPadding(dp(20), dp(20), dp(20), dp(28))
            setBackgroundColor(Color.BLACK)
        }
        root.addView(TextView(this).apply {
            text = "Ajustes da central"
            setTextColor(Color.WHITE)
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        root.addView(hint("As alterações valem ao tocar em Salvar."))

        val c1 = card("Motorista e clima")
        c1.addView(label("Nome do motorista"))
        driverEdit = edit(cfg.driver)
        c1.addView(driverEdit)
        c1.addView(label("Nome da marca (aparece se não houver logotipo)"))
        brandEdit = edit(cfg.brand)
        c1.addView(brandEdit)
        c1.addView(label("Cidade (para o clima)"))
        cityEdit = edit(cfg.city)
        c1.addView(cityEdit)
        c1.addView(hint("Sem internet, o clima fica oculto na tela inicial."))
        root.addView(c1)

        val c2 = card("Topo, lateral e rodapé")
        editor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c2.addView(editor)
        root.addView(c2)
        renderEditor()

        val c3 = card("Fotos")
        c3.addView(hint("O fundo da foto do carro e do logotipo vira transparente automaticamente."))
        c3.addView(ghostButton("Trocar foto do carro") { pick("car") })
        c3.addView(ghostButton("Trocar logotipo") { pick("logo") })
        root.addView(c3)

        val ip = ConfigServer.localIp() ?: "IP-da-central"
        val url = "http://$ip:8080"
        val c4 = card("Ajustar pelo celular")
        c4.addView(hint("Escaneie o código com a câmera do celular, ou digite o endereço abaixo."))
        c4.addView(ImageView(this).apply {
            setImageBitmap(qrBitmap(url, dp(240)))
            contentDescription = "Código QR com o endereço $url"
            layoutParams = LinearLayout.LayoutParams(dp(240), dp(240)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) }
        })
        c4.addView(TextView(this).apply {
            text = url
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(c4)

        root.addView(button("Salvar") { save() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(root)
        })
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
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panel(0xFF0A0A0A.toInt(), LINE, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameEdit = edit(item.label)
        nameEdit.contentDescription = "Nome de ${item.label}"
        nameEdits.add(item to nameEdit)
        top.addView(nameEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (movable) {
            val cb = CheckBox(this).apply {
                text = "Mostrar"
                setTextColor(Color.WHITE)
                textSize = 15f
                buttonTintList = ColorStateList.valueOf(ACCENT)
                isChecked = item.visible
            }
            visChecks.add(item to cb)
            top.addView(cb)
        }
        wrap.addView(top)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(smallButton("Ícone: ${iconLabel(item)}") { pickIcon(item) }, weighted())
        if (item.type == "app" || item.id == "screen_off") {
            actions.addView(smallButton("App: ${appLabel(item)}") { pickApp(item) }, weighted())
        }
        if (movable) {
            actions.addView(smallButton("▲") { move(item, -1) }.apply { contentDescription = "Mover ${item.label} para cima" }, fixed())
            actions.addView(smallButton("▼") { move(item, +1) }.apply { contentDescription = "Mover ${item.label} para baixo" }, fixed())
        }
        wrap.addView(actions)
        return wrap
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
            // Mesmo tratamento do painel do celular: borda de cor única vira transparente
            val out = ConfigServer(this).keyBackground(bmp)
            FileOutputStream(File(filesDir, name)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Toast.makeText(this, "Imagem salva", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível usar essa imagem", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Salvar ----------

    private fun save() {
        captureEdits()
        cfg.driver = driverEdit.text.toString().trim()
        cfg.brand = brandEdit.text.toString().trim()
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

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val matrix = com.google.zxing.qrcode.QRCodeWriter()
            .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            pixels[y * size + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun weighted() = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
    private fun fixed() = LinearLayout.LayoutParams(dp(56), dp(48)).apply { setMargins(dp(3), 0, dp(3), 0) }

    private fun box(fill: Int, stroke: Int?, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    /** Cartao escuro com titulo, como as secoes do painel do celular. */
    private fun card(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = panel(CARD, LINE, 14)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(14) }
        addView(TextView(this@CarSettingsActivity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
    }

    private fun panel(fill: Int, stroke: Int?, radiusDp: Int) = box(fill, stroke, radiusDp)

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(MUTED)
        textSize = 15f
        setPadding(0, dp(12), 0, 0)
    }

    private fun hint(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(MUTED)
        textSize = 14f
        setPadding(0, dp(6), 0, 0)
    }

    private fun edit(value: String) = EditText(this).apply {
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF7A7A7A.toInt())
        textSize = 17f
        setSingleLine(true)
        minimumHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = box(Color.BLACK, 0xFF3A3A3A.toInt(), 10)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(6) }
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

    /** Botao principal (acento azul), como "Salvar" no painel. */
    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 17f
        isAllCaps = false
        setTextColor(0xFF00131C.toInt())
        background = box(ACCENT, null, 12)
        minimumHeight = dp(52)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(18) }
    }

    /** Botao secundario (contorno), como os botoes "ghost" do painel. */
    private fun ghostButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = box(Color.TRANSPARENT, 0xFF4A4A4A.toInt(), 12)
        minimumHeight = dp(48)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) }
    }

    private fun smallButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 14f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = box(Color.TRANSPARENT, 0xFF4A4A4A.toInt(), 10)
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { onClick() }
    }

    companion object {
        private const val REQ_PICK = 701
        private val ACCENT = 0xFF4FC3F7.toInt()
        private val CARD = 0xFF111111.toInt()
        private val LINE = 0xFF262626.toInt()
        private val MUTED = 0xFFB3B3B3.toInt()
        private const val REQ_APP = 702
        private val SYS_IDS = setOf(
            "wifi", "bluetooth", "launcher_settings",
            "vol_minus", "volume_level", "vol_plus", "settings", "all_apps"
        )
    }
}
