package com.companionapp

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.companionapp.core.Message

object Notifier {
    const val CHANNEL_MESSAGES = "messages"
    const val KEY_REPLY = "reply_text"
    const val ACTION_REPLY = "com.companionapp.action.NOTIFICATION_REPLY"
    const val ACTION_MARK_READ = "com.companionapp.action.NOTIFICATION_MARK_READ"
    private const val ID_CHAT = 1
    private val pending = mutableListOf<Message>()

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The messages the notification is showing, oldest first: what Reply and Mark as read count as read. */
    @Synchronized
    fun pendingIds(): List<Long> = pending.map { it.id }

    @Synchronized
    fun show(app: CompanionApp, message: Message) {
        if (!app.readiness().allowsWork) {
            clear(app)
            return
        }
        if (!canNotify(app)) return
        val m = app.engine.notificationMessage(message) ?: return
        // The earlier ones may have been deleted, or a word limit set, since they were shown.
        val earlier = pending.mapNotNull { app.engine.notificationMessage(it) }
        pending.clear()
        pending += earlier.filter { it.id != m.id }
        pending += m
        if (pending.size > 8) pending.removeAt(0)
        val name = app.engine.name(app.engine.character())
        val avatar = companionAvatar(app)
        val person = Person.Builder().setName(name).apply {
            if (avatar != null) setIcon(IconCompat.createWithBitmap(avatar))
        }.build()
        val me = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(me)
        for (p in pending) style.addMessage(p.text, p.deliverAt, person)
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(app, CHANNEL_MESSAGES)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .apply { if (avatar != null) setLargeIcon(avatar) }
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .addAction(replyAction(app, name))
            .addAction(markReadAction(app))
            .build()
        try {
            NotificationManagerCompat.from(app).notify(ID_CHAT, n)
        } catch (_: SecurityException) {
        }
    }

    /** Reply from the shade: a RemoteInput on a broadcast, so nothing opens the app. */
    private fun replyAction(app: CompanionApp, name: String): NotificationCompat.Action {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        val intent = PendingIntent.getBroadcast(app, 11,
            Intent(app, NotifierReceiver::class.java).setAction(ACTION_REPLY), flags)
        val input = RemoteInput.Builder(KEY_REPLY).setLabel("Reply to $name").build()
        return NotificationCompat.Action.Builder(android.R.drawable.ic_menu_send, "Reply", intent)
            .addRemoteInput(input)
            .build()
    }

    private fun markReadAction(app: CompanionApp): NotificationCompat.Action {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val intent = PendingIntent.getBroadcast(app, 12,
            Intent(app, NotifierReceiver::class.java).setAction(ACTION_MARK_READ), flags)
        return NotificationCompat.Action.Builder(android.R.drawable.ic_menu_view, "Mark as read", intent).build()
    }

    private fun companionAvatar(app: CompanionApp): Bitmap? {
        return try {
            val path = app.engine.companionImages.current()?.path ?: return null
            val file = Images.fileInDir(app, path) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / sample > 256) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun clear(context: Context) {
        pending.clear()
        NotificationManagerCompat.from(context).cancel(ID_CHAT)
    }
}

/**
 * The notification's two actions. Reply sends what was typed through the same receiveUserMessage path
 * the chat's Send uses, then schedules the reply; Mark as read records the shown messages as read and
 * clears the notification. Neither opens the app.
 */
class NotifierReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? CompanionApp ?: return
        if (!app.initialized || !app.readiness().allowsWork) {
            Notifier.clear(app)
            return
        }
        when (intent.action) {
            Notifier.ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)
                    ?.toString()?.trim().orEmpty()
                if (text.isEmpty()) return
                val ids = Notifier.pendingIds()
                val due = app.engine.receiveUserMessage(text)
                if (due > 0L) app.scheduler.schedule(due)
                app.engine.markSeenByUser(ids)
                Notifier.clear(app)
            }
            Notifier.ACTION_MARK_READ -> {
                app.engine.markSeenByUser(Notifier.pendingIds())
                Notifier.clear(app)
            }
        }
    }
}
