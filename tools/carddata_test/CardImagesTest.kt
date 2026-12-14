import io.github.j0celyn22.potofgreedmanager.carddata.ImageSize
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndexBuilder
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.DownloadingImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpResponse
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.ImagePlan
import io.github.j0celyn22.potofgreedmanager.carddata.source.IndexCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.source.NameIndexReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.NegativeCache
import io.github.j0celyn22.potofgreedmanager.carddata.source.RequestPacer
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListConverter
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListParser
import java.io.File
import java.io.StringReader
import java.nio.file.Files
import kotlin.system.exitProcess

private var checkCount = 0
private var failureCount = 0

private fun check(name: String, condition: Boolean) {
    checkCount++
    if (!condition) {
        failureCount++
        println("FAIL: $name")
    }
}

private class ImageServer : HttpSource {
    val requests = java.util.Collections.synchronizedList(ArrayList<String>())
    val missing = HashSet<String>()
    var busy = false

    override fun fetch(url: String, destination: File): HttpResponse {
        requests.add(url)
        Thread.sleep(5)
        if (busy) {
            return HttpResponse(503)
        }
        if (missing.any { url.endsWith("/$it.jpg") }) {
            return HttpResponse(404)
        }
        destination.parentFile.mkdirs()
        destination.writeText("JPEG of $url")
        return HttpResponse(200)
    }
}

fun main() {
    val source = CardInfoReader.read(StringReader("""{"data":[
 {"id":100,"name":"Three Arts","card_images":[{"id":100},{"id":101},{"id":102}]},
 {"id":200,"name":"One Art","card_images":[{"id":200}]},
 {"id":300,"name":"Not Wanted","card_images":[{"id":300}]}]}"""))
    val built = CardIndexBuilder.build(source, mapOf("en" to NameIndexReader.read(StringReader("{}")), "fr" to NameIndexReader.read(StringReader("{}"))), listOf("en", "fr"))
    val catalog = IndexCatalog(built.index)
    check("catalog: names, fallback is the caller's, artworks", catalog.name("100", "en") == "Three Arts" && catalog.name("100", "fr") == null && catalog.name("100", "xx") == null && catalog.artworkImageIds("100") == listOf("100", "101", "102") && catalog.artworkImageIds("999").isEmpty() && catalog.cardCount == 3)

    val folder = Files.createTempDirectory("images").toFile()
    val server = ImageServer()
    var allowed = true
    var epoch = "148.34"
    var clock = 0L
    val pacer = RequestPacer(10.0, { clock }, { wait -> clock += wait })
    val negatives = NegativeCache()
    val images = DownloadingImageSource(folder, server, pacer, negatives, { epoch }, { allowed })

    val first = images.load("100", ImageSize.FULL)
    check("images: downloaded on demand and kept", first != null && String(first).contains("/cards/100.jpg") && File(folder, "images/full/100.jpg").exists() && server.requests.size == 1)
    images.load("100", ImageSize.FULL)
    check("images: a held image is never requested again", server.requests.size == 1)
    val small = images.load("100", ImageSize.SMALL)
    check("images: the small one is its own file and URL", small != null && String(small).contains("/cards_small/100.jpg") && server.requests.size == 2)
    allowed = false
    check("images: not allowed (metered network) -> no request, falls back to the other size when held", images.load("101", ImageSize.FULL) == null && server.requests.size == 2 && images.load("100", ImageSize.FULL) != null)
    allowed = true
    server.missing.add("102")
    check("images: 404 -> null", images.load("102", ImageSize.FULL) == null && server.requests.size == 3)
    images.load("102", ImageSize.FULL)
    check("images: 404 is remembered, not asked again", server.requests.size == 3)
    epoch = "148.35"
    images.load("102", ImageSize.FULL)
    check("images: a new source version allows one more try", server.requests.size == 4)
    server.busy = true
    check("images: server busy -> null and nothing remembered as missing", images.load("200", ImageSize.FULL) == null && images.load("200", ImageSize.FULL) == null && server.requests.size == 6)
    server.busy = false
    check("images: later it works", images.load("200", ImageSize.FULL) != null)
    check("images: fallback to the held size when the wanted one fails", File(folder, "images/small/300.jpg").also { it.parentFile.mkdirs(); it.writeText("small") }.exists() && String(images.load("300", ImageSize.FULL)!!).let { it.contains("/cards/300.jpg") })

    // Several callers for the same image: one request
    val other = Files.createTempDirectory("images2").toFile()
    val countingServer = ImageServer()
    val shared = DownloadingImageSource(other, countingServer, RequestPacer(1000.0, { System.currentTimeMillis() }, { Thread.sleep(it) }), NegativeCache(), { "e" }, { true })
    val threads = (1..8).map { Thread { shared.load("555", ImageSize.FULL) } }
    threads.forEach { it.start() }
    threads.forEach { it.join() }
    check("images: 8 simultaneous callers, one request", countingServer.requests.size == 1)

    // Plan after an import
    val list = CompactListConverter.toWantedList(CompactListParser.parse("#OuicheList compact format 2\n#missing\n100,*2\n200\n2x100\n999\n"), "", null)
    val fresh = DownloadingImageSource(Files.createTempDirectory("images3").toFile(), server, pacer, NegativeCache(), { "e" }, { true })
    val plan = ImagePlan.forList(list.entries, catalog) { id, size -> fresh.isHeld(id, size) }
    check("plan: full images of the needed artworks first (artwork 2 of 100, artwork 1 of 200, artwork 1 of 100)", plan.take(3).map { it.imageId to it.size } == listOf("101" to ImageSize.FULL, "200" to ImageSize.FULL, "100" to ImageSize.FULL))
    check("plan: then small images of the other artworks, no duplicates, nothing for unknown cards", plan.drop(3).map { it.imageId to it.size } == listOf("102" to ImageSize.SMALL) && plan.size == 4)
    server.missing.clear()
    val before = server.requests.size
    val fetched = ImagePlan.run(plan, fresh, { false })
    check("plan: run fetches everything once", fetched == 4 && server.requests.size == before + 4)
    check("plan: nothing left to do afterwards", ImagePlan.forList(list.entries, catalog) { id, size -> fresh.isHeld(id, size) }.isEmpty())
    var stopAfter = 0
    val partial = DownloadingImageSource(Files.createTempDirectory("images4").toFile(), server, pacer, NegativeCache(), { "e" }, { true })
    val stopped = ImagePlan.run(ImagePlan.forList(list.entries, catalog) { id, size -> partial.isHeld(id, size) }, partial, { stopAfter++ >= 2 })
    check("plan: cancel stops between images", stopped == 2)

    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
