package com.spendsense.offlinetracker.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.spendsense.offlinetracker.MainActivity
import com.spendsense.offlinetracker.R
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

object NotificationHelper {

    const val CHANNEL_TRANSACTIONS = "transactions_channel"
    const val EXTRA_TRANSACTION_ID = "extra_transaction_id"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_TRANSACTIONS,
                context.getString(R.string.channel_transactions_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_transactions_desc)
                enableVibration(true)
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    fun showTransactionReadyNotification(
        context: Context,
        record: TransactionRecord,
        senderDisplayName: String
    ) {
        ensureChannels(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("spendsense://confirm/${record.id}")
            putExtra(EXTRA_TRANSACTION_ID, record.id)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            record.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (record.category == TransactionCategory.NEEDS_REVIEW) {
            "Transaction Needs Review"
        } else {
            "Transaction Decoded & Ready"
        }

        val body = if (record.category == TransactionCategory.NEEDS_REVIEW) {
            "New SMS from $senderDisplayName could not be auto-parsed. Tap to review."
        } else {
            val formattedAmount = formatCurrency(record.amount, record.currency)
            "$formattedAmount at ${record.recipient} from $senderDisplayName. Tap to confirm."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_TRANSACTIONS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(record.id.toInt(), notification)
        }
    }

    fun cancelNotification(context: Context, transactionId: Long) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(transactionId.toInt())
        }
    }

    fun formatCurrency(amount: Double, currencyCode: String): String {
        return runCatching {
            val fmt = NumberFormat.getCurrencyInstance(
                if (currencyCode.equals("INR", ignoreCase = true)) Locale("en", "IN") else Locale.US
            )
            fmt.currency = Currency.getInstance(currencyCode.uppercase(Locale.US))
            fmt.format(amount)
        }.getOrElse {
            val symbol = if (currencyCode.equals("INR", ignoreCase = true)) "₹" else "$currencyCode "
            "$symbol%.2f".format(Locale.US, amount)
        }
    }
}
