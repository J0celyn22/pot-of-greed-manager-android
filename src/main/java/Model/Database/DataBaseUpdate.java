package Model.Database;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static Model.FilePaths.databaseDir;

public class DataBaseUpdate {

    private static final Logger logger = LoggerFactory.getLogger(DataBaseUpdate.class);

    /*
     * JVM HEAP CONFIGURATION NOTE
     * The application should be launched with a max heap of 2–3 GB, not higher.
     * Example: -Xmx2048m
     *
     * Setting -Xmx8192m (8 GB) causes the JVM to reserve 8 GB of virtual address
     * space upfront. Combined with native memory used by JavaFX's Direct3D renderer
     * and the C2 JIT compiler, this can exhaust the system page file and crash the
     * process with a native malloc failure even when Java heap usage is low.
     * The actual heap usage of this application at steady state is well under 1 GB.
     */

    private static final String CARD_FILE_NAME = "cardinfo.json";
    private static final int NETWORK_CONNECT_TIMEOUT_MILLISECONDS = 15_000;
    private static final int NETWORK_READ_TIMEOUT_MILLISECONDS = 30_000;
    private static final java.util.concurrent.atomic.AtomicBoolean backgroundRunInProgress =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Receives what the background update wants the person to see.
     */
    public interface UpdateNotice {
        /**
         * A step of the run is starting; the text is one short line.
         */
        void progress(String text);

        /**
         * The run is over; the text is empty when everything worked, otherwise one line saying that something
         * did not (the details are in the log).
         */
        void finished(String text);
    }

    /**
     * Updates the local cache to the latest revision available online, in independent steps
     * ({@link DatabaseUpdateRun}): the ygoresources manifests between the held revision and the current one mark
     * the files they name as stale, the daily rule marks the ygoprodeck files, every stale file is fetched (the
     * card file last, through {@link CardInfoRefresher}, so that it is in use at once), and the revision is
     * recorded only when everything the manifests named was fetched. The old copy of a file stays on disk until
     * its replacement is complete, so the application keeps working offline.
     */
    public static void updateCache() {
        updateCache(text -> {
        });
    }

    /**
     * Same as {@link #updateCache()}, reporting each step to {@code notice}.
     *
     * @return what the run did; never throws
     */
    public static DatabaseUpdateRun.Report updateCache(java.util.function.Consumer<String> notice) {
        return new DatabaseUpdateRun(new ProductionEnvironment(), notice).run();
    }

    /**
     * Runs {@link #updateCache(java.util.function.Consumer)} once, on a background thread, so the JavaFX thread is
     * never blocked. Call it after the card database has been loaded for the first time. A second call while a
     * run is in progress does nothing.
     *
     * @param notice receives the progress lines and the final line; called on the background thread
     * @return the thread, or {@code null} when a run was already in progress
     */
    public static Thread startInBackground(UpdateNotice notice) {
        return startInBackground(notice, () -> updateCache(notice::progress));
    }

