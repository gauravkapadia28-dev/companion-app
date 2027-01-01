package com.companionapp.ui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.Notifier
import com.companionapp.OutreachAlarm
import kotlinx.coroutines.delay

const val KEY_PHONE_SETUP_DONE = "setup.phone_done"

/** Set when the chat strip's Not now is tapped: the strip stays away until setup is done. */
const val KEY_PHONE_NOT_NOW = "setup.phone_not_now"

fun batteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

fun phoneReady(context: Context): Boolean =
    batteryUnrestricted(context) && OutreachAlarm.canExact(context) && Notifier.canNotify(context)

private fun open(context: Context, vararg intents: Intent): Boolean {
    for (i in intents) {
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
        } catch (_: Exception) {
        }
    }
    return false
}

private fun appDetails(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

/** Opens the phone's own notification page for this app. */
fun openAppNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Steps for the makers whose battery savers are known to stop background apps, by Build.MANUFACTURER. */
private data class MakerSteps(val name: String, val steps: List<String>, val extra: List<Intent> = emptyList())

private fun makerSteps(maker: String): MakerSteps {
    val m = maker.lowercase()
    return when {
        m.contains("samsung") -> MakerSteps("Samsung", listOf(
            "Settings > Apps > Companion > Battery: choose Unrestricted.",
            "Settings > Battery > Background usage limits: make sure Companion is not under Sleeping apps or Deep sleeping apps, and add it to Never sleeping apps.",
            "Turn off Put unused apps to sleep on the same screen if Companion keeps landing back in the sleeping list.",
        ))
        m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> MakerSteps("Xiaomi", listOf(
            "Settings > Apps > Manage apps > Companion > Autostart: turn it on.",
            "On the same screen, Battery saver (or Battery): choose No restrictions.",
            "Open recent apps, long-press Companion and tap the lock so it isn't cleared.",
        ), listOf(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))))
        m.contains("oneplus") || m.contains("oppo") || m.contains("realme") -> MakerSteps(maker.replaceFirstChar { it.uppercase() }, listOf(
            "Settings > Apps > Companion > Battery usage: turn on Allow background activity (and Allow auto launch if it's there).",
            "Settings > Battery > More settings: turn off Optimise battery use for Companion if the option is listed.",
            "Open recent apps and lock Companion so it isn't cleared.",
        ))
        m.contains("vivo") || m.contains("iqoo") -> MakerSteps("Vivo", listOf(
            "Settings > Battery > Background power consumption management: set Companion to Allow high background power consumption.",
            "i Manager (or Settings > Apps) > Autostart: turn it on for Companion.",
        ))
        m.contains("huawei") || m.contains("honor") -> MakerSteps(maker.replaceFirstChar { it.uppercase() }, listOf(
            "Settings > Battery > App launch: find Companion, turn off Manage automatically, then turn on Auto-launch, Secondary launch and Run in background.",
        ))
        m.contains("google") || m.contains("motorola") || m.contains("nokia") -> MakerSteps(maker.replaceFirstChar { it.uppercase() }, listOf(
            "The three switches above are usually enough on this phone.",
        ))
        else -> MakerSteps(maker.replaceFirstChar { it.uppercase() }, listOf(
            "Look in Settings > Apps > Companion > Battery for an Unrestricted or Allow background activity option, and for Autostart if your phone has it.",
        ))
    }
}

/**
 * The one-time setup that lets messages it writes first arrive on time with the app closed:
 * unrestricted battery use, exact alarms, notifications, and the maker's own battery saver.
 */
@SuppressLint("BatteryLife")
@Composable
fun PhoneSetupScreen(app: CompanionApp, onBack: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000L); tick++ } }
    val ready = remember(tick) { phoneReady(app) }
    ChoicesScreen("Phone setup", onBack = onBack, actions = {
        Button(onClick = {
            if (ready) {
                app.store.put(KEY_PHONE_SETUP_DONE, "1")
                OutreachAlarm.schedule(app)
            } else {
                app.store.put(KEY_PHONE_NOT_NOW, "1")
            }
            onBack()
        }) { Text(if (ready) "Done" else "Done for now") }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            PhoneSetupSteps(app)
        }
    }
}

/** The four phone setup steps: battery, on-time alarms, notifications and the maker's battery saver, rechecked while shown. */
@SuppressLint("BatteryLife")
@Composable
fun PhoneSetupSteps(app: CompanionApp) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val battery = remember(tick) { batteryUnrestricted(context) }
    val exact = remember(tick) { OutreachAlarm.canExact(context) }
    val notify = remember(tick) { Notifier.canNotify(context) }
    val maker = remember { makerSteps(Build.MANUFACTURER ?: "your phone") }
    Column(Modifier.fillMaxWidth()) {
            Note("When they text you first, the message is written ahead and arrives by a timer on this phone. " +
                "Android and ${maker.name}'s battery saver can hold that timer back, so these switches let it arrive on time with the app closed.")

            Section("1. Battery")
            Note(if (battery) "Done: battery use is unrestricted." else "Not yet: Android may delay their messages to save battery.")
            if (!battery) OutlinedButton(onClick = {
                open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails(context))
            }) { Text("Allow unrestricted battery use") }

            Section("2. On-time alarms")
            Note(if (exact) "Done: messages can arrive at the planned minute." else "Not yet: messages may arrive up to an hour late.")
            if (!exact && Build.VERSION.SDK_INT >= 31) OutlinedButton(onClick = {
                open(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")), appDetails(context))
            }) { Text("Allow alarms and reminders") }

            Section("3. Notifications")
            Note(if (notify) "Done: you'll see their messages when the app is closed." else "Not yet: their messages will wait silently in the chat.")
            if (!notify) OutlinedButton(onClick = {
                open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    appDetails(context))
            }) { Text("Turn on notifications") }

            Section("4. ${maker.name}'s battery saver")
            Note("This phone reports its maker as ${Build.MANUFACTURER}. Menu names differ a little between versions.")
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(12.dp)) {
                    maker.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 3.dp)) }
                }
            }
            OutlinedButton(onClick = { open(context, *(maker.extra + appDetails(context)).toTypedArray()) }) {
                Text("Open Companion's app settings")
            }

            Section("Test it")
            Note("To test it, close the app and wait for their next planned message. Settings > Messages they start shows when the last one went and what was let go.")
        }
}
