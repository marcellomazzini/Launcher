package com.mazzini.carlauncher

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/** Tela de ajustes dentro da central: mostra o painel (servidor local) e o endereco para o iPhone. */
class SettingsActivity : Activity() {
    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ip = ConfigServer.localIp() ?: "sem rede"
        val bar = TextView(this).apply {
            text = "Ajustes da launcher  ·  no iPhone: http://$ip:8080"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(24, 14, 24, 14)
            setBackgroundColor(0xFF111111.toInt())
        }
        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            webViewClient = WebViewClient()
            loadUrl("http://127.0.0.1:8080/")
        }
        web = view
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
    }

    override fun onBackPressed() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else super.onBackPressed()
    }
}
