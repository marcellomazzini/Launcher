package com.mazzini.carlauncher

import android.content.Context
import com.mazzini.carlauncher.LauncherConfig.Item
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Configuracao do launcher. Fica em files/launcher.json e sera editada pelo painel (etapa 2). */
data class LauncherConfig(
    var driver: String = "",
    var brand: String = "",
    var wallBright: Int = 25,   // brilho do papel de parede: 100 = original, <100 escurece, >100 clareia
    var city: String = "",
    var theme: String = "padrao",   // padrao | neon (layout e cores da tela inicial)
    var lat: Double? = null,
    var lon: Double? = null,
    var wallFit: String = "cover",   // cover = preencher, contain = ajustar, none = centralizar (como object-fit do Airbnb)
    var wallFocus: String = "50,50,100",   // papel de parede (qualquer tema): foco x (%), foco y (%), zoom (%); como object-position do Airbnb
    var top: MutableList<Item> = mutableListOf(),
    var side: MutableList<Item> = mutableListOf(),
    var bottom: MutableList<Item> = mutableListOf()
) {
    /** type: app | setting | dial | action | volume_minus | volume_plus | volume_level */
    data class Item(
        val id: String,
        var label: String,
        var type: String,
        var target: String? = null,
        var visible: Boolean = true,
        var order: Int = 0,
        var highlight: Boolean = false,
        var icon: String = "default"
    )

    fun all(): List<Item> = top + side + bottom
}

object LauncherStore {
    private const val FILE = "launcher.json"

    /** Icone padrao (drawable) de cada item, usado quando nao ha icone enviado. */
    val DEFAULT_ICONS: Map<String, String> = mapOf(
        "wifi" to "ic_wifi",
        "bluetooth" to "ic_bt",
        "gps_status" to "ic_gps_status",
        "optimize" to "ic_rocket",
        "launcher_settings" to "ic_ajustar",
        "radio" to "ic_radio",
        "gps" to "ic_nav",
        "music" to "ic_music_btn",
        "video" to "ic_video",
        "tv" to "ic_tv",
        "phone" to "ic_phone",
        "carplay" to "ic_carplay",
        "vol_minus" to "ic_vol_minus",
        "vol_plus" to "ic_vol_plus",
        "screen_off" to "ic_screen_off",
        "cam_front" to "ic_cam_front",
        "cam_rear" to "ic_cam_rear",
        "airplay" to "ic_airplay",
        "files" to "ic_folder",
        "settings" to "ic_gear",
        "all_apps" to "ic_apps"
    )

    fun defaults(): LauncherConfig = LauncherConfig(
        top = mutableListOf(
            Item("wifi", "Wi-Fi", "setting", "android.settings.WIFI_SETTINGS", order = 1),
            Item("bluetooth", "Bluetooth", "setting", "android.settings.BLUETOOTH_SETTINGS", order = 2),
            Item("gps_status", "GPS", "setting", "android.settings.LOCATION_SOURCE_SETTINGS", order = 3),
            Item("optimize", "Otimização", "action", "optimize", order = 3, visible = false), // oculto por enquanto
            Item("launcher_settings", "Ajustes da Launcher", "action", "launcher_settings", order = 4)
        ),
        side = mutableListOf(
            Item("radio", "Rádio FM", "app", order = 1),
            Item("music", "Música", "app", order = 2),
            Item("video", "Vídeo", "app", order = 3),
            Item("tv", "TV", "app", order = 4),
            Item("phone", "Telefone", "dial", order = 5),
            Item("gps", "Navegação", "app", "app.organicmaps", order = 6)
        ),
        bottom = mutableListOf(
            Item("vol_minus", "Volume -", "volume_minus", order = 1, highlight = true),
            Item("volume_level", "Volume", "volume_level", order = 2),
            Item("vol_plus", "Volume +", "volume_plus", order = 3, highlight = true),
            Item("screen_off", "Apagar tela", "action", "screen_off", order = 4),
            Item("carplay", "CarPlay", "app", order = 5),
            Item("cam_front", "Câmera frontal / 360", "app", "com.autochips.backcarapp", order = 6),
            Item("airplay", "AirPlay", "app", order = 7),
            Item("files", "Arquivos", "app", order = 8),
            Item("settings", "Configurações", "app", "com.android.settings/.Settings", order = 9),
            Item("all_apps", "Ver todos os apps", "action", "all_apps", order = 10)
        )
    )

    fun load(ctx: Context): LauncherConfig {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return defaults().also { save(ctx, it) }
        return try {
            fromJson(JSONObject(f.readText())).also {
                addMissing(it)
                // Nome antigo do item de Ajustes Android: passa a ser "Configurações"
                it.bottom.find { b -> b.id == "settings" && b.label == "Ajustes Android" }?.label = "Configurações"
                // Configurar do rodape volta a abrir o app Ajustes (configs antigas usavam a acao generica)
                // Otimizacao oculta por enquanto (configs ja salvas tambem)
                it.top.find { t -> t.id == "optimize" }?.visible = false
                it.bottom.find { b -> b.id == "settings" && b.type == "setting" }?.let { b ->
                    b.type = "app"
                    b.target = "com.android.settings/.Settings"
                }
                // Camera de re removida: sai de configs ja salvas
                it.bottom.removeAll { b -> b.id == "cam_rear" }
                // GPS sem app escolhido: usa o Organic Maps (o cartao do mapa abre o mesmo app)
                it.side.find { s -> s.id == "gps" && s.target.isNullOrEmpty() }?.target = "app.organicmaps"
                migrate(it)
            }
        } catch (e: Exception) {
            defaults()
        }
    }

