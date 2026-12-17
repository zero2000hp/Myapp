package com.example.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.RenalClinicalEngine
import com.example.model.ReminderSchedule
import java.util.Calendar

object ReminderScheduler {

    fun syncAllReminders(context: Context, reminders: List<ReminderSchedule>) {
        ReminderReceiver.ensureNotificationChannel(context)
        reminders.forEach { reminder ->
            if (reminder.enabled) {
                scheduleDailyAlarm(
                    context = context,
                    reminderId = reminder.id,
                    title = reminder.title,
                    reminderType = reminder.reminderType,
                    hour = reminder.hour,
                    minute = reminder.minute,
                    amountMl = reminder.amountMl,
                    forceTomorrow = false
                )
            } else {
                cancelAlarm(context, reminder.id)
            }
        }
    }

    fun scheduleDailyAlarm(
        context: Context,
        reminderId: String,
        title: String,
        reminderType: String,
        hour: Int,
        minute: Int,
        amountMl: Int,
        forceTomorrow: Boolean
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(
            context = context,
            reminderId = reminderId,
            title = title,
            reminderType = reminderType,
            hour = hour,
            minute = minute,
            amountMl = amountMl
        )

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (forceTomorrow || timeInMillis <= System.currentTimeMillis() + 5_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        // Uses inexact allow-while-idle window without requiring restricted SCHEDULE_EXACT_ALARM permission
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            pendingIntent
        )
    }

    fun cancelAlarm(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
        }
    }

    fun sendTestNotificationNow(context: Context, waterSlotMl: Int): Boolean {
        ReminderReceiver.ensureNotificationChannel(context)
        val canNotify = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!canNotify) return false

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            9991,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = "Thông báo hoạt động tốt! Đến giờ uống ${RenalClinicalEngine.formatLiters(waterSlotMl)} (${waterSlotMl} ml) nước. Uống từng ngụm nhỏ và đánh dấu vào ứng dụng."
        val notification = NotificationCompat.Builder(context, ReminderReceiver.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Thực Đơn Thận • Thử thông báo")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(context).notify(9991, notification)
        return true
    }

    private fun buildPendingIntent(
        context: Context,
        reminderId: String,
        title: String,
        reminderType: String,
        hour: Int,
        minute: Int,
        amountMl: Int
    ): PendingIntent {
        val displayTitle = if (reminderType == "water") {
            "Đến giờ uống nước (${RenalClinicalEngine.formatLiters(amountMl)})"
        } else {
            "Đến giờ ăn: $title"
        }
        val displayBody = if (reminderType == "water") {
            "$title: Hãy uống ${RenalClinicalEngine.formatLiters(amountMl)} (${amountMl} ml) từng ngụm nhỏ và đánh dấu đã uống."
        } else {
            "Mở Thực Đơn Thận để xem định lượng món ăn và hướng dẫn chế biến nhanh cho $title."
        }

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderReceiver.EXTRA_TITLE, displayTitle)
            putExtra(ReminderReceiver.EXTRA_BODY, displayBody)
            putExtra(ReminderReceiver.EXTRA_TYPE, reminderType)
            putExtra(ReminderReceiver.EXTRA_HOUR, hour)
            putExtra(ReminderReceiver.EXTRA_MINUTE, minute)
            putExtra(ReminderReceiver.EXTRA_AMOUNT_ML, amountMl)
        }
        return PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
