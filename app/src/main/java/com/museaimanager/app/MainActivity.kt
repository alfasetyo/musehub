package com.museaimanager.app

import android.Manifest
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.museaimanager.app.data.AccountRepository
import com.museaimanager.app.data.MuseAccount
import com.museaimanager.app.data.TokenUsageReceiver
import com.museaimanager.app.databinding.ActivityMainBinding
import com.museaimanager.app.databinding.DialogEditAccountBinding
import com.museaimanager.app.notif.MuseNotificationHelper
import com.museaimanager.app.ui.AccountAdapter
import com.museaimanager.app.update.AppUpdater
import com.museaimanager.app.update.UpdateCheckWorker
import com.museaimanager.app.update.UpdateInfo
import com.museaimanager.app.web.BaseTokenSyncService
import com.museaimanager.app.web.WebSlotLauncher
import java.io.File
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: AccountRepository
    private lateinit var adapter: AccountAdapter
    private var isGridMode: Boolean = false

    private val syncReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                TokenUsageReceiver.ACTION_UPDATE_TOKEN_USAGE -> {
                    refreshList()
                }
                BaseTokenSyncService.ACTION_TOKEN_SYNC_DONE -> {
                    val slot = intent.getIntExtra(TokenUsageReceiver.EXTRA_SLOT_INDEX, -1)
                    val ok = intent.getBooleanExtra(BaseTokenSyncService.EXTRA_SYNC_SUCCESS, false)
                    val stage = intent.getStringExtra(BaseTokenSyncService.EXTRA_SYNC_STAGE).orEmpty()
                    refreshList()
                    val msg = if (ok) {
                        "Token Akun $slot berhasil diperbarui!"
                    } else {
                        "Token Akun $slot belum terbaca ($stage)."
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Izin notifikasi belum aktif. Aktifkan di Pengaturan agar notif balasan Muse muncul.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        MuseNotificationHelper.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        repository = AccountRepository(this)
        isGridMode = getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_GRID_MODE, false)

        setupRecyclerView()
        applyLayoutMode()

        binding.btnToggleLayout.setOnClickListener {
            isGridMode = !isGridMode
            getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_GRID_MODE, isGridMode)
                .apply()
            applyLayoutMode()
        }

        binding.btnCheckUpdate.setOnClickListener {
            checkUpdateManually()
        }
        binding.btnCheckUpdate.setOnLongClickListener {
            showUpdateSettingsAndCheckDialog()
            true
        }

        binding.fabAddAccount.setOnClickListener {
            showAccountDialog(existing = null)
        }

        scheduleBackgroundUpdateCheck()
        checkUpdateSilentlyOnStartup()
    }

    override fun onResume() {
        super.onResume()
        refreshList()
        val filter = IntentFilter().apply {
            addAction(TokenUsageReceiver.ACTION_UPDATE_TOKEN_USAGE)
            addAction(BaseTokenSyncService.ACTION_TOKEN_SYNC_DONE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(syncReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(syncReceiver, filter)
        }
    }

    override fun onPause() {
        try {
            unregisterReceiver(syncReceiver)
        } catch (_: Exception) {
        }
        super.onPause()
    }

    private fun setupRecyclerView() {
        adapter = AccountAdapter(
            onOpen = { account -> openAccount(account) },
            onEdit = { account -> showAccountDialog(existing = account) },
            onCopyEmail = { account -> copyText("Email ${account.label}", account.email) },
            onCopyApiKey = { account -> copyText("API Key ${account.label}", account.apiKey) },
            onReloadToken = { account -> reloadAccountToken(account) },
            onTestNotif = { account -> sendTestNotification(account) },
            onResetSession = { account -> confirmResetSession(account) },
            onDelete = { account -> confirmDelete(account) }
        )
        binding.rvAccounts.layoutManager = LinearLayoutManager(this)
        binding.rvAccounts.adapter = adapter
    }

    private fun applyLayoutMode() {
        adapter.isGridMode = isGridMode
        binding.rvAccounts.layoutManager = if (isGridMode) {
            GridLayoutManager(this, 2)
        } else {
            LinearLayoutManager(this)
        }
        if (isGridMode) {
            binding.btnToggleLayout.text = "Baris"
            binding.btnToggleLayout.setIconResource(R.drawable.ic_view_list)
        } else {
            binding.btnToggleLayout.text = "Grid"
            binding.btnToggleLayout.setIconResource(R.drawable.ic_view_grid)
        }
    }

    private fun refreshList() {
        val accounts = repository.getAccounts()
        adapter.submitList(accounts)
        binding.fabAddAccount.isEnabled = accounts.size < MuseAccount.MAX_SLOTS
    }

    private fun openAccount(account: MuseAccount) {
        repository.markOpened(account.slotIndex)
        val allAccounts = repository.getAccounts()
        val intent = WebSlotLauncher.createIntent(this, account, allAccounts)
        startActivity(intent)
    }

    private fun reloadAccountToken(account: MuseAccount) {
        Toast.makeText(
            this,
            "Menyinkronkan token ${account.label} di latar belakang...",
            Toast.LENGTH_SHORT
        ).show()
        startService(WebSlotLauncher.createSyncServiceIntent(this, account))
    }

    private fun showAccountDialog(existing: MuseAccount?) {
        val dialogBinding = DialogEditAccountBinding.inflate(layoutInflater)
        if (existing != null) {
            dialogBinding.etLabel.setText(existing.label)
            dialogBinding.etEmail.setText(existing.email)
            dialogBinding.etNotes.setText(existing.notes)
            dialogBinding.etTokenUsage.setText(existing.tokenUsage)
            dialogBinding.etApiKey.setText(existing.apiKey)
            dialogBinding.etStartUrl.setText(existing.startUrl)
        } else {
            dialogBinding.etStartUrl.setText(MuseAccount.DEFAULT_MUSE_URL)
        }

        val title = if (existing == null) "Tambah Akun Muse.ai" else "Edit ${existing.label}"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(dialogBinding.root)
            .setPositiveButton("Simpan") { _, _ ->
                val label = dialogBinding.etLabel.text?.toString()?.trim().orEmpty()
                val email = dialogBinding.etEmail.text?.toString()?.trim().orEmpty()
                val notes = dialogBinding.etNotes.text?.toString()?.trim().orEmpty()
                val tokenUsage = dialogBinding.etTokenUsage.text?.toString()?.trim().orEmpty()
                val apiKey = dialogBinding.etApiKey.text?.toString()?.trim().orEmpty()
                val startUrl = dialogBinding.etStartUrl.text?.toString()?.trim().orEmpty()
                    .ifBlank { MuseAccount.DEFAULT_MUSE_URL }

                if (existing == null) {
                    val added = repository.addNextSlot(label, email, notes, apiKey, startUrl)
                    if (added == null) {
                        Toast.makeText(
                            this,
                            "Maksimal ${MuseAccount.MAX_SLOTS} slot akun tercapai.",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else if (tokenUsage.isNotBlank()) {
                        repository.updateTokenUsage(added.slotIndex, tokenUsage)
                    }
                } else {
                    repository.saveAccount(
                        existing.copy(
                            label = label.ifBlank { existing.label },
                            email = email,
                            notes = notes,
                            tokenUsage = tokenUsage,
                            apiKey = apiKey,
                            startUrl = startUrl
                        )
                    )
                }
                refreshList()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmResetSession(account: MuseAccount) {
        AlertDialog.Builder(this)
            .setTitle("Reset Sesi ${account.label}?")
            .setMessage("Cookie dan data login WebView khusus untuk slot ${account.slotIndex} akan dihapus. Akun lain tidak terpengaruh.")
            .setPositiveButton("Reset") { _, _ ->
                clearSlotStorage(account.slotIndex)
                Toast.makeText(this, "Sesi ${account.label} telah direset.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmDelete(account: MuseAccount) {
        AlertDialog.Builder(this)
            .setTitle("Hapus ${account.label}?")
            .setMessage("Data akun dan sesi WebView slot ${account.slotIndex} akan dihapus dari aplikasi.")
            .setPositiveButton("Hapus") { _, _ ->
                clearSlotStorage(account.slotIndex)
                repository.deleteSlot(account.slotIndex)
                refreshList()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun clearSlotStorage(slotIndex: Int) {
        // Kill the isolated process if it is running, then delete its WebView data directory
        val targetProcess = "$packageName:acc$slotIndex"
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.runningAppProcesses
            ?.filter { it.processName == targetProcess }
            ?.forEach { android.os.Process.killProcess(it.pid) }

        val suffix = WebSlotLauncher.dataDirectorySuffixForSlot(slotIndex)
        val webViewDir = File(applicationInfo.dataDir, "app_webview_$suffix")
        if (webViewDir.exists()) {
            webViewDir.deleteRecursively()
        }
    }

    private fun copyText(label: String, value: String) {
        if (value.isBlank()) {
            Toast.makeText(this, "$label masih kosong.", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(this, "$label disalin ke clipboard.", Toast.LENGTH_SHORT).show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !MuseNotificationHelper.hasPermission(this)
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun sendTestNotification(account: MuseAccount) {
        if (!MuseNotificationHelper.hasPermission(this)) {
            requestNotificationPermissionIfNeeded()
            return
        }
        MuseNotificationHelper.showReplyNotification(
            context = this,
            account = account,
            allAccounts = repository.getAccounts(),
            title = "Muse.ai",
            body = "Hai! Balasan dari Muse untuk Akun ${account.slotIndex} sudah siap dilihat..."
        )
        Toast.makeText(
            this,
            "Notifikasi Akun ${account.slotIndex} dikirim. Cek panel notifikasi!",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun scheduleBackgroundUpdateCheck() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "muse_background_update_check",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun checkUpdateSilentlyOnStartup() {
        val url = AppUpdater.getManifestUrl(this)
        if (url.isBlank()) return
        AppUpdater.checkForUpdate(this, url) { info, _ ->
            if (info != null) {
                showUpdateAvailableDialog(info)
            }
        }
    }

    private fun checkUpdateManually() {
        val url = AppUpdater.getManifestUrl(this)
        val currentVersion = AppUpdater.getCurrentVersionName(this)
        Toast.makeText(this, "Memeriksa update online...", Toast.LENGTH_SHORT).show()
        AppUpdater.checkForUpdate(this, url) { info, err ->
            when {
                err != null -> {
                    if (err.contains("HTTP 404")) {
                        Toast.makeText(
                            this,
                            "Aplikasi sudah versi terbaru (v$currentVersion).",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(
                            this,
                            "Gagal memeriksa update: $err",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                info != null -> showUpdateAvailableDialog(info)
                else -> Toast.makeText(
                    this,
                    "Aplikasi sudah versi terbaru (v$currentVersion).",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showUpdateSettingsAndCheckDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val currentVersion = AppUpdater.getCurrentVersionName(this)
        val infoText = TextView(this).apply {
            text = "Versi terpasang: v$currentVersion\nAlamat server update:"
            textSize = 13f
        }
        val inputUrl = EditText(this).apply {
            hint = "Masukkan URL server update"
            setText(AppUpdater.getManifestUrl(this@MainActivity))
        }
        container.addView(infoText)
        container.addView(inputUrl)

        AlertDialog.Builder(this)
            .setTitle("Update Online")
            .setView(container)
            .setPositiveButton("Cek Update") { _, _ ->
                val url = inputUrl.text?.toString()?.trim().orEmpty()
                AppUpdater.setManifestUrl(this, url)
                if (url.isBlank()) {
                    Toast.makeText(this, "URL update disimpan kosong.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, "Memeriksa versi terbaru...", Toast.LENGTH_SHORT).show()
                AppUpdater.checkForUpdate(this, url) { info, err ->
                    when {
                        err != null -> Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                        info != null -> showUpdateAvailableDialog(info)
                        else -> Toast.makeText(this, "Aplikasi sudah versi terbaru (v$currentVersion).", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showUpdateAvailableDialog(info: UpdateInfo) {
        val message = buildString {
            append("Versi baru v${info.versionName} tersedia!\n")
            if (info.notes.isNotBlank()) {
                append("\nCatatan:\n${info.notes}")
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Update Tersedia")
            .setMessage(message)
            .setPositiveButton("Download & Install") { _, _ ->
                Toast.makeText(this, "Mengunduh update v${info.versionName}...", Toast.LENGTH_LONG).show()
                AppUpdater.downloadAndInstall(this, info.apkUrl) { err ->
                    if (err != null) {
                        Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    companion object {
        const val EXTRA_CHECK_UPDATE_NOW = "extra_check_update_now"
        private const val UI_PREFS = "muse_ui_prefs"
        private const val KEY_GRID_MODE = "is_grid_mode"
    }
}
