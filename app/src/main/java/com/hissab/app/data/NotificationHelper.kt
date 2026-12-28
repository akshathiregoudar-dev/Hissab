package com.hissab.app.data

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
import com.hissab.app.MainActivity

object NotificationHelper {

    private const val CHANNEL_FOOD_ID = "hissab_food_alerts"
    const val EXTRA_EXPENSE_ID = "extra_expense_id"
    const val EXTRA_TRIP_CODE = "extra_trip_code"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_FOOD_ID,
                "Food Bill Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a Food expense is uploaded so you can pick what you ate."
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    fun showFoodUploadedNotification(
        context: Context,
        tripCode: String,
        expenseId: String,
        title: String,
        uploaderName: String
    ) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_EXPENSE_ID, expenseId)
            putExtra(EXTRA_TRIP_CODE, tripCode)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            expenseId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_FOOD_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("New Food Bill: $title")
            .setContentText("$uploaderName uploaded a food bill. Tap to pick what you ate and hit OK.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$uploaderName uploaded a food bill ($title). Open Hissab, select what you ate, and tap OK to freeze your items."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(expenseId.hashCode(), notification)
        } catch (_: SecurityException) {
            // Ignored if permission was revoked
        }
    }
}
