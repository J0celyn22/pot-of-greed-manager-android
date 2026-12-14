package io.github.j0celyn22.potofgreedmanager.pipeline

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Oriented box: centre, size and angle (radians) in some pixel space. */
class OrientedBox(val centerX: Float, val centerY: Float, val width: Float, val height: Float, val angle: Float)

/** One detector output row: box in 640-px letterbox space, class index and confidence. */
class RawDetection(val box: OrientedBox, val classIndex: Int, val confidence: Float)

/**
 * Detector post-processing.
 * SRC: ultralytics utils/nms.py non_max_suppression(rotated=True) on the raw ONNX output, then
 * models/yolo/obb/predict.py construct_result + ops.scale_boxes, ops.xywhr2xyxyxyxy.
 * Everything in float32 like the numpy reference. Not ported (no effect for this model, see SRC):
 * the MAX_NMS=30000 pre-NMS cut (the output has only 8400 anchors).
 */
object ObbDecoder {
    const val CONF_THRES = 0.25f
    const val IOU_THRES = 0.5f
    const val MAX_DET = 300
    const val CHANNELS = 6
    const val ANCHORS = 8400
    private const val MAX_WH = 7680f
    private const val EPS = 1e-7f

    /**
     * raw = flattened (1, 6, 8400) float32 = [cx, cy, w, h, class scores..., angle] per anchor, channel-major.
     * Returns the kept detections sorted by descending confidence (at most MAX_DET).
     */
    fun decode(raw: FloatArray, confThres: Float = CONF_THRES, iouThres: Float = IOU_THRES): List<RawDetection> {
        require(raw.size == CHANNELS * ANCHORS) { "unexpected detector output size ${raw.size}" }
        val classCount = CHANNELS - 5
        val candidates = ArrayList<RawDetection>()
        for (anchor in 0 until ANCHORS) {
            var bestScore = raw[4 * ANCHORS + anchor]
            var bestClass = 0
            for (classIndex in 1 until classCount) {
                val score = raw[(4 + classIndex) * ANCHORS + anchor]
                if (score > bestScore) {
                    bestScore = score
                    bestClass = classIndex
                }
            }
            if (bestScore > confThres) {
                val box = OrientedBox(
                    centerX = raw[anchor],
                    centerY = raw[ANCHORS + anchor],
                    width = raw[2 * ANCHORS + anchor],
                    height = raw[3 * ANCHORS + anchor],
                    angle = raw[(CHANNELS - 1) * ANCHORS + anchor],
                )
                candidates.add(RawDetection(box, bestClass, bestScore))
            }
        }
        if (candidates.isEmpty()) {
            return emptyList()
        }
        val ordered = candidates.sortedByDescending { it.confidence }   // stable, like argsort(kind="stable")
        val kept = fastNms(ordered, iouThres)
        return kept.take(MAX_DET)
    }

    /**
     * SRC: utils/nms.py TorchNMS.fast_nms(use_triu=True, iou_func=batch_probiou). NOT greedy NMS: a box is dropped
     * if ANY better-scored box overlaps it above the threshold, even if that better box is itself dropped.
     * `ordered` must already be sorted by descending confidence. Class offset (agnostic_nms=False) is applied
     * to the centres like the reference.
     */
    private fun fastNms(ordered: List<RawDetection>, iouThres: Float): List<RawDetection> {
        val count = ordered.size
        val centerX = FloatArray(count)
        val centerY = FloatArray(count)
        val covarianceA = FloatArray(count)
        val covarianceB = FloatArray(count)
        val covarianceC = FloatArray(count)
        for (index in 0 until count) {
            val detection = ordered[index]
            val offset = detection.classIndex * MAX_WH
            val box = detection.box
            centerX[index] = box.centerX + offset
            centerY[index] = box.centerY + offset
            // SRC: utils/metrics.py _get_covariance_matrix (floor=0)
            val a = box.width * box.width / 12f
            val b = box.height * box.height / 12f
            val cosine = cos(box.angle)
            val sine = sin(box.angle)
            covarianceA[index] = a * (cosine * cosine) + b * (sine * sine)
            covarianceB[index] = a * (sine * sine) + b * (cosine * cosine)
            covarianceC[index] = (a - b) * cosine * sine
        }
        val kept = ArrayList<RawDetection>()
        for (second in 0 until count) {
            var suppressed = false
            for (first in 0 until second) {
                val iou = probabilisticIou(
                    centerX[first], centerY[first], covarianceA[first], covarianceB[first], covarianceC[first],
                    centerX[second], centerY[second], covarianceA[second], covarianceB[second], covarianceC[second],
                )
                if (iou > iouThres) {
                    suppressed = true
                    break
                }
            }
            if (!suppressed) {
                kept.add(ordered[second])
            }
        }
        return kept
    }

    /** SRC: utils/metrics.py batch_probiou, for one pair (first = o1, second = o2). */
    private fun probabilisticIou(
        x1: Float, y1: Float, a1: Float, b1: Float, c1: Float,
        x2: Float, y2: Float, a2: Float, b2: Float, c2: Float,
    ): Float {
        val sumA = a1 + a2
        val sumB = b1 + b2
        val sumC = c1 + c2
        val denominator = sumA * sumB - sumC * sumC
        val term1 = ((sumA * ((y1 - y2) * (y1 - y2)) + sumB * ((x1 - x2) * (x1 - x2))) / (denominator + EPS)) * 0.25f
        val term2 = ((sumC * (x2 - x1) * (y1 - y2)) / (denominator + EPS)) * 0.5f
        val determinant1 = maxOf(a1 * b1 - c1 * c1, 0f)
        val determinant2 = maxOf(a2 * b2 - c2 * c2, 0f)
        val term3 = ln(denominator / (4f * sqrt(determinant1 * determinant2) + EPS) + EPS) * 0.5f
        val distance = (term1 + term2 + term3).coerceIn(EPS, 100f)
        return 1f - sqrt(1f - exp(-distance) + EPS)
    }

    /**
     * SRC: models/yolo/obb/predict.py construct_result + ops.scale_boxes(xywh=True): 640-space -> original frame.
     * The angle is left untouched (no regularize_rboxes in 8.4.220's OBBPredictor).
     */
    fun toOriginalFrame(detection: RawDetection, letterbox: Letterbox.Result): OrientedBox {
        val box = detection.box
        return OrientedBox(
            centerX = (box.centerX - letterbox.padX) / letterbox.gainX,
            centerY = (box.centerY - letterbox.padY) / letterbox.gainY,
            width = box.width / letterbox.gainX,
            height = box.height / letterbox.gainY,
            angle = box.angle,
        )
    }

    /**
     * SRC: ops.xywhr2xyxyxyxy. 8 floats [x1, y1, ..., x4, y4]. Order matters for the crop warp:
     * pt1 = (+w/2, +h/2), pt2 = (+w/2, -h/2), pt3 = (-w/2, -h/2), pt4 = (-w/2, +h/2) in the box frame.
     */
    fun corners(box: OrientedBox): FloatArray {
        val cosine = cos(box.angle)
        val sine = sin(box.angle)
        val v1x = box.width / 2 * cosine
        val v1y = box.width / 2 * sine
        val v2x = -box.height / 2 * sine
        val v2y = box.height / 2 * cosine
        return floatArrayOf(
            box.centerX + v1x + v2x, box.centerY + v1y + v2y,
            box.centerX + v1x - v2x, box.centerY + v1y - v2y,
            box.centerX - v1x - v2x, box.centerY - v1y - v2y,
            box.centerX - v1x + v2x, box.centerY - v1y + v2y,
        )
    }
}
