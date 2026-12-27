package app.wristline

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.NotificationManager.IMPORTANCE_LOW
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.wristline.apple.PhoneNotification

/** Shows iPhone notifications as watch notifications. */
@SuppressLint("MissingPermission") // checked in post()
object Presenter {
    private const val TAG_PHONE = "phone"
    private const val ALERTS = "alerts"
    private const val QUIET = "quiet"
    private const val CALLS = "calls"
    private const val LINK = "link"
    private const val FIND = "find"
    const val LINK_ID = 1
    private const val FIND_ID = 2

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun channel(id: String, name: String, importance: Int, vibrate: Boolean = false) =
            manager.createNotificationChannel(NotificationChannel(id, name, importance).apply { enableVibration(vibrate) })
        channel(ALERTS, "iPhone notifications", IMPORTANCE_HIGH, vibrate = true)
        channel(QUIET, "Silent iPhone notifications", IMPORTANCE_LOW)
        channel(CALLS, "iPhone calls", IMPORTANCE_HIGH, vibrate = true)
        channel(LINK, "Connection", IMPORTANCE_LOW)
        channel(FIND, "Find my watch", IMPORTANCE_HIGH)
    }

    fun show(context: Context, n: PhoneNotification) {
        // Notifications from before we connected are listed without buzzing the wrist.
        val quiet = n.silent || n.preexisting
        val body = listOf(n.subtitle, n.message).filter { it.isNotBlank() }.joinToString("\n")
        val b = NotificationCompat.Builder(context, if (n.isIncomingCall) CALLS else if (quiet) QUIET else ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(n.title.ifBlank { n.appName.ifBlank { "iPhone" } })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSubText(n.appName.ifBlank { null })
            .setLocalOnly(true)
            .setOnlyAlertOnce(true)
            .setColor(0xFFE8B04B.toInt())
        n.positive?.let { b.addAction(R.drawable.ic_check, it, action(context, n.uid, ActionReceiver.POSITIVE)) }
        n.negative?.let { b.addAction(R.drawable.ic_close, it, action(context, n.uid, ActionReceiver.NEGATIVE)) }
        if (n.isIncomingCall) {
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            b.setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(open).setFullScreenIntent(open, true)
        } else if (n.negative != null) {
            // Swiping it away here clears it on the iPhone too.
            b.setDeleteIntent(action(context, n.uid, ActionReceiver.NEGATIVE))
        }
        post(context, TAG_PHONE, n.uid, b.build())
    }

    fun remove(context: Context, uid: Int) = NotificationManagerCompat.from(context).cancel(TAG_PHONE, uid)

    /** Ids from an earlier session mean nothing to iOS, so stale notifications go. */
    fun removeAll(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG_PHONE }.forEach { manager.cancel(TAG_PHONE, it.id) }
    }

    fun link(context: Context, text: String): Notification = NotificationCompat.Builder(context, LINK)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("Wristline").setContentText(text)
        .setOngoing(true).setLocalOnly(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    fun updateLink(context: Context, text: String) = post(context, null, LINK_ID, link(context, text))

    fun find(context: Context, on: Boolean) {
        if (!on) return NotificationManagerCompat.from(context).cancel(FIND_ID)
        val stop = action(context, 0, ActionReceiver.STOP_FIND)
        val n = NotificationCompat.Builder(context, FIND).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Found it?").setContentText("Your iPhone is ringing this watch.")
            .setLocalOnly(true).setDeleteIntent(stop).addAction(R.drawable.ic_check, "Stop", stop).build()
        post(context, null, FIND_ID, n)
    }

    private fun post(context: Context, tag: String?, id: Int, n: Notification) {
        if (Permissions.has(context, POST_NOTIFICATIONS)) NotificationManagerCompat.from(context).notify(tag, id, n)
    }

    private fun action(context: Context, uid: Int, what: String) = PendingIntent.getBroadcast(
        context, uid, Intent(context, ActionReceiver::class.java).setAction(what).putExtra(ActionReceiver.UID, uid),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
