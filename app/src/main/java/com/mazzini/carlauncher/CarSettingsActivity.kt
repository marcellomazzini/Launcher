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
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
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
    private lateinit var brandEdit: EditText
    private lateinit var editor: LinearLayout
    private lateinit var imagesBox: LinearLayout
    private val nameEdits = mutableListOf<Pair<LauncherConfig.Item, EditText>>()
    private val visChecks = mutableListOf<Pair<LauncherConfig.Item, CheckBox>>()
    private var pendingKind: String? = null
    private var pendingSlot: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nao abre o teclado sozinho ao entrar (nenhum campo fica selecionado na abertura)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        AppFont.init(this)
        window.decorView.post { AppFont.apply(window.decorView) }
        cfg = LauncherStore.load(this)
        // Abertura pela tela inicial (segurar o carro): ja abre a escolha da imagem
        intent.getStringExtra("pick")?.let { if (it == "car" || it == "logo" || it == "map") pick(it) }

        // Painel em duas colunas: menu a esquerda e uma secao por vez a direita (como o painel do carro)
        val ip = ConfigServer.localIp() ?: "IP-da-central"
        val url = "http://$ip:8080"
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0A0A0A.toInt())
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }
        nav.addView(TextView(this).apply {
            text = "Ajustes"
            setTextColor(Color.WHITE)
            textSize = 28f
            typeface = AppFont.regular()
        })
        nav.addView(TextView(this).apply {
            text = "Para ajustar pelo celular, escaneie o QR code com a câmera do celular ou digite o endereço no navegador, estando na mesma rede Wi-Fi da central."
            setTextColor(MUTED)
            textSize = 12f
            typeface = AppFont.light()
            setPadding(0, dp(10), 0, 0)
        })
        nav.addView(ImageView(this).apply {
            setImageBitmap(qrBitmap(url, dp(200)))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "Código QR com o endereço $url"
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply { topMargin = dp(14) }
        })
        nav.addView(TextView(this).apply {
            text = "Ajustar pelo celular\n$url"
            setTextColor(MUTED)
            textSize = 11f
            typeface = AppFont.light()
            setPadding(0, dp(6), 0, dp(18))
        })

        val content = FrameLayout(this)
        val pageViews = LinkedHashMap<String, View>()
        val navRows = LinkedHashMap<String, TextView>()
        fun showPage(key: String) {
            pageViews.forEach { (k, v) -> v.visibility = if (k == key) View.VISIBLE else View.GONE }
            navRows.forEach { (k, t) ->
                val on = k == key
                t.background = box(if (on) 0xFF1E2A33.toInt() else Color.TRANSPARENT, null, 12)
                t.setTextColor(if (on) Color.WHITE else MUTED)
            }
        }
        fun addSection(key: String, title: String, body: View) {
            val page = ScrollView(this).apply {
                setBackgroundColor(Color.BLACK)
                addView(LinearLayout(this@CarSettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(24), dp(20), dp(24), dp(20))
                    addView(TextView(this@CarSettingsActivity).apply {
                        text = title
                        setTextColor(Color.WHITE)
                        textSize = 24f
                        typeface = AppFont.regular()
                    })
                    addView(body)
                })
            }
            pageViews[key] = page
            content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        fun navRow(key: String, text: String) {
            val t = TextView(this).apply {
                this.text = text
                textSize = 18f
                typeface = AppFont.regular()
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { showPage(key) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) }
            }
            navRows[key] = t
            nav.addView(t)
        }

        // Secao Dados: nome, marca e cidade
        val dados = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dados.addView(hint("As alterações valem ao tocar em Salvar."))
        val c1 = card("Seus dados")
        c1.addView(label("Nome do motorista"))
        driverEdit = edit(cfg.driver)
        watch(driverEdit)
        c1.addView(driverEdit)
        c1.addView(label("Nome da marca (aparece se não houver logotipo)"))
        brandEdit = edit(cfg.brand)
        watch(brandEdit)
        c1.addView(brandEdit)
        c1.addView(hint("O clima usa a localização do carro (GPS, ou da internet se o GPS estiver desligado)."))
        dados.addView(c1)
        addSection("dados", "Dados", dados)

        // Secao Tema: layout e cores da tela inicial (vale ao voltar para a tela inicial)
        val temaBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        temaBody.addView(hint("O tema muda o layout e as cores da tela inicial. Vale ao voltar para a tela inicial."))
        val temaBtns = mutableListOf<Button>()
        val temaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
        }
        fun temaBtn(text: String, id: String) = Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 16f
            minimumHeight = dp(52)
            tag = id
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
            setOnClickListener { cfg.theme = id; scheduleAutoSave(); recolorTema(temaBtns) }
        }
        temaBtns.add(temaBtn("Padrão", "padrao"))
        temaBtns.add(temaBtn("Azul neon", "neon"))
        temaBtns.forEach { temaRow.addView(it) }
        recolorTema(temaBtns)
        temaBody.addView(temaRow)
        addSection("tema", "Tema", temaBody)

        // Secao Imagens: logotipo, foto do carro e mapa
        val imgs = card("Imagens")
        imgs.addView(hint("O fundo da foto do carro e do logotipo vira transparente automaticamente."))
        imagesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        imgs.addView(imagesBox)
        renderImages()
        val mapSize = getSharedPreferences("launcher_ui", MODE_PRIVATE).getString("map_size", null)
        imgs.addView(hint(
            if (mapSize != null) "Tamanho do mapa: ${mapSize.replace("x", " x ")} px. A imagem é recortada para preencher o espaço."
            else "Tamanho do mapa: abra a tela inicial uma vez para medir o espaço."
        ))
        addSection("imagens", "Imagens", imgs)

        // Secao Aplicativos: lista, ocultar, grupo e ordem
        val c2 = card("")
        editor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c2.addView(editor)
        renderEditor()
        addSection("apps", "Aplicativos", c2)

        // Secao Sistema: reiniciar multimidia (oculto) e atualizar o launcher
        val sysPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sysPage.addView(hint("Atualizar baixa a versão mais nova do CarLauncher e pede confirmação na tela."))
        // Reinicia so a multimidia (Android do aparelho), com confirmacao antes
        // Oculto por enquanto (a funcao continua no codigo)
        sysPage.addView(Button(this).apply {
            visibility = android.view.View.GONE
            text = "Reiniciar Central Multimídia"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = box(CARD, 0xFF4A4A4A.toInt(), 12)
            setCompoundDrawablesWithIntrinsicBounds(getDrawable(R.drawable.ic_power), null, null, null)
            compoundDrawablePadding = dp(10)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
            setOnClickListener { confirmReboot() }
        })

        // Atualiza o launcher pela propria central (verifica, baixa e pede confirmacao na tela)
        sysPage.addView(Button(this).apply {
            text = "Atualizar launcher"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = box(CARD, 0xFF4A4A4A.toInt(), 12)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
            setOnClickListener { UpdateChecker.checkAndInstall(this@CarSettingsActivity) }
        })

        addSection("sistema", "Sistema", sysPage)

        navRow("dados", "Dados")
        navRow("tema", "Tema")
        navRow("imagens", "Imagens")
        navRow("apps", "Aplicativos")
        navRow("sistema", "Sistema")
        showPage("dados")

        // Versao atual e atualizacao, sempre visiveis no menu (verifica ao abrir)
        val updBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(22), 0, 0)
        }
        val verTxt = TextView(this).apply {
            text = "Versão atual: ${UpdateChecker.installedCode(this@CarSettingsActivity)}"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = AppFont.regular()
        }
        val updStatus = TextView(this).apply {
            text = "Verificando atualização…"
            setTextColor(MUTED)
            textSize = 12f
            typeface = AppFont.light()
            setPadding(0, dp(4), 0, dp(8))
        }
        val installBtn = button("Instalar atualização") { UpdateChecker.checkAndInstall(this@CarSettingsActivity) }.apply {
            visibility = View.GONE
        }
        val checkBtn = button("Buscar atualização") { runUpdateCheck(updStatus, installBtn) }
        updBox.addView(verTxt)
        updBox.addView(updStatus)
        updBox.addView(checkBtn)
        updBox.addView(installBtn)
        nav.addView(updBox)
        runUpdateCheck(updStatus, installBtn)

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(10), dp(20), dp(14))
            addView(button("Salvar") { save() })
            addView(FrameLayout(this@CarSettingsActivity).apply {
                // ADB pequeno e centralizado no rodape
                addView(TextView(this@CarSettingsActivity).apply {
                    text = "ADB: adb connect $ip:5555"
                    setTextColor(0xFF777777.toInt())
                    textSize = 11f
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                })
                // Logo da Marketingzzini no canto direito
                addView(ImageView(this@CarSettingsActivity).apply {
                    setImageResource(R.drawable.marketingzzini_logo)
                    scaleType = ImageView.ScaleType.FIT_END
                    layoutParams = FrameLayout.LayoutParams(dp(110), dp(30), Gravity.END or Gravity.CENTER_VERTICAL)
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.BLACK)
            addView(nav, LinearLayout.LayoutParams(dp(280), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        })
    }

    /** Consulta a ultima versao na internet e mostra o resultado (sem instalar). */
    private fun runUpdateCheck(status: TextView, installBtn: Button) {
        status.text = "Verificando atualização…"
        Thread {
            try {
                val i = UpdateChecker.check(this)
                runOnUiThread {
                    status.text = if (i.available) "Nova versão ${i.latest} disponível (instalada: ${i.current})"
                    else "Versão mais recente instalada (${i.current})"
                    installBtn.visibility = if (i.available) View.VISIBLE else View.GONE
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Sem internet para verificar a atualização"
                    installBtn.visibility = View.GONE
                }
            }
        }.start()
    }

    // ---------- Lista de itens ----------

    private var volCheck: CheckBox? = null

    private fun renderEditor() {
        editor.removeAllViews()
        nameEdits.clear()
        visChecks.clear()
        // Esconde os botoes de volume do painel (para centrais de outras marcas que nao tem esse controle)
        // Categoria Todos os Aplicativos: abre o editor (nome, icone, ocultar, grupo e ordem)
        editor.addView(label("Todos os Aplicativos"))
        editor.addView(ghostButton("Personalizar apps") {
            captureEdits()
            startActivity(Intent(this, AppsEditorActivity::class.java))
        })
        volCheck = CheckBox(this).apply {
            text = "Ocultar botões de volume e número de volume"
            setTextColor(Color.WHITE)
            textSize = 16f
            isChecked = cfg.all().any { it.id == "vol_minus" && !it.visible }
        }
        editor.addView(volCheck)
        editor.addView(hint("Use se a multimídia não tiver controle de volume. Os ícones do rodapé dividem a barra."))
        section("Topo", cfg.top.sortedBy { it.order })
        section("Aplicativos", cfg.side.sortedBy { it.order })
        section("Rodapé", bottomItems(cfg.bottom))
    }

    private fun section(title: String, items: List<LauncherConfig.Item>) {
        editor.addView(label(title))
        items.forEach { item -> editor.addView(itemRow(item)) }
    }

    /** Rodape na tela de ajustes: sem o item Volume (nao tem icone) e Volume - e Volume + por ultimo. */
    private fun bottomItems(items: List<LauncherConfig.Item>): List<LauncherConfig.Item> =
        items.filter { it.id != "volume_level" }
            .sortedWith(compareBy<LauncherConfig.Item>({ rankBottom(it.id) }, { it.order }))

    private fun rankBottom(id: String): Int = when (id) {
        "vol_minus" -> 1
        "vol_plus" -> 2
        else -> 0
    }

    private fun itemRow(item: LauncherConfig.Item): View {
        val movable = item.id !in VOLUME_IDS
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
        watch(nameEdit)
        top.addView(nameEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (item.id !in SYS_IDS) {
            val cb = CheckBox(this).apply {
                text = "Mostrar"
                setTextColor(Color.WHITE)
                textSize = 15f
                buttonTintList = ColorStateList.valueOf(ACCENT)
                isChecked = item.visible
            }
            cb.setOnCheckedChangeListener { _, _ -> scheduleAutoSave() }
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
        // Configurar do rodape: volta ao app Ajustes padrao
        if (item.id == "settings") {
            actions.addView(smallButton("Padrão") {
                captureEdits()
                item.type = "app"
                item.target = "com.android.settings/.Settings"
                renderEditor()
                scheduleAutoSave()
            }, weighted())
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
        volCheck?.let { cb -> cfg.all().filter { it.id in VOLUME_IDS }.forEach { it.visible = !cb.isChecked } }
    }

    private fun move(item: LauncherConfig.Item, dir: Int) {
        captureEdits()
        val group = when {
            cfg.top.any { it.id == item.id } -> cfg.top
            cfg.side.any { it.id == item.id } -> cfg.side
            else -> cfg.bottom
        }
        // Só troca de lugar com outro item do mesmo grupo (volume fica fixo)
        val movable = group.filter { it.id !in VOLUME_IDS }.sortedBy { it.order }
        val idx = movable.indexOfFirst { it.id == item.id }
        val other = movable.getOrNull(idx + dir) ?: return
        val tmp = item.order
        item.order = other.order
        other.order = tmp
        renderEditor()
        scheduleAutoSave()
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
                scheduleAutoSave()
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

    // ---------- Imagens: linhas com miniatura e botoes Trocar | Padrao ----------

    private fun renderImages() {
        imagesBox.removeAllViews()
        imagesBox.addView(imageRow("Logotipo", "logo"))
        imagesBox.addView(imageRow("Foto do Carro", "car"))
        imagesBox.addView(imageRow("Capa Mapa", "map"))
    }

    private fun imageRow(title: String, kind: String): View {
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
        // Miniatura da imagem que esta selecionada (personalizada ou padrao)
        top.addView(ImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Miniatura de $title"
            thumbBitmap(kind)?.let { setImageBitmap(it) }
        }, LinearLayout.LayoutParams(dp(96), dp(60)))
        top.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = AppFont.bold()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        wrap.addView(top)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(smallButton("Trocar") { pick(kind) }, weighted())
        actions.addView(smallButton("Padrão") { resetImage(kind) }, weighted())
        wrap.addView(actions)
        return wrap
    }

    /** Miniatura pequena da imagem atual: arquivo personalizado, ou o padrao se nao houver. */
    private fun thumbBitmap(kind: String): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        return when (kind) {
            "logo" -> File(filesDir, "logo.png").takeIf { it.exists() && !File(filesDir, ConfigServer.LOGO_REMOVED).exists() }
                ?.let { BitmapFactory.decodeFile(it.path, opts) }
            "car" -> File(filesDir, "car.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path, opts) }
                ?: BitmapFactory.decodeResource(resources, R.drawable.renegade, opts)
            "map" -> File(filesDir, "map.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path, opts) }
                ?: BitmapFactory.decodeResource(resources, R.drawable.map_card, opts)
            else -> null
        }
    }

    /** Padrao: volta a imagem original. Logotipo padrao = sem logotipo (mostra o nome da marca). */
    private fun resetImage(kind: String) {
        when (kind) {
            "logo" -> {
                File(filesDir, "logo.png").delete()
                File(filesDir, ConfigServer.LOGO_REMOVED).createNewFile()
            }
            "car" -> File(filesDir, "car.png").delete()
            "map" -> File(filesDir, "map.jpg").delete()
        }
        renderImages()
        scheduleAutoSave()
        toast("Voltou para o padrão")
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
            scheduleAutoSave()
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
            if (kind == "map") {
                // Mapa e foto comum: sem tirar o fundo, salvo em JPEG
                FileOutputStream(File(filesDir, "map.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                renderImages()
                scheduleAutoSave()
                Toast.makeText(this, "Imagem salva", Toast.LENGTH_SHORT).show()
                return
            }
            val name = if (kind == "car") "car.png" else "logo.png"
            // Mesmo tratamento do painel do celular: borda de cor única vira transparente
            val out = ConfigServer(this).keyBackground(bmp)
            FileOutputStream(File(filesDir, name)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // Logotipo novo volta a aparecer (remove a marca de "sem logotipo")
            if (kind == "logo") File(filesDir, ConfigServer.LOGO_REMOVED).delete()
            renderImages()
            scheduleAutoSave()
            Toast.makeText(this, "Imagem salva", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível usar essa imagem", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Salvar ----------

    private val autoSaveRunnable = Runnable { writeConfig() }

    /** Destaca o tema escolhido: botao azul; os outros ficam escuros. */
    private fun recolorTema(btns: List<Button>) {
        btns.forEach { b ->
            val on = cfg.theme == (b.tag as String)
            b.background = box(if (on) ACCENT else CARD, if (on) null else 0xFF4A4A4A.toInt(), 12)
            b.setTextColor(if (on) 0xFF00131C.toInt() else Color.WHITE)
        }
    }

    private fun scheduleAutoSave() {
        handler.removeCallbacks(autoSaveRunnable)
        handler.postDelayed(autoSaveRunnable, 700L)
    }

    private fun watch(e: EditText) {
        e.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = scheduleAutoSave()
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
    }

    /** Grava tudo o que esta na tela. Chamado pelo autosave, ao sair da tela e pelo botao Salvar. */
    private fun writeConfig(): Boolean {
        captureEdits()
        cfg.driver = driverEdit.text.toString().trim()
        cfg.brand = brandEdit.text.toString().trim()
        LauncherStore.save(this, cfg)
        return true
    }

    override fun onPause() {
        handler.removeCallbacks(autoSaveRunnable)
        writeConfig()
        super.onPause()
    }

    private val handler = Handler(Looper.getMainLooper())

    private fun save() {
        handler.removeCallbacks(autoSaveRunnable)
        writeConfig()
        toast("Salvo")
        finish()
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
        if (title.isNotEmpty()) addView(TextView(this@CarSettingsActivity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = AppFont.regular()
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

    private fun confirmReboot() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Reiniciar a multimídia?")
            .setMessage("O sistema da central vai reiniciar. Se ela não voltar sozinha, tire o cabo de energia e ligue de novo.")
            .setPositiveButton("Reiniciar") { _, _ ->
                val sc = SystemClient(this)
                sc.start()
                // Espera o servico conectar antes de enviar o comando
                android.os.Handler(mainLooper).postDelayed({
                    val ok = sc.reboot()
                    if (!ok) android.widget.Toast.makeText(
                        this, "Reinício ainda não configurado no serviço da central", android.widget.Toast.LENGTH_LONG
                    ).show()
                }, 800)
            }
            .setNegativeButton("Cancelar", null)
            .show()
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
        private val VOLUME_IDS = setOf("vol_minus", "volume_level", "vol_plus")
        private val SYS_IDS = setOf(
            "wifi", "bluetooth", "launcher_settings",
            "vol_minus", "volume_level", "vol_plus", "settings", "all_apps"
        )
    }
}
