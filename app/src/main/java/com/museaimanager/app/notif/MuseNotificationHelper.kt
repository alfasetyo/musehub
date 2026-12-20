package com.museaimanager.app.notif

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.museaimanager.app.MainActivity
import com.museaimanager.app.data.MuseAccount
import com.museaimanager.app.update.UpdateInfo
import com.museaimanager.app.web.WebSlotLauncher

object MuseNotificationHelper {

    const val CHANNEL_ID = "muse_account_replies"
    private const val CHANNEL_NAME = "Balasan & Update Muse.ai"
    private const val CHANNEL_DESC = "Notifikasi saat ada balasan atau update dari akun Muse.ai"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_DESC
                enableVibration(true)
                enableLights(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showReplyNotification(
        context: Context,
        account: MuseAccount,
        allAccounts: List<MuseAccount>,
        title: String,
        body: String
    ) {
        if (!hasPermission(context)) return
        ensureChannel(context)

        val jumpIntent = WebSlotLauncher.createIntent(context, account, allAccounts)
        val pendingIntent = PendingIntent.getActivity(
            context,
            account.slotIndex * 100,
            jumpIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val senderLabel = "Akun ${account.slotIndex} • ${account.label}"
        val snippet = formatSnippet(body, title)

        val sender = Person.Builder()
            .setName(senderLabel)
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(sender)
            .addMessage(snippet, System.currentTimeMillis(), sender)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(senderLabel)
            .setContentText(snippet)
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notifId = 1000 + account.slotIndex
        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    private fun formatSnippet(body: String, title: String): String {
        val raw = body.ifBlank { title }
            .replace(Regex("\\s+"), " ")
            .trim()
        if (raw.isBlank()) return "Ada balasan baru. Ketuk untuk membuka."
        return if (raw.length > 140) raw.take(137) + "..." else raw
    }

    fun showAppUpdateNotification(context: Context, info: UpdateInfo) {
        if (!hasPermission(context)) return
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_CHECK_UPDATE_NOW, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            9001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = if (info.notes.isNotBlank()) {
            "Ketuk untuk update ke v${info.versionName}: ${info.notes}"
        } else {
            "Versi baru v${info.versionName} sudah tersedia. Ketuk untuk download & pasang langsung."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Update Jreng MuseHub v${info.versionName}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(9001, notification)
    }
}