    /** Ajustes de versoes anteriores: CarPlay sai da lateral (vai para o rodape), nomes novos e mapas por ultimo. */
    private fun migrate(c: LauncherConfig) {
        val oldCarplay = c.side.find { sd -> sd.id == "carplay" }
        if (oldCarplay != null) {
            c.side.remove(oldCarplay)
            val bottomCarplay = c.bottom.find { b -> b.id == "carplay" }
            if (bottomCarplay != null && !oldCarplay.target.isNullOrEmpty() && bottomCarplay.target.isNullOrEmpty()) {
                bottomCarplay.target = oldCarplay.target
            }
        }
        c.bottom.find { b -> b.id == "files" && b.label == "Files" }?.label = "Arquivos"
        c.side.find { sd -> sd.id == "gps" && sd.label == "GPS" }?.label = "Navegação"
        val gps = c.side.find { sd -> sd.id == "gps" }
        if (gps != null) {
            gps.order = (c.side.filter { sd -> sd.id != "gps" }.maxOfOrNull { sd -> sd.order } ?: 0) + 1
        }
    }

    /**
     * Itens novos do padrao (ex.: AirPlay) entram em configs ja salvas, na posicao do padrao,
     * empurrando os itens seguintes para baixo.
     */
    private fun addMissing(c: LauncherConfig) {
        val d = defaults()
        fun fill(have: MutableList<Item>, want: List<Item>) {
            for (w in want) {
                if (have.any { it.id == w.id }) continue
                have.forEach { if (it.order >= w.order) it.order += 1 }
                have.add(w.copy())
            }
        }
        fill(c.top, d.top)
        fill(c.side, d.side)
        fill(c.bottom, d.bottom)
    }

    fun save(ctx: Context, c: LauncherConfig) {
        File(ctx.filesDir, FILE).writeText(toJson(c).toString(2))
    }

    fun fromJson(o: JSONObject): LauncherConfig {
        val d = defaults()
        return LauncherConfig(
            driver = o.optString("driver", d.driver),
            brand = o.optString("brand", d.brand),
            wallFit = o.optString("wallFit", d.wallFit),
            wallFocus = o.optString("wallFocus", d.wallFocus),
            theme = o.optString("theme", d.theme),
            wallBright = o.optInt("wallBright", d.wallBright).coerceIn(0, 200),
            city = o.optString("city", ""),
            lat = o.optDouble("lat", Double.NaN).takeUnless { it.isNaN() },
            lon = o.optDouble("lon", Double.NaN).takeUnless { it.isNaN() },
            top = if (o.has("top")) readItems(o.getJSONArray("top")) else d.top,
            side = if (o.has("side")) readItems(o.getJSONArray("side")) else d.side,
            bottom = if (o.has("bottom")) readItems(o.getJSONArray("bottom")) else d.bottom
        )
    }

    private fun readItems(a: JSONArray): MutableList<Item> {
        val out = mutableListOf<Item>()
        for (i in 0 until a.length()) {
            val j = a.getJSONObject(i)
            out.add(
                Item(
                    id = j.getString("id"),
                    label = j.optString("label", ""),
                    type = j.optString("type", "app"),
                    target = if (j.isNull("target")) null else j.optString("target").takeIf { it.isNotEmpty() },
                    visible = j.optBoolean("visible", true),
                    order = j.optInt("order", i),
                    highlight = j.optBoolean("highlight", false),
                    icon = j.optString("icon", "default")
                )
            )
        }
        return out
    }

    private fun itemToJson(i: Item): JSONObject = JSONObject()
        .put("id", i.id)
        .put("label", i.label)
        .put("type", i.type)
        .put("target", i.target ?: JSONObject.NULL)
        .put("visible", i.visible)
        .put("order", i.order)
        .put("highlight", i.highlight)
        .put("icon", i.icon)

    fun toJson(c: LauncherConfig): JSONObject = JSONObject()
        .put("driver", c.driver)
        .put("brand", c.brand)
        .put("wallFit", c.wallFit)
        .put("wallFocus", c.wallFocus)
        .put("theme", c.theme)
        .put("wallBright", c.wallBright)
        .put("city", c.city)
        .put("lat", c.lat ?: JSONObject.NULL)
        .put("lon", c.lon ?: JSONObject.NULL)
        .put("top", JSONArray(c.top.map { itemToJson(it) }))
        .put("side", JSONArray(c.side.map { itemToJson(it) }))
        .put("bottom", JSONArray(c.bottom.map { itemToJson(it) }))
}
