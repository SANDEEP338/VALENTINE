package app.wristline

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.wear.compose.material3.AppScaffold
import app.wristline.apple.MediaCommand
import app.wristline.apple.NowPlaying
import app.wristline.apple.PhoneNotification
import app.wristline.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders each screen at the smaller Watch6 Classic size, into build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w203dp-h203dp-small-notlong-round-watch-340dpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent { WristlineTheme { AppScaffold { content() } } }
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val song = NowPlaying("Music", "A Fairly Long Song Title", "Some Artist", playing = true, volume = 0.6f)

    @Test fun access() = shoot("access") { BluetoothAccessScreen {} }
    @Test fun pairing() = shoot("pairing") { PairingScreen(null) }
    @Test fun home() {
        var found = 0
        shoot("home") { HomeScreen(LinkState(true, true, true, true), song, null, {}, { found++ }, {}) }
        rule.onNodeWithText("Find iPhone").performClick()
        assertEquals(1, found)
    }
    @Test fun away() = shoot("away") {
        HomeScreen(LinkState(everPaired = true), NowPlaying(), Permission("Show notifications", "So iPhone alerts can appear", emptyList()), {}, {}, {})
    }
    @Test fun music() {
        val sent = mutableListOf<MediaCommand>()
        shoot("music") { MusicScreen(song, { sent += it }) }
        rule.onNodeWithContentDescription("Pause").performClick()
        rule.onNodeWithContentDescription("Next track").performClick()
        assertEquals(listOf(MediaCommand.TOGGLE, MediaCommand.NEXT), sent)
    }
    @Test fun call() {
        var answered = false
        shoot("call") { CallScreen(PhoneNotification(1, "", "", "Alex Rivera", "", "", 1, false, false, "Answer", "Decline"), { answered = true }, {}) }
        rule.onNodeWithContentDescription("Answer").performClick()
        assertEquals(true, answered)
    }
}
