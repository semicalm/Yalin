package com.semicalm.tarayicim

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.Patterns
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.net.URISyntaxException
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var content: LinearLayout
    private lateinit var urlField: EditText
    private lateinit var progress: ProgressBar
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var shieldIcon: ImageView
    private lateinit var blockedCount: TextView
    private lateinit var tabCount: TextView
    private lateinit var backButton: ImageButton
    private lateinit var forwardButton: ImageButton

    private val tabs = mutableListOf<BrowserTab>()

    /** Ekrandaki sekme. Arka plan iş parçacığından da okunduğu için volatile. */
    @Volatile
    private var current: BrowserTab? = null

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var fileChooser: ActivityResultLauncher<Intent>

    /** Bu oturumda engellenen ve henüz kaydedilmemiş istek sayısı. */
    private val sessionBlocked = AtomicLong(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        content = findViewById(R.id.content)
        urlField = findViewById(R.id.urlField)
        progress = findViewById(R.id.progress)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        webContainer = findViewById(R.id.webContainer)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        shieldIcon = findViewById(R.id.shieldIcon)
        blockedCount = findViewById(R.id.blockedCount)
        tabCount = findViewById(R.id.tabCount)
        backButton = findViewById(R.id.backButton)
        forwardButton = findViewById(R.id.forwardButton)

        // Sistem çubukları ve klavye için boşluk bırak.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            content.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            fileCallback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
            fileCallback = null
        }

        setupToolbar()
        setupBackHandling()

        val startUrl = urlFromIntent(intent)
        newTab(startUrl ?: Prefs.engine.home)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFromIntent(intent)?.let { newTab(it) }
    }

    private fun urlFromIntent(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.dataString
        Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.let { toUrl(it) }
        else -> null
    }

    // ---------------------------------------------------------------- Arayüz

    private fun setupToolbar() {
        urlField.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                toUrl(urlField.text.toString())?.let { current?.webView?.loadUrl(it) }
                hideKeyboard()
                urlField.clearFocus()
                true
            } else {
                false
            }
        }
        urlField.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) showUrl(current?.webView?.url)
        }

        findViewById<View>(R.id.reloadButton).setOnClickListener {
            val wv = current?.webView ?: return@setOnClickListener
            if (wv.progress < 100) wv.stopLoading() else wv.reload()
        }
        backButton.setOnClickListener { current?.webView?.takeIf { it.canGoBack() }?.goBack() }
        forwardButton.setOnClickListener { current?.webView?.takeIf { it.canGoForward() }?.goForward() }
        findViewById<View>(R.id.homeButton).setOnClickListener { current?.webView?.loadUrl(Prefs.engine.home) }
        findViewById<View>(R.id.tabsButton).setOnClickListener { showTabs() }
        findViewById<View>(R.id.menuButton).setOnClickListener { showMenu(it) }
        findViewById<View>(R.id.shieldButton).setOnClickListener { showShieldInfo() }

        swipeRefresh.setColorSchemeResources(R.color.brand)
        swipeRefresh.setOnRefreshListener { current?.webView?.reload() ?: run { swipeRefresh.isRefreshing = false } }
        // Sayfa en üstte değilken aşağı çekmek yenileme yapmasın.
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> (current?.webView?.scrollY ?: 0) > 0 }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = current?.webView
                when {
                    customView != null -> hideCustomView()
                    urlField.hasFocus() -> {
                        urlField.clearFocus()
                        hideKeyboard()
                    }
                    wv != null && wv.canGoBack() -> wv.goBack()
                    tabs.size > 1 -> current?.let { closeTab(it) }
                    else -> moveTaskToBack(true)
                }
            }
        })
    }

    private fun showUrl(url: String?) {
        if (!urlField.hasFocus()) urlField.setText(url ?: "")
    }

    private fun updateNav() {
        val wv = current?.webView
        backButton.isEnabled = wv?.canGoBack() == true
        backButton.alpha = if (backButton.isEnabled) 1f else 0.35f
        forwardButton.isEnabled = wv?.canGoForward() == true
        forwardButton.alpha = if (forwardButton.isEnabled) 1f else 0.35f
        tabCount.text = tabs.size.toString()
    }

    private fun blockingActive(tab: BrowserTab?): Boolean =
        Prefs.adBlockEnabled && !Prefs.isSiteAllowed(tab?.pageHost)

    private fun updateShield() {
        val tab = current
        shieldIcon.setImageResource(if (blockingActive(tab)) R.drawable.ic_shield else R.drawable.ic_shield_off)
        blockedCount.text = (tab?.blockedOnPage?.get() ?: 0).toString()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(urlField.windowToken, 0)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    /** Yazılan metni adrese çevirir; adres değilse arama yapar. */
    private fun toUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty()) return null
        if (SCHEME.containsMatchIn(t) || t.startsWith("about:")) return t
        if (!t.contains(' ') && (t.startsWith("localhost") ||
                (t.contains('.') && Patterns.WEB_URL.matcher(t).matches()))
        ) {
            return "https://$t"
        }
        return Prefs.engine.query + URLEncoder.encode(t, "UTF-8")
    }

    // ---------------------------------------------------------------- Sekmeler

    private fun newTab(url: String) {
        val wv = WebView(this)
        val tab = BrowserTab(wv)
        configureWebView(tab)
        tabs.add(tab)
        switchTo(tab)
        wv.loadUrl(url)
    }

    private fun switchTo(tab: BrowserTab) {
        current?.webView?.onPause()
        webContainer.removeAllViews()
        webContainer.addView(
            tab.webView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        current = tab
        tab.webView.onResume()
        urlField.clearFocus()
        showUrl(tab.webView.url)
        val p = tab.webView.progress
        progress.progress = p
        progress.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE
        updateShield()
        updateNav()
    }

    private fun closeTab(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        tabs.removeAt(index)
        if (tab === current) {
            webContainer.removeAllViews()
            current = null
        }
        tab.webView.stopLoading()
        tab.webView.destroy()
        when {
            tabs.isEmpty() -> newTab(Prefs.engine.home)
            current == null -> switchTo(tabs[minOf(index, tabs.size - 1)])
            else -> updateNav()
        }
    }

    private fun showTabs() {
        val labels = tabs.map { t ->
            val title = t.title.ifBlank { t.webView.url ?: getString(R.string.new_tab) }
            val host = t.pageHost ?: ""
            if (host.isNotEmpty() && host != title) "$title\n$host" else title
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tabs) + " (" + tabs.size + ")")
            .setSingleChoiceItems(labels, tabs.indexOf(current)) { d, which ->
                switchTo(tabs[which])
                d.dismiss()
            }
            .setPositiveButton(R.string.new_tab) { _, _ -> newTab(Prefs.engine.home) }
            .setNegativeButton(R.string.close_tab) { _, _ -> current?.let { closeTab(it) } }
            .show()
    }

    // ---------------------------------------------------------------- WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(tab: BrowserTab) {
        val wv = tab.webView
        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            mediaPlaybackRequiresUserGesture = true
            // Açılır pencereleri engelle; target=_blank bağlantıları aynı sekmede açılır.
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
        }
        // Üçüncü taraf çerezleri kapalı (izlemeyi azaltır).
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false)

        wv.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.isForMainFrame || !blockingActive(tab)) return null
                val host = request.url.host?.lowercase() ?: return null
                if (host == tab.pageHost) return null
                if (!AdBlocker.isHostBlocked(host)) return null

                tab.blockedOnPage.incrementAndGet()
                sessionBlocked.incrementAndGet()
                if (tab === current) runOnUiThread { if (tab === current) updateShield() }
                return AdBlocker.emptyResponse()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return when (uri.scheme?.lowercase()) {
                    "http", "https", "about", "data", "javascript", "blob", null -> false
                    "intent" -> {
                        openIntentUri(view, uri.toString())
                        true
                    }
                    else -> {
                        openExternal(Intent(Intent.ACTION_VIEW, uri))
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                tab.pageHost = url?.let { Uri.parse(it).host?.lowercase() }
                tab.blockedOnPage.set(0)
                if (tab === current) {
                    showUrl(url)
                    progress.visibility = View.VISIBLE
                    updateShield()
                    updateNav()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (blockingActive(tab)) view.evaluateJavascript(AdBlocker.COSMETIC_JS, null)
                if (tab === current) {
                    swipeRefresh.isRefreshing = false
                    progress.visibility = View.INVISIBLE
                    updateNav()
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                url?.let { tab.pageHost = Uri.parse(it).host?.lowercase() }
                if (tab === current) {
                    showUrl(url)
                    updateNav()
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (tab !== current) return
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
                if (newProgress >= 100) swipeRefresh.isRefreshing = false
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                tab.title = title ?: ""
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                showCustomView(view, callback)
            }

            override fun onHideCustomView() {
                hideCustomView()
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    fileChooser.launch(fileChooserParams.createIntent())
                    true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null
                    false
                }
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun openIntentUri(view: WebView, uri: String) {
        try {
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                component = null
                selector = null
            }
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                val fallback = intent.getStringExtra("browser_fallback_url")
                if (fallback != null && URLUtil.isNetworkUrl(fallback)) view.loadUrl(fallback)
                else toast(getString(R.string.no_app_for_link))
            }
        } catch (e: URISyntaxException) {
            toast(getString(R.string.no_app_for_link))
        }
    }

    private fun openExternal(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(getString(R.string.no_app_for_link))
        }
    }

    private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        if (!URLUtil.isNetworkUrl(url)) {
            toast(getString(R.string.no_app_for_link))
            return
        }
        val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
        try {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                userAgent?.let { addRequestHeader("User-Agent", it) }
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                } else {
                    setDestinationInExternalFilesDir(this@MainActivity, Environment.DIRECTORY_DOWNLOADS, name)
                }
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            toast(getString(R.string.download_started, name))
        } catch (e: Exception) {
            toast(e.message ?: e.toString())
        }
    }

    // ---------------------------------------------------------------- Tam ekran

    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        customView = view
        customViewCallback = callback
        fullscreenContainer.addView(view, FrameLayout.LayoutParams(-1, -1))
        fullscreenContainer.visibility = View.VISIBLE
        content.visibility = View.GONE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun hideCustomView() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        content.visibility = View.VISIBLE
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    // ---------------------------------------------------------------- Menü

    private fun showMenu(anchor: View) {
        val tab = current ?: return
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.main_menu, popup.menu)
        val m = popup.menu
        m.findItem(R.id.action_adblock).isChecked = Prefs.adBlockEnabled
        m.findItem(R.id.action_site).apply {
            isChecked = !Prefs.isSiteAllowed(tab.pageHost)
            isEnabled = Prefs.adBlockEnabled && tab.pageHost != null
        }
        m.findItem(R.id.action_desktop).isChecked = tab.desktopMode

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new_tab -> newTab(Prefs.engine.home)
                R.id.action_share -> sharePage(tab)
                R.id.action_adblock -> {
                    Prefs.adBlockEnabled = !Prefs.adBlockEnabled
                    updateShield()
                    tab.webView.reload()
                }
                R.id.action_site -> toggleSite(tab)
                R.id.action_desktop -> toggleDesktop(tab)
                R.id.action_engine -> chooseEngine()
                R.id.action_update -> updateFilters()
                R.id.action_clear -> confirmClearData()
                R.id.action_about -> showAbout()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.show()
    }

    private fun showShieldInfo() {
        val tab = current ?: return
        val host = tab.pageHost
        val active = blockingActive(tab)
        val msg = buildString {
            append("Bu sayfada engellenen istek: ").append(tab.blockedOnPage.get())
            append("\nYüklü kural sayısı: ").append(AdBlocker.ruleCount)
            if (!Prefs.adBlockEnabled) append("\n\nReklam engelleme kapalı.")
            else if (!active) append("\n\nBu sitede engelleme kapalı.")
        }
        val b = AlertDialog.Builder(this)
            .setTitle(host ?: getString(R.string.app_name))
            .setMessage(msg)
            .setPositiveButton(R.string.ok, null)
        if (Prefs.adBlockEnabled && host != null) {
            b.setNeutralButton(if (active) "Bu sitede kapat" else "Bu sitede aç") { _, _ -> toggleSite(tab) }
        }
        b.show()
    }

    private fun toggleSite(tab: BrowserTab) {
        val host = tab.pageHost ?: return
        val nowAllowed = !Prefs.isSiteAllowed(host)
        Prefs.setSiteAllowed(host, nowAllowed)
        toast(getString(if (nowAllowed) R.string.site_allowed else R.string.site_blocked, host.removePrefix("www.")))
        updateShield()
        tab.webView.reload()
    }

    private fun toggleDesktop(tab: BrowserTab) {
        tab.desktopMode = !tab.desktopMode
        val s = tab.webView.settings
        if (tab.desktopMode) {
            val ua = WebSettings.getDefaultUserAgent(this)
                .replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)")
                .replace(" Mobile", "")
            s.userAgentString = ua
        } else {
            s.userAgentString = null
        }
        tab.webView.reload()
    }

    private fun sharePage(tab: BrowserTab) {
        val url = tab.webView.url ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, tab.title)
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun chooseEngine() {
        val engines = Prefs.Engine.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.search_engine)
            .setSingleChoiceItems(engines.map { it.label }.toTypedArray(), engines.indexOf(Prefs.engine)) { d, which ->
                Prefs.engine = engines[which]
                d.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun updateFilters() {
        val input = EditText(this).apply {
            setText(Prefs.filterUrl)
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.update_filters)
            .setMessage("hosts, AdBlock (||alanadi^) ya da düz alan adı listesi adresi:")
            .setView(box)
            .setPositiveButton("Güncelle") { _, _ ->
                val url = input.text.toString().trim().ifEmpty { Prefs.DEFAULT_FILTER_URL }
                Prefs.filterUrl = url
                toast(getString(R.string.filters_updating))
                val ctx = applicationContext
                thread(name = "adblock-update") {
                    val result = runCatching { AdBlocker.update(ctx, url) }
                    runOnUiThread {
                        result.onSuccess { toast(getString(R.string.filters_updated, it)) }
                            .onFailure { toast(getString(R.string.filters_failed, it.message ?: it.toString())) }
                    }
                }
            }
            .setNeutralButton("Varsayılan") { _, _ -> Prefs.filterUrl = Prefs.DEFAULT_FILTER_URL }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClearData() {
        AlertDialog.Builder(this)
            .setTitle(R.string.clear_data)
            .setMessage(R.string.clear_data_confirm)
            .setPositiveButton(R.string.clear) { _, _ ->
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                tabs.forEach {
                    it.webView.clearCache(true)
                    it.webView.clearHistory()
                    it.webView.clearFormData()
                }
                updateNav()
                toast(getString(R.string.data_cleared))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAbout() {
        val total = Prefs.totalBlocked + sessionBlocked.get()
        AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(
                getString(R.string.about_text, AdBlocker.ruleCount, current?.blockedOnPage?.get() ?: 0, total)
            )
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    // ---------------------------------------------------------------- Yaşam döngüsü

    override fun onResume() {
        super.onResume()
        current?.webView?.onResume()
    }

    override fun onPause() {
        current?.webView?.onPause()
        CookieManager.getInstance().flush()
        val n = sessionBlocked.getAndSet(0)
        if (n > 0) Prefs.totalBlocked += n
        super.onPause()
    }

    override fun onDestroy() {
        tabs.forEach { it.webView.destroy() }
        tabs.clear()
        current = null
        super.onDestroy()
    }

    companion object {
        private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    }
}
