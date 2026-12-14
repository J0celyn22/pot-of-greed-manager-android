package io.github.j0celyn22.potofgreedmanager

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.j0celyn22.potofgreedmanager.pipeline.ClassifierModel
import io.github.j0celyn22.potofgreedmanager.pipeline.DetectorModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * ONNX Runtime adapters for the pure Kotlin pipeline. Settings retained by the phone spike (Redmi Note 13 Pro+):
 * CPU provider, 2 intra-op threads, thread spinning off (with 2 sessions alive, spinning made a pair 3x slower).
 */
class OnnxModels(detectorFile: File, classifierFile: File) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val detectorRunner = SessionRunner(environment, detectorFile, longArrayOf(1, 3, 640, 640))
    private val classifierRunner = SessionRunner(environment, classifierFile, longArrayOf(1, 3, 224, 224))

    /** Duration of the last model run (tensor copy + inference + output copy), for the HUD. */
    val detectorMillis: Long
        get() = detectorRunner.lastMillis
    val classifierMillis: Long
        get() = classifierRunner.lastMillis

    val detector = DetectorModel { blob -> detectorRunner.run(blob) }
    val classifier = ClassifierModel { input -> classifierRunner.run(input) }

    override fun close() {
        detectorRunner.close()
        classifierRunner.close()
    }

    private class SessionRunner(
        private val environment: OrtEnvironment,
        modelFile: File,
        private val inputShape: LongArray,
    ) : AutoCloseable {
        private val session: OrtSession
        private val inputName: String
        private val inputBuffer: FloatBuffer

        @Volatile
        var lastMillis = 0L
            private set

        init {
            val options = OrtSession.SessionOptions()
            options.setIntraOpNumThreads(2)
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            session = options.use { environment.createSession(modelFile.absolutePath, it) }
            inputName = session.inputNames.first()
            inputBuffer = ByteBuffer.allocateDirect(inputShape.fold(1L) { product, size -> product * size }.toInt() * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
        }

        @Synchronized
        fun run(input: FloatArray): FloatArray {
            val start = System.nanoTime()
            inputBuffer.clear()
            inputBuffer.put(input)
            inputBuffer.rewind()
            OnnxTensor.createTensor(environment, inputBuffer, inputShape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val output = (result.get(0) as OnnxTensor).floatBuffer
                    val values = FloatArray(output.remaining())
                    output.get(values)
                    lastMillis = (System.nanoTime() - start) / 1_000_000
                    return values
                }
            }
        }

        override fun close() {
            session.close()
        }
    }
}
