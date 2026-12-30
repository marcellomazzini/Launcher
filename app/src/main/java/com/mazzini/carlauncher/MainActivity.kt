package com.mazzini.carlauncher

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private lateinit var cfg: LauncherConfig
    private lateinit var server: ConfigServer

    private lateinit var logoImage: ImageView

    // Foco de audio: enquanto o radio toca, o launcher segura o foco. Se outro app (CarPlay, Spotify...) pegar o som, o radio para.
    private var radioFocusSince = 0L
    private val radioFocusListener = android.media.AudioManager.OnAudioFocusChangeListener { change ->
        val lost = change == android.media.AudioManager.AUDIOFOCUS_LOSS ||
            change == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        Diag.log(this, "foco de audio mudou: $change (radio tocando=${radioView.playing})")
        // Logo depois de ligar, o proprio app de radio pode pedir o foco; ignora esses primeiros segundos
        val grace = android.os.SystemClock.elapsedRealtime() - radioFocusSince < 4000L
        if (lost && radioView.playing && !grace) {
            radioClient?.powerOff()
            radioView.playing = false
            getSharedPreferences("radio", MODE_PRIVATE).edit().putBoolean("playing", false).apply()
        }
    }

    /** Pede o foco de audio para o radio. Retorna false se outro app ja esta com o som. */
    private fun holdRadioFocus(): Boolean {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val ok = am.requestAudioFocus(
            radioFocusListener, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN
        ) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (ok) radioFocusSince = android.os.SystemClock.elapsedRealtime()
        Diag.log(this, "pedir foco para o radio: ${if (ok) "ok" else "recusado"}")
        return ok
    }

    private fun releaseRadioFocus() {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        am.abandonAudioFocus(radioFocusListener)
        Diag.log(this, "soltar foco do radio")
    }

    /** Troca de favorita. Se a frequencia nao muda (chegou na ultima ou na primeira), volta ao outro extremo. */
    private fun favoriteStep(forward: Boolean): Boolean {
        val mc = mediaClient ?: return false
        val rc = radioClient ?: return false
        val before = rc.currentFreq()
        val sent = if (forward) mc.next() else mc.prev()
        rc.refreshSoon()
        if (!sent) return false
        if (before > 0) {
            handler.postDelayed({
                if (rc.currentFreq() == before) walkTo(!forward, 18)
            }, 1500L)
        }
        return true
    }

    /** Anda para o outro lado enquanto a frequencia muda; para quando trava (fim da lista). */
    private fun walkTo(forward: Boolean, left: Int) {
        val mc = mediaClient ?: return
        val rc = radioClient ?: return
        if (left <= 0) return
        val before = rc.currentFreq()
        if (forward) mc.next() else mc.prev()
        handler.postDelayed({
            if (rc.currentFreq() != before) walkTo(forward, left - 1)
        }, 1500L)
    }
    private lateinit var logoText: TextView
    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var weatherBox: View
    private lateinit var weatherTemp: TextView
    private lateinit var weatherLabel: TextView
    private lateinit var weatherRange: TextView
    private lateinit var greetingText: TextView
    private lateinit var topIcons: LinearLayout
    private lateinit var sideBar: LinearLayout
    private lateinit var carImage: ImageView
    private lateinit var mapCard: ImageView
    private lateinit var speedView: SpeedView
    private lateinit var bottomBar: LinearLayout
    private lateinit var rootLayout: View
    private lateinit var weatherIcon: ImageView
    private var volLevel: TextView? = null

    /** Atualiza o numero do volume quando ele muda por fora (botoes da central, volume do Android). */
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { updateVolume() }
    }

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            // Sincroniza o volume da barra com o do aparelho (botoes fisicos, multimidia)
            updateVolume()
            updateStatusIcons()
            handler.postDelayed(this, 500L)
        }
    }

    private val weatherTimer = object : Runnable {
        override fun run() {
            loadWeather()
            handler.postDelayed(this, 15 * 60 * 1000L)
        }
    }

    private val locListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            lastGpsFixAt = SystemClock.elapsedRealtime()
            // Com fix de GPS parado, a velocidade e 0 (nao "--")
            val kmh = if (loc.hasSpeed()) (loc.speed * 3.6f).toInt() else 0
            speedView.setSpeed(kmh)
        }
        override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) { speedView.setSpeed(null) }
    }

    private val radioOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            Diag.log(this@MainActivity, "broadcast RADIO_OFF (CarLink aberto)")
            stopRadioIfPlaying()
        }
    }

    /** Para o rádio se ele estiver tocando. Usado quando o CarPlay assume o som. */
    private fun stopRadioIfPlaying() {
        if (radioView.playing) {
            radioClient?.powerOff()
            radioView.playing = false
            getSharedPreferences("radio", MODE_PRIVATE).edit().putBoolean("playing", false).apply()
        }
    }

    // Tela apagada = carro desligado: para o GPS mesmo se o launcher continuar na frente (ex.: overlay do CarPlay)
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            Diag.log(ctx, "tela: ${intent.action}")
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopGps()
                Intent.ACTION_SCREEN_ON -> {
                    if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        val radioOffFilter = IntentFilter(RADIO_OFF_ACTION)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(radioOffReceiver, radioOffFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(radioOffReceiver, radioOffFilter)
        }
        val keyFilter = IntentFilter("com.jancar.services.action.key.event")
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(keyEventReceiver, keyFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(keyEventReceiver, keyFilter)
        }
        super.onCreate(savedInstanceState)
        AppFont.init(this)
        UpdateChecker.notifyIfAvailable(this)
        window.decorView.post { AppFont.apply(window.decorView) }
        // Tema escolhido nos ajustes ou no painel do celular (padrao ou azul neon)
        appliedTheme = LauncherStore.load(this).theme
        setContentView(if (appliedTheme == "neon") R.layout.activity_main_neon else R.layout.activity_main)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        server = ConfigServer(this)
        server.onChange = { runOnUiThread {
            cfg = LauncherStore.load(this@MainActivity)
            if (cfg.theme != appliedTheme) recreate() else applyConfig()
        } }
        server.start()

        logoImage = findViewById(R.id.logoImage)
        logoText = findViewById(R.id.logoText)
        // Segurar o logo abre a escolha de uma nova imagem
        val openLogoPicker = View.OnLongClickListener {
            startActivity(Intent(this, CarSettingsActivity::class.java).putExtra("pick", "logo"))
            true
        }
        logoImage.setOnLongClickListener(openLogoPicker)
        logoText.setOnLongClickListener(openLogoPicker)
        clockText = findViewById(R.id.clockText)
        clockText.setTextColor(0xFF00FFFF.toInt())   // mesma cor do velocimetro
        // Toque no relogio abre as configuracoes de data e hora do Android
        clockText.setOnClickListener {
            try { startActivity(Intent(android.provider.Settings.ACTION_DATE_SETTINGS)) }
            catch (e: Exception) { toast("Não consegui abrir as configurações do relógio") }
        }
        dateText = findViewById(R.id.dateText)
        weatherBox = findViewById(R.id.weatherBox)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherLabel = findViewById(R.id.weatherLabel)
        weatherRange = findViewById(R.id.weatherRange)
        greetingText = findViewById(R.id.greetingText)
        topIcons = findViewById(R.id.topIcons)
        sideBar = findViewById(R.id.sideBar)
        carImage = findViewById(R.id.carImage)
        speedView = findViewById(R.id.speedView)
        bottomBar = findViewById(R.id.bottomBar)
        rootLayout = findViewById(R.id.rootLayout)
        weatherIcon = findViewById(R.id.weatherIcon)
        bindMedia()
        hideSystemBars()
        // Toque na tela mostra a barra do sistema por instantes: esconde de novo
        window.decorView.setOnSystemUiVisibilityChangeListener { flags ->
            if ((flags and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) hideSystemBars()
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)
        } else {
            startGps()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Esconde a barra do sistema (topo e navegacao) enquanto o launcher esta na tela. */
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    /** Tema em uso: se mudar nos ajustes ou no painel, a tela inicial e recriada com o novo layout. */
    private var appliedTheme = "padrao"

    /** Tela inicial de novo (ex.: botao casinha): registra e segue o fluxo normal. */
    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        Diag.log(this, "tela inicial (novo intent) action=${intent?.action}")
    }

    /** Teclas do volante vindas do servico da central: so registra, nao consome. */
    private val keyEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            Diag.log(this@MainActivity, "tecla: id=${i?.getIntExtra("key_event_id", -1)} tipo=${i?.getIntExtra("key_event_type", -1)}")
        }
    }

    override fun onResume() {
        super.onResume()
        Diag.log(this, "tela inicial em foco (onResume)")
        if (LauncherStore.load(this).theme != appliedTheme) { recreate(); return }
        window.decorView.post { AppFont.apply(window.decorView) }
        cfg = LauncherStore.load(this)
        applyConfig()
        hideSystemBars()
        registerReceiver(volumeReceiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
        updateVolume()
        radioClient?.start()
        // Por enquanto o radio nao toca sozinho ao abrir o launcher ou ligar o carro
        radioView.playing = false
        if (EQ_ENABLED) audioLevels?.start()
        mediaClient?.start()
        systemClient?.start()
        audioClient?.start()
        handler.post(tick)
        handler.post(weatherTimer)
        // Teste do volante: a consulta de midia a cada 2s (getActiveSessions) pode competir com o CarPlay pelos botoes. False desliga.
        if (MEDIA_POLL_ENABLED) handler.post(mediaTimer) else watchMedia()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps()
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(volumeReceiver) } catch (e: Exception) { }
        audioLevels?.stop()
        radioClient?.stop()
        mediaClient?.stop()
        systemClient?.stop()
        audioClient?.stop()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(weatherTimer)
        handler.removeCallbacks(mediaTimer)
        detachMedia()
        stopGps()
    }

    // ---------- Midia sem consulta periodica: o sistema avisa quando a sessao ou o estado muda ----------
    private val sessionCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { refreshMedia() }
        override fun onMetadataChanged(metadata: MediaMetadata?) { refreshMedia() }
    }
    private val attachedSessions = mutableListOf<MediaController>()
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attachSessions(list ?: emptyList())
        refreshMedia()
    }

    private fun watchMedia() {
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, NotifListener::class.java)
            msm.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
            attachSessions(msm.getActiveSessions(comp))
        } catch (e: SecurityException) {
            mediaAccess = false
        }
        refreshMedia()
    }

    private fun attachSessions(list: List<MediaController>) {
        attachedSessions.forEach { try { it.unregisterCallback(sessionCallback) } catch (e: Exception) { } }
        attachedSessions.clear()
        list.forEach {
            try { it.registerCallback(sessionCallback, handler); attachedSessions.add(it) } catch (e: Exception) { }
        }
    }

    private fun detachMedia() {
        try {
            (getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
                .removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) { }
        attachedSessions.forEach { try { it.unregisterCallback(sessionCallback) } catch (e: Exception) { } }
        attachedSessions.clear()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) startGps()
    }

    private var gpsStarted = false

    // GPS so ligado com o launcher na tela: sem isso ele consome bateria mesmo com a central desligada
    private fun stopGps() {
        if (!gpsStarted) return
        try {
            (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(locListener)
        } catch (e: Exception) { }
        gpsStarted = false
    }

    private fun startGps() {
        if (gpsStarted) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            // GPS desligado na central: a velocidade fica em "--" ate ligar a localizacao
            speedView.setSpeed(null)
            return
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locListener)
            gpsStarted = true
        } catch (e: SecurityException) {
            speedView.setSpeed(null)
        }
    }

    // ---------- Configuracao aplicada na tela ----------
    private fun applyConfig() {
        applyLogo()
        applyWallpaper()
        applyCar()
        applyMap()
        buildBars()
        updateClock()
        loadWeather()
    }

    private fun applyLogo() {
        val custom = File(filesDir, "logo.png").takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
        val logoRemoved = File(filesDir, ConfigServer.LOGO_REMOVED).exists()
        when {
            custom != null -> {
                logoImage.setImageBitmap(custom)
                logoImage.visibility = View.VISIBLE
                logoText.visibility = View.GONE
            }
            cfg.brand.isNotBlank() -> {
                logoImage.visibility = View.GONE
                logoText.text = cfg.brand
                logoText.visibility = View.VISIBLE
            }
            else -> {
                // Sem logo e sem nome: nada aparece
                logoImage.visibility = View.GONE
                logoText.visibility = View.GONE
            }
        }
    }

    /** Papel de parede: foto enviada pelo painel (wallpaper.jpg) ou o padrao do app. */
    private fun applyWallpaper() {
        // Sempre compoe (foto enviada ou padrao do tema) para a posicao e o zoom valerem tambem no padrao
        val custom = File(filesDir, ConfigServer.WALLPAPER_FILE).takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
        val base = custom ?: BitmapFactory.decodeResource(
            resources, if (cfg.theme == "neon") R.drawable.wall_lib2 else R.drawable.wall_lib4)
        if (base != null) {
            rootLayout.background = BitmapDrawable(resources, composeWallpaper(base, wallPos(), cfg.wallFit))
        }
        // Brilho ajustado no painel: 100 = original; abaixo escurece (preto), acima clareia (branco)
        val b = cfg.wallBright
        val bg = rootLayout.background
        if (bg != null) {
            when {
                b < 100 -> bg.setColorFilter(android.graphics.PorterDuffColorFilter(
                    Color.argb(((100 - b) * 2.55f).toInt(), 0, 0, 0), android.graphics.PorterDuff.Mode.SRC_OVER))
                b > 100 -> bg.setColorFilter(android.graphics.PorterDuffColorFilter(
                    Color.argb(((b - 100) * 2.55f).toInt(), 255, 255, 255), android.graphics.PorterDuff.Mode.SRC_OVER))
                else -> bg.clearColorFilter()
            }
        }
    }

    /** Foco do papel de parede: "x,y,zoom". x e y sao o ponto que fica visivel (0 a 100%), como object-position no painel. */
    private fun wallPos(): FloatArray {
        val raw = cfg.wallFocus.split(",").mapNotNull { it.trim().toFloatOrNull() }
        return floatArrayOf(raw.getOrElse(0) { 50f }, raw.getOrElse(1) { 50f }, raw.getOrElse(2) { 100f })
    }

    /** Recorta a foto original para a tela, com zoom e posicao; nunca deixa borda preta. */
    private fun composeWallpaper(src: Bitmap, pos: FloatArray, fit: String): Bitmap {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        // Mesmo ajuste do painel (object-fit): preencher, ajustar ou centralizar no tamanho original
        val base = when (fit) {
            "contain" -> minOf(w / src.width, h / src.height)
            "none" -> 1f
            else -> maxOf(w / src.width, h / src.height)
        }
        val scale = base * (pos[2].coerceIn(100f, 300f) / 100f)
        val sw = src.width * scale
        val sh = src.height * scale
        // Mesma conta do painel: o foco aponta a parte da foto que fica visivel
        val dx = (w - sw) * (pos[0].coerceIn(0f, 100f) / 100f)
        val dy = (h - sh) * (pos[1].coerceIn(0f, 100f) / 100f)
        val out = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            src,
            Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) },
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        )
        return out
    }

    private fun applyCar() {
        val custom = File(filesDir, ThemeFiles.name("car.png", cfg.theme)).takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
        // Recorta as bordas transparentes: o carro passa a ocupar a altura toda, alinhado com o velocimetro
        val src = custom ?: BitmapFactory.decodeResource(resources, R.drawable.renegade)
        carImage.setImageBitmap(trimTransparent(src))
        carImage.colorFilter = null
    }

    private fun trimTransparent(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 16) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return src
        return Bitmap.createBitmap(src, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    private fun applyMap() {
        val f = File(filesDir, ThemeFiles.name("map.jpg", cfg.theme))
        val custom = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        // Padrao: card vertical com cantos transparentes; azul neon mantem o card anterior
        if (custom != null) mapCard.setImageBitmap(custom)
        else mapCard.setImageResource(if (cfg.theme == "neon") R.drawable.map_card else R.drawable.map_card_padrao)
    }

    private fun buildBars() {
        sideBar.removeAllViews()
        sideBar.gravity = Gravity.CENTER_HORIZONTAL
        cfg.side.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            sideBar.addView(makeIcon(item, dp(4)), LinearLayout.LayoutParams(dp(48), 0, 1f))
        }

        topIcons.removeAllViews()
        statusIcons.clear()
        lastWifiLevel = null
        lastBtLevel = null
        lastGpsLevel = null
        cfg.top.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            val lp = LinearLayout.LayoutParams(dp(32), dp(32))
            lp.marginStart = dp(14)
            val v = makeIcon(item, 0)
            if (item.id == "wifi" || item.id == "bluetooth" || item.id == "gps_status") statusIcons[item.id] = v
            topIcons.addView(v, lp)
        }

        bottomBar.removeAllViews()
        volLevel = null
        // Botoes de volume ocultos nas Configuracoes: os demais icones dividem a barra toda, com o mesmo espaco
        val volHidden = cfg.bottom.any { it.type.startsWith("volume") && !it.visible }
        cfg.bottom.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            if (volHidden) {
                // Mesmo tamanho dos icones normais: so divide o espaco
                val lp = LinearLayout.LayoutParams(0, if (item.highlight) dp(92) else dp(40), 1f)
                lp.marginStart = dp(6)
                lp.marginEnd = dp(6)
                bottomBar.addView(makeIcon(item, if (item.highlight) dp(12) else 0), lp)
            } else if (item.type == "volume_level") {
                val tv = TextView(this)
                tv.gravity = Gravity.CENTER
                tv.setTextColor(0xFFFFFFFF.toInt())   // numero do volume em branco
                tv.textSize = 60f
                tv.typeface = AppFont.bold()
                volLevel = tv
                // Numero do volume, bem perto dos dois botoes
                // Largura fixa: o numero nao empurra os icones ao passar de 99 para 100
                val lp = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT)
                lp.marginStart = dp(10)
                lp.marginEnd = dp(10)
                bottomBar.addView(tv, lp)
            } else if (item.highlight) {
                val lp = LinearLayout.LayoutParams(dp(92), dp(92))
                lp.marginStart = dp(6)
                lp.marginEnd = dp(6)
                bottomBar.addView(makeIcon(item, dp(12)), lp)
            } else {
                bottomBar.addView(makeIcon(item, 0), LinearLayout.LayoutParams(0, dp(40), 1f))
            }
        }
        updateVolume()
    }

    // Status real, igual a cortina: 2 = conectado (Wi-Fi na rede / Bluetooth com aparelho),
    // 1 = ligado sem conexao, 0 = desligado. Atualiza a cada 500 ms junto com o relogio.
    private val statusIcons = HashMap<String, ImageView>()
    private var lastWifiLevel: Int? = null
    private var lastGpsLevel: Int? = null
    /** Momento (relogio do aparelho) do ultimo fix do GPS; 0 = nunca recebeu. */
    private var lastGpsFixAt = 0L

    /** 2 = GPS ligado e recebendo posicao, 1 = ligado sem posicao ainda, 0 = desligado. */
    private fun gpsLevel(): Int = try {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        when {
            !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> 0
            lastGpsFixAt != 0L && SystemClock.elapsedRealtime() - lastGpsFixAt < 15_000L -> 2
            else -> 1
        }
    } catch (e: Exception) { 0 }
    private var lastBtLevel: Int? = null

    private fun wifiLevel(): Int = try {
        val wm = getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        @Suppress("DEPRECATION")
        when {
            cm.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI)?.isConnected == true -> 2
            wm.isWifiEnabled -> 1
            else -> 0
        }
    } catch (e: Exception) {
        0
    }

    private fun bluetoothLevel(): Int = try {
        @Suppress("DEPRECATION")
        val ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
        val connected = ad != null && ad.isEnabled && (
            ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.A2DP) == android.bluetooth.BluetoothProfile.STATE_CONNECTED ||
            ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == android.bluetooth.BluetoothProfile.STATE_CONNECTED
        )
        when {
            ad == null || !ad.isEnabled -> 0
            connected -> 2
            else -> 1
        }
    } catch (e: Exception) {
        0
    }

    private fun alphaFor(level: Int): Float = when (level) {
        2 -> 1f
        1 -> 0.5f
        else -> 0.2f
    }

    private fun updateStatusIcons() {
        val w = wifiLevel()
        if (w != lastWifiLevel) {
            lastWifiLevel = w
            statusIcons["wifi"]?.alpha = alphaFor(w)
        }
        val b = bluetoothLevel()
        if (b != lastBtLevel) {
            lastBtLevel = b
            statusIcons["bluetooth"]?.alpha = alphaFor(b)
        }
        val g = gpsLevel()
        if (g != lastGpsLevel) {
            lastGpsLevel = g
            statusIcons["gps_status"]?.alpha = alphaFor(g)
        }
    }

    private fun makeIcon(item: LauncherConfig.Item, pad: Int): ImageView {
        val iv = ImageView(this)
        iv.setImageDrawable(iconDrawable(item))
        // Cor de repouso: volume fica no azul agua; os demais icones ficam brancos
        val restColor: Int? = if (item.id == "vol_minus" || item.id == "vol_plus") 0xFF00FFFF.toInt() else null
        restColor?.let { iv.setColorFilter(it, android.graphics.PorterDuff.Mode.SRC_IN) }
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.contentDescription = item.label
        iv.setPadding(pad, pad, pad, pad)
        iv.setOnClickListener { onItemClick(item) }
        // Toque: pequeno zoom para mostrar que o icone foi apertado
        // Ao apertar, o icone fica em azul agua e aumenta um pouco; ao soltar volta ao normal
        iv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    (v as ImageView).setColorFilter(0xFF00FFFF.toInt(), android.graphics.PorterDuff.Mode.SRC_IN)
                    v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(90).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val rest = restColor
                    if (rest != null) (v as ImageView).setColorFilter(rest, android.graphics.PorterDuff.Mode.SRC_IN)
                    else (v as ImageView).clearColorFilter()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
            }
            false
        }
        if (item.type == "app" || item.type == "dial" || item.id == "screen_off") {
            iv.setOnLongClickListener {
                startActivity(Intent(this, AppPickerActivity::class.java).putExtra("slot", item.id))
                true
            }
        }
        return iv
    }

    /** Icone do item: enviado (custom), da biblioteca (lib:nome) ou padrao. */
    private fun iconDrawable(item: LauncherConfig.Item): Drawable? {
        if (item.icon == "custom") {
            val f = File(filesDir, "icons/${item.id}.png")
            if (f.exists()) {
                BitmapFactory.decodeFile(f.path)?.let { return smoothIcon(it) }
            }
        } else if (item.icon.startsWith("lib:")) {
            val resId = resources.getIdentifier(item.icon.removePrefix("lib:"), "drawable", packageName)
            if (resId != 0) return drawableFor(resId)
        }
        val name = LauncherStore.DEFAULT_ICONS[item.id] ?: "ic_apps"
        val resId = resources.getIdentifier(name, "drawable", packageName)
        return if (resId != 0) drawableFor(resId) else null
    }

    /** PNG vira bitmap reduzido em etapas (media por metade), para a borda nao ficar serrilhada. */
    private fun drawableFor(resId: Int): Drawable? {
        val bmp = BitmapFactory.decodeResource(resources, resId) ?: return resources.getDrawable(resId, theme)
        return smoothIcon(bmp)
    }

    private fun smoothIcon(src: Bitmap): Drawable {
        var b = src
        while (b.width >= 256 || b.height >= 256) {
            b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        }
        return BitmapDrawable(resources, b).apply {
            paint.isAntiAlias = true
            paint.isFilterBitmap = true
        }
    }

    private fun onItemClick(item: LauncherConfig.Item) {
        when (item.type) {
            "app" -> {
                if (!AppConfig.launch(this, item.target)) toast("Segure o ícone para escolher o app")
            }
            "setting" -> {
                val action = item.target ?: return
                try {
                    startActivity(Intent(action))
                } catch (e: Exception) {
                    toast("Ação indisponível")
                }
            }
            "dial" -> {
                // Se escolheram um app para o Telefone, abre esse app; senao o discador
                if (!item.target.isNullOrEmpty()) {
                    AppConfig.launch(this, item.target!!)
                    return
                }
                try {
                    startActivity(Intent(Intent.ACTION_DIAL))
                } catch (e: Exception) {
                    toast("Discador indisponível")
                }
            }
            "action" -> when (item.target) {
                // Mesmo atalho "Tela apagada" da barra oculta do sistema: apaga so a luz da tela (ISystem.closeBackLight)
                "screen_off" -> if (systemClient?.closeBackLight() != true) toast("Tela apagada indisponível")
                "all_apps" -> startActivity(Intent(this, AllAppsActivity::class.java))
                // Otimizacao: fecha os apps que estao em segundo plano (a limpeza nativa do sistema nao e acessivel do launcher)
                "optimize" -> optimizeMemory()
                "launcher_settings" -> startActivity(Intent(this, CarSettingsActivity::class.java))
            }
            // Os botoes mandam o mesmo comando que o botao fisico; o numero da tela vem do callback do carro
            "volume_minus" -> audioClient?.control(false)
            "volume_plus" -> audioClient?.control(true)
        }
    }

    /**
     * Fecha os apps em segundo plano. Nao mexe no launcher, no sistema nem nos servicos do carro.
     * Nao apaga cache (exige permissao de sistema).
     */
    /**
     * Libera a memoria dos apps em segundo plano. killBackgroundProcesses so mexe em app que nao esta
     * na tela, entao o que estiver aberto na frente nao e tocado. Launcher, radio e CarPlay nunca sao fechados.
     * (Nao da para chamar o CleanActivity oficial do sistema: ele nao e exportado, so o adb consegue abrir.)
     */
    private fun optimizeMemory() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val keepExact = setOf(
            "android", "com.jancar.radio", "com.jancar.services", "com.carlink.app",
            "com.google.android.projection.sink", "com.google.android.gms", "com.google.android.gsf"
        )
        val keepPrefix = listOf("com.android.", "com.autochips.", "com.can.", "com.mediatek.", "com.stradaos.")
        var checked = 0 // quantos pacotes foram enviados para encerrar
        // getInstalledApplications lista todos os pacotes (no Android 8.1 nao precisa de permissao extra)
        for (app in packageManager.getInstalledApplications(0)) {
            val pkg = app.packageName
            if (pkg == packageName || pkg in keepExact) continue
            if (keepPrefix.any { pkg.startsWith(it) }) continue
            if (pkg.contains("carplay", true) || pkg.contains("carlink", true) || pkg.contains("projection", true)) continue
            am.killBackgroundProcesses(pkg)
            checked++
        }
        // Sem mensagem: a otimizacao roda em silencio
    }

    /** Ultimo valor da barra de volume do carro (o mesmo numero que aparece no carro). */
    private var shownVolume = 5
    private var audioClient: AudioClient? = null

    private fun onCarVolume(value: Int, max: Int) {
        // Escala 0 a 40, igual a barra do carro
        shownVolume = if (max > 0) Math.round(value * 40 / max.toFloat()) else value
        updateVolume()
    }

    private fun updateVolume() {
        volLevel?.text = shownVolume.toString()
    }

    // ---------- Relogio, data, saudacao ----------
    private fun updateClock() {
        val now = Date()
        val loc = Locale("pt", "BR")
        clockText.text = SimpleDateFormat("HH:mm", loc).format(now)
        val weekday = SimpleDateFormat("EEE", loc).format(now).replaceFirstChar { c -> c.uppercaseChar() }
        val month = SimpleDateFormat("MMM", loc).format(now)
        dateText.text = "$weekday ${SimpleDateFormat("d", loc).format(now)} de $month"
        greetingText.text = if (cfg.driver.isBlank()) greeting() else "${greeting()}, ${cfg.driver}"
    }

    private fun greeting(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            h < 12 -> "Bom dia"
            h < 18 -> "Boa tarde"
            else -> "Boa noite"
        }
    }

    // ---------- Clima: so aparece com internet ----------
    private fun lastKnownLocation(): Location? {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return try {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) {
            null
        }
    }

    private fun loadWeather() {
        Thread {
            // Se a cidade foi digitada mas ainda nao tem coordenadas (o cadastro falhou sem internet), tenta de novo.
            if ((cfg.lat == null || cfg.lon == null) && cfg.city.isNotBlank()) {
                val geo = Geo.lookup(cfg.city)
                if (geo != null) {
                    cfg.lat = geo.first
                    cfg.lon = geo.second
                    LauncherStore.save(this, cfg)
                }
            }
            // O carro se move: usa sempre a posicao atual do GPS; a cidade digitada so entra se nao houver GPS
            // Ordem: GPS (se houver) -> localizacao pelo IP (sem digitar cidade) -> cidade digitada
            var lat: Double? = null
            var lon: Double? = null
            val loc = lastKnownLocation()
            if (loc != null) {
                lat = loc.latitude
                lon = loc.longitude
            } else {
                val ip = IpLocation.lookup()
                if (ip != null) {
                    lat = ip.first
                    lon = ip.second
                } else {
                    lat = cfg.lat
                    lon = cfg.lon
                }
            }
            val la = lat
            val lo = lon
            if (la == null || lo == null) {
                android.util.Log.w("Weather", "Sem localizacao (GPS, IP ou cidade)")
                handler.post { weatherBox.visibility = View.GONE; scheduleWeatherRetry() }
                return@Thread
            }
            // Guarda a ultima posicao boa: se GPS e IP falharem depois, o clima usa esta
            if (la != cfg.lat || lo != cfg.lon) {
                val c = LauncherStore.load(this)
                c.lat = la
                c.lon = lo
                LauncherStore.save(this, c)
                cfg = c
            }
            val w = Weather.fetch(la, lo)
            if (w == null) android.util.Log.w("Weather", "Falha ao buscar o clima em $la,$lo")
            handler.post { showWeather(w) }
        }.start()
    }

    private val weatherRetry = Runnable { loadWeather() }

    /** Sem clima (sem internet ou sem posicao): tenta de novo em 1 minuto, sem esperar os 15 min. */
    private fun scheduleWeatherRetry() {
        handler.removeCallbacks(weatherRetry)
        handler.postDelayed(weatherRetry, 60_000L)
    }

    private fun showWeather(w: WeatherInfo?) {
        if (w == null) {
            weatherBox.visibility = View.GONE
            scheduleWeatherRetry()
            return
        }
        handler.removeCallbacks(weatherRetry)
        weatherTemp.text = "${w.temp}°C"
        weatherLabel.text = w.label
        weatherIcon.setImageResource(weatherIconRes(w.label))
        weatherRange.text = "Máx ${w.max}° · Mín ${w.min}°"
        weatherBox.visibility = View.VISIBLE
    }

    private fun weatherIconRes(label: String): Int = when (label) {
        "Ensolarado", "Quase limpo" -> R.drawable.ic_sun
        "Chuva", "Pancadas de chuva", "Tempestade" -> R.drawable.ic_rain
        else -> R.drawable.ic_cloud
    }

    // ---------- Tela ----------
    // ---------- Player e radio (sessoes de midia) ----------
    private lateinit var playerCard: View
    private lateinit var playerLabel: TextView
    private lateinit var playerPos: TextView
    private lateinit var playerDur: TextView
    private lateinit var playerSeek: SeekBar
    private var seeking = false
    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            checkLogoChanged()
            handler.postDelayed(this, 1000)
        }
    }

    private var logoStamp = ""

    /** Logo ou marca trocados pelo painel: aplica na hora, sem precisar sair e voltar ao launcher. */
    private fun checkLogoChanged() {
        val stamp = "" + File(filesDir, "logo.png").lastModified() + "/" +
            File(filesDir, "launcher.json").lastModified() + "/" +
            File(filesDir, ConfigServer.LOGO_REMOVED).exists()
        if (stamp == logoStamp) return
        val first = logoStamp.isEmpty()
        logoStamp = stamp
        if (first) return
        cfg = LauncherStore.load(this)
        applyLogo()
    }
    private lateinit var playerTitle: TextView
    private lateinit var playerArtist: TextView
    private lateinit var radioView: RadioView
    private var radioClient: FmRadioClient? = null
    private var audioLevels: AudioLevels? = null
    // Teste: o equalizador (Visualizer na sessao 0) pode interferir nos botoes do volante. False desliga.
    private val EQ_ENABLED = false
    private val MEDIA_POLL_ENABLED = false
    private var mediaClient: MediaClient? = null
    private var systemClient: SystemClient? = null
    private lateinit var playerCover: ImageView
    private var lastArtUri: String? = null
    private lateinit var playerPrev: ImageView
    private lateinit var playerPlay: ImageView
    private lateinit var playerNext: ImageView
    private var playerPlaying = false

    /** Toque no botao do player: fica azul agua e aumenta um pouco; ao soltar volta ao normal. */
    private fun playerTouch(view: ImageView, onDown: () -> Unit, onUp: () -> Unit) {
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onDown()
                    v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(90).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onUp()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
            }
            false
        }
    }
    private var playerSession: MediaController? = null
    private var mediaAccess = true

    private val mediaTimer = object : Runnable {
        override fun run() {
            refreshMedia()
            handler.postDelayed(this, 2000L)
        }
    }

    private fun bindMedia() {
        playerCard = findViewById(R.id.playerCard)
        playerLabel = findViewById(R.id.playerLabel)
        playerTitle = findViewById(R.id.playerTitle)
        playerArtist = findViewById(R.id.playerArtist)
        // Radio: guarda a frequencia; toque no meio abre o app de radio configurado no icone Radio FM
        radioView = findViewById(R.id.radioView)
        val radioPrefs = getSharedPreferences("radio", MODE_PRIVATE)
        radioView.setFrequency(100.9f) // frequencia padrao ao abrir
        // Mostrar no widget a frequencia lida do carro (desligado por enquanto: fica sempre a padrao)
        val showRadioReadback = false
        // Conecta ao servico do radio da central: mostra a frequencia real e manda as trocas pelas setas
        // Nome da estacao guardado por frequencia: quando o radio esta desligado, mostra o ultimo nome recebido
        val namePrefs = getSharedPreferences("radio_names", MODE_PRIVATE)
        fun nameKey(f: Float) = "n" + Math.round(f * 10f).toString()
        radioClient = FmRadioClient(this,
            { f ->
                // Frequencia mudou: limpa o nome da estacao anterior e mostra o nome salvo (ou "Buscando...")
                val changed = Math.round(f * 10f) != Math.round(radioView.frequency * 10f)
                // Leitura do carro desligada por enquanto: o widget fica na frequencia padrao (100,9)
                if (showRadioReadback) radioView.setFrequency(f)
                // Sem nome salvo, o nome fica oculto ate o radio enviar a emissora
                if (changed) radioView.stationName = namePrefs.getString(nameKey(f), null) ?: ""
                else namePrefs.getString(nameKey(f), null)?.let { radioView.stationName = it }
            },
            { name ->
                radioView.stationName = name
                namePrefs.edit().putString(nameKey(radioView.frequency), name).apply()
            })
        // Volume: liga aos botoes de volume do carro, mesmo caminho do botao fisico
        audioClient = AudioClient(this) { v, m -> onCarVolume(v, m) }
        radioView.onFrequencyChanged = { f ->
            radioPrefs.edit().putFloat("freq", f).apply()
            radioClient?.setFreq(f)
        }
        radioView.onOpen = { openRadioApp() }
        // Segurar o widget por alguns segundos: escolhe o app que abre o radio (mesma tela do icone Radio FM)
        radioView.onLongPress = { startActivity(Intent(this, AppPickerActivity::class.java).putExtra("slot", "radio")) }
        // Play/pause no canto do widget: liga ou desliga o radio pelo servico, sem abrir o app de radio
        // Por enquanto, o play/pause abre o app de radio (o controle direto fica guardado no codigo)
        radioView.onTogglePower = { openRadioApp() }
        // Equalizador: segue o audio que sai pelo sistema
        audioLevels = AudioLevels { levels -> radioView.post { radioView.levels = levels } }
        // Setas do radio: trocam pelas favoritas salvas no app de radio (mesmo caminho do botao de midia do carro)
        mediaClient = MediaClient(this)
        systemClient = SystemClient(this)
        // Depois de trocar de favorita, le a nova frequencia e o nome logo, sem esperar o ciclo de 1 s
        // Por enquanto, voltar e avancar abrem o app de radio (a troca de favoritas fica guardada no codigo)
        radioView.onNext = { openRadioApp(); true }
        radioView.onPrev = { openRadioApp(); true }

        // Card de mapa: abre o app do item GPS da lateral
        mapCard = findViewById(R.id.mapCard)
        // Guarda o tamanho real do espaço do mapa, para os ajustes mostrarem o tamanho certo da imagem
        mapCard.post {
            getSharedPreferences("launcher_ui", MODE_PRIVATE).edit()
                .putString("map_size", "${mapCard.width}x${mapCard.height}").apply()
        }
        mapCard.clipToOutline = true
        mapCard.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(16).toFloat())
            }
        }
        mapCard.setOnClickListener {
            val target = getSharedPreferences("launcher_ui", MODE_PRIVATE).getString("map_target", null)
                ?: cfg.side.find { it.id == "gps" }?.target
            if (!AppConfig.launch(this, target)) toast("Segure o mapa e escolha o app de mapas")
        }
        // Segurar o mapa escolhe o app que abre ao tocar (ex.: mapa offline ou Waze)
        // Segurar a imagem do carro pergunta se quer trocar
        carImage.setOnLongClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Trocar a imagem do carro?")
                .setPositiveButton("Trocar") { _, _ ->
                    startActivity(Intent(this, CarSettingsActivity::class.java).putExtra("pick", "car"))
                }
                .setNegativeButton("Cancelar", null)
                .show()
            true
        }
        mapCard.setOnLongClickListener {
            startActivity(Intent(this, AppPickerActivity::class.java).putExtra("slot", "map"))
            true
        }

        playerCover = findViewById(R.id.playerCover)
        // Capa com cantos arredondados
        playerCover.clipToOutline = true
        playerCover.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(16).toFloat())
            }
        }
        playerPos = findViewById(R.id.playerPos)
        playerDur = findViewById(R.id.playerDur)
        playerSeek = findViewById(R.id.playerSeek)
        playerSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) playerPos.text = formatMs(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                seeking = false
                playerSession?.transportControls?.seekTo(sb.progress.toLong())
            }
        })
        handler.post(progressTick)
        playerPrev = findViewById(R.id.playerPrev)
        playerPlay = findViewById(R.id.playerPlay)
        playerNext = findViewById(R.id.playerNext)
        val cyanTint = 0xFF00FFFF.toInt()
        val tintMode = android.graphics.PorterDuff.Mode.SRC_IN
        playerTouch(playerPrev, { playerPrev.setColorFilter(cyanTint, tintMode) }, { playerPrev.clearColorFilter() })
        playerTouch(playerNext, { playerNext.setColorFilter(cyanTint, tintMode) }, { playerNext.clearColorFilter() })
        playerTouch(playerPlay,
            { playerPlay.setImageResource(if (playerPlaying) R.drawable.ic_pause_circle_cyan else R.drawable.ic_play_circle_cyan) },
            { playerPlay.setImageResource(if (playerPlaying) R.drawable.ic_pause_circle else R.drawable.ic_play_circle) })

        // Sem sessao direta, manda o comando de midia para o sistema (vale para o app que estiver tocando, inclusive via CarPlay/Bluetooth)
        playerPrev.setOnClickListener {
            val s = playerSession
            if (s != null) s.transportControls.skipToPrevious() else sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        playerNext.setOnClickListener {
            val s = playerSession
            if (s != null) s.transportControls.skipToNext() else sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        playerPlay.setOnClickListener {
            val s = playerSession
            if (s == null) {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            } else if (s.playbackState?.state == PlaybackState.STATE_PLAYING) {
                s.transportControls.pause()
            } else {
                s.transportControls.play()
            }
        }
        playerCard.setOnClickListener {
            if (!mediaAccess) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun openRadioApp() {
        // Abrir o radio corta o som que estiver tocando (CarPlay, Bluetooth...)
        // So um som por vez: se o radio ja toca, nao mexe no outro app (nem para o radio)
        // O CarPlay (ou qualquer sessao tocando) sempre para ao abrir o radio
        val s = playerSession
        if (s != null && s.playbackState?.state == PlaybackState.STATE_PLAYING) s.transportControls.pause()
        // A tecla de pausa do sistema tambem vai, para alcançar o CarPlay quando ele ignora o pause() da sessao
        if (!radioView.playing) sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        val target = cfg.side.find { it.id == "radio" }?.target
        if (!AppConfig.launch(this, target)) toast("Segure o ícone Rádio FM e escolha o app do rádio")
    }

    /** Atualiza a barra de progresso a cada segundo, sem esperar o ciclo de 2 s do player. */
    private fun updateProgress() {
        val s = playerSession
        if (s == null) {
            playerSeek.max = 1
            playerSeek.progress = 0
            playerPos.text = "0:00"
            playerDur.text = "0:00"
            return
        }
        val pb = s.playbackState
        val dur = s.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = pb?.position ?: 0L
        if (pb?.state == PlaybackState.STATE_PLAYING && pb.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime) * pb.playbackSpeed).toLong()
        }
        if (dur > 0) pos = pos.coerceIn(0L, dur)
        playerSeek.max = if (dur > 0) dur.toInt() else 1
        if (!seeking) {
            playerSeek.progress = pos.toInt()
            playerPos.text = formatMs(pos)
        }
        playerDur.text = formatMs(dur)
    }

    private fun formatMs(ms: Long): String {
        val total = ms / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }

    /** Envia tecla de midia pelo AudioManager (nao precisa de permissao extra). */
    private fun sendMediaKey(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun refreshMedia() {
        val sessions: List<MediaController> = try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            mediaAccess = true
            msm.getActiveSessions(ComponentName(this, NotifListener::class.java))
        } catch (e: SecurityException) {
            mediaAccess = false
            emptyList()
        }
        val player = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull()
        playerSession = player
        // CarPlay tocando (mesmo se aberto pelo inicio automatico) -> para o radio
        if (sessions.any { it.packageName.contains("carlink", true) && it.playbackState?.state == PlaybackState.STATE_PLAYING }) {
            stopRadioIfPlaying()
        }


        if (!mediaAccess) {
            lastArtUri = null
            playerCover.setImageResource(R.drawable.ic_music)
            playerLabel.text = "PLAYER"
            playerTitle.text = "Ative o acesso às notificações"
            playerArtist.text = "Toque aqui para liberar"
            playerPlay.setImageResource(R.drawable.ic_play_circle)
            return
        }
        val pmd = player?.metadata
        playerLabel.text = player?.let { appLabel(it.packageName) } ?: "PLAYER"
        playerTitle.text = pmd?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Nada tocando"
        playerArtist.text = pmd?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val playing = player?.playbackState?.state == PlaybackState.STATE_PLAYING
        playerPlaying = playing
        playerPlay.setImageResource(if (playing) R.drawable.ic_pause_circle else R.drawable.ic_play_circle)

        // Capa: bitmap enviado pelo app, ou URI da capa (baixada em segundo plano)
        val art = pmd?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: pmd?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val artUri = pmd?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: pmd?.getString(MediaMetadata.METADATA_KEY_ART_URI)
        when {
            art != null -> { lastArtUri = null; playerCover.setImageBitmap(art) }
            artUri != null -> loadArtUri(artUri)
            else -> { lastArtUri = null; playerCover.setImageResource(R.drawable.ic_music) }
        }
    }

    private fun loadArtUri(uri: String) {
        if (uri == lastArtUri) return
        lastArtUri = uri
        Thread {
            val bmp = try {
                val u = android.net.Uri.parse(uri)
                if (u.scheme == "content") {
                    contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it) }
                } else {
                    java.net.URL(uri).openStream().use { android.graphics.BitmapFactory.decodeStream(it) }
                }
            } catch (e: Exception) {
                null
            }
            handler.post {
                if (lastArtUri == uri && bmp != null) playerCover.setImageBitmap(bmp)
            }
        }.start()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun showDashboardInfo() {
        val ip = ConfigServer.localIp() ?: "IP indisponível"
        android.app.AlertDialog.Builder(this)
            .setTitle("Painel de ajustes")
            .setMessage("No celular, na mesma rede da central, abra:\n\nhttp://$ip:8080")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
