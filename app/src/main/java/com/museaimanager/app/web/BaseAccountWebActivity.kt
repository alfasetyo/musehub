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
    private var shouldAutoSyncUsage: Boolean = false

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
        val forceSync = intent.getBooleanExtra(WebSlotLauncher.EXTRA_FORCE_TOKEN_SYNC, false)
        if (forceSync) {
            binding.webView.reload()
        } else if (newUrl != null && newUrl != previousUrl && binding.webView.url.isNullOrBlank()) {
            binding.webView.loadUrl(newUrl)
        }
    }

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun extractExtras(intent: Intent) {
        currentAccount = (intent.getSerializableExtra(WebSlotLauncher.EXTRA_ACCOUNT) as? MuseAccount)
            ?: MuseAccount(slotIndex = fixedSlotIndex, label = "Akun $fixedSlotIndex")
        allAccounts = (intent.getSerializableExtra(WebSlotLauncher.EXTRA_ALL_ACCOUNTS) as? ArrayList<MuseAccount>)
            ?: listOf(currentAccount!!)
        val forceSync = intent.getBooleanExtra(WebSlotLauncher.EXTRA_FORCE_TOKEN_SYNC, false)
        shouldAutoSyncUsage = forceSync || (currentAccount?.weeklyRemainingPercent ?: -1) < 0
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
        // Mark current latest message as seen so it never re-notifies later
        binding.webView.evaluateJavascript(
            "if (window.__museMarkSeen) window.__museMarkSeen();",
            null
        )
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
        val autoSyncFlag = if (shouldAutoSyncUsage) "true" else "false"
        shouldAutoSyncUsage = false
        val js = """
            (function() {
                if (window.__museNotifHooked) return;
                window.__museNotifHooked = true;
                var LAST_NOTIF_KEY = '__muse_last_notif_v2';
                var lastMutatedText = '';
                var lastUsageSig = '';

                function getLastNotified() {
                    try { return localStorage.getItem(LAST_NOTIF_KEY) || ''; } catch (e) { return ''; }
                }
                function setLastNotified(val) {
                    try { if (val) localStorage.setItem(LAST_NOTIF_KEY, val); } catch (e) {}
                }

                function cleanSnippet(text) {
                    return String(text || '').replace(/\s+/g, ' ').trim().slice(0, 110);
                }

                function parseMuseUsageFromBody() {
                    var fullText = String((document.body && document.body.innerText) || '').replace(/\s+/g, ' ');
                    if (!fullText) return null;
                    var weeklyRem = -1;
                    var weeklyReset = '';
                    var extraRemPct = -1;
                    var extraTokenText = '';

                    var freeMatch = fullText.match(/(?:Paket gratis|Free plan).*?(\d{1,3})\s*%\s*(?:digunakan|used)/i);
                    if (freeMatch) {
                        var usedPct = Math.max(0, Math.min(100, parseInt(freeMatch[1], 10)));
                        weeklyRem = 100 - usedPct;
                    }
                    var resetMatch = fullText.match(/(?:diatur ulang pada|resets? on)\s+([0-9]{1,2}\s+[A-Za-z]+)/i);
                    if (resetMatch) {
                        weeklyReset = resetMatch[1].trim();
                    }
                    var extraMatch = fullText.match(/(?:Token tambahan|Extra tokens).*?(\d{1,3})\s*%\s*(?:digunakan|used)\s*\(([^)]+)\)/i);
                    if (extraMatch) {
                        var extraUsedPct = Math.max(0, Math.min(100, parseInt(extraMatch[1], 10)));
                        extraRemPct = 100 - extraUsedPct;
                        extraTokenText = extraMatch[2].trim();
                    } else {
                        var extraSimple = fullText.match(/(?:sisa|remaining)\s+([0-9.,]+\s*[kKmMbB]?\s*tokens?)/i);
                        if (extraSimple) {
                            extraTokenText = 'sisa ' + extraSimple[1].trim();
                        }
                    }

                    if (weeklyRem >= 0 || extraTokenText) {
                        return {
                            weeklyRem: weeklyRem,
                            weeklyReset: weeklyReset,
                            extraRemPct: extraRemPct,
                            extraTokenText: extraTokenText
                        };
                    }
                    return null;
                }

                function sendUsageIfFound() {
                    var parsed = parseMuseUsageFromBody();
                    if (!parsed) return false;
                    var sig = parsed.weeklyRem + '|' + parsed.weeklyReset + '|' + parsed.extraRemPct + '|' + parsed.extraTokenText;
                    if (sig !== lastUsageSig && window.MuseNotifBridge && window.MuseNotifBridge.reportUsageDetail) {
                        lastUsageSig = sig;
                        window.MuseNotifBridge.reportUsageDetail(
                            parsed.extraTokenText,
                            parsed.weeklyRem,
                            parsed.weeklyReset,
                            parsed.extraRemPct
                        );
                    }
                    return true;
                }

                function clickByText(regex) {
                    var els = document.querySelectorAll('button, a, [role="button"], [role="menuitem"], div, span');
                    for (var i = 0; i < els.length; i++) {
                        var t = String(els[i].innerText || els[i].textContent || '').replace(/\s+/g, ' ').trim();
                        if (t && t.length <= 32 && regex.test(t)) {
                            els[i].click();
                            return true;
                        }
                    }
                    return false;
                }

                function runAutoSyncUsage() {
                    if (sendUsageIfFound()) return;
                    // Try opening top-left menu (≡) -> Pengaturan/Settings -> Umum/General, read, then close
                    var menuBtn = document.querySelector('button[aria-label*="menu" i], button[aria-label*="Menu" i], header button, nav button');
                    if (!menuBtn) {
                        var allBtns = document.querySelectorAll('button');
                        for (var i = 0; i < allBtns.length; i++) {
                            var rect = allBtns[i].getBoundingClientRect();
                            if (rect.top < 120 && rect.left < 100 && rect.width > 0) {
                                menuBtn = allBtns[i];
                                break;
                            }
                        }
                    }
                    if (!menuBtn) return;
                    menuBtn.click();
                    setTimeout(function() {
                        clickByText(/^(Pengaturan|Settings)$/i);
                        setTimeout(function() {
                            clickByText(/^(Umum|General)$/i);
                            setTimeout(function() {
                                sendUsageIfFound();
                                // Close settings sheet back to chat
                                var backBtns = document.querySelectorAll('button[aria-label*="close" i], button[aria-label*="tutup" i], button[aria-label*="back" i], button[aria-label*="kembali" i]');
                                if (backBtns.length > 0) {
                                    backBtns[0].click();
                                    setTimeout(function() {
                                        var b2 = document.querySelectorAll('button[aria-label*="close" i], button[aria-label*="tutup" i]');
                                        if (b2.length > 0) b2[0].click();
                                    }, 250);
                                } else {
                                    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', keyCode: 27, bubbles: true }));
                                }
                            }, 700);
                        }, 550);
                    }, 550);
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
                        'p',
                        'div[dir="auto"]'
                    ];
                    var pageTitle = cleanSnippet(document.title);
                    for (var i = 0; i < selectors.length; i++) {
                        var nodes = document.querySelectorAll(selectors[i]);
                        if (nodes && nodes.length > 0) {
                            for (var j = nodes.length - 1; j >= 0; j--) {
                                var node = nodes[j];
                                if (isUiChrome(node)) continue;
                                var txt = cleanSnippet(node.innerText || node.textContent);
                                if (txt.length >= 10 && txt !== pageTitle) {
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

                window.__museMarkSeen = function() {
                    var cur = findLatestReplySnippet();
                    if (cur) setLastNotified(cur);
                };

                function notifyIfNewSnippet(fallbackTitle, explicitBody) {
                    var snippet = cleanSnippet(explicitBody || findLatestReplySnippet());
                    if (!snippet) return false;
                    var prev = getLastNotified();
                    if (snippet === prev) return false;
                    setLastNotified(snippet);
                    if (window.MuseNotifBridge) {
                        window.MuseNotifBridge.notify(fallbackTitle || 'Muse', snippet);
                    }
                    return true;
                }

                // Mark initial content as seen so opening an old chat never re-notifies
                setTimeout(window.__museMarkSeen, 1000);
                if ($autoSyncFlag) {
                    setTimeout(runAutoSyncUsage, 1800);
                }

                // 1. Bridge Web Notification API
                var NativeNotif = function(title, options) {
                    var body = (options && options.body) ? cleanSnippet(options.body) : '';
                    if (!body || /^\(\d+\)/.test(body)) {
                        body = findLatestReplySnippet() || body;
                    }
                    if (body) notifyIfNewSnippet(String(title || 'Muse'), body);
                };
                NativeNotif.permission = 'granted';
                NativeNotif.requestPermission = function(cb) {
                    if (cb) cb('granted');
                    return Promise.resolve('granted');
                };
                window.Notification = NativeNotif;

                // 2. Watch page title changes only when tab is in background
                var lastTitle = document.title || '';
                var titleEl = document.querySelector('title');
                if (titleEl) {
                    new MutationObserver(function() {
                        var next = document.title || '';
                        if (next !== lastTitle) {
                            lastTitle = next;
                            if (document.hidden && /^\(\d+\)|unread|reply|balasan|complete|done/i.test(next)) {
                                setTimeout(function() {
                                    notifyIfNewSnippet('Muse', '');
                                }, 800);
                            } else if (!document.hidden) {
                                window.__museMarkSeen();
                            }
                        }
                    }).observe(titleEl, { childList: true, characterData: true, subtree: true });
                }

                // 3. Observe DOM for Usage panel (even if user opens it manually) & background replies
                var domTimer = null;
                if (document.body) {
                    new MutationObserver(function(mutations) {
                        var pageTitle = cleanSnippet(document.title);
                        for (var m = mutations.length - 1; m >= 0; m--) {
                            var target = mutations[m].target;
                            var el = (target && target.nodeType === 1) ? target : (target ? target.parentElement : null);
                            if (!el || isUiChrome(el)) continue;
                            var txt = cleanSnippet(el.innerText || el.textContent);
                            if (txt.length >= 10 && txt !== pageTitle) {
                                lastMutatedText = txt;
                                break;
                            }
                        }
                        sendUsageIfFound();
                        if (!document.hidden) {
                            clearTimeout(domTimer);
                            domTimer = setTimeout(window.__museMarkSeen, 800);
                            return;
                        }
                        clearTimeout(domTimer);
                        domTimer = setTimeout(function() {
                            notifyIfNewSnippet('Muse', '');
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
        fun reportUsageDetail(
            tokenUsage: String,
            weeklyRemainingPercent: Int,
            weeklyResetInfo: String,
            extraRemainingPercent: Int
        ) {
            val broadcastIntent = Intent(TokenUsageReceiver.ACTION_UPDATE_TOKEN_USAGE).apply {
                setPackage(packageName)
                putExtra(TokenUsageReceiver.EXTRA_SLOT_INDEX, fixedSlotIndex)
                putExtra(TokenUsageReceiver.EXTRA_TOKEN_USAGE, tokenUsage.trim().take(60))
                putExtra(TokenUsageReceiver.EXTRA_WEEKLY_REMAINING_PERCENT, weeklyRemainingPercent)
                putExtra(TokenUsageReceiver.EXTRA_WEEKLY_RESET_INFO, weeklyResetInfo.trim().take(30))
                putExtra(TokenUsageReceiver.EXTRA_EXTRA_REMAINING_PERCENT, extraRemainingPercent)
            }
            sendBroadcast(broadcastIntent)
        }

        @JavascriptInterface
        fun reportTokenUsage(usage: String) {
            reportUsageDetail(usage, -1, "", -1)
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
