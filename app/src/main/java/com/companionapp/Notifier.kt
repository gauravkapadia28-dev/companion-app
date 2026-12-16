package com.companionapp

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.companionapp.core.Message

object Notifier {
    const val CHANNEL_MESSAGES = "messages"
    private const val ID_CHAT = 1
    private val pending = mutableListOf<Message>()

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @Synchronized
    fun show(app: CompanionApp, m: Message) {
        if (!canNotify(app)) return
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
            .build()
        try {
            NotificationManagerCompat.from(app).notify(ID_CHAT, n)
        } catch (_: SecurityException) {
        }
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
