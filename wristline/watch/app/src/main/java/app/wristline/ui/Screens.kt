package app.wristline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import app.wristline.LinkState
import app.wristline.R
import app.wristline.apple.MediaCommand
import app.wristline.apple.NowPlaying
import app.wristline.apple.PhoneNotification

data class Permission(val label: String, val why: String, val list: List<String>)

@Composable
private fun FullButton(label: String, detail: String? = null, icon: Int? = null, onClick: () -> Unit) = FilledTonalButton(
    onClick, Modifier.fillMaxWidth(),
    icon = icon?.let { { Icon(painterResource(it), null, Modifier.size(24.dp)) } },
    secondaryLabel = detail?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }

/** Nothing works without Bluetooth, so this comes first and alone. */
@Composable
fun BluetoothAccessScreen(onAllow: () -> Unit) = Message(
    "Connect to your iPhone", "Wristline needs Bluetooth access.", "Allow", onAllow,
)

@Composable
fun PairingScreen(error: String?) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    BezelTicks(0f, Modifier.fillMaxSize())
    Column(Modifier.padding(horizontal = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (error == null) CircularProgressIndicator(Modifier.size(28.dp))
        Spacer(Modifier.height(10.dp))
        Text(if (error == null) "Ready to pair" else "Can't pair yet", style = MaterialTheme.typography.titleMedium)
        Text(
            error ?: "Open Wristline on your iPhone and tap Find my watch.",
            Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun HomeScreen(
    link: LinkState, media: NowPlaying, permission: Permission?,
    onMusic: () -> Unit, onFind: () -> Unit, onPermission: (Permission) -> Unit,
) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(list) { padding ->
        TransformingLazyColumn(Modifier.fillMaxSize(), list, padding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (link.connected) "iPhone connected" else "iPhone not here", style = MaterialTheme.typography.titleMedium)
                    Text(
                        link.error ?: when {
                            !link.connected -> "Waiting to reconnect"
                            !link.ancs -> "Notifications are off on the iPhone"
                            else -> "Notifications on"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (link.connected) {
                if (link.ams) item { FullButton("Music", media.title.ifBlank { "Nothing playing" }, R.drawable.ic_music, onMusic) }
                item {
                    FullButton(
                        if (link.findingPhone) "Stop ringing" else "Find iPhone",
                        if (link.findingPhone) "Your iPhone is alerting" else null, R.drawable.ic_phone_ring, onFind,
                    )
                }
            }
            permission?.let { item { FullButton(it.label, it.why) { onPermission(it) } } }
        }
    }
}

@Composable
fun MusicScreen(now: NowPlaying, onCommand: (MediaCommand) -> Unit, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize(), Alignment.Center) {
        BezelTicks(now.volume ?: 0f, Modifier.fillMaxSize()) // the ring shows the volume the bezel sets
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                now.title.ifBlank { "Nothing playing" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
            )
            Text(
                now.artist.ifBlank { if (now.title.isBlank()) "Start something on your iPhone" else now.player },
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ onCommand(MediaCommand.PREVIOUS) }, Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_prev), "Previous track")
                }
                FilledIconButton({ onCommand(MediaCommand.TOGGLE) }, Modifier.size(56.dp)) {
                    Icon(painterResource(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play), if (now.playing) "Pause" else "Play")
                }
                FilledTonalIconButton({ onCommand(MediaCommand.NEXT) }, Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_next), "Next track")
                }
            }
        }
    }

@Composable
fun CallScreen(call: PhoneNotification, onAnswer: () -> Unit, onDecline: () -> Unit) =
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(Modifier.padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Incoming call", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(
                call.title.ifBlank { "Unknown caller" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                FilledIconButton(
                    onDecline, Modifier.size(60.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(Color(0xFFC8453B), Color.White),
                ) { Icon(painterResource(R.drawable.ic_close), "Decline") }
                FilledIconButton(
                    onAnswer, Modifier.size(60.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(Color(0xFF2F8F5B), Color.White),
                ) { Icon(painterResource(R.drawable.ic_check), "Answer") }
            }
        }
    }

@Composable
private fun Message(title: String, text: String, button: String, onClick: () -> Unit) =
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        BezelTicks(0f, Modifier.fillMaxSize())
        Column(Modifier.padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            Text(
                text, Modifier.padding(vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick, colors = ButtonDefaults.buttonColors()) { Text(button) }
        }
    }
