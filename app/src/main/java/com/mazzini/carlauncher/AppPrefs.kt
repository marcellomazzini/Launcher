package com.mazzini.carlauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer

/**
 * Tela Todos os Apps: nome, icone, ocultar, grupo (01, 02, 03) e ordem de cada app.
 * O padrao vem das listas abaixo (nomes originais dos apps da central).
 * O que o usuario muda fica em files/apps_prefs.json; icones enviados em files/app_icons/.
 */
object AppPrefs {
    private const val FILE = "apps_prefs.json"
    const val WALLPAPER = "apps_wallpaper.jpg"

    /** Nome original (sem acento, minusculo) -> nome novo e grupo. A ordem da lista e a ordem no grupo. */
    private class Fixed(val names: List<String>, val rename: String?, val group: Int)

    private val FIXED = listOf(
        // Primeira pagina de Apps, nesta ordem (ver PINNED)
        Fixed(listOf("carlink"), "CarPlay", 1),
        Fixed(listOf("arquivos", "materialfiles"), "Arquivos", 1),
        Fixed(listOf("localsend"), null, 1),
        Fixed(listOf("organicmaps"), "Mapa", 1),
        Fixed(listOf("bansifybrowser"), "Navegador Internet", 1),
        Fixed(listOf("bluetooth"), null, 2),
        Fixed(listOf("eq"), "Equalizador", 2),
        Fixed(listOf("radio"), null, 2),
        Fixed(listOf("playstore"), "Apps Store", 2),
        Fixed(listOf("home"), "Launcher de Fábrica", 3),
        Fixed(listOf("informacoesdoveiculo"), "Informações do Veículo", 3),
        Fixed(listOf("ajustes"), "Ajustes de Fábrica", 3),
        Fixed(listOf("configurar"), "Configurações do Android", 3),
        Fixed(listOf("carsettings"), "Logotipo", 3),
        Fixed(listOf("cfrontal"), "Câmera", 3),
        Fixed(listOf("fan"), "Ventoinha", 3),
        Fixed(listOf("swc"), "Comandos do Volante", 3)
    )

    /** Apps que ficam no comeco da primeira pagina, nesta ordem. */
    private val PINNED = listOf("carlink", "arquivos", "localsend", "organicmaps", "bansifybrowser")

    /** Ocultos por padrao (nao desativados). */
    private val HIDDEN = setOf("musica", "musicabt", "video", "contatos", "galeria", "cplink", "androidauto", "ir")

    /** Lista de desinstalacao: saem da tela por padrao. */
    private val REMOVE = setOf("adobeacrobat", "youtube", "chrome", "gravadordesom", "manual", "maps", "googlemaps")

    /** Icones CarPlay (folhas de icones): nome normalizado do app -> drawable. Sem icone proprio, usa o do app. */
    private val SHEET_ICON: Map<String, String> = listOf(
        "adobeacrobat", "ajustes", "bansifybrowser", "carlauncher", "androidauto", "arquivos", "autostarts", "bluetooth", "cfrontal",
        "carsettings", "carlink", "chrome", "configurar", "contatos", "cplink", "eq", "fakestandby", "fan",
        "galeria", "gravadordesom", "home", "informacoesdoveiculo", "ir", "localsend", "manual", "maps",
        "musica", "musicabt", "organicmaps", "playstore", "radio", "simpleradio", "stradaos", "swc",
        "termux", "tivimate", "video", "youtube", "aptoidetv"
    ).associateWith { "ic_cp_$it" } + mapOf("materialfiles" to "ic_cp_arquivos")

    /** Ajuste salvo pelo usuario para um app (so os campos alterados ficam no arquivo). */
    class Ovr(
        var label: String? = null,
        var hidden: Boolean? = null,
        var group: Int? = null,
        var order: Int? = null,
        var icon: String? = null
    )

    /** Um app da tela, ja com o estado final. icon: null (padrao), "custom" (enviado) ou nome da biblioteca (ic_...). */
    class Entry(
        val info: ResolveInfo,
        val key: String,
        val baseLabel: String,
        var label: String,
        var hidden: Boolean,
        var group: Int,
        var order: Long,
        var icon: String?
    )

    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").lowercase().filter { it.isLetterOrDigit() }

