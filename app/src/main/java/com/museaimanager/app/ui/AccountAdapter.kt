package com.museaimanager.app.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.museaimanager.app.data.MuseAccount
import com.museaimanager.app.databinding.ItemAccountBinding
import com.museaimanager.app.databinding.ItemAccountGridBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AccountAdapter(
    private val onOpen: (MuseAccount) -> Unit,
    private val onEdit: (MuseAccount) -> Unit,
    private val onCopyEmail: (MuseAccount) -> Unit,
    private val onCopyApiKey: (MuseAccount) -> Unit,
    private val onReloadToken: (MuseAccount) -> Unit,
    private val onTestNotif: (MuseAccount) -> Unit,
    private val onResetSession: (MuseAccount) -> Unit,
    private val onDelete: (MuseAccount) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<MuseAccount>()
    private val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID"))
    var isGridMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    fun submitList(accounts: List<MuseAccount>) {
        items.clear()
        items.addAll(accounts)
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int =
        if (isGridMode) VIEW_TYPE_GRID else VIEW_TYPE_LIST

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_GRID) {
            GridViewHolder(ItemAccountGridBinding.inflate(inflater, parent, false))
        } else {
            ListViewHolder(ItemAccountBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val account = items[position]
        when (holder) {
            is ListViewHolder -> holder.bind(account)
            is GridViewHolder -> holder.bind(account)
        }
    }

    override fun getItemCount(): Int = items.size

    private fun bindBadge(badgeView: TextView, account: MuseAccount) {
        badgeView.text = account.slotIndex.toString()
        val color = try {
            Color.parseColor(account.accentColorHex)
        } catch (_: Exception) {
            Color.parseColor("#6366F1")
        }
        badgeView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private fun showMoreMenu(anchor: View, account: MuseAccount, includeCopyEmail: Boolean) {
        val popup = PopupMenu(anchor.context, anchor)
        if (includeCopyEmail && account.email.isNotBlank()) {
            popup.menu.add(0, MENU_COPY_EMAIL, 0, "Salin Email")
        }
        if (account.apiKey.isNotBlank()) {
            popup.menu.add(0, MENU_COPY_API_KEY, 1, "Salin API Key")
        }
        popup.menu.add(0, MENU_TEST_NOTIF, 2, "Tes Notifikasi Akun")
        popup.menu.add(0, MENU_RESET_SESSION, 3, "Reset Sesi / Logout")
        popup.menu.add(0, MENU_DELETE, 4, "Hapus Akun")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_COPY_EMAIL -> onCopyEmail(account)
                MENU_COPY_API_KEY -> onCopyApiKey(account)
                MENU_TEST_NOTIF -> onTestNotif(account)
                MENU_RESET_SESSION -> onResetSession(account)
                MENU_DELETE -> onDelete(account)
            }
            true
        }
        popup.show()
    }

    inner class ListViewHolder(
        private val binding: ItemAccountBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(account: MuseAccount) {
            bindBadge(binding.tvBadge, account)
            binding.tvLabel.text = account.label
            binding.tvEmail.text = account.email.ifBlank { "Belum ada email tersimpan" }

            if (account.notes.isNotBlank()) {
                binding.tvNotes.visibility = View.VISIBLE
                binding.tvNotes.text = account.notes
            } else {
                binding.tvNotes.visibility = View.GONE
            }

            if (account.weeklyRemainingPercent in 0..100) {
                val resetPart = if (account.weeklyResetInfo.isNotBlank()) " • Reset ${account.weeklyResetInfo}" else ""
                binding.tvWeeklyUsage.text = "Mingguan: sisa ${account.weeklyRemainingPercent}%$resetPart"
                binding.pbWeekly.progress = account.weeklyRemainingPercent
            } else {
                binding.tvWeeklyUsage.text = "Mingguan: tap ↻ untuk sinkron"
                binding.pbWeekly.progress = 0
            }

            binding.tvTokenUsage.text = if (account.tokenUsage.isNotBlank()) {
                "Token tambahan: ${account.tokenUsage}"
            } else {
                "Token tambahan: tap ↻ untuk sinkron"
            }
            binding.pbExtraToken.progress = if (account.extraTokenRemainingPercent in 0..100) {
                account.extraTokenRemainingPercent
            } else {
                0
            }

            binding.tvLastOpened.text = if (account.lastOpenedAt > 0L) {
                "Terakhir dibuka: ${dateFormat.format(Date(account.lastOpenedAt))}"
            } else {
                "Belum pernah dibuka • Sesi terisolasi siap"
            }

            binding.btnCopyEmail.visibility = if (account.email.isNotBlank()) View.VISIBLE else View.GONE
            binding.btnOpen.setOnClickListener { onOpen(account) }
            binding.root.setOnClickListener { onOpen(account) }
            binding.btnEdit.setOnClickListener { onEdit(account) }
            binding.btnCopyEmail.setOnClickListener { onCopyEmail(account) }
            binding.btnReloadToken.setOnClickListener { onReloadToken(account) }
            binding.btnMore.setOnClickListener { showMoreMenu(it, account, includeCopyEmail = false) }
        }
    }

    inner class GridViewHolder(
        private val binding: ItemAccountGridBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(account: MuseAccount) {
            bindBadge(binding.tvBadge, account)
            binding.tvLabel.text = account.label
            binding.tvEmail.text = account.email.ifBlank { "Slot #${account.slotIndex}" }
            binding.tvNotes.text = account.notes.ifBlank { "Sesi terisolasi siap" }
            if (account.weeklyRemainingPercent in 0..100) {
                binding.tvWeeklyUsage.text = "Mingguan: sisa ${account.weeklyRemainingPercent}%"
                binding.pbWeekly.progress = account.weeklyRemainingPercent
            } else {
                binding.tvWeeklyUsage.text = "Mingguan: -"
                binding.pbWeekly.progress = 0
            }
            binding.tvTokenUsage.text = if (account.tokenUsage.isNotBlank()) {
                "Token: ${account.tokenUsage}"
            } else {
                "Token: -"
            }
            binding.pbExtraToken.progress = if (account.extraTokenRemainingPercent in 0..100) {
                account.extraTokenRemainingPercent
            } else {
                0
            }

            binding.btnOpen.setOnClickListener { onOpen(account) }
            binding.root.setOnClickListener { onOpen(account) }
            binding.btnEdit.setOnClickListener { onEdit(account) }
            binding.btnReloadToken.setOnClickListener { onReloadToken(account) }
            binding.btnMore.setOnClickListener { showMoreMenu(it, account, includeCopyEmail = true) }
        }
    }

    companion object {
        private const val VIEW_TYPE_LIST = 0
        private const val VIEW_TYPE_GRID = 1

        private const val MENU_COPY_EMAIL = 100
        private const val MENU_COPY_API_KEY = 101
        private const val MENU_TEST_NOTIF = 102
        private const val MENU_RESET_SESSION = 103
        private const val MENU_DELETE = 104
    }
}
