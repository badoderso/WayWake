// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import app.waywake.model.AltitudeSample

/**
 * Barometric altitude tracker based on [Sensor.TYPE_PRESSURE].
 * Raw pressure is exponentially smoothed (alpha = 0.25) and converted to
 * altitude via [SensorManager.getAltitude]. Samples are kept in a bounded
 * 90-second ring buffer (thread-safe via synchronized).
 * GPS altitude is only recorded as a fallback when no fresh (< 10 s)
 * barometer sample is available.
 */
class AltitudeTracker(context: Context) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)

    val hasBarometer: Boolean
        get() = pressureSensor != null

    private var smoothedHpa: Float? = null
    private var lastBarometerSampleMs: Long = 0L
    private val samples = mutableListOf<AltitudeSample>()
    private val lock = Any()

    fun start() {
        val sensor = pressureSensor ?: return
        smoothedHpa = null
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        synchronized(lock) {
            samples.clear()
            lastBarometerSampleMs = 0L
        }
        smoothedHpa = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_PRESSURE) return
        val hpa = event.values[0]
        if (!hpa.isFinite()) return
        val previous = smoothedHpa
        val smoothed = if (previous == null) hpa else previous + SMOOTHING_ALPHA * (hpa - previous)
        smoothedHpa = smoothed
        val altitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, smoothed)
        if (!altitude.isFinite()) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            samples.add(AltitudeSample(timestampMs = now, altitudeMeters = altitude.toDouble(), isBarometric = true))
            lastBarometerSampleMs = now
            pruneLocked(now)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // not needed
    }

    /**
     * Records a GPS altitude fix as fallback. Ignored when a barometer sample
     * younger than 10 s exists (barometer is the preferred source).
     */
    fun recordGpsAltitude(altitudeMeters: Double, timestampMs: Long) {
        if (!altitudeMeters.isFinite()) return
        synchronized(lock) {
            if (timestampMs - lastBarometerSampleMs < BAROMETER_FRESH_MS) return
            samples.add(AltitudeSample(timestampMs = timestampMs, altitudeMeters = altitudeMeters, isBarometric = false))
            pruneLocked(timestampMs)
        }
    }

    /** Returns a snapshot of all samples within the 90-second window ending at [nowMs]. */
    fun getSamples(nowMs: Long): List<AltitudeSample> = synchronized(lock) {
        pruneLocked(nowMs)
        samples.toList()
    }

    /** Returns the newest altitude within the window, or null when empty. */
    fun getCurrentAltitude(nowMs: Long): Double? = synchronized(lock) {
        pruneLocked(nowMs)
        samples.lastOrNull()?.altitudeMeters
    }

    private fun pruneLocked(nowMs: Long) {
        val cutoff = nowMs - WINDOW_MS
        while (samples.isNotEmpty() && samples.first().timestampMs < cutoff) {
            samples.removeAt(0)
        }
    }

    private companion object {
        const val SMOOTHING_ALPHA = 0.25f
        const val WINDOW_MS = 90_000L
        const val BAROMETER_FRESH_MS = 10_000L
    }
}