    fun keyOf(r: ResolveInfo) = "${r.activityInfo.packageName}/${r.activityInfo.name}"

    /** Nome seguro para arquivo e URL (sem barras, pontos ou espacos). */
    fun safeName(key: String): String = key.replace(Regex("[^A-Za-z0-9]"), "_")

    fun installTime(ctx: Context, pkg: String): Long = try {
        ctx.packageManager.getPackageInfo(pkg, 0).firstInstallTime
    } catch (e: Exception) {
        0L
    }

    /** App instalado pelo usuario (Play Store, pendrive, download, LocalSend...), e nao app de fabrica. */
    fun userInstalled(info: ResolveInfo): Boolean {
        val app = info.activityInfo.applicationInfo
        return app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
    }

    fun loadOvr(ctx: Context): MutableMap<String, Ovr> {
        val out = mutableMapOf<String, Ovr>()
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return out
        try {
            val o = JSONObject(f.readText())
            o.keys().forEach { k ->
                val j = o.getJSONObject(k)
                out[k] = Ovr(
                    label = j.optString("label", "").takeIf { it.isNotEmpty() },
                    hidden = if (j.has("hidden")) j.getBoolean("hidden") else null,
                    group = if (j.has("group")) j.getInt("group") else null,
                    order = if (j.has("order")) j.getInt("order") else null,
                    icon = j.optString("icon", "").takeIf { it.isNotEmpty() }
                )
            }
        } catch (e: Exception) {
            // Arquivo invalido: volta ao padrao
        }
        return out
    }

    /** Monta a lista de todos os apps com nome, grupo, ocultar e icone ja resolvidos. */
    fun entries(ctx: Context, apps: List<ResolveInfo>): MutableList<Entry> {
        val pm = ctx.packageManager
        val ovr = loadOvr(ctx)
        val sorted = apps.map { it to it.loadLabel(pm).toString() }.sortedBy { norm(it.second) }
        val used = HashSet<Int>()
        class Base(
            val info: ResolveInfo, val key: String, val label: String, val idx: Int, val fi: Int,
            val fixed: Fixed?, val defHidden: Boolean, val side: Boolean, val install: Long
        )
        val bases = sorted.mapIndexed { idx, (info, label) ->
            val n = norm(label)
            val fi = FIXED.indexOfFirst { n in it.names }
            // Se o mesmo app aparecer duas vezes (ex.: EQ), so a primeira ocorrencia fica visivel
            val dup = fi >= 0 && !used.add(fi)
            val fixed = if (fi >= 0 && !dup) FIXED[fi] else null
            val defHidden = dup || n in HIDDEN || n in REMOVE
            Base(
                info, keyOf(info), label, idx, fi, fixed, defHidden,
                side = !defHidden && userInstalled(info),
                install = installTime(ctx, info.activityInfo.packageName)
            )
        }
        return bases.map { b ->
            val o = ovr[b.key]
            val baseLabel = b.fixed?.rename ?: b.label
            // Apps instalados pelo usuario ficam sempre no grupo 01; depois vem os outros
            val defGroup = when {
                b.side -> 1
                b.fixed != null -> b.fixed.group
                else -> 3
            }
            val pin = b.fixed?.let { f -> PINNED.indexOfFirst { it in f.names } }?.takeIf { it >= 0 }
            val defOrder: Long = when {
                pin != null -> -9_000_000_000_000L + pin   // primeira pagina, na ordem de PINNED
                b.side -> -b.install   // mais recente primeiro
                b.fixed != null -> b.fi.toLong()
                else -> 1000L + b.idx
            }
            Entry(
                info = b.info,
                key = b.key,
                baseLabel = baseLabel,
                label = o?.label ?: baseLabel,
                hidden = o?.hidden ?: b.defHidden,
                // Os apps de PINNED ficam sempre na ordem padrao (primeira pagina), mesmo com ordem salva antes
                group = if (pin != null) 1 else (o?.group ?: defGroup),
                order = if (pin != null) defOrder else (o?.order?.toLong() ?: defOrder),
                icon = o?.icon ?: SHEET_ICON[norm(b.label)]
            )
        }.sortedWith(compareBy({ it.group }, { it.order })).toMutableList()
    }

