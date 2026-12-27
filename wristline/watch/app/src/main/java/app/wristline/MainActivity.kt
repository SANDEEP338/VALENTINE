package app.wristline

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.BODY_SENSORS
import android.Manifest.permission.BODY_SENSORS_BACKGROUND
import android.Manifest.permission.POST_NOTIFICATIONS
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import app.wristline.apple.MediaCommand
import app.wristline.ui.BluetoothAccessScreen
import app.wristline.ui.CallScreen
import app.wristline.ui.HomeScreen
import app.wristline.ui.MusicScreen
import app.wristline.ui.PairingScreen
import app.wristline.ui.Permission
import app.wristline.ui.WristlineTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LinkService.start(this)
        setContent { WristlineTheme { AppScaffold { Main() } } }
    }

    override fun onStart() {
        super.onStart()
        // The service may still be starting; its first advertisement picks this up.
        window.decorView.post { LinkService.running?.setPairingScreenOpen(true) }
    }

    override fun onStop() {
        LinkService.running?.setPairingScreenOpen(false)
        super.onStop()
    }

    /** The next thing to ask for, in order of usefulness. */
    private fun nextPermission(): Permission? = listOf(
        Permission("Show notifications", "So iPhone alerts can appear", listOf(POST_NOTIFICATIONS)),
        Permission("Answer calls here", "Uses the watch speaker", Permissions.calls),
        Permission("Track health", "Steps and heart rate", listOf(ACTIVITY_RECOGNITION, BODY_SENSORS)),
        Permission("Heart rate all day", "Choose Allow all the time", listOf(BODY_SENSORS_BACKGROUND)),
    ).firstOrNull { !Permissions.hasAll(this, it.list) }

    @Composable
    private fun Main() {
        val link by AppState.link.collectAsStateWithLifecycle()
        val media by AppState.media.collectAsStateWithLifecycle()
        var asked by remember { mutableIntStateOf(0) } // re-reads permissions after each request
        val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            asked++
            if (LinkService.running == null) {
                LinkService.start(this)
                window.decorView.postDelayed({ LinkService.running?.setPairingScreenOpen(true) }, 500)
            } else {
                LinkService.running?.permissionsChanged()
            }
        }
        val hasBluetooth = remember(asked) { Permissions.hasAll(this, Permissions.bluetooth) }
        val permission = remember(asked) { nextPermission() }

        if (!hasBluetooth) return BluetoothAccessScreen { ask.launch(Permissions.bluetooth.toTypedArray()) }
        if (!link.everPaired) return PairingScreen(link.error)

        val nav = rememberSwipeDismissableNavController()
        SwipeDismissableNavHost(nav, "home") {
            composable("home") {
                HomeScreen(
                    link, media, permission,
                    onMusic = { nav.navigate("music") },
                    onFind = { LinkService.running?.findPhone(!link.findingPhone) },
                    onPermission = { ask.launch(it.list.toTypedArray()) },
                )
            }
            composable("music") {
                val focus = remember { FocusRequester() }
                var turned by remember { mutableFloatStateOf(0f) }
                MusicScreen(
                    media, { LinkService.running?.media(it) },
                    Modifier.onRotaryScrollEvent {
                        // One volume step per bezel click, whatever its size in pixels.
                        turned += it.verticalScrollPixels
                        if (kotlin.math.abs(turned) >= 40) {
                            LinkService.running?.media(if (turned > 0) MediaCommand.VOLUME_UP else MediaCommand.VOLUME_DOWN)
                            turned = 0f
                        }
                        true
                    }.focusRequester(focus).focusable(),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }
    }
}

/** Full-screen incoming call. Closes itself when the iPhone stops ringing. */
class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val call by AppState.call.collectAsStateWithLifecycle()
            val c = call
            if (c == null) {
                LaunchedEffect(Unit) { finish() }
            } else {
                WristlineTheme {
                    CallScreen(c, { LinkService.running?.act(c.uid, true) }, { LinkService.running?.act(c.uid, false) })
                }
            }
        }
    }
}
