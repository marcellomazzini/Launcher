package com.mazzini.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Collections
import kotlin.math.abs

/** Painel web da launcher: servidor HTTP simples na propria central (porta 8080). */
class ConfigServer(private val ctx: Context, private val port: Int = 8080) {

    companion object {
        private const val MAX_BODY = 8 * 1024 * 1024
        private val ID_RE = Regex("^[a-z_]{1,40}$")
        private val SAFE_RE = Regex("^[A-Za-z0-9_]{1,300}$")
        const val WALLPAPER_FILE = "wallpaper.jpg"
        /** Marca que o logo foi removido pelo painel: a tela mostra o nome escrito, sem o logo padrao. */
        const val LOGO_REMOVED = "logo_removed"

        /** Icones de biblioteca (PNG embutidos no app). */
        val LIBRARY = listOf(
            "ic_apps", "ic_brush", "ic_cam_front", "ic_cam_rear", "ic_carplay", "ic_carplay_top",
            "ic_folder", "ic_gear", "ic_globe", "ic_jeep", "ic_phone", "ic_spotify", "ic_video",
            "ic_ajustar", "ic_airplay", "ic_wifi", "ic_music_btn", "ic_volume", "ic_screen_off",
            "ic_cp_adobeacrobat",
            "ic_cp_ajustes",
            "ic_cp_androidauto",
            "ic_cp_arquivos",
            "ic_cp_autostarts",
            "ic_cp_bluetooth",
            "ic_cp_bansifybrowser",
            "ic_cp_carlauncher",
            "ic_cp_aptoidetv",
            "ic_cp_carlink",
            "ic_cp_carsettings",
            "ic_cp_cfrontal",
            "ic_cp_chrome",
            "ic_cp_configurar",
            "ic_cp_contatos",
            "ic_cp_cplink",
            "ic_cp_eq",
            "ic_cp_fakestandby",
            "ic_cp_fan",
            "ic_cp_galeria",
            "ic_cp_gravadordesom",
            "ic_cp_home",
            "ic_cp_informacoesdoveiculo",
            "ic_cp_ir",
            "ic_cp_localsend",
            "ic_cp_manual",
            "ic_cp_maps",
            "ic_cp_musica",
            "ic_cp_musicabt",
            "ic_cp_organicmaps",
            "ic_cp_playstore",
            "ic_cp_radio",
            "ic_cp_simpleradio",
            "ic_cp_stradaos",
            "ic_cp_swc",
            "ic_cp_termux",
            "ic_cp_tivimate",
            "ic_cp_video",
            "ic_cp_youtube"
        )

        /** IPv4 da central na rede atual (Wi-Fi de casa ou ponto de acesso da central). */
        fun localIp(): String? {
            try {
                // Prefere Wi-Fi/ponto de acesso (wlan, ap) e deixa a rede de celular por ultimo
                val all = Collections.list(NetworkInterface.getNetworkInterfaces())
                    .sortedBy { ni ->
                        when {
                            ni.name.startsWith("wlan") || ni.name.startsWith("ap") || ni.name.startsWith("swlan") -> 0
                            ni.name.startsWith("rmnet") || ni.name.startsWith("ccmni") -> 2
                            else -> 1
                        }
                    }
                for (ni in all) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (addr in Collections.list(ni.inetAddresses)) {
                        if (!addr.isLoopbackAddress && addr.address.size == 4) return addr.hostAddress
                    }
                }
            } catch (e: Exception) {
                // sem rede
            }
            return null
        }
    }

    private val UTF8 = StandardCharsets.UTF_8
    private val JSON = "application/json; charset=utf-8"

    @Volatile private var running = false
    private var server: ServerSocket? = null

    /** Chamado quando o painel salva algo; a tela principal recarrega. */
    var onChange: (() -> Unit)? = null

    fun start() {
        if (running) return
        running = true
        Thread {
            try {
                val s = ServerSocket(port)
                server = s
                while (running) {
                    val sock = s.accept()
                    Thread { handle(sock) }.start()
                }
            } catch (e: Exception) {
                running = false
            }
        }.start()
    }

    fun stop() {
        running = false
        try { server?.close() } catch (e: Exception) { }
    }

    private fun handle(sock: Socket) {
        try {
            sock.soTimeout = 15000
            val input = sock.getInputStream().buffered()
            val out = sock.getOutputStream()
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val path = target.substringBefore("?")
            val query = target.substringAfter("?", "")
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            if (len > MAX_BODY) {
                sendJsonError(out, 413, "Arquivo grande demais (máximo 8 MB)")
                return
            }
            val body = ByteArray(len)
            var read = 0
            while (read < len) {
                val n = input.read(body, read, len - read)
                if (n < 0) break
                read += n
            }
            route(method, path, query, body, out)
            out.flush()
        } catch (e: Exception) {
            // conexao caiu ou requisicao invalida: ignora
        } finally {
            try { sock.close() } catch (e: Exception) { }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }

    private fun route(method: String, path: String, query: String, body: ByteArray, out: OutputStream) {
        val params = parseQuery(query)
        when {
            method == "GET" && (path == "/" || path == "/index.html") -> {
                val html = ctx.assets.open("dashboard.html").use { it.readBytes() }
                send(out, 200, "text/html; charset=utf-8", html)
            }
            method == "GET" && path == "/api/config" ->
                send(out, 200, JSON, LauncherStore.toJson(LauncherStore.load(ctx)).toString().toByteArray(UTF8))
            method == "GET" && path == "/api/apps" ->
                send(out, 200, JSON, appsJson().toString().toByteArray(UTF8))
            method == "GET" && path == "/api/allapps" ->
                send(out, 200, JSON, AppPrefs.toJson(allAppEntries()).toString().toByteArray(UTF8))
            method == "POST" && path == "/api/allapps" -> saveAllApps(body, out)
            method == "GET" && path == "/api/library" ->
                send(out, 200, JSON, JSONArray(LIBRARY).toString().toByteArray(UTF8))
            method == "POST" && path == "/api/config" -> saveConfig(body, out)
            method == "POST" && path == "/api/upload" -> upload(params, body, out)
            method == "POST" && path == "/api/reset" -> reset(params, out)
            method == "GET" && path == "/api/version" -> version(out)
            method == "GET" && path == "/api/update" -> checkUpdate(out)
            method == "POST" && path == "/api/update/install" -> startUpdate(out)
            method == "GET" && path.startsWith("/img/") -> image(path.removePrefix("/img/"), params, out)
            else -> send(out, 404, "text/plain; charset=utf-8", "Não encontrado".toByteArray(UTF8))
        }
    }

    private fun saveConfig(body: ByteArray, out: OutputStream) {
        val newCfg = try {
            LauncherStore.fromJson(JSONObject(String(body, UTF8)))
        } catch (e: Exception) {
            return sendJsonError(out, 400, "Dados inválidos")
        }
        val old = LauncherStore.load(ctx)
        if (newCfg.city.isBlank()) {
            newCfg.lat = null
            newCfg.lon = null
        } else if (newCfg.city != old.city || newCfg.lat == null || newCfg.lon == null) {
            val geo = Geo.lookup(newCfg.city)
                ?: return sendJsonError(out, 422, "Cidade não encontrada (ou sem internet)")
            newCfg.lat = geo.first
            newCfg.lon = geo.second
        }
        LauncherStore.save(ctx, newCfg)
        onChange?.invoke()
        send(out, 200, JSON, LauncherStore.toJson(newCfg).toString().toByteArray(UTF8))
    }

    /** Logo e foto do carro viram PNG com fundo transparente; icones sao salvos como enviados. */
    private fun upload(params: Map<String, String>, body: ByteArray, out: OutputStream) {
        val kind = params["kind"] ?: ""
        if (kind == "appicon") return uploadAppIcon(params, body, out)
        val target = targetFile(params) ?: return sendJsonError(out, 400, "Destino inválido")
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(body, 0, body.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            return sendJsonError(out, 400, "Imagem inválida (use JPG ou PNG)")
        }
        var sample = 1
        val maxSide = if (kind == "wallpaper") 2048 else 1024
        while (opts.outWidth / sample > maxSide || opts.outHeight / sample > maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            body, 0, body.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return sendJsonError(out, 400, "Imagem inválida (use JPG ou PNG)")
        // Papel de parede: recorta e reduz para a resolucao da tela e salva JPEG (arquivo leve)
        val isWallpaper = kind == "wallpaper"
        val result = when {
            kind == "icon" || kind == "map" -> bmp
            isWallpaper -> bmp   // guarda a foto original; o recorte e a posicao sao feitos ao exibir
            else -> keyBackground(bmp)
        }
        target.parentFile?.mkdirs()
        FileOutputStream(target).use {
            if (isWallpaper) result.compress(Bitmap.CompressFormat.JPEG, 90, it)
            else if (kind == "map") result.compress(Bitmap.CompressFormat.JPEG, 88, it)
            else result.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        if (result !== bmp) bmp.recycle()
        result.recycle()
        if (kind == "icon") setItemIcon(params["id"] ?: "", "custom")
        if (kind == "logo") File(ctx.filesDir, LOGO_REMOVED).delete()
        onChange?.invoke()
        send(out, 200, JSON, "{\"ok\":true}".toByteArray(UTF8))
    }

    private fun reset(params: Map<String, String>, out: OutputStream) {
        if (params["kind"] == "appicon") {
            params["key"]?.let { AppPrefs.deleteCustomIcon(ctx, it); setAppIcon(it, null) }
            onChange?.invoke()
            return send(out, 200, JSON, "{\"ok\":true}".toByteArray(UTF8))
        }
        val target = targetFile(params) ?: return sendJsonError(out, 400, "Destino inválido")
        target.delete()
        if (params["kind"] == "icon") setItemIcon(params["id"] ?: "", "default")
        if (params["kind"] == "logo") File(ctx.filesDir, LOGO_REMOVED).createNewFile()
        onChange?.invoke()
        send(out, 200, JSON, "{\"ok\":true}".toByteArray(UTF8))
    }

    private fun allAppEntries(): MutableList<AppPrefs.Entry> =
        AppPrefs.entries(ctx, loadLaunchableApps(ctx))

    private fun saveAllApps(body: ByteArray, out: OutputStream) {
        val arr = try {
            JSONArray(String(body, UTF8))
        } catch (e: Exception) {
            return sendJsonError(out, 400, "Dados inválidos")
        }
        AppPrefs.applyJson(ctx, loadLaunchableApps(ctx), arr)
        send(out, 200, JSON, "{\"ok\":true}".toByteArray(UTF8))
    }

    private fun uploadAppIcon(params: Map<String, String>, body: ByteArray, out: OutputStream) {
        val key = params["key"] ?: return sendJsonError(out, 400, "App inválido")
        if (!AppPrefs.saveCustomIcon(ctx, key, body)) return sendJsonError(out, 400, "Imagem inválida (use JPG ou PNG)")
        setAppIcon(key, "custom")
        onChange?.invoke()
        send(out, 200, JSON, "{\"ok\":true}".toByteArray(UTF8))
    }

    private fun setAppIcon(key: String, icon: String?) {
        AppPrefs.setIcon(ctx, loadLaunchableApps(ctx), key, icon)
    }

    /** Icone padrao do app (o proprio icone do app), em PNG, para a previa do painel. */
    private fun appDefaultIcon(name: String, out: OutputStream) {
        val ri = loadLaunchableApps(ctx, includeSelf = true)
            .find { AppPrefs.safeName(AppPrefs.keyOf(it)) == name } ?: return send404(out)
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val drawable = ri.loadIcon(ctx.packageManager)
        drawable.setBounds(0, 0, 128, 128)
        drawable.draw(Canvas(bmp))
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        bmp.recycle()
        send(out, 200, "image/png", bos.toByteArray())
    }

    private fun setItemIcon(id: String, value: String) {
        val cfg = LauncherStore.load(ctx)
        cfg.all().find { it.id == id }?.icon = value
        LauncherStore.save(ctx, cfg)
    }

    /** Versao instalada, sem consultar a internet (o painel mostra logo ao abrir). */
    private fun version(out: OutputStream) {
        val o = org.json.JSONObject().put("current", UpdateChecker.installedCode(ctx))
        send(out, 200, JSON, o.toString().toByteArray(UTF8))
    }

    private fun checkUpdate(out: OutputStream) {
        try {
            val i = UpdateChecker.check(ctx)
            val o = org.json.JSONObject()
                .put("current", i.current).put("latest", i.latest).put("available", i.available)
                .put("tag", i.tag).put("notes", i.notes)
            send(out, 200, JSON, o.toString().toByteArray(UTF8))
        } catch (e: Exception) {
            val o = org.json.JSONObject().put("error", "Não consegui verificar: ${e.message}")
            send(out, 502, JSON, o.toString().toByteArray(UTF8))
        }
    }

    /** Baixa a release mais nova e abre a confirmacao de instalacao no carro. */
    private fun startUpdate(out: OutputStream) {
        Thread {
            try {
                val i = UpdateChecker.check(ctx)
                if (!i.available) return@Thread
                val apk = UpdateChecker.download(ctx, i.url) ?: return@Thread
                UpdateChecker.install(ctx, apk)
            } catch (e: Exception) {
                android.util.Log.w("ConfigServer", "Atualização falhou: ${e.message}")
            }
        }.start()
        send(out, 200, JSON, org.json.JSONObject().put("ok", true).toString().toByteArray(UTF8))
    }

    private fun targetFile(params: Map<String, String>): File? = when (params["kind"]) {
        "logo" -> File(ctx.filesDir, "logo.png")
        "car" -> File(ctx.filesDir, ThemeFiles.name("car.png", params["theme"]))
        "wallpaper" -> File(ctx.filesDir, WALLPAPER_FILE)   // um so papel de parede, para qualquer tema
        "map" -> File(ctx.filesDir, ThemeFiles.name("map.jpg", params["theme"]))
        "icon" -> params["id"]?.takeIf { ID_RE.matches(it) }?.let { File(ctx.filesDir, "icons/$it.png") }
        else -> null
    }

    /** Recorta (preenchendo a tela, sem bordas) e reduz a imagem para w x h. */
    private fun coverCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val m = Matrix().apply {
            setScale(scale, scale)
            postTranslate(-(src.width * scale - w) / 2f, -(src.height * scale - h) / 2f)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun image(rest: String, params: Map<String, String>, out: OutputStream) {
        val theme = params["theme"]
        when {
            rest == "logo" -> sendFileOr404(out, File(ctx.filesDir, "logo.png"))
            rest == "car" -> {
                val f = File(ctx.filesDir, ThemeFiles.name("car.png", theme))
                if (f.exists()) sendFileOr404(out, f) else sendResource(out, "renegade")
            }
            rest == "wallpaper" -> {
                val f = File(ctx.filesDir, WALLPAPER_FILE)
                if (f.exists()) sendFileOr404(out, f, "image/jpeg")
                else sendResource(out, if (theme == "neon") "wall_lib2" else "wall_lib4")
            }
            rest.startsWith("wall_lib/") -> {
                val n = rest.removePrefix("wall_lib/")
                if (n in setOf("1", "2", "3", "4")) sendResource(out, "wall_lib$n") else send404(out)
            }
            rest == "map" -> {
                val f = File(ctx.filesDir, ThemeFiles.name("map.jpg", theme))
                if (f.exists()) sendFileOr404(out, f, "image/jpeg")
                else sendResource(out, if (theme == "neon") "map_card" else "map_card_padrao")
            }
            rest.startsWith("icon/") -> {
                val id = rest.removePrefix("icon/")
                if (ID_RE.matches(id)) sendFileOr404(out, File(ctx.filesDir, "icons/$id.png")) else send404(out)
            }
            rest.startsWith("appicon/") -> {
                val name = rest.removePrefix("appicon/")
                if (SAFE_RE.matches(name)) sendFileOr404(out, AppPrefs.customIconFile(ctx, name)) else send404(out)
            }
            rest.startsWith("appdef/") -> {
                val name = rest.removePrefix("appdef/")
                if (SAFE_RE.matches(name)) appDefaultIcon(name, out) else send404(out)
            }
            rest.startsWith("lib/") -> {
                val name = rest.removePrefix("lib/")
                if (name in LIBRARY) sendResource(out, name) else send404(out)
            }
            rest.startsWith("default/") -> {
                val id = rest.removePrefix("default/")
                val name = LauncherStore.DEFAULT_ICONS[id]
                if (ID_RE.matches(id) && name != null) sendResource(out, name) else send404(out)
            }
            else -> send404(out)
        }
    }

    private fun sendFileOr404(out: OutputStream, f: File, mime: String = "image/png") {
        if (f.exists()) send(out, 200, mime, f.readBytes()) else send404(out)
    }

    private fun send404(out: OutputStream) {
        send(out, 404, "text/plain; charset=utf-8", ByteArray(0))
    }

    /** Serve um drawable do app: PNG direto, ou vetor convertido para SVG. */
    private fun sendResource(out: OutputStream, name: String) {
        val resId = ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
        if (resId == 0) return send404(out)
        val bytes = ctx.resources.openRawResource(resId).use { it.readBytes() }
        if (bytes.isNotEmpty() && bytes[0] == '<'.code.toByte()) {
            send(out, 200, "image/svg+xml", vectorToSvg(bytes).toByteArray(UTF8))
        } else {
            send(out, 200, "image/png", bytes)
        }
    }

    private fun vectorToSvg(xml: ByteArray): String {
        val android = "http://schemas.android.com/apk/res/android"
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val p = factory.newPullParser()
        p.setInput(ByteArrayInputStream(xml), "UTF-8")
        var vw = "24"
        var vh = "24"
        val paths = StringBuilder()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "vector" -> {
                        vw = p.getAttributeValue(android, "viewportWidth") ?: vw
                        vh = p.getAttributeValue(android, "viewportHeight") ?: vh
                    }
                    "path" -> {
                        val d = p.getAttributeValue(android, "pathData") ?: ""
                        val fill = svgColor(p.getAttributeValue(android, "fillColor"))
                        val stroke = svgColor(p.getAttributeValue(android, "strokeColor"))
                        val sw = p.getAttributeValue(android, "strokeWidth") ?: "0"
                        paths.append("<path d=\"$d\" fill=\"$fill\" stroke=\"$stroke\" stroke-width=\"$sw\"/>")
                    }
                }
            }
            ev = p.next()
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $vw $vh\">$paths</svg>"
    }

    private fun svgColor(c: String?): String = when {
        c == null -> "none"
        c.startsWith("#") && c.length == 7 -> c
        c.startsWith("#") && c.length == 9 -> "#" + c.substring(3)
        else -> "#FFFFFF"
    }

    /**
     * Remove o fundo: a cor mais comum nas bordas vira transparente, com borda suave.
     * Se a imagem ja tem fundo transparente, ela volta sem mudanca.
     */
    fun keyBackground(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        fun q(c: Int): Int {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        }
        val hist = HashMap<Int, Int>()
        var edges = 0
        var opaqueEdges = 0
        fun add(c: Int) {
            edges++
            if ((c ushr 24) >= 128) {
                opaqueEdges++
                val k = q(c)
                hist[k] = (hist[k] ?: 0) + 1
            }
        }
        for (x in 0 until w) { add(px[x]); add(px[(h - 1) * w + x]) }
        for (y in 0 until h) { add(px[y * w]); add(px[y * w + w - 1]) }
        if (opaqueEdges * 10 < edges) return src

        val key = hist.maxByOrNull { it.value }?.key ?: 0
        val bgR = ((key shr 8) and 0xF) * 17
        val bgG = ((key shr 4) and 0xF) * 17
        val bgB = (key and 0xF) * 17
        val out = IntArray(px.size)
        for (i in px.indices) {
            val c = px[i]
            val d = maxOf(
                abs(((c shr 16) and 0xFF) - bgR),
                abs(((c shr 8) and 0xFF) - bgG),
                abs((c and 0xFF) - bgB)
            )
            val k = when {
                d <= 24 -> 0
                d >= 64 -> 255
                else -> (d - 24) * 255 / 40
            }
            val na = minOf(c ushr 24, k)
            out[i] = (na shl 24) or (c and 0x00FFFFFF)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun appsJson(): JSONArray {
        val pm = ctx.packageManager
        val arr = JSONArray()
        loadLaunchableApps(ctx).forEach { ri ->
            val a = ri.activityInfo
            arr.put(
                JSONObject()
                    .put("label", ri.loadLabel(pm).toString())
                    .put("component", ComponentName(a.packageName, a.name).flattenToString())
            )
        }
        return arr
    }

    private fun parseQuery(q: String): Map<String, String> {
        val m = HashMap<String, String>()
        if (q.isEmpty()) return m
        for (pair in q.split("&")) {
            val k = URLDecoder.decode(pair.substringBefore("="), "UTF-8")
            val v = URLDecoder.decode(pair.substringAfter("=", ""), "UTF-8")
            m[k] = v
        }
        return m
    }

    private fun send(out: OutputStream, code: Int, type: String, data: ByteArray) {
        val status = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            422 -> "Unprocessable Entity"
            else -> "Error"
        }
        val head = "HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${data.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(UTF8))
        out.write(data)
    }

    private fun sendJsonError(out: OutputStream, code: Int, msg: String) {
        send(out, code, JSON, JSONObject().put("error", msg).toString().toByteArray(UTF8))
    }
}

/** Geocodificacao da cidade (Open-Meteo, sem chave). Retorna null se nao achar ou sem internet. */
object Geo {
    fun lookup(city: String): Pair<Double, Double>? {
        return try {
            val q = URLEncoder.encode(city.trim(), "UTF-8")
            val url = URL("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=pt&format=json")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val arr = JSONObject(text).optJSONArray("results") ?: return null
            if (arr.length() == 0) return null
            val r = arr.getJSONObject(0)
            Pair(r.getDouble("latitude"), r.getDouble("longitude"))
        } catch (e: Exception) {
            null
        }
    }
}

/** Imagens por tema: o tema Padrão usa os nomes de sempre; o Azul neon usa o prefixo neon_. */
object ThemeFiles {
    fun name(base: String, theme: String?): String = if (theme == "neon") "neon_$base" else base
}
