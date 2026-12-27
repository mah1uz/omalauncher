package dev.omalauncher.system

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Region
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.TimeUnit

fun Context.createChannel(
    id: String,
    name: String,
    importance: Int,
) {
    if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id, name, importance))
}

fun Context.notificationBuilder(channel: String): Notification.Builder =
    if (Build.VERSION.SDK_INT >= 26) {
        Notification.Builder(this, channel)
    } else {
        @Suppress("DEPRECATION")
        Notification.Builder(this)
    }

fun Activity.keepClearedFocus() {
    if (Build.VERSION.SDK_INT >= 28) return
    findViewById<ViewGroup>(android.R.id.content).apply {
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }
}

fun Context.isDefaultHome(): Boolean =
    if (Build.VERSION.SDK_INT >= 29) {
        getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    } else {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName == packageName
    }

fun Context.canAskHomeRole(): Boolean = Build.VERSION.SDK_INT < 29 || getSystemService(RoleManager::class.java).isRoleAvailable(RoleManager.ROLE_HOME)

fun Context.homeRoleIntent(): Intent =
    if (Build.VERSION.SDK_INT >= 29) {
        getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)
    } else {
        Intent(Settings.ACTION_HOME_SETTINGS)
    }

fun Context.isDefaultAssistant(): Boolean =
    if (Build.VERSION.SDK_INT >= 29) {
        getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
    } else {
        Settings.Secure.getString(contentResolver, "assistant")?.startsWith("$packageName/") == true
    }

val AccessibilityNodeInfo.showsHint: Boolean get() = Build.VERSION.SDK_INT >= 26 && isShowingHintText

val AccessibilityNodeInfo.hint: CharSequence? get() = if (Build.VERSION.SDK_INT >= 26) hintText else null

fun Canvas.clipOut(path: Path) {
    if (Build.VERSION.SDK_INT >= 26) {
        clipOutPath(path)
    } else {
        @Suppress("DEPRECATION")
        clipPath(path, Region.Op.DIFFERENCE)
    }
}

fun Process.running(): Boolean =
    try {
        exitValue()
        false
    } catch (_: IllegalThreadStateException) {
        true
    }

fun Process.awaitExit(
    time: Long,
    unit: TimeUnit,
): Boolean {
    val end = System.nanoTime() + unit.toNanos(time)
    while (running()) {
        if (System.nanoTime() >= end) return false
        Thread.sleep(20)
    }
    return true
}
