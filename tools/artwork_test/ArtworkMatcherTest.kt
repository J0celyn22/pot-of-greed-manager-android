import io.github.j0celyn22.potofgreedmanager.pipeline.ArtworkEvidence
import io.github.j0celyn22.potofgreedmanager.pipeline.ArtworkMatcher
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

/** JVM test of ArtworkMatcher. Synthetic checks always; with a fixtures folder as argument (scans/<id>.png, references/<id>.jpg, cards.txt) also the real photos. */
private var checks = 0
private var failures = 0

private fun check(name: String, condition: Boolean) {
    checks++
    if (!condition) {
        failures++
        println("FAIL: $name")
    }
}

private fun noiseImage(seed: Long, width: Int, height: Int): RgbImage {
    val random = Random(seed)
    val pixels = ByteArray(width * height * 3)
    for (row in 0 until height) {
        for (column in 0 until width) {
            val blob = ((column / 12 + row / 12) * 37 + seed.toInt() * 11) % 256
            for (channel in 0 until 3) {
                pixels[(row * width + column) * 3 + channel] = ((blob * (channel + 2) + random.nextInt(20)) % 256).toByte()
            }
        }
    }
    return RgbImage(width, height, pixels)
}

private fun shifted(image: RgbImage, shiftColumns: Int, shiftRows: Int): RgbImage {
    val pixels = ByteArray(image.pixels.size)
    for (row in 0 until image.height) {
        for (column in 0 until image.width) {
            val sourceColumn = (column + shiftColumns).coerceIn(0, image.width - 1)
            val sourceRow = (row + shiftRows).coerceIn(0, image.height - 1)
            for (channel in 0 until 3) {
                pixels[(row * image.width + column) * 3 + channel] = image.pixels[(sourceRow * image.width + sourceColumn) * 3 + channel]
            }
        }
    }
    return RgbImage(image.width, image.height, pixels)
}

private fun readImage(file: File): RgbImage {
    val picture = ImageIO.read(file)
    val pixels = ByteArray(picture.width * picture.height * 3)
    for (row in 0 until picture.height) {
        for (column in 0 until picture.width) {
            val rgb = picture.getRGB(column, row)
            val offset = (row * picture.width + column) * 3
            pixels[offset] = (rgb shr 16).toByte()
            pixels[offset + 1] = (rgb shr 8).toByte()
            pixels[offset + 2] = rgb.toByte()
        }
    }
    return RgbImage(picture.width, picture.height, pixels)
}

private fun syntheticChecks() {
    val first = noiseImage(1, 168, 246)
    val second = noiseImage(2, 168, 246)
    val third = noiseImage(3, 168, 246)
    val references = listOf(first, second, third)
    check("one reference gives nothing to choose", ArtworkMatcher.match(first, listOf(first)) == null)
    check("no reference gives nothing", ArtworkMatcher.match(first, emptyList()) == null)
    for (index in references.indices) {
        val guess = ArtworkMatcher.match(references[index], references)!!
        check("identical image finds artwork $index", guess.index == index && guess.confident)
    }
    val moved = ArtworkMatcher.match(shifted(second, 4, 6), references)!!
    check("a slightly shifted scan still finds its artwork", moved.index == 1 && moved.confident)
    val twins = ArtworkMatcher.match(first, listOf(first, first, third))!!
    check("two identical artworks give no margin, so nothing is preselected", !twins.confident && twins.margin < 0.001f)
    val stranger = ArtworkMatcher.match(noiseImage(9, 224, 224), references)!!
    check("scan size and reference size may differ", stranger.index in 0..2)
}

private fun evidenceChecks() {
    val evidence = ArtworkEvidence(3)
    check("no evidence, no guess, not sure", evidence.guess() == null && !evidence.isSure())
    evidence.add(floatArrayOf(0.2f, 0.7f, 0.1f))
    check("one crop is a guess but not sure yet", evidence.guess()!!.index == 1 && evidence.guess()!!.confident && !evidence.isSure())
    evidence.add(floatArrayOf(0.1f, 0.8f, 0.2f))
    check("two crops pointing to the same artwork are sure", evidence.isSure() && evidence.attempts == 2)
    val misled = ArtworkEvidence(3)
    misled.add(floatArrayOf(0.7f, 0.3f, 0.1f))
    misled.add(floatArrayOf(0.1f, 0.9f, 0.1f))
    check("a crop that contradicts the first is not sure", !misled.isSure())
    misled.add(floatArrayOf(0.1f, 0.9f, 0.2f))
    check("the average corrects a misled first crop", misled.guess()!!.index == 1 && misled.isSure())
    val doubtful = ArtworkEvidence(2)
    repeat(ArtworkEvidence.MAX_ATTEMPTS) { doubtful.add(floatArrayOf(0.30f, 0.31f)) }
    check("it stops after MAX_ATTEMPTS even without a clear answer", doubtful.isSure() && !doubtful.guess()!!.confident)
    evidence.add(floatArrayOf(0.1f, 0.2f))
    check("a wrong number of scores is ignored", evidence.attempts == 2)
}

private fun realChecks(folder: File) {
    var total = 0
    var correct = 0
    var confidentCorrect = 0
    var wrongConfident = 0
    var absentConfident = 0
    var absentTotal = 0
    for (line in File(folder, "cards.txt").readLines().filter { it.isNotBlank() }) {
        val name = line.substringBefore(';')
        val ids = line.substringAfter(';').split(',')
        val references = ids.map { readImage(File(folder, "references/$it.jpg")) }
        for (position in ids.indices) {
            val guess = ArtworkMatcher.match(readImage(File(folder, "scans/${ids[position]}.png")), references)!!
            total++
            if (guess.index == position) {
                correct++
                if (guess.confident) {
                    confidentCorrect++
                }
            } else {
                println("  wrong: $name truth ${ids[position]} got ${ids[guess.index]} margin ${guess.margin} confident ${guess.confident}")
                if (guess.confident) {
                    wrongConfident++
                }
            }
            val others = references.filterIndexed { index, _ -> index != position }
            val absent = ArtworkMatcher.match(readImage(File(folder, "scans/${ids[position]}.png")), others)
            if (absent != null) {
                absentTotal++
                if (absent.confident) {
                    absentConfident++
                }
            }
        }
    }
    println("REAL: $correct/$total correct, $confidentCorrect confident, $wrongConfident wrong and confident; true artwork removed: $absentConfident/$absentTotal still confident")
    check("real: every artwork is found", correct == total)
    check("real: every match is confident enough to be preselected", confidentCorrect == total)
    check("real: no wrong confident match", wrongConfident == 0)
}

fun main(args: Array<String>) {
    syntheticChecks()
    evidenceChecks()
    if (args.isNotEmpty()) {
        realChecks(File(args[0]))
    } else {
        println("(no real files: pass the fixtures folder as argument)")
    }
    println("$checks checks, $failures failed")
    if (failures > 0) {
        System.exit(1)
    }
}
