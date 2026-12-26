package com.mazzini.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.view.KeyEvent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Ver todos os apps (estilo CarPlay): paginas na horizontal, cada pagina com 3 linhas x 5 colunas.
 * Grupos 01, 02 e 03 em sequencia. Segurar um app abre as opcoes; segurar o fundo troca o wallpaper.
 */
class AllAppsActivity : Activity() {
    private lateinit var entries: MutableList<AppPrefs.Entry>
    private var pendingKey: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        entries = AppPrefs.entries(this, loadLaunchableApps(this, includeSelf = true))

        val pad = dp(16)
        val pageW = resources.displayMetrics.widthPixels
        val pageH = resources.displayMetrics.heightPixels
        val tileW = (pageW - pad * 2) / 5
        val tileH = (pageH - dp(80)) / 3 - dp(6)   // 3 linhas por pagina, com o titulo em cima

        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        // Duas secoes: "Apps" (grupo 1) e "Apps de Fábrica" (grupos 2 e 3, o 2 vem antes do 3)
        val sections = listOf(listOf(1) to "Apps", listOf(2, 3) to "Apps de Fábrica")
        for ((gs, title) in sections) {
            val items = entries.filter { !it.hidden && it.group in gs }
                .sortedWith(compareBy({ if (it.group == 2) 0 else if (it.group == 3) 1 else 0 }, { it.order }))
            // Apps de Fabrica: o atalho "Trocar Launcher" fica como primeiro item da secao
            val cells: List<AppPrefs.Entry?> = if (title == "Apps de Fábrica") listOf<AppPrefs.Entry?>(null) + items else items
            cells.chunked(15).forEachIndexed { pi, chunk ->
                val page = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(pad, dp(12), pad, dp(8))
                    layoutParams = LinearLayout.LayoutParams(pageW, LinearLayout.LayoutParams.MATCH_PARENT)
                }
                // Titulo so na primeira pagina do grupo; nas outras fica o espaco vazio para alinhar
                page.addView(TextView(this).apply {
                    text = if (pi == 0) title else " "
                    setTextColor(0xFF9E9E9E.toInt())
                    textSize = 13f
                    setPadding(dp(4), 0, 0, dp(6))
                })
                val grid = GridLayout(this).apply { columnCount = 5 }
                chunk.forEach { grid.addView(if (it == null) switchTile(tileW, tileH) else tile(it, tileW, tileH)) }
                page.addView(grid)
                strip.addView(page)
            }
        }


        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(strip)
            // Segurar o fundo (entre os apps) troca o wallpaper
            setOnLongClickListener { wallpaperMenu(); true }
            // Ao soltar, a pagina encaixa no lugar certo
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                    handler.postDelayed({
                        val target = ((scrollX + pageW / 2) / pageW) * pageW
                        smoothScrollTo(target, 0)
                    }, 120)
                }
                false
            }
        }

        val wallpaper = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val custom = File(filesDir, AppPrefs.WALLPAPER).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        if (custom != null) wallpaper.setImageBitmap(custom) else wallpaper.setImageResource(R.drawable.wallpaper_apps)
        val shade = View(this).apply { setBackgroundColor(0x99000000.toInt()) }

        val root = FrameLayout(this)
        root.addView(wallpaper, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(shade, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
    }

    /** Atalho para a tela de trocar o launcher padrao (abre a lista de apps padrao do sistema). */
    /** Mesmo formato dos outros apps: icone + nome. Abre a tela de trocar launcher do Android. */
    private fun switchTile(w: Int, h: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(10), dp(6), dp(8))
            setOnClickListener {
                startActivity(Intent("android.settings.HOME_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_cp_trocarlauncher)
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80))
        })
        box.addView(TextView(this).apply {
            text = "Trocar Launcher"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, dp(6), 0, 0)
        })
        box.layoutParams = GridLayout.LayoutParams().apply {
            width = w
            height = h
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        return box
    }

    private fun tile(e: AppPrefs.Entry, w: Int, h: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(10), dp(6), dp(8))
            setOnClickListener { launch(e) }
            setOnLongClickListener { appMenu(e); true }
        }
        box.addView(ImageView(this).apply {
            setImageDrawable(AppPrefs.iconDrawable(this@AllAppsActivity, e))
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80))
        })
        box.addView(TextView(this).apply {
            text = e.label
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 2   // quebra nas palavras; sem "..." para nao cortar o nome
            setPadding(0, dp(6), 0, 0)
        })
        box.layoutParams = GridLayout.LayoutParams().apply {
            width = w
            height = h
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        return box
    }

    private fun launch(e: AppPrefs.Entry) {
        val a = e.info.activityInfo
        // Abrir o radio pela lista tambem para o CarPlay (mesma regra da tela inicial)
        if (a.packageName.lowercase().contains("radio")) {
            val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        // Mesma regra de AppConfig.launch: abrir o CarPlay corta o rádio
        if (a.packageName.lowercase().contains("carlink") || a.name.lowercase().contains("carlink")) {
            sendBroadcast(Intent(RADIO_OFF_ACTION).setPackage(packageName))
        }
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(a.packageName, a.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Segurar um app: renomear, ocultar, trocar icone, mover de grupo ou desinstalar. */
    private fun appMenu(e: AppPrefs.Entry) {
        val pkg = e.info.activityInfo.packageName
        if (pkg == packageName) {
            Toast.makeText(this, "Este é o launcher", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(e.label)
            .setItems(arrayOf("Renomear", "Ocultar", "Trocar ícone", "Mover para grupo", "Desinstalar")) { _, w ->
                when (w) {
                    0 -> renameMenu(e)
                    1 -> { e.hidden = true; commit() }
                    2 -> iconMenu(e)
                    3 -> groupMenu(e)
                    4 -> AlertDialog.Builder(this)
                        .setTitle("Desinstalar ${e.label}?")
                        .setPositiveButton("Desinstalar") { _, _ -> AppPrefs.uninstall(this, pkg) }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            }
            .show()
    }

    private fun renameMenu(e: AppPrefs.Entry) {
        val input = EditText(this).apply {
            setText(e.label)
            setSingleLine(true)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Renomear")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                e.label = input.text.toString().trim().ifEmpty { e.baseLabel }
                commit()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun iconMenu(e: AppPrefs.Entry) {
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

    private fun groupMenu(e: AppPrefs.Entry) {
        AlertDialog.Builder(this)
            .setTitle("Mover ${e.label} para")
            .setItems(arrayOf("Apps", "Apps de Fábrica (primeiros)", "Apps de Fábrica")) { _, w ->
                e.group = w + 1
                e.order = Long.MAX_VALUE / 2   // vai para o fim do grupo
                commit()
            }
            .show()
    }

    /** Fundo da tela: trocar a imagem ou voltar ao padrao. */
    private fun wallpaperMenu() {
        AlertDialog.Builder(this)
            .setTitle("Fundo da tela")
            .setItems(arrayOf("Escolher imagem", "Voltar ao padrão")) { _, w ->
                if (w == 0) {
                    startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_WALL)
                } else {
                    File(filesDir, AppPrefs.WALLPAPER).delete()
                    recreate()
                }
            }
            .show()
    }

    /** Salva a lista e recarrega a tela. */
    private fun commit() {
        AppPrefs.renumber(entries)
        AppPrefs.saveAll(this, entries)
        recreate()
    }

    @Deprecated("Usa o fluxo padrao de Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            when (requestCode) {
                REQ_ICON -> {
                    val key = pendingKey ?: return
                    if (!AppPrefs.saveCustomIcon(this, key, bytes)) throw IllegalArgumentException()
                    entries.find { it.key == key }?.icon = "custom"
                    commit()
                }
                REQ_WALL -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) sample *= 2
                    val bmp = BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
                    ) ?: return
                    File(filesDir, AppPrefs.WALLPAPER).outputStream().use {
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it)
                    }
                    recreate()
                }
            }
        } catch (ex: Exception) {
            Toast.makeText(this, "Não foi possível usar essa imagem", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val REQ_WALL = 801
        private const val REQ_ICON = 802
    }
}
