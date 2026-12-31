package com.silentpocket.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.silentpocket.app.MainActivity
import com.silentpocket.app.R
import com.silentpocket.app.SilentPocketApp
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.VaultDao
import com.silentpocket.app.data.VaultStateRow
import com.silentpocket.app.security.VaultSession
import com.silentpocket.app.vault.RECORD_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val BACKUP_KEY = "reminder/backup"
internal fun noteKey(id: String) = "reminder/n/$id"
internal fun fileKey(id: String) = "reminder/f/$id"

internal data class Reminder(val ref: String, val due: Long, val delivered: Boolean)

internal fun parseReminder(row: VaultStateRow): Reminder? {
    val value = row.value.toLongOrNull() ?: return null
    if (value == Long.MIN_VALUE || value == 0L) return null
    val id = row.name.substringAfterLast('/')
    if (row.name != BACKUP_KEY &&
        (!RECORD_ID.matches(id) || row.name != noteKey(id) && row.name != fileKey(id))) return null
    return Reminder(row.name, kotlin.math.abs(value), value < 0)
}

/** The locked receiver needs only opaque references and time. Never reads titles or keys. */
internal class ReminderCenter(
    private val app: Context, private val dao: () -> VaultDao,
    private val session: VaultSession, private val writers: Mutex
) {
    fun observe() = dao().reminders().map { rows -> rows.mapNotNull(::parseReminder).sortedBy { it.due } }

    suspend fun set(token: Long, ref: String, time: Long?) = withContext(Dispatchers.IO) {
        writers.withLock {
            check(session.opened.value == token)
            val row = VaultStateRow(ref, (time ?: 1L).toString())
            require(parseReminder(row) != null)
            if (time == null) dao().clearState(ref) else {
                require(time > System.currentTimeMillis())
                if (ref.startsWith("reminder/f/")) require(dao().file(ref.substringAfterLast('/')) != null)
                if (ref.startsWith("reminder/n/")) require(dao().hasNote(ref.substringAfterLast('/')))
                dao().setState(row)
            }
        }
        refresh()
    }

    private val sync = Mutex()
    suspend fun refresh() = withContext(Dispatchers.IO) {
        sync.withLock {
            val now = System.currentTimeMillis()
            val records = observe().first()
            val pending = records.filterNot { it.delivered }
            val due = pending.filter { it.due <= now }
            val next = pending.firstOrNull { it.due > now }
            val alarm = checkNotNull(app.getSystemService(AlarmManager::class.java))
            val intent = PendingIntent.getBroadcast(app, 0,
                Intent(app, ReminderReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE)
            if (next != null) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.due, intent)
            else alarm.cancel(intent)
            val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
            if (records.none { it.due <= now }) manager.cancel(ID)
            if (due.isEmpty()) return@withLock
            if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return@withLock
            manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.reminders),
                NotificationManager.IMPORTANCE_DEFAULT))
            if (!manager.areNotificationsEnabled() ||
                manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return@withLock
            val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
                .setAction(ACTION), PendingIntent.FLAG_IMMUTABLE)
            manager.notify(ID, Notification.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.launcher_monochrome)
                .setContentTitle(app.getString(R.string.app_name))
                .setContentText(app.getString(R.string.private_alert))
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setContentIntent(open).setAutoCancel(true).build())
            for (record in due) dao().markDelivered(record.ref, record.due.toString(), (-record.due).toString())
        }
    }

    companion object {
        const val ACTION = "com.silentpocket.app.REMINDER"
        private const val CHANNEL = "private_reminders"
        private const val ID = 731
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ReminderCenter.ACTION, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED)) return
        val app = context.applicationContext as SilentPocketApp
        val pending = goAsync()
        app.services.applicationScope.launch(Dispatchers.IO) {
            try {
                // Do not create a database before the very first setup.
                if (app.getDatabasePath(NotebookDb.FILE_NAME).exists()) app.services.reminders.refresh()
            } catch (_: Exception) {
                // Reconcile on next unlock. No user data in logs.
            } finally {
                pending.finish()
            }
        }
    }
}
