package app.wristline.health

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.BODY_SENSORS
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import app.wristline.LinkService
import app.wristline.Permissions
import app.wristline.Settings
import java.time.Duration
import java.time.Instant

/** Receives steps, distance and heart rate from the watch in batches, without keeping sensors on. */
class PassiveService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        if (!Settings(this).prefs.health) return
        val boot = Instant.now().minusMillis(SystemClock.elapsedRealtime())
        val queue = HealthQueue.get(this)
        fun at(sinceBoot: Duration) = boot.plus(sinceBoot).epochSecond

        dataPoints.getData(DataType.STEPS).forEach {
            if (it.value > 0) queue.add("steps", at(it.startDurationFromBoot), at(it.endDurationFromBoot), it.value.toDouble())
        }
        dataPoints.getData(DataType.DISTANCE).forEach {
            if (it.value > 0) queue.add("distance", at(it.startDurationFromBoot), at(it.endDurationFromBoot), it.value)
        }
        // Heart rate can arrive every second; one average a minute is plenty for a daily chart.
        dataPoints.getData(DataType.HEART_RATE_BPM).filter { it.value > 0 }
            .groupBy { at(it.timeDurationFromBoot) / 60 }
            .forEach { (minute, points) ->
                queue.add("hr", minute * 60, minute * 60, points.map { it.value }.average())
            }
        LinkService.running?.healthArrived()
    }

    companion object {
        /** Safe to call again whenever permissions or preferences change. */
        fun register(context: Context) {
            val client = HealthServices.getClient(context).passiveMonitoringClient
            val types = buildSet {
                if (Permissions.has(context, ACTIVITY_RECOGNITION)) {
                    add(DataType.STEPS)
                    add(DataType.DISTANCE)
                }
                if (Permissions.has(context, BODY_SENSORS)) add(DataType.HEART_RATE_BPM)
            }
            val result = if (types.isEmpty() || !Settings(context).prefs.health) {
                client.clearPassiveListenerServiceAsync()
            } else {
                client.setPassiveListenerServiceAsync(
                    PassiveService::class.java, PassiveListenerConfig.builder().setDataTypes(types).build(),
                )
            }
            result.addListener({
                runCatching { result.get() }.onFailure { Log.w("PassiveService", "health registration failed", it) }
            }, context.mainExecutor)
        }
    }
}
