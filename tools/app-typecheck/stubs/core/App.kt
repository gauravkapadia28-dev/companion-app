@file:Suppress("UNUSED_PARAMETER", "unused")
package androidx.core.app

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.drawable.IconCompat

class Person { class Builder {
    fun setName(name: CharSequence?) = this
    fun setIcon(icon: IconCompat?) = this
    fun setKey(key: String?) = this
    fun build(): Person = TODO()
} }
class RemoteInput {
    class Builder(resultKey: String) { fun setLabel(label: CharSequence?) = this; fun build(): RemoteInput = TODO() }
    companion object { fun getResultsFromIntent(intent: android.content.Intent): android.os.Bundle? = TODO() }
}
class NotificationCompat {
    abstract class Style
    class MessagingStyle(user: Person) : Style() {
        class Message(text: CharSequence?, timestamp: Long, person: Person?) { fun setData(mime: String, uri: Uri?): Message = this }
        fun addMessage(text: CharSequence?, timestamp: Long, person: Person?) = this
        fun addMessage(message: Message) = this
        fun setConversationTitle(title: CharSequence?) = this
    }
    class Action { class Builder(icon: Int, title: CharSequence?, intent: PendingIntent?) {
        fun addRemoteInput(input: RemoteInput?) = this
        fun setAllowGeneratedReplies(allow: Boolean) = this
        fun setSemanticAction(action: Int) = this
        fun setShowsUserInterface(shows: Boolean) = this
        fun build(): Action = TODO()
    } companion object { const val SEMANTIC_ACTION_REPLY = 1; const val SEMANTIC_ACTION_MARK_AS_READ = 2 } }
    class Builder(context: Context, channelId: String) {
        fun setSmallIcon(icon: Int) = this
        fun setLargeIcon(icon: Bitmap?) = this
        fun setStyle(style: Style?) = this
        fun setContentIntent(intent: PendingIntent?) = this
        fun setContentTitle(title: CharSequence?) = this
        fun setContentText(text: CharSequence?) = this
        fun setAutoCancel(cancel: Boolean) = this
        fun setOnlyAlertOnce(once: Boolean) = this
        fun setSilent(silent: Boolean) = this
        fun setCategory(category: String?) = this
        fun addAction(action: Action?) = this
        fun build(): Notification = TODO()
    }
    companion object { const val CATEGORY_MESSAGE = "msg" }
}
class NotificationManagerCompat {
    fun notify(id: Int, notification: Notification) {}
    fun cancel(id: Int) {}
    fun areNotificationsEnabled(): Boolean = TODO()
    companion object { fun from(context: Context): NotificationManagerCompat = TODO() }
}
