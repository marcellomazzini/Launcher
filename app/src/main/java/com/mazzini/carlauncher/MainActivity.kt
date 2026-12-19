package com.mazzini.carlauncher

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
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
    private lateinit var speedView: SpeedView
    private lateinit var bottomBar: LinearLayout
    private var volLevel: TextView? = null

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000L)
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
            // Com fix de GPS parado, a velocidade e 0 (nao "--")
            val kmh = if (loc.hasSpeed()) (loc.speed * 3.6f).toInt() else 0
            speedView.setSpeed(kmh)
        }
        override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) { speedView.setSpeed(null) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        server = ConfigServer(this)
        server.onChange = { runOnUiThread { cfg = LauncherStore.load(this@MainActivity); applyConfig() } }
        server.start()

        logoImage = findViewById(R.id.logoImage)
        logoText = findViewById(R.id.logoText)
        clockText = findViewById(R.id.clockText)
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
        bindMedia()
        hideSystemBars()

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

    override fun onResume() {
        super.onResume()
        cfg = LauncherStore.load(this)
        applyConfig()
        handler.post(tick)
        handler.post(weatherTimer)
        handler.post(mediaTimer)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(weatherTimer)
        handler.removeCallbacks(mediaTimer)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) startGps()
    }

    private fun startGps() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locListener)
        } catch (e: Exception) {
            speedView.setSpeed(null)
        }
    }

    // ---------- Configuracao aplicada na tela ----------
    private fun applyConfig() {
        applyLogo()
        applyCar()
        buildBars()
        updateClock()
        loadWeather()
    }

    private fun applyLogo() {
        val custom = File(filesDir, "logo.png").takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
        when {
            custom != null -> {
                logoImage.setImageBitmap(custom)
                logoImage.visibility = View.VISIBLE
                logoText.visibility = View.GONE
            }
            cfg.brand.equals("Jeep", ignoreCase = true) -> {
                logoImage.setImageResource(R.drawable.ic_jeep)
                logoImage.visibility = View.VISIBLE
                logoText.visibility = View.GONE
            }
            else -> {
                logoImage.visibility = View.GONE
                logoText.text = cfg.brand
                logoText.visibility = View.VISIBLE
            }
        }
    }

    private fun applyCar() {
        val custom = File(filesDir, "car.png").takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
        if (custom != null) carImage.setImageBitmap(custom) else carImage.setImageResource(R.drawable.renegade)
    }

    private fun buildBars() {
        sideBar.removeAllViews()
        cfg.side.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            sideBar.addView(makeIcon(item, 0), LinearLayout.LayoutParams(dp(40), 0, 1f))
        }

        topIcons.removeAllViews()
        cfg.top.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            val lp = LinearLayout.LayoutParams(dp(22), dp(22))
            lp.marginStart = dp(18)
            topIcons.addView(makeIcon(item, 0), lp)
        }

        bottomBar.removeAllViews()
        volLevel = null
        cfg.bottom.filter { it.visible }.sortedBy { it.order }.forEach { item ->
            if (item.type == "volume_level") {
                val tv = TextView(this)
                tv.gravity = Gravity.CENTER
                tv.setTextColor(0xFFFFFFFF.toInt())
                tv.textSize = 46f
                tv.typeface = Typeface.DEFAULT_BOLD
                volLevel = tv
                // Ocupa o espaco entre os dois botoes de volume, centralizado
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                bottomBar.addView(tv, lp)
            } else if (item.highlight) {
                val lp = LinearLayout.LayoutParams(dp(62), dp(62))
                lp.marginStart = dp(10)
                lp.marginEnd = dp(10)
                bottomBar.addView(makeIcon(item, dp(14)), lp)
            } else {
                bottomBar.addView(makeIcon(item, 0), LinearLayout.LayoutParams(0, dp(40), 1f))
            }
        }
        updateVolume()
    }

    private fun makeIcon(item: LauncherConfig.Item, pad: Int): ImageView {
        val iv = ImageView(this)
        iv.setImageDrawable(iconDrawable(item))
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.contentDescription = item.label
        iv.setPadding(pad, pad, pad, pad)
        iv.setOnClickListener { onItemClick(item) }
        if (item.type == "app" || item.id == "screen_off") {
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
                BitmapFactory.decodeFile(f.path)?.let { return BitmapDrawable(resources, it) }
            }
        } else if (item.icon.startsWith("lib:")) {
            val resId = resources.getIdentifier(item.icon.removePrefix("lib:"), "drawable", packageName)
            if (resId != 0) return resources.getDrawable(resId, theme)
        }
        val name = LauncherStore.DEFAULT_ICONS[item.id] ?: "ic_apps"
        val resId = resources.getIdentifier(name, "drawable", packageName)
        return if (resId != 0) resources.getDrawable(resId, theme) else null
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
                try {
                    startActivity(Intent(Intent.ACTION_DIAL))
                } catch (e: Exception) {
                    toast("Discador indisponível")
                }
            }
            "action" -> when (item.target) {
                // Sem app escolhido ainda: segure o icone e escolha o atalho "Tela apagada"
                "screen_off" -> toast("Segure o ícone e escolha o atalho Tela apagada")
                "all_apps" -> startActivity(Intent(this, AllAppsActivity::class.java))
                "launcher_settings" -> startActivity(Intent(this, CarSettingsActivity::class.java))
            }
            "volume_minus" -> {
                changeVolume(-1)
                updateVolume()
            }
            "volume_plus" -> {
                changeVolume(+1)
                updateVolume()
            }
        }
    }

    /** Ajusta o volume de midia em passos (cerca de 15 niveis), gravando o nivel direto. */
    private fun changeVolume(dir: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val step = maxOf(1, max / 15)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val next = (cur + dir * step).coerceIn(0, max)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, AudioManager.FLAG_SHOW_UI)
    }

    private fun updateVolume() {
        volLevel?.text = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toString()
    }

    // ---------- Relogio, data, saudacao ----------
    private fun updateClock() {
        val now = Date()
        val loc = Locale("pt", "BR")
        clockText.text = SimpleDateFormat("HH:mm", loc).format(now)
        dateText.text = SimpleDateFormat("EEE, dd MMM", loc).format(now)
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
            val lat = cfg.lat
            val lon = cfg.lon
            if (lat == null || lon == null) {
                handler.post { weatherBox.visibility = View.GONE }
                return@Thread
            }
            val w = Weather.fetch(lat, lon)
            handler.post { showWeather(w) }
        }.start()
    }

    private fun showWeather(w: WeatherInfo?) {
        if (w == null) {
            weatherBox.visibility = View.GONE
            return
        }
        weatherTemp.text = "${w.temp}°C"
        weatherLabel.text = w.label
        weatherRange.text = "Máx ${w.max}° · Mín ${w.min}°"
        weatherBox.visibility = View.VISIBLE
    }

    // ---------- Tela ----------
    private fun lockScreen() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, ScreenAdminReceiver::class.java)
        if (dpm.isAdminActive(admin)) {
            dpm.lockNow()
        } else {
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Permite apagar a tela pelo launcher.")
            startActivity(i)
        }
    }

    // ---------- Player e radio (sessoes de midia) ----------
    private lateinit var playerCard: View
    private lateinit var playerLabel: TextView
    private lateinit var playerTitle: TextView
    private lateinit var playerArtist: TextView
    private lateinit var playerPrev: ImageView
    private lateinit var playerPlay: ImageView
    private lateinit var playerNext: ImageView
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
        playerPrev = findViewById(R.id.playerPrev)
        playerPlay = findViewById(R.id.playerPlay)
        playerNext = findViewById(R.id.playerNext)

        playerPrev.setOnClickListener { playerSession?.transportControls?.skipToPrevious() }
        playerNext.setOnClickListener { playerSession?.transportControls?.skipToNext() }
        playerPlay.setOnClickListener {
            val s = playerSession ?: return@setOnClickListener
            if (s.playbackState?.state == PlaybackState.STATE_PLAYING) s.transportControls.pause()
            else s.transportControls.play()
        }
        playerCard.setOnClickListener {
            if (!mediaAccess) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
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


        if (!mediaAccess) {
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
        playerPlay.setImageResource(if (playing) R.drawable.ic_pause_circle else R.drawable.ic_play_circle)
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
