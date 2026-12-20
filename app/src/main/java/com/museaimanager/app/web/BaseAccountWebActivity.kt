package com.museaimanager.app.web

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.museaimanager.app.MainActivity
import com.museaimanager.app.data.MuseAccount
import com.museaimanager.app.data.TokenUsageReceiver
import com.museaimanager.app.databinding.ActivityAccountWebBinding
import com.museaimanager.app.notif.MuseNotificationHelper

/**
 * Base WebView Activity that runs in its own isolated Android process (`:acc1`..`:acc6`).
 * Must set [WebView.setDataDirectorySuffix] before any WebView instance is created in the process.
 */
abstract class BaseAccountWebActivity : AppCompatActivity() {

    protected abstract val fixedSlotIndex: Int

    private lateinit var binding: ActivityAccountWebBinding
    private var currentAccount: MuseAccount? = null
    private var allAccounts: List<MuseAccount> = emptyList()
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var isInForeground: Boolean = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileUploadCallback ?: return@registerForActivityResult
        fileUploadCallback = null
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        callback.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ensureProcessWebViewSuffix(fixedSlotIndex)
        super.onCreate(savedInstanceState)

        binding = ActivityAccountWebBinding.inflate(layoutInflater)
        setContentView(binding.root)

        extractExtras(intent)
        setupToolbar()
        setupWebView()
        setupBackNavigation()

        val startUrl = currentAccount?.startUrl ?: MuseAccount.DEFAULT_MUSE_URL
        binding.webView.loadUrl(startUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val previousUrl = currentAccount?.startUrl
        extractExtras(intent)
        setupToolbar()
        val newUrl = currentAccount?.startUrl
        if (newUrl != null && newUrl != previousUrl && binding.webView.url.isNullOrBlank()) {
            binding.webView.loadUrl(newUrl)
        }
    }

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun extractExtras(intent: Intent) {
        currentAccount = (intent.getSerializableExtra(WebSlotLauncher.EXTRA_ACCOUNT) as? MuseAccount)
            ?: MuseAccount(slotIndex = fixedSlotIndex, label = "Akun $fixedSlotIndex")
        allAccounts = (intent.getSerializableExtra(WebSlotLauncher.EXTRA_ALL_ACCOUNTS) as? ArrayList<MuseAccount>)
            ?: listOf(currentAccount!!)
    }

