package com.example.myassistant.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent

/**
 * Hands a query off to Google in a Custom Tab (T-042). AI Mode uses the `udm=50` URL parameter
 * (verified 2026-11-28 — the same flag Google's own "Try it now" link uses); plain search omits it.
 * CustomTabsIntent falls back to a regular browser when no Custom Tabs provider is installed.
 */
object GoogleHandoff {

    fun openInGoogle(context: Context, query: String, aiMode: Boolean = false) {
        val base = "https://www.google.com/search?q=${Uri.encode(query)}"
        val url = if (aiMode) "$base&udm=50" else base
        val tab = CustomTabsIntent.Builder().build()
        // Voice and typed skills launch from AppContainer's application context.
        tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(context, Uri.parse(url))
    }
}
