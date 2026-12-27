package com.example.laptrinhungdungdidong.utils

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import java.util.Calendar

/** Inexact daily local notifications avoid special exact-alarm access. */
class StudyReminder(private val context: Context) {
    private val account = LearningStore.accountKey(context)
    private val prefs = context.getSharedPreferences("reminder_$account", Context.MODE_PRIVATE)
    fun hasConfiguration() = prefs.contains("enabled")
    fun isEnabled() = prefs.getBoolean("enabled", false)
    fun hour() = prefs.getInt("hour", 20)
    fun minute() = prefs.getInt("minute", 30)
    fun configure(enabled: Boolean, hour: Int, minute: Int): Boolean {
        prefs.edit().putBoolean("enabled", enabled).putInt("hour", hour.coerceIn(0, 23))
            .putInt("minute", minute.coerceIn(0, 59)).apply()
        if (!enabled) { cancel(); return true }
        return schedule()
    }
    fun schedule(): Boolean {
        cancel()
        if (!isEnabled() || !SessionManager(context).isLoggedIn() || !canNotify()) return false
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour()); set(Calendar.MINUTE, minute()); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending())
        return true
    }
    fun cancel() { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending()) }
    private fun pending(): PendingIntent = PendingIntent.getBroadcast(context, 731,
        Intent(context, StudyReminderReceiver::class.java).putExtra("account", account),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun canNotify(): Boolean = (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun sendTest(): Boolean = showNotification(context, "Nhắc thử: đã đến giờ ôn từ vựng của bạn.")
    fun showDaily(): Boolean = showNotification(context, "Dành vài phút ôn thẻ hôm nay để giữ chuỗi học tập.")
    private fun showNotification(context: Context, text: String): Boolean {
        if (!canNotify()) return false
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(
            "daily_study", "Nhắc học từ vựng", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 732, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, "daily_study").setSmallIcon(R.drawable.ic_flashcard_logo)
            .setContentTitle("FLASHCARD VN").setContentText(text).setAutoCancel(true).setContentIntent(open).build()
        manager.notify(733, notification)
        return true
    }
}

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminder = StudyReminder(context)
        val restoration = intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
        if (!restoration && intent.getStringExtra("account") == LearningStore.accountKey(context) &&
            SessionManager(context).isLoggedIn() && reminder.isEnabled()) reminder.showDaily()
        reminder.schedule()
    }
}
