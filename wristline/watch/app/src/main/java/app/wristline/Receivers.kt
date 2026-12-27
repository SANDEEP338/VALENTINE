package app.wristline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Buttons on notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uid = intent.getIntExtra(UID, 0)
        val service = LinkService.running ?: return
        when (intent.action) {
            POSITIVE -> service.act(uid, positive = true)
            NEGATIVE -> service.act(uid, positive = false)
            STOP_FIND -> service.stopFind()
        }
    }

    companion object {
        const val UID = "uid"
        const val POSITIVE = "app.wristline.POSITIVE"
        const val NEGATIVE = "app.wristline.NEGATIVE"
        const val STOP_FIND = "app.wristline.STOP_FIND"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            LinkService.start(context)
        }
    }
}
