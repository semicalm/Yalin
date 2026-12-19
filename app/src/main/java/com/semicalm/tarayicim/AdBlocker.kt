package com.semicalm.tarayicim

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Alan adı tabanlı reklam/izleyici engelleyici.
 *
 * Desteklenen liste biçimleri:
 *  - hosts:  "0.0.0.0 reklam.ornek.com" / "127.0.0.1 reklam.ornek.com"
 *  - AdBlock alan adı kuralı: "||reklam.ornek.com^"
 *  - düz alan adı listesi: "reklam.ornek.com"
 * Bir alan adı engelliyse tüm alt alan adları da engellenir.
 */
object AdBlocker {

    @Volatile
    private var blocked: HashSet<String> = HashSet()

    @Volatile
    var ready = false
        private set

    val ruleCount: Int get() = blocked.size

    private const val ASSET_LIST = "hosts.txt"
    private const val UPDATED_LIST = "hosts_guncel.txt"

    private val IGNORED = setOf(
        "localhost", "localhost.localdomain", "local", "broadcasthost",
        "ip6-localhost", "ip6-loopback", "0.0.0.0", "127.0.0.1",
    )
    private val DOMAIN = Regex("^[a-z0-9_-]+(\\.[a-z0-9_-]+)+$")

    fun init(context: Context) {
        val app = context.applicationContext
        thread(name = "adblock-load", priority = Thread.NORM_PRIORITY - 1) { reload(app) }
    }

    /** Listeyi yeniden yükler. Güncellenmiş liste varsa onu, yoksa gömülü listeyi kullanır. */
    fun reload(context: Context) {
        val set = HashSet<String>(120_000)
        val updated = File(context.filesDir, UPDATED_LIST)
        try {
            if (updated.isFile && updated.length() > 0) {
                updated.bufferedReader().use { parseInto(it, set) }
            } else {
                context.assets.open(ASSET_LIST).bufferedReader().use { parseInto(it, set) }
            }
        } catch (e: Exception) {
            // Güncel liste bozuksa gömülü listeye dön.
            set.clear()
            runCatching {
                context.assets.open(ASSET_LIST).bufferedReader().use { parseInto(it, set) }
            }
        }
        blocked = set
        ready = true
    }

    /** Filtre listesini internetten indirir. Kural sayısını döndürür. */
    fun update(context: Context, url: String): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val tmp = File(context.filesDir, "$UPDATED_LIST.tmp")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            // Önce ayrıştırarak doğrula; boş/hatalı listeyi kaydetme.
            val set = HashSet<String>(120_000)
            tmp.bufferedReader().use { parseInto(it, set) }
            if (set.size < 100) {
                tmp.delete()
                error("Liste boş veya geçersiz")
            }
            tmp.renameTo(File(context.filesDir, UPDATED_LIST))
            blocked = set
            ready = true
            return set.size
        } finally {
            conn.disconnect()
        }
    }

    private fun parseInto(reader: BufferedReader, out: MutableSet<String>) {
        reader.lineSequence().forEach { raw ->
            parseLine(raw)?.let { out.add(it) }
        }
    }

    internal fun parseLine(raw: String): String? {
        var line = raw.trim()
        if (line.isEmpty() || line[0] == '#' || line[0] == '!' || line[0] == '[') return null
        val hash = line.indexOf('#')
        if (hash > 0) line = line.substring(0, hash).trim()

        val domain: String = when {
            line.startsWith("||") -> {
                val end = line.indexOf('^')
                if (end < 0) return null
                val rest = line.substring(end + 1)
                // Yalnızca seçeneksiz ya da sadece $third-party seçenekli kurallar
                if (rest.isNotEmpty() && rest != "\$third-party" && rest != "|") return null
                line.substring(2, end)
            }
            line.contains(' ') || line.contains('\t') -> {
                val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
                if (parts.size < 2) return null
                parts[1]
            }
            else -> line
        }.lowercase()

        if (domain in IGNORED || !DOMAIN.matches(domain)) return null
        return domain
    }

    /** Bu adres engelli mi? */
    fun isBlocked(url: Uri): Boolean {
        val host = url.host?.lowercase() ?: return false
        return isHostBlocked(host)
    }

    fun isHostBlocked(host: String): Boolean {
        val set = blocked
        var h = host
        while (true) {
            if (h in set) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /**
     * Ağ engellemesinden kaçan reklam kutularını gizlemek için sayfaya eklenen CSS.
     * Yanlış pozitif riski düşük, yaygın seçiciler kullanılır.
     */
    const val COSMETIC_JS = """
(function(){
  if (document.getElementById('__tarayicim_css')) return;
  var css = [
    'ins.adsbygoogle', '.adsbygoogle', '[id^="google_ads_"]', '[id^="div-gpt-ad"]',
    'iframe[src*="doubleclick.net"]', 'iframe[src*="googlesyndication.com"]',
    'iframe[id^="google_ads_iframe"]', '.ad-banner', '.ad-container', '.ad-slot',
    '.advertisement', '.adsbox', '.taboola', '[id^="taboola-"]', '.OUTBRAIN',
    '[data-ad-slot]', '[data-google-query-id]', 'amp-ad', 'amp-embed[type="taboola"]'
  ].join(',') + '{display:none !important;}';
  var s = document.createElement('style');
  s.id = '__tarayicim_css';
  s.textContent = css;
  (document.head || document.documentElement).appendChild(s);
})();
"""
}
