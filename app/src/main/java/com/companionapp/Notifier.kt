package com.companionapp

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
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
        val name = app.engine.name(app.engine.character())
        val person = Person.Builder().setName(name).build()
        val me = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(me)
        for (p in pending.takeLast(8)) style.addMessage(p.text, p.deliverAt, person)
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(app, CHANNEL_MESSAGES)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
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

    @Synchronized
    fun clear(context: Context) {
        pending.clear()
        NotificationManagerCompat.from(context).cancel(ID_CHAT)
    }
}
