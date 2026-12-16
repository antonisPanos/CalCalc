package com.example.calcalc.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.calcalc.MainActivity
import com.example.calcalc.R

/**
 * The rest timer's end-of-rest alert: a sound and a vibration. The timer itself is device-local
 * and never synced. While the session screen is open it alerts directly ([alertNow]); an alarm
 * scheduled alongside covers the app being in the background, and is cancelled when the screen
 * handles the end itself or the rest is skipped.
 */
object RestTimerAlerts {

    private const val CHANNEL_ID = "rest_timer"
    private const val NOTIFICATION_ID = 4200
    private const val REQUEST_CODE = 4201
    private const val EXTRA_NAME = "exerciseName"
    private const val TAG = "RestTimerAlerts"

    private fun ensureChannel(context: Context) {
        // High importance so it sounds and vibrates as a heads-up, like a gym timer.
        val channel = NotificationChannel(CHANNEL_ID, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Sound and vibration when rest between sets is over."
            enableVibration(true)
        }
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    fun schedule(context: Context, endsAtEpochMillis: Long, exerciseName: String?) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, exerciseName)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        runCatching {
            if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAtEpochMillis, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAtEpochMillis, pending)
        }.onFailure { Log.w(TAG, "Couldn't schedule the rest alarm", it) }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context, null))
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** Vibrates and plays the notification sound; used while the session screen is in front. */
    fun alertNow(context: Context) {
        runCatching {
            val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
        }
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context, uri)?.play()
        }
    }

    internal fun post(context: Context, exerciseName: String?) {
        if (!FastingNotifications.hasPermission(context)) {
            alertNow(context)
            return
        }
        ensureChannel(context)
        val openApp = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Rest over")
            .setContentText(exerciseName?.let { "Next set of $it." } ?: "Time for your next set.")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun pendingIntent(context: Context, exerciseName: String?): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, RestTimerReceiver::class.java).putExtra(EXTRA_NAME, exerciseName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    internal fun nameFrom(intent: Intent): String? = intent.getStringExtra(EXTRA_NAME)
}

class RestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RestTimerAlerts.post(context, RestTimerAlerts.nameFrom(intent))
    }
}
