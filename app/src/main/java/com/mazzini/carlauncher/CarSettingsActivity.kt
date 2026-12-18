package com.mazzini.carlauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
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
 * Ajustes dentro da central (sem iPhone): nome, cidade, mostrar/esconder itens e fotos.
 * Nomes, icones e ordem continuam no painel do iPhone.
 */
class CarSettingsActivity : Activity() {
    private lateinit var cfg: LauncherConfig
    private lateinit var driverEdit: EditText
    private lateinit var cityEdit: EditText
    private val checks = mutableListOf<Pair<LauncherConfig.Item, CheckBox>>()
    private var pendingKind: String? = null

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

        root.addView(heading("Mostrar na tela"))
        // Só itens que podem ser ocultados (os de sistema mudam só nome e ícone, no painel do iPhone)
        addSection(root, "Lateral", cfg.side.filter { it.id !in SYS_IDS })
        addSection(root, "Rodapé", cfg.bottom.filter { it.id !in SYS_IDS })

        root.addView(heading("Fotos"))
        root.addView(button("Trocar foto do carro") { pick("car") })
        root.addView(button("Trocar logo") { pick("logo") })

        root.addView(button("Salvar") { save() })

        val ip = ConfigServer.localIp() ?: "IP-da-central"
        root.addView(label("Nomes, ícones e ordem: painel no iPhone, em http://$ip:8080"))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun addSection(root: LinearLayout, name: String, items: List<LauncherConfig.Item>) {
        root.addView(label(name))
        items.sortedBy { it.order }.forEach { item ->
            val box = CheckBox(this).apply {
                text = item.label
                setTextColor(Color.WHITE)
                textSize = 16f
                isChecked = item.visible
            }
            checks.add(item to box)
            root.addView(box)
        }
    }

    private fun pick(kind: String) {
        pendingKind = kind
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PICK)
    }

    @Deprecated("Usa o fluxo padrao de Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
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

    private fun save() {
        cfg.driver = driverEdit.text.toString().trim()
        val newCity = cityEdit.text.toString().trim()
        val cityChanged = newCity != cfg.city
        cfg.city = newCity
        if (cityChanged) {
            cfg.lat = null
            cfg.lon = null
        }
        checks.forEach { (item, box) -> item.visible = box.isChecked }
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
                    if (geo == null) toast("Cidade não encontrada. Verifique o nome.")
                    else toast("Salvo")
                    finish()
                }
            }.start()
        } else {
            toast("Salvo")
            finish()
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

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

    companion object {
        private const val REQ_PICK = 701
        private val SYS_IDS = setOf(
            "wifi", "bluetooth", "launcher_settings",
            "vol_minus", "volume_level", "vol_plus", "settings", "all_apps"
        )
    }
}