    /** Deixa a ordem de cada grupo em 0, 1, 2... (sem empates). */
    fun renumber(list: MutableList<Entry>) {
        list.groupBy { it.group }.values.forEach { items ->
            items.sortedBy { it.order }.forEachIndexed { i, e -> e.order = i.toLong() }
        }
        list.sortWith(compareBy({ it.group }, { it.order }))
    }

    /** Salva o estado de todos os apps da lista. */
    fun saveAll(ctx: Context, list: List<Entry>) {
        val o = JSONObject()
        list.forEach { e ->
            val j = JSONObject()
            if (e.label != e.baseLabel) j.put("label", e.label)
            j.put("hidden", e.hidden)
            j.put("group", e.group)
            j.put("order", e.order.toInt())
            e.icon?.let { j.put("icon", it) }
            o.put(e.key, j)
        }
        File(ctx.filesDir, FILE).writeText(o.toString(2))
    }

    /** Lista em JSON para o painel do celular. */
    fun toJson(list: List<Entry>): JSONArray {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("key", e.key)
                    .put("safe", safeName(e.key))
                    .put("base", e.baseLabel)
                    .put("label", e.label)
                    .put("hidden", e.hidden)
                    .put("group", e.group)
                    .put("order", e.order.toInt())
                    .put("icon", e.icon ?: JSONObject.NULL)
            )
        }
        return arr
    }

    /** Aplica a lista vinda do painel do celular (nomes, ocultar, grupo, ordem e icone). */
    fun applyJson(ctx: Context, apps: List<ResolveInfo>, arr: JSONArray) {
        val cur = entries(ctx, apps)
        val byKey = cur.associateBy { it.key }
        for (i in 0 until arr.length()) {
            val j = arr.getJSONObject(i)
            val e = byKey[j.optString("key")] ?: continue
            e.label = j.optString("label", e.baseLabel).trim().ifEmpty { e.baseLabel }
            e.hidden = j.optBoolean("hidden", e.hidden)
            e.group = j.optInt("group", e.group).coerceIn(1, 3)
            e.order = j.optLong("order", e.order)
            if (j.has("icon")) e.icon = if (j.isNull("icon")) null else j.optString("icon").takeIf { it.isNotEmpty() }
        }
        renumber(cur)
        saveAll(ctx, cur)
    }

    /** Muda so o icone de um app. */
    fun setIcon(ctx: Context, apps: List<ResolveInfo>, key: String, icon: String?) {
        val cur = entries(ctx, apps)
        cur.find { it.key == key }?.icon = icon
        renumber(cur)
        saveAll(ctx, cur)
    }

    fun customIconFile(ctx: Context, name: String): File = File(ctx.filesDir, "app_icons/$name.png")

    /** Salva a imagem enviada como icone do app (quadrada, 256 px, PNG). */
    fun saveCustomIcon(ctx: Context, key: String, bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
        val src = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return false
        val side = minOf(src.width, src.height)
        val crop = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(crop, 256, 256, true)
        val f = customIconFile(ctx, safeName(key))
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return true
    }

    fun deleteCustomIcon(ctx: Context, key: String) {
        customIconFile(ctx, safeName(key)).delete()
    }

    /** Icone do app na tela: enviado, da biblioteca ou o icone do proprio app. */
    fun iconDrawable(ctx: Context, e: Entry): Drawable? {
        val icon = e.icon
        if (icon == "custom") {
            val f = customIconFile(ctx, safeName(e.key))
            if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { return BitmapDrawable(ctx.resources, it) }
        } else if (!icon.isNullOrEmpty()) {
            val id = ctx.resources.getIdentifier(icon, "drawable", ctx.packageName)
            if (id != 0) return ctx.getDrawable(id)
        }
        return e.info.loadIcon(ctx.packageManager)
    }

    /** Abre a tela de desinstalacao do sistema para o pacote. */
    fun uninstall(ctx: Context, pkg: String) {
        ctx.startActivity(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
