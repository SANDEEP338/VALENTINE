package app.wristline

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import app.wristline.apple.PhoneNotification
import app.wristline.health.HealthQueue
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val texts get() = manager.activeNotifications.filter { it.tag == "phone" }.map { it.notification.extras.getString("android.title") }

    private fun note(uid: Int, appId: String, category: Int = 4) =
        PhoneNotification(uid, appId, "App", "n$uid", "", "hi", category, false, false, null, "Clear")

    @Test fun serviceFiltersShowsAndClears() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, *Permissions.bluetooth.toTypedArray())
        val service = Robolectric.buildService(LinkService::class.java).create().get()
        service.onMessage("""{"t":"prefs","notify":true,"calls":true,"health":true,"blocked":["bad.app"]}""".toByteArray())
        service.onNotification(note(1, "good.app"))
        service.onNotification(note(2, "bad.app"))
        assertEquals(listOf("n1"), texts)
        service.onNotification(note(3, "phone", category = 1))
        assertEquals(3, AppState.call.value?.uid)
        service.onRemoved(3)
        assertNull(AppState.call.value)
        service.onSessionStart()
        assertTrue(texts.isEmpty())

        service.onMessage("""{"t":"prefs","notify":false,"calls":false}""".toByteArray())
        service.onNotification(note(4, "good.app")); service.onNotification(note(5, "phone", category = 1))
        assertTrue(texts.isEmpty())
        assertNull(AppState.call.value)
        shadowOf(Looper.getMainLooper()).idle()
        service.onDestroy()
    }

    @Test fun healthQueueKeepsRowsUntilConfirmed() {
        val q = HealthQueue.get(app)
        repeat(5) { q.add("steps", 100L + it, 101L + it, 10.0) }
        val first = q.next(3)
        assertEquals(3, first.size)
        assertEquals(first, q.next(3))
        q.deleteUpTo(first.last().id)
        val rest = q.next(10)
        assertEquals(2, rest.size)
        q.deleteUpTo(rest.last().id)
        q.add("hr", 1, 1, 60.0)
        assertTrue("ids are never reused", q.next(1).single().id > rest.last().id)
    }
}
