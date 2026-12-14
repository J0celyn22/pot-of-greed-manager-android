package io.github.j0celyn22.potofgreedmanager.scan

/** One configuration of the battery benchmark. cameraOn = false means "screen only". */
class BenchmarkStep(
    val name: String,
    val cameraOn: Boolean,
    val bindAnalysis: Boolean,
    val capFrameRate: Boolean,
    val analysisWidth: Int,
    val analysisHeight: Int,
    val mode: ScanMode,
    val adaptive: Boolean = true,
)

/** Cumulative readings taken by the app (charge counter in uAh, counters since the engine was created). */
class Measurements(
    val chargeMicroAmpHours: Long,
    val temperatureCelsius: Double,
    val detectorRuns: Int,
    val framesProcessed: Int,
    val frameMillisSum: Long,
    val framesDelivered: Int = 0,
    val calmFrames: Int = 0,
    val changedFrames: Int = 0,
)

class StepResult(
    val name: String,
    val seconds: Double,
    val drainMicroAmpHours: Long,
    val temperatureStart: Double,
    val temperatureEnd: Double,
    val detectorRuns: Int,
    val meanFrameMillis: Double,
    val deliveredFps: Double = 0.0,
    val calmPercent: Double = 0.0,
    val changedPercent: Double = 0.0,
) {
    val averageMilliAmps: Double
        get() = if (seconds > 0) drainMicroAmpHours / 1000.0 / (seconds / 3600.0) else 0.0

    fun line(): String {
        return ("%s | %.0f s | drain %d uAh = %.0f mA | %.1f -> %.1f C | detector runs %d | frame %.0f ms" +
            " | delivered %.1f fps | calm %.0f%% | scene changed %.0f%%").format(
            name, seconds, drainMicroAmpHours, averageMilliAmps, temperatureStart, temperatureEnd, detectorRuns, meanFrameMillis,
            deliveredFps, calmPercent, changedPercent,
        )
    }
}

/**
 * Runs the steps one after the other, each for stepMillis. The first settleMillis of a step is not measured (camera
 * start-up, counter lag). Pure logic: the app feeds it the clock and the readings once a second and applies
 * currentStep when update() returns true.
 */
class BenchmarkRunner(val steps: List<BenchmarkStep>, private val stepMillis: Long, private val settleMillis: Long) {
    var stepIndex = 0
        private set
    val results = ArrayList<StepResult>()
    val finished: Boolean
        get() = stepIndex >= steps.size
    val currentStep: BenchmarkStep?
        get() = steps.getOrNull(stepIndex)

    private var stepStartMillis = 0L
    private var baselineMillis = 0L
    private var baseline: Measurements? = null

    fun start(nowMillis: Long) {
        stepIndex = 0
        results.clear()
        stepStartMillis = nowMillis
        baseline = null
    }

    /** True when the step changed or the benchmark finished (the app must then apply currentStep). */
    fun update(nowMillis: Long, measurements: Measurements): Boolean {
        if (finished) {
            return false
        }
        if (baseline == null && nowMillis - stepStartMillis >= settleMillis) {
            baseline = measurements
            baselineMillis = nowMillis
        }
        if (nowMillis - stepStartMillis < stepMillis) {
            return false
        }
        val start = baseline ?: measurements
        val frames = measurements.framesProcessed - start.framesProcessed
        val delivered = measurements.framesDelivered - start.framesDelivered
        results.add(
            StepResult(
                name = steps[stepIndex].name,
                seconds = (nowMillis - (if (baseline == null) stepStartMillis else baselineMillis)) / 1000.0,
                drainMicroAmpHours = start.chargeMicroAmpHours - measurements.chargeMicroAmpHours,
                temperatureStart = start.temperatureCelsius,
                temperatureEnd = measurements.temperatureCelsius,
                detectorRuns = measurements.detectorRuns - start.detectorRuns,
                meanFrameMillis = if (frames > 0) (measurements.frameMillisSum - start.frameMillisSum).toDouble() / frames else 0.0,
                deliveredFps = delivered / ((nowMillis - (if (baseline == null) stepStartMillis else baselineMillis)) / 1000.0),
                calmPercent = if (delivered > 0) 100.0 * (measurements.calmFrames - start.calmFrames) / delivered else 0.0,
                changedPercent = if (delivered > 0) 100.0 * (measurements.changedFrames - start.changedFrames) / delivered else 0.0,
            ),
        )
        stepIndex++
        stepStartMillis = nowMillis
        baseline = null
        return true
    }

    fun remainingMillis(nowMillis: Long): Long {
        val remainingSteps = steps.size - stepIndex - 1
        return maxOf(0L, stepMillis - (nowMillis - stepStartMillis)) + maxOf(0, remainingSteps) * stepMillis
    }

    fun report(): String {
        return results.joinToString("\n") { it.line() }
    }
}