    private fun setupToolbar() {
        val account = currentAccount ?: return
        binding.toolbar.title = account.label
        binding.toolbar.subtitle = account.email.ifBlank { "Slot #$fixedSlotIndex • Sesi Terisolasi" }

        try {
            binding.toolbar.setBackgroundColor(Color.parseColor("#1E293B"))
        } catch (_: Exception) {
        }

        binding.toolbar.setNavigationOnClickListener {
            returnToDashboard()
        }

        binding.btnReload.setOnClickListener {
            binding.webView.reload()
        }

        binding.btnSwitchAccount.setOnClickListener {
            showQuickSwitcher()
        }

        binding.toolbar.setOnLongClickListener {
            val email = account.email
            if (email.isNotBlank()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Email", email))
                Toast.makeText(this, "Email $email disalin.", Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
        }

        binding.webView.addJavascriptInterface(MuseNotifBridge(), "MuseNotifBridge")

        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectNotificationBridge(view)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme == "http" || scheme == "https") {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    true
                }
            }
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.progressBar.progress = newProgress
                } else {
                    binding.progressBar.visibility = View.GONE
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                return try {
                    val chooserIntent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                    fileChooserLauncher.launch(chooserIntent)
                    true
                } catch (_: Exception) {
                    fileUploadCallback = null
                    false
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    returnToDashboard()
                }
            }
        })
    }

    private fun showQuickSwitcher() {
        val options = allAccounts.map { acc ->
            val marker = if (acc.slotIndex == fixedSlotIndex) " (Aktif)" else ""
            val emailHint = if (acc.email.isNotBlank()) " — ${acc.email}" else ""
            "${acc.label}$marker$emailHint"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pindah Akun Muse.ai")
            .setItems(options) { _, which ->
                val chosen = allAccounts.getOrNull(which) ?: return@setItems
                if (chosen.slotIndex != fixedSlotIndex) {
                    val intent = WebSlotLauncher.createIntent(this, chosen, allAccounts)
                    startActivity(intent)
                }
            }
            .setNeutralButton("Ke Dashboard") { _, _ ->
                returnToDashboard()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun returnToDashboard() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        isInForeground = true
    }

    override fun onPause() {
        isInForeground = false
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        binding.webView.destroy()
        super.onDestroy()
    }

    private fun injectNotificationBridge(view: WebView?) {
        val js = """
            (function() {
                if (window.__museNotifHooked) return;
                window.__museNotifHooked = true;
                var lastSnippet = '';
                var lastMutatedText = '';
                var lastTokenUsage = '';

                function cleanSnippet(text) {
                    return String(text || '').replace(/\s+/g, ' ').trim().slice(0, 110);
                }

                function detectTokenUsage() {
                    var candidates = document.querySelectorAll('aside, header, nav, [class*="usage"], [class*="token"], [class*="credit"], [class*="quota"], [class*="limit"], [class*="plan"], [class*="meter"]');
                    var pattern = /(\d[\d,\.]*\s*[kKmM]?\s*(?:\/\s*\d[\d,\.]*\s*[kKmM]?)?\s*(?:tokens?|credits?|kredit|kuota|usage))|((?:tokens?|credits?|kredit|kuota|usage)\s*:?\s*\d[\d,\.]*\s*[kKmM]?(?:\s*\/\s*\d[\d,\.]*\s*[kKmM]?)?)/i;
                    for (var i = 0; i < candidates.length; i++) {
                        var txt = String(candidates[i].innerText || candidates[i].textContent || '').replace(/\s+/g, ' ').trim();
                        if (!txt || txt.length > 160) continue;
                        var m = txt.match(pattern);
                        if (m && m[0]) {
                            var found = m[0].trim();
                            if (found !== lastTokenUsage && window.MuseNotifBridge && window.MuseNotifBridge.reportTokenUsage) {
                                lastTokenUsage = found;
                                window.MuseNotifBridge.reportTokenUsage(found);
                            }
                            return;
                        }
                    }
                }

                function isUiChrome(el) {
                    return !el || !!el.closest('nav, header, aside, footer, button, input, textarea, select, script, style, [role="navigation"]');
                }

                function findLatestReplySnippet() {
                    var selectors = [
                        '[data-message-author-role="assistant"]',
                        '[data-role="assistant"]',
                        '[class*="assistant"]',
                        '[class*="prose"]',
                        '[class*="markdown"]',
                        'article',
                        '[class*="message"]',
                        '[class*="bubble"]',
                        '[class*="chat"] p',
                        'main p',
                        'p',
                        'div[dir="auto"]',
                        'span[dir="auto"]'
                    ];
                    var pageTitle = cleanSnippet(document.title);
                    for (var i = 0; i < selectors.length; i++) {
                        var nodes = document.querySelectorAll(selectors[i]);
                        if (nodes && nodes.length > 0) {
                            for (var j = nodes.length - 1; j >= 0; j--) {
                                var node = nodes[j];
                                if (isUiChrome(node)) continue;
                                var txt = cleanSnippet(node.innerText || node.textContent);
                                if (txt.length >= 6 && txt !== pageTitle) {
                                    return txt;
                                }
                            }
                        }
                    }
                    if (lastMutatedText && lastMutatedText !== pageTitle) {
                        return lastMutatedText;
                    }
                    return '';
                }

                function notifyWithSnippet(fallbackTitle) {
                    var snippet = findLatestReplySnippet();
                    if (snippet && snippet !== lastSnippet && window.MuseNotifBridge) {
                        lastSnippet = snippet;
                        window.MuseNotifBridge.notify(fallbackTitle || 'Muse.ai', snippet);
                        return true;
                    }
                    return false;
                }

                // 1. Bridge standard Web Notification API to WhatsApp-style Android notification
                var NativeNotif = function(title, options) {
                    var body = (options && options.body) ? cleanSnippet(options.body) : '';
                    if (!body || /^\(\d+\)/.test(body)) {
                        body = findLatestReplySnippet() || body;
                    }
                    if (window.MuseNotifBridge && body) {
                        window.MuseNotifBridge.notify(String(title || 'Muse.ai'), body);
                    }
                };
                NativeNotif.permission = 'granted';
                NativeNotif.requestPermission = function(cb) {
                    if (cb) cb('granted');
                    return Promise.resolve('granted');
                };
                window.Notification = NativeNotif;

                // 2. Watch page title changes for unread/reply counters like "(1) ..."
                var lastTitle = document.title || '';
                var titleEl = document.querySelector('title');
                if (titleEl) {
                    new MutationObserver(function() {
                        var next = document.title || '';
                        if (next !== lastTitle) {
                            lastTitle = next;
                            if (/^\(\d+\)|unread|reply|balasan|complete|done/i.test(next) && window.MuseNotifBridge) {
                                setTimeout(function() {
                                    if (!notifyWithSnippet('Muse.ai')) {
                                        setTimeout(function() {
                                            if (!notifyWithSnippet('Muse.ai')) {
                                                window.MuseNotifBridge.notify('Muse.ai', 'Ada pesan baru dari Muse');
                                            }
                                        }, 1000);
                                    }
                                }, 700);
                            }
                        }
                    }).observe(titleEl, { childList: true, characterData: true, subtree: true });
                }

                // 3. Track newest mutated text node & notify when tab is in background
                setTimeout(detectTokenUsage, 1800);
                var domTimer = null;
                if (document.body) {
                    new MutationObserver(function(mutations) {
                        var pageTitle = cleanSnippet(document.title);
                        for (var m = mutations.length - 1; m >= 0; m--) {
                            var target = mutations[m].target;
                            var el = (target && target.nodeType === 1) ? target : (target ? target.parentElement : null);
                            if (!el || isUiChrome(el)) continue;
                            var txt = cleanSnippet(el.innerText || el.textContent);
                            if (txt.length >= 6 && txt !== pageTitle) {
                                lastMutatedText = txt;
                                break;
                            }
                        }
                        detectTokenUsage();
                        if (!document.hidden) return;
                        clearTimeout(domTimer);
                        domTimer = setTimeout(function() {
                            notifyWithSnippet('Muse.ai');
                        }, 1200);
                    }).observe(document.body, { childList: true, characterData: true, subtree: true });
                }
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    inner class MuseNotifBridge {
        @JavascriptInterface
        fun notify(title: String, body: String) {
            val acc = currentAccount ?: return
            MuseNotificationHelper.showReplyNotification(
                context = applicationContext,
                account = acc,
                allAccounts = allAccounts,
                title = title,
                body = body
            )
        }

        @JavascriptInterface
        fun reportTokenUsage(usage: String) {
            val cleaned = usage.trim().take(60)
            if (cleaned.isBlank()) return
            val broadcastIntent = Intent(TokenUsageReceiver.ACTION_UPDATE_TOKEN_USAGE).apply {
                setPackage(packageName)
                putExtra(TokenUsageReceiver.EXTRA_SLOT_INDEX, fixedSlotIndex)
                putExtra(TokenUsageReceiver.EXTRA_TOKEN_USAGE, cleaned)
            }
            sendBroadcast(broadcastIntent)
        }
    }

    companion object {
        @Volatile
        private var suffixConfigured = false

        private fun ensureProcessWebViewSuffix(slotIndex: Int) {
            if (!suffixConfigured) {
                WebView.setDataDirectorySuffix(WebSlotLauncher.dataDirectorySuffixForSlot(slotIndex))
                suffixConfigured = true
            }
        }
    }
}
