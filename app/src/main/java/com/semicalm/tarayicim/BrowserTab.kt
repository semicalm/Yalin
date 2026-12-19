package com.semicalm.tarayicim

import android.webkit.WebView
import java.util.concurrent.atomic.AtomicInteger

/** Tek bir sekme. */
class BrowserTab(val webView: WebView) {
    /** Sayfanın alan adı. shouldInterceptRequest arka planda çalıştığından volatile tutulur. */
    @Volatile
    var pageHost: String? = null

    val blockedOnPage = AtomicInteger(0)
    var title: String = ""
    var desktopMode = false
}
