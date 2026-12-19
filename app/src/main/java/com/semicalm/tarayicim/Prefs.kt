package com.semicalm.tarayicim

import android.content.Context
import android.content.SharedPreferences

/** Uygulama ayarları. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("ayarlar", Context.MODE_PRIVATE)
    }

    enum class Engine(val label: String, val home: String, val query: String) {
        DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/", "https://duckduckgo.com/?q="),
        GOOGLE("Google", "https://www.google.com/", "https://www.google.com/search?q="),
        BING("Bing", "https://www.bing.com/", "https://www.bing.com/search?q="),
        YANDEX("Yandex", "https://yandex.com.tr/", "https://yandex.com.tr/search/?text="),
        STARTPAGE("Startpage", "https://www.startpage.com/", "https://www.startpage.com/do/search?q="),
    }

    var adBlockEnabled: Boolean
        get() = sp.getBoolean("adblock", true)
        set(v) = sp.edit().putBoolean("adblock", v).apply()

    var engine: Engine
        get() = runCatching { Engine.valueOf(sp.getString("engine", null) ?: "") }
            .getOrDefault(Engine.DUCKDUCKGO)
        set(v) = sp.edit().putString("engine", v.name).apply()

    var filterUrl: String
        get() = sp.getString("filter_url", null) ?: DEFAULT_FILTER_URL
        set(v) = sp.edit().putString("filter_url", v).apply()

    var totalBlocked: Long
        get() = sp.getLong("total_blocked", 0L)
        set(v) = sp.edit().putLong("total_blocked", v).apply()

    /** Engellemenin kapatıldığı siteler (alan adı). */
    private var allowedSites: Set<String>
        get() = sp.getStringSet("allowed_sites", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("allowed_sites", v).apply()

    @Volatile
    private var allowedCache: Set<String>? = null

    fun isSiteAllowed(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        val set = allowedCache ?: allowedSites.also { allowedCache = it }
        var h: String = host
        while (true) {
            if (h in set) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }

    fun setSiteAllowed(host: String, allowed: Boolean) {
        val s = allowedSites.toMutableSet()
        if (allowed) {
            s.add(host.removePrefix("www."))
        } else {
            // Kendisini ve tüm üst alan adlarını listeden çıkar.
            var h: String = host
            while (true) {
                s.remove(h)
                val dot = h.indexOf('.')
                if (dot < 0) break
                h = h.substring(dot + 1)
            }
        }
        allowedSites = s
        allowedCache = s
    }

    const val DEFAULT_FILTER_URL =
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
}
