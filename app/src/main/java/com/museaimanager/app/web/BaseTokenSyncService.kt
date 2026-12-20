package com.museaimanager.app.web

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.museaimanager.app.data.MuseAccount
import com.museaimanager.app.data.TokenUsageReceiver

/**
 * Headless background Service running in each slot's isolated process (`:acc1`..`:acc6`)
 * so tapping Reload on the dashboard syncs Muse usage without leaving the dashboard.
 */
abstract class BaseTokenSyncService : Service() {

    protected abstract val fixedSlotIndex: Int

    private var webView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var finished = false
    @Volatile
    private var lastStage: String = "init"

    private val timeoutRunnable = Runnable {
        finishSync(success = false, stage = lastStage)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WebSlotLauncher.ensureProcessWebViewSuffix(fixedSlotIndex)
        val account = (intent?.getSerializableExtra(WebSlotLauncher.EXTRA_ACCOUNT) as? MuseAccount)
            ?: MuseAccount(slotIndex = fixedSlotIndex, label = "Akun $fixedSlotIndex")

        finished = false
        lastStage = "loading"
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, 20_000L)

        startHeadlessWebView(account)
        return START_NOT_STICKY
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun startHeadlessWebView(account: MuseAccount) {
        webView?.destroy()
        val wv = WebView(applicationContext)
        webView = wv

        wv.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        wv.layout(0, 0, 1080, 1920)
        wv.onResume()
        wv.resumeTimers()

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        wv.addJavascriptInterface(SyncBridge(), "MuseSyncBridge")
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                lastStage = "page_loaded"
                injectHeadlessScraper(view)
            }
        }

        wv.loadUrl(account.startUrl.ifBlank { MuseAccount.DEFAULT_MUSE_URL })
    }

    private fun injectHeadlessScraper(view: WebView?) {
        val js = """
            (function() {
                if (window.__museHeadlessSyncStarted) return;
                window.__museHeadlessSyncStarted = true;

                function setStage(s) {
                    if (window.MuseSyncBridge && window.MuseSyncBridge.onStage) {
                        window.MuseSyncBridge.onStage(s);
                    }
                }

                function getPageText() {
                    if (!document.body) return '';
                    return String(document.body.textContent || document.body.innerText || '').replace(/\s+/g, ' ');
                }

                function parseUsage() {
                    var fullText = getPageText();
                    if (!fullText) return null;
                    var weeklyRem = -1;
                    var weeklyReset = '';
                    var extraRemPct = -1;
                    var extraTokenText = '';

                    var freeMatch = fullText.match(/(?:Paket gratis|Free plan).*?(\d{1,3})\s*%\s*(?:digunakan|used)/i);
                    if (freeMatch) {
                        weeklyRem = Math.max(0, Math.min(100, 100 - parseInt(freeMatch[1], 10)));
                    }
                    var resetMatch = fullText.match(/(?:diatur ulang pada|resets? on)\s+([0-9]{1,2}\s+[A-Za-z]+)/i);
                    if (resetMatch) {
                        weeklyReset = resetMatch[1].trim();
                    }
                    var extraMatch = fullText.match(/(?:Token tambahan|Extra tokens).*?(\d{1,3})\s*%\s*(?:digunakan|used)\s*\(([^)]+)\)/i);
                    if (extraMatch) {
                        extraRemPct = Math.max(0, Math.min(100, 100 - parseInt(extraMatch[1], 10)));
                        extraTokenText = extraMatch[2].trim();
                    } else {
                        var extraSimple = fullText.match(/(?:sisa|remaining)\s+([0-9.,]+\s*[kKmMbB]?\s*tokens?)/i);
                        if (extraSimple) {
                            extraTokenText = 'sisa ' + extraSimple[1].trim();
                        }
                    }

                    if (weeklyRem >= 0 || extraTokenText) {
                        return { weeklyRem: weeklyRem, weeklyReset: weeklyReset, extraRemPct: extraRemPct, extraTokenText: extraTokenText };
                    }
                    return null;
                }

                function triggerClick(el) {
                    if (!el) return;
                    el.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true, cancelable: true }));
                    el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
                    el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
                    el.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
                    if (typeof el.click === 'function') el.click();
                }

                function clickDeepestByText(regex) {
                    var all = document.querySelectorAll('span, div, p, a, button, [role="button"], [role="menuitem"]');
                    var best = null;
                    for (var i = 0; i < all.length; i++) {
                        var el = all[i];
                        var directText = String(el.textContent || '').replace(/\s+/g, ' ').trim();
                        if (!directText || directText.length > 30 || !regex.test(directText)) continue;
                        if (!best || el.children.length <= best.children.length) {
                            best = el;
                        }
                    }
                    if (!best) return false;
                    var clickable = best.closest('button, a, [role="button"], [role="menuitem"]') || best;
                    triggerClick(clickable);
                    return true;
                }

                function findMenuCandidates() {
                    var list = [];
                    var byLabel = document.querySelectorAll('button[aria-label*="menu" i], button[aria-label*="sidebar" i], button[aria-label*="nav" i], [role="button"][aria-label*="menu" i]');
                    for (var i = 0; i < byLabel.length; i++) list.push(byLabel[i]);

                    var btns = document.querySelectorAll('button, [role="button"]');
                    for (var j = 0; j < btns.length; j++) {
                        var b = btns[j];
                        if (list.indexOf(b) !== -1) continue;
                        var txt = String(b.textContent || '').trim();
                        var svg = b.querySelector('svg');
                        if (svg && txt.length === 0) {
                            var shapes = svg.querySelectorAll('path, line, rect').length;
                            if (shapes >= 2 && shapes <= 4) list.push(b);
                        }
                    }
                    for (var k = 0; k < btns.length; k++) {
                        if (list.indexOf(btns[k]) === -1) list.push(btns[k]);
                    }
                    return list;
                }

                var step = 0;
                var menuIdx = 0;
                var waitTicks = 0;
                var timer = setInterval(function() {
                    var parsed = parseUsage();
                    if (parsed) {
                        clearInterval(timer);
                        setStage('done');
                        if (window.MuseSyncBridge) {
                            window.MuseSyncBridge.onUsageSynced(
                                parsed.extraTokenText,
                                parsed.weeklyRem,
                                parsed.weeklyReset,
                                parsed.extraRemPct
                            );
                        }
                        return;
                    }

                    // If Pengaturan/Settings is already visible, jump straight to clicking it
                    if (step < 2 && clickDeepestByText(/^(Pengaturan|Settings)$/i)) {
                        setStage('clicked_settings');
                        step = 2;
                        waitTicks = 0;
                        return;
                    }
                    // If Umum/General is already visible, jump straight to clicking it
                    if (clickDeepestByText(/^(Umum|General)$/i)) {
                        setStage('clicked_general');
                        step = 3;
                        waitTicks = 0;
                        return;
                    }

                    if (step === 0) {
                        var candidates = findMenuCandidates();
                        if (candidates.length > 0) {
                            var btn = candidates[menuIdx % candidates.length];
                            menuIdx++;
                            setStage('clicked_menu_' + menuIdx);
                            triggerClick(btn);
                            step = 1;
                            waitTicks = 0;
                        } else {
                            setStage('no_menu_btn');
                        }
                    } else if (step === 1) {
                        waitTicks++;
                        if (waitTicks >= 3) {
                            // Menu didn't open Settings; try next candidate button
                            step = 0;
                        }
                    } else if (step === 2) {
                        waitTicks++;
                        if (waitTicks >= 4) {
                            step = 1;
                        }
                    }
                }, 450);
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun finishSync(success: Boolean, stage: String) {
        if (finished) return
        finished = true
        mainHandler.removeCallbacks(timeoutRunnable)

        val doneIntent = Intent(ACTION_TOKEN_SYNC_DONE).apply {
            setPackage(packageName)
            putExtra(TokenUsageReceiver.EXTRA_SLOT_INDEX, fixedSlotIndex)
            putExtra(EXTRA_SYNC_SUCCESS, success)
            putExtra(EXTRA_SYNC_STAGE, stage)
        }
        sendBroadcast(doneIntent)

        mainHandler.post {
            webView?.destroy()
            webView = null
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(timeoutRunnable)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    inner class SyncBridge {
        @JavascriptInterface
        fun onStage(stage: String) {
            lastStage = stage
        }

        @JavascriptInterface
        fun onUsageSynced(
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
            finishSync(success = true, stage = "done")
        }
    }

    companion object {
        const val ACTION_TOKEN_SYNC_DONE = "com.museaimanager.app.ACTION_TOKEN_SYNC_DONE"
        const val EXTRA_SYNC_SUCCESS = "extra_sync_success"
        const val EXTRA_SYNC_STAGE = "extra_sync_stage"
    }
}

class Account1SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 1 }
class Account2SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 2 }
class Account3SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 3 }
class Account4SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 4 }
class Account5SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 5 }
class Account6SyncService : BaseTokenSyncService() { override val fixedSlotIndex = 6 }