    static Thread startInBackground(UpdateNotice notice, java.util.function.Supplier<DatabaseUpdateRun.Report> work) {
        if (!backgroundRunInProgress.compareAndSet(false, true)) {
            return null;
        }
        Thread thread = new Thread(() -> {
            String finalText = "";
            try {
                DatabaseUpdateRun.Report report = work.get();
                if (!report.problems().isEmpty()) {
                    finalText = "Card database update incomplete (see the log)";
                }
            } catch (Throwable throwable) {
                logger.warn("Card database update failed", throwable);
                finalText = "Card database update incomplete (see the log)";
            } finally {
                backgroundRunInProgress.set(false);
            }
            notice.finished(finalText);
        }, "card-database-update");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * The real network and files behind {@link DatabaseUpdateRun}.
     */
    private static final class ProductionEnvironment implements DatabaseUpdateRun.Environment {
        @Override
        public int localRevision() throws Exception {
            return readLocalRevision();
        }

        @Override
        public int remoteRevision() throws Exception {
            return getRemoteRevision();
        }

        @Override
        public java.util.Set<String> manifestNames(int revision) throws Exception {
            return manifestKeys(new JSONObject(fetchManifest(revision)));
        }

        @Override
        public String markStale(String manifestName) {
            return DataBaseUpdate.markStale(manifestName);
        }

        @Override
        public void markDailyFilesStale() {
            checkTimeBasedUpdates();
        }

        @Override
        public java.util.List<String> staleLocalPaths() {
            return new java.util.ArrayList<>(FileFetcher.getInvalidatedPaths());
        }

        @Override
        public boolean isStale(String localPath) {
            return FileFetcher.getInvalidatedPaths().contains(localPath);
        }

        @Override
        public void pruneStale() {
            int removed = FileFetcher.retainInvalidatedPaths(
                    path -> keepStale(path, held -> Files.isRegularFile(Paths.get(held))));
            if (removed > 0) {
                logger.info("Database update: {} stale entr(ies) dropped (file not held, or Konami ID file)", removed);
            }
        }

        @Override
        public boolean staleSetSaved() {
            return FileFetcher.persistStalePaths();
        }

        @Override
        public boolean refetch(String localPath) {
            String element = Paths.get(localPath).getFileName().toString();
            if (element.equals(CARD_FILE_NAME)) {
                String[] addresses = getAddresses(CARD_FILE_NAME);
                if (addresses.length == 0) {
                    return false;
                }
                CardInfoRefresher refresher = new CardInfoRefresher(addresses[1], Paths.get(addresses[0]), Database::prepareRefresh);
                if (refresher.refresh() == CardInfoRefresher.Outcome.REFRESHED) {
                    FileFetcher.removeInvalidatedPath(localPath);
                    return true;
                }
                return false;
            }
            FileFetcher.fetchFile(element);
            return !FileFetcher.getInvalidatedPaths().contains(localPath);
        }

        @Override
        public void writeLocalRevision(int revision) throws Exception {
            updateLocalRevision(revision);
        }
    }

    /**
     * Reads the current revision from the local file at
     * {@code <databaseDir>/ygoresources/revision.txt}.
     */
    public static int readLocalRevision() throws IOException, URISyntaxException {
        Path filePath = databaseDir.resolve(Paths.get("ygoresources", "revision.txt"));
        if (!Files.exists(filePath)) {
            Files.createDirectories(filePath.getParent());
            Files.createFile(filePath);
            Files.writeString(filePath, "0");
        }
        byte[] encoded = Files.readAllBytes(Paths.get(filePath.toUri()));
        String content = new String(encoded, StandardCharsets.UTF_8);
        return Integer.parseInt(content.trim());
    }

    /**
     * Reads the current revision from
     * {@code https://db.ygoresources.com/manifest/0} via the
     * {@code X-Cache-Revision} response header.
     */
    public static int getRemoteRevision() throws IOException {
        URL url = new URL("https://db.ygoresources.com/manifest/0");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(NETWORK_CONNECT_TIMEOUT_MILLISECONDS);
        connection.setReadTimeout(NETWORK_READ_TIMEOUT_MILLISECONDS);
        String header = connection.getHeaderField("X-Cache-Revision");
        if (header == null) {
            throw new IOException("No X-Cache-Revision header in the answer of " + url);
        }
        try {
            return Integer.parseInt(header.trim());
        } catch (NumberFormatException exception) {
            throw new IOException("Unreadable X-Cache-Revision header: " + header, exception);
        }
    }

    /**
     * Fetches the manifest JSON for the given revision from the remote server.
     */
    public static String fetchManifest(int revision) throws IOException {
        URL url = new URL("https://db.ygoresources.com/manifest/" + revision);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(NETWORK_CONNECT_TIMEOUT_MILLISECONDS);
        connection.setReadTimeout(NETWORK_READ_TIMEOUT_MILLISECONDS);
        try (InputStream inputStream = connection.getInputStream()) {
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Lists the files of the Desktop's database that a ygoresources manifest says changed.
     *
     * <p>A manifest ({@code /manifest/<revision>}) holds every path changed since that revision. Under {@code data.idx},
     * {@code card.name.<language>} is a name index ({@code en.json}) and {@code printcode.<code>} a print code file
     * ({@code LOB-EN.json}; {@code _sets} is the set list, {@code _sets.txt}); a value of 0 means the path no longer
     * exists and is not requested. The other sections ({@code data.card}, {@code data.qa}, {@code meta}, the other
     * indexes) are not files of the Desktop.</p>
     *
     * @param manifestJson the manifest JSON object returned by the remote server
     * @return the file names with their extension, in manifest order
     */
    static java.util.Set<String> manifestKeys(JSONObject manifestJson) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        JSONObject index = manifestJson.optJSONObject("data") == null ? null
                : manifestJson.getJSONObject("data").optJSONObject("idx");
        if (index == null) {
            return names;
        }
        JSONObject card = index.optJSONObject("card");
        JSONObject nameIndexes = card == null ? null : card.optJSONObject("name");
        if (nameIndexes != null) {
            for (String language : nameIndexes.keySet()) {
                if (nameIndexes.optInt(language, 1) != 0) {
                    names.add(language + ".json");
                }
            }
        }
        JSONObject printCodes = index.optJSONObject("printcode");
        if (printCodes != null) {
            for (String code : printCodes.keySet()) {
                if (printCodes.optInt(code, 1) != 0) {
                    names.add(code.equals("_sets") ? "_sets.txt" : code + ".json");
                }
            }
        }
        return names;
    }

    /**
     * Normalises a manifest key to a filename that {@link #getAddresses(String)}
     * can look up in {@code addresses.json}.
     *
     * <p>The ygoresources manifest stores identifiers without extensions:
     * <pre>
     *   "en"     → "en.json"
     *   "fr"     → "fr.json"
     *   "ja"     → "ja.json"
     *   "_sets"  → "_sets.txt"
     *   "LOB-EN" → "LOB-EN.json"   (print-code files)
     *   "12345"  → "12345.json"    (Konami-ID files)
     * </pre>
     * Files that already carry an extension (e.g. {@code "cardinfo.json"}) are
     * returned unchanged.
     *
     * @param key the raw key from the manifest JSON
     * @return the corresponding filename with the appropriate extension
     */
    private static String normalizeManifestKey(String key) {
        if (key.contains(".")) {
            // Already has an extension — leave it alone.
            return key;
        }
        if (key.equals("_sets")) {
            return "_sets.txt";
        }
        // Everything else (language codes, print codes, Konami IDs) maps to JSON.
        return key + ".json";
    }

    /**
     * Resolves {@code rawKey} to a local path via {@link #getAddresses(String)}
     * and adds that path to the persisted stale set.
     *
     * @param rawKey the key exactly as it appears in the manifest (or a fixed
     *               filename such as {@code "cardinfo.json"})
     * @return the local path marked stale, or {@code null} when the key is not a known file
     */
    /**
     * Tells whether a stale entry is worth a download: the file is held, or it is the card file (which must be
     * downloaded); a Konami ID file (digits only) is never kept, as the Desktop no longer reads those.
     */
    static boolean keepStale(String localPath, java.util.function.Predicate<String> isHeld) {
        String filename = Paths.get(localPath).getFileName().toString();
        if (filename.equals(CARD_FILE_NAME)) {
            return true;
        }
        int dot = filename.lastIndexOf('.');
        String stem = dot < 0 ? filename : filename.substring(0, dot);
        if (!stem.isEmpty() && stem.chars().allMatch(Character::isDigit) && filename.endsWith(".json")) {
            return false;
        }
        return isHeld.test(localPath);
    }

    private static String markStale(String rawKey) {
        return markStaleIfHeld(rawKey, DataBaseUpdate::getAddresses, path -> Files.isRegularFile(Paths.get(path)),
                FileFetcher::addInvalidatedPathWithoutSaving);
    }

    /**
     * Marks the file a manifest name stands for as stale, only when that file is held: a file that is not held is
     * downloaded when it is first needed. A name made only of digits is a Konami ID file, which the Desktop no longer
     * reads except for the few IDs that no card reaches ({@code [S4-100]}): it is not marked. The marks are saved once
     * by the caller, not one by one.
     *
     * @return the local path marked, or {@code null} when the name is unknown or the file is not held
     */
    static String markStaleIfHeld(String rawKey, java.util.function.Function<String, String[]> addressesOf,
                                  java.util.function.Predicate<String> isHeld, java.util.function.Consumer<String> mark) {
        if (rawKey.chars().allMatch(Character::isDigit)) {
            return null;
        }
        String filename = normalizeManifestKey(rawKey);
        String[] addresses = addressesOf.apply(filename);
        if (addresses.length == 0) {
            logger.debug("Manifest name is not a file of the card database: {}", rawKey);
            return null;
        }
        String localPath = addresses[0];
        if (!isHeld.test(localPath)) {
            return null;
        }
        mark.accept(localPath);
        return localPath;
    }

    /**
     * Writes the new revision number to
     * {@code <databaseDir>/ygoresources/revision.txt}.
     */
    public static void updateLocalRevision(int newRevision) throws IOException, URISyntaxException {
        Path revisionFilePath = databaseDir.resolve(Paths.get("ygoresources", "revision.txt"));
        if (!Files.exists(revisionFilePath)) {
            Files.createDirectories(revisionFilePath.getParent());
            Files.createFile(revisionFilePath);
        }
        Files.write(revisionFilePath, String.valueOf(newRevision).getBytes());
    }

    /**
     * Marks ygoprodeck and mdpro3 files as stale when they are at least one day
     * old (or absent).  These databases expose no revision mechanism, so they
     * are refreshed purely on a time basis, independently of the ygoresources
     * manifest.
     *
     * <p>Adding them to the invalidated-paths set here feeds them into the same
     * {@link FileFetcher#refetchInvalidatedFiles()} call that handles all other
     * stale files, so offline behaviour is consistent: the old file remains
     * usable and the path is persisted for the next retry.
     */
    private static void checkTimeBasedUpdates() {
        final int MAX_AGE_DAYS = 1;
        FileFetcher.markStaleIfOlderThan("cardinfo.json", MAX_AGE_DAYS);
        FileFetcher.markStaleIfOlderThan("archetypes.json", MAX_AGE_DAYS);
        String[] cardFileAddresses = getAddresses(CARD_FILE_NAME);
        if (cardFileAddresses.length > 0 && Files.exists(Paths.get(cardFileAddresses[0]))
                && !cardFileHasMiscInfo(Paths.get(cardFileAddresses[0]))) {
            FileFetcher.addInvalidatedPath(cardFileAddresses[0]);
        }
    }

    /**
     * Tells whether a held card file was downloaded with {@code misc=yes}: its first cards carry {@code misc_info}.
     * Only the start of the file is read.
     */
    static boolean cardFileHasMiscInfo(Path file) {
        try (java.io.InputStream input = Files.newInputStream(file)) {
            byte[] start = input.readNBytes(MISC_INFO_PROBE_BYTES);
            return new String(start, java.nio.charset.StandardCharsets.UTF_8).contains("\"misc_info\"");
        } catch (IOException exception) {
            return false;
        }
    }

    private static final int MISC_INFO_PROBE_BYTES = 65536;

    /**
     * Cache mapping each element name to its resolved {@code [localPath, remotePath]} pair.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, String[]> addressCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Object addressesJsonLock = new Object();
    /**
     * Parsed representation of {@code addresses.json}, loaded once on first use.
     * Guarded by {@link #addressesJsonLock}.
     */
    private static JSONObject addressesJson = null;

    /**
     * Retrieves the local and remote paths for a given filename from
     * {@code addresses.json}.
     *
     * <p>Results are cached after the first lookup so that {@code addresses.json}
     * is read from disk only once per JVM session. Template keys are resolved
     * automatically:
     * <ul>
     *   <li>{@code "12345.jpg"}   → template {@code "<passcode>.jpg"}</li>
     *   <li>{@code "12345.json"}  → template {@code "<konamiId>.json"}</li>
     *   <li>{@code "LOB-EN.json"} → template {@code "<printcode>.json"}</li>
     * </ul>
     *
     * @param element the filename to look up (e.g. {@code "en.json"},
     *                {@code "LOB-EN.json"}, {@code "12345.jpg"})
     * @return a two-element array {@code [localPath, remotePath]}, or an empty
     *         array when the element is not found
     */
    public static String[] getAddresses(String element) {
        String[] cached = addressCache.get(element);
        if (cached != null) {
            return cached;
        }
        String[] computed = computeAddresses(element);
        if (computed.length > 0) {
            addressCache.put(element, computed);
        }
        return computed;
    }

    /**
     * Invalidates the address cache entry for {@code element} so that the next
     * call to {@link #getAddresses(String)} re-resolves it.  Call this after a
     * file has been moved or renamed.
     *
     * @param element the filename whose cached entry should be removed
     */
    public static void invalidateAddressCache(String element) {
        addressCache.remove(element);
    }

    /**
     * Resolves the local and remote paths for {@code element} by reading and
     * searching {@code addresses.json}.  The JSON object itself is loaded once
     * and reused across calls; only the per-element search is repeated when the
     * entry is not yet cached.
     */
    private static String[] computeAddresses(String element) {
        try {
            JSONObject json = loadAddressesJson();
            if (json == null) {
                return new String[0];
            }

            String key = element;
            String replacement = "";
            if (element.matches("\\d+\\.jpg")) {
                key = "<passcode>.jpg";
                replacement = element.split("\\.")[0];
            } else if (element.matches("\\d+\\.json")) {
                key = "<konamiId>.json";
                replacement = element.split("\\.")[0];
            } else if (element.contains("-") && !element.startsWith("-")) {
                key = "<printcode>.json";
                replacement = element.split("\\.")[0];
            }

            String[] result = findElement(json, key, element, String.valueOf(databaseDir), replacement);
            if (result != null) {
                return result;
            }
        } catch (Exception e) {
            logger.warn("Error resolving addresses for '{}'", element, e);
        }
        return new String[0];
    }

    /**
     * Loads {@code addresses.json} from disk on the first call and returns the
     * cached {@link JSONObject} on all subsequent calls.
     */
    private static JSONObject loadAddressesJson() {
        if (addressesJson != null) {
            return addressesJson;
        }
        synchronized (addressesJsonLock) {
            if (addressesJson != null) {
                return addressesJson;
            }
            try {
                byte[] encoded;
                try {
                    encoded = Files.readAllBytes(Paths.get(
                            Paths.get("./src/main/java/Model/Database/addresses.json").toUri()));
                } catch (Exception e) {
                    encoded = Files.readAllBytes(Paths.get(
                            Paths.get("resources/addresses.json").toUri()));
                }
                addressesJson = new JSONObject(new String(encoded, StandardCharsets.UTF_8));
            } catch (Exception e) {
                logger.warn("Error loading addresses.json", e);
            }
        }
        return addressesJson;
    }

    /**
     * Recursively searches for a key in a JSON object and returns the
     * corresponding {@code [localPath, remotePath]} pair when found.
     */
    private static String[] findElement(JSONObject json, String key, String originalKey,
                                        String path, String replacement) {
        for (String k : json.keySet()) {
            Object value = json.get(k);
            if (value instanceof JSONObject) {
                if (!path.endsWith(File.separator)) {
                    path += File.separator;
                }
                String[] result = findElement((JSONObject) value, key, originalKey,
                        path + k + File.separator, replacement);
                if (result != null) {
                    return result;
                }
            } else if (k.equals(key)) {
                String remotePath = value.toString()
                        .replace("<passcode>", replacement)
                        .replace("<printcode>", replacement)
                        .replace("<konamiId>", replacement);
                return new String[]{path + originalKey, remotePath};
            }
        }
        return null;
    }
}