package com.financialassistant.tracking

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
import androidx.core.content.ContextCompat
import com.financialassistant.ui.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts a notification that deep-links into the app to capture the purpose of an
 * outgoing transaction. Tapping it opens the transaction details screen.
 */
@Singleton
class PurposePromptNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun promptForPurpose(
        receiptNumber: String,
        amount: Double,
        merchant: String,
        suggestedCategory: String
    ) {
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_RECEIPT_NUMBER, receiptNumber)
            putExtra(EXTRA_PROMPT_PURPOSE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            receiptNumber.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "What was this for?"
        val amountText = String.format(Locale.getDefault(), "KES %,.2f", amount)
        val body = buildString {
            append(amountText)
            if (merchant.isNotBlank()) append(" to ").append(merchant)
            if (suggestedCategory.isNotBlank() && !suggestedCategory.equals("Uncategorized", true)) {
                append(" • Suggested: ").append(suggestedCategory)
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(receiptNumber.hashCode(), notification)
    }

    fun dismiss(receiptNumber: String) {
        NotificationManagerCompat.from(context).cancel(receiptNumber.hashCode())
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Transaction purpose prompts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Prompts to label what an outgoing transaction was for"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "purpose_prompts"
        const val EXTRA_RECEIPT_NUMBER = "extra_receipt_number"
        const val EXTRA_PROMPT_PURPOSE = "extra_prompt_purpose"
    }
}
