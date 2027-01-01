package com.companionapp

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.companionapp.core.Outreach
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Messages it writes first are planned at night (and redone at midday) while the network is
 * there, then delivered by a local alarm, which needs no network and fires with the app closed.
 */
object OutreachAlarm {
    private const val REQUEST = 41
    const val EXTRA_REMINDER_ID = "reminder_id"
    const val EXTRA_REMINDER_REV = "reminder_rev"

    private fun intent(context: Context, reminderId: String? = null, reminderRev: Int? = null): PendingIntent {
        val i = Intent(context, OutreachReceiver::class.java)
        if (reminderId != null && reminderRev != null) {
            i.putExtra(EXTRA_REMINDER_ID, reminderId)
            i.putExtra(EXTRA_REMINDER_REV, reminderRev)
        }
        return PendingIntent.getBroadcast(context, REQUEST, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun canExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    fun cancelAll(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(intent(context))
    }

    /** Sets the alarm for the next opening or reminder, or clears it when nothing is waiting. Never before [notBefore]. */
    fun schedule(app: CompanionApp, notBefore: Long = 0L) {
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) { cancelAll(app); return }
        val am = app.getSystemService(AlarmManager::class.java)
        val next = app.engine.outreach.nextAt()
        if (next == null) { am.cancel(intent(app)); return }
        val nextReminder = app.engine.reminders.next()
        val reminderAt = nextReminder?.let { app.engine.reminders.wake(it) }
        val pi = if (nextReminder != null && reminderAt == next) {
            intent(app, nextReminder.id, nextReminder.revision)
        } else {
            intent(app)
        }
        val at = maxOf(next, app.clock.now() + 1_000L, notBefore)
        try {
            if (canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Sends whatever is due. In the background the bubbles land together, each with a notification. */
    suspend fun deliver(app: CompanionApp, reminderId: String? = null, reminderRev: Int? = null) {
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) {
            schedule(app)
            return
        }
        val fg = app.isForeground()
        val r = runCatching {
            app.engine.outreach.deliverDue(background = !fg, reminderId = reminderId, expectedRevision = reminderRev)
        }.getOrNull()
        if (r != null) {
            app.store.put(Outreach.KEY_LAST, "${app.clock.now()}|sent ${r.sent.size}|dropped ${r.dropped.size}")
            if (!fg) r.sent.sortedBy { it.deliverAt }.forEach { Notifier.show(app, it) }
        }
        // A save that failed left everything as it was. Give it a minute rather than trying every second.
        schedule(app, notBefore = if (r == null) app.clock.now() + 60_000L else 0L)
    }

    /**
     * The app was opened: a reminder held while background work was off, or whose alarm never came, shows now if it is
     * still useful and is marked missed if not. Nothing here makes a call.
     */
    fun opened(app: CompanionApp) {
        if (!app.initialized || !app.readiness().allowsWork) return
        app.scope.launch {
            if (!app.readiness().allowsWork) return@launch
            runCatching { app.engine.outreach.deliverReminders() }
            schedule(app)
        }
    }

    /** The midday replan, at the behaviour layer's time each day. */
    fun scheduleMidday(app: CompanionApp, replace: Boolean = false) {
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return
        val now = app.clock.now()
        val t = runCatching { LocalTime.parse(app.behaviour.outreach.middayAt) }.getOrDefault(LocalTime.of(13, 0))
        val today = app.clock.zoned(now).toLocalDate()
        var at = app.clock.at(today, t)
        if (at <= now) at = app.clock.at(today.plusDays(1), t)
        WorkManager.getInstance(app).enqueueUniqueWork(MIDDAY, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<OutreachPlanWorker>()
                .setInitialDelay(at - now, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(OutreachPlanWorker.MIDDAY to true))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build())
    }

    /** Plans today's openings now, if that hasn't happened yet (phone off overnight, no network). */
    fun catchUp(app: CompanionApp) {
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return
        val now = app.clock.now()
        if (app.engine.outreach.plannedToday(now) || app.clock.zoned(now).hour < 4) return
        WorkManager.getInstance(app).enqueueUniqueWork(CATCH_UP, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<OutreachPlanWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build())
    }

    const val MIDDAY = "outreach-midday"
    const val CATCH_UP = "outreach-catch-up"
    const val KEY_LAST_PLAN = "outreach.last_plan"
}

/** Plans the openings, records what happened, and sets the alarm. */
suspend fun runOutreachPlan(app: CompanionApp, midday: Boolean): String {
    val r = runCatching { app.engine.outreach.plan(midday) }
    val line = r.getOrNull()?.note ?: ("failed: " + (r.exceptionOrNull()?.message ?: "unknown"))
    app.store.put(OutreachAlarm.KEY_LAST_PLAN, "${app.clock.now()}|${if (midday) "midday" else "day"}|$line")
    OutreachAlarm.schedule(app)
    return line
}

class OutreachPlanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return Result.success()
        return app.backgroundJobs.runWorker {
            val midday = inputData.getBoolean(MIDDAY, false)
            runOutreachPlan(app, midday)
            if (midday) OutreachAlarm.scheduleMidday(app, replace = true)
            Result.success()
        }
    }

    companion object { const val MIDDAY = "midday" }
}

class OutreachReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CompanionApp
        val reminderId = intent.getStringExtra(OutreachAlarm.EXTRA_REMINDER_ID)
        val reminderRev = if (intent.hasExtra(OutreachAlarm.EXTRA_REMINDER_REV))
            intent.getIntExtra(OutreachAlarm.EXTRA_REMINDER_REV, -1).takeIf { it >= 0 } else null
        val done = goAsync()
        app.scope.launch { OutreachAlarm.deliver(app, reminderId, reminderRev) }.invokeOnCompletion { done.finish() }
    }
}

/** Alarms are cleared when the phone restarts, so set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED") return
        val app = context.applicationContext as CompanionApp
        if (!app.initialized) return
        OutreachAlarm.schedule(app)
        app.memoryScheduler.schedule()
    }
}
