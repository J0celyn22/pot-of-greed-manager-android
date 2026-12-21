# Desktop tasks found while building the phone's card database (interim list, 12/12/2026)

Source: the Mobile conversation. Details and evidence: `docs/spec/mobile-card-database.md` (sections 3, 8, 11 and 13). **Interim**: the final list is written at the end of the Mobile conversation,
as new changes may come. Items are ordered by value. The code written for the phone is pure Kotlin and tested; the Desktop (Java) can follow the same logic.

1. **Call the update.** `DataBaseUpdate.updateCache()` is never called by the application (only tests call its helpers), so `cardinfo.json` is never refreshed unless the file is deleted.
2. **Make the update robust.** Steps are independent: an error reading the remote revision or a manifest must not cancel the cardinfo check (today `updateCache` aborts everything).
3. **Use a new cardinfo at once.** Download to a temporary file, parse it completely, rebuild the maps, swap them, then replace the file and delete the old one last. Today the maps are built once at start-up.
4. **Version check by `checkDBVer.php`.** `https://db.ygoprodeck.com/api/v7/checkDBVer.php` gives `database_version` and `last_update`; a ygoprodeck file is stale when either differs from the stored pair (compare as text). The ygoresources files keep their own revision and manifests.
   Keep downloaded files until their source changes; keep "not found" answers (keyed by the source version, no timer).
5. **Ask for `cardinfo.php?misc=yes`.** `misc_info` carries `konami_id` (14,519 of 14,734 cards), `tcg_date`, `ocg_date`, `formats`, `md_rarity`, `has_effect`, `beta_name`, ... Join cards to Konami IDs by this field first; the English-name join stays as fallback and cross-check.
   First real run: 14,448 field joins, 77 by name, 209 unjoined (tokens, Skill Cards, unreleased cards), 1 field/name disagreement.
6. **All Konami IDs of a name belong to the card.** `konamiIdToOtherKonamiIds` is built and never read; the completion loop asks the network for each non-first Konami ID although the list already holds it. Ask the network only for IDs that no card reaches (31 today), once, and keep the answer.
7. **Join what is left by print code.** `card_sets[].set_code` through the print code table gives a Konami ID (an ID join, no request).
8. **Genesys and formats.** `cardinfo.php?misc=yes&format=genesys` and `...&format=genesys%20ocg` (a second `format` replaces the first, so one request each) add `misc_info.genesys_points` and `misc_info.genesys_ocg_points`. Keep `banlist_info.*` (ban_tcg, ban_ocg, ban_goat) and `misc_info.formats`.
9. **Real request pacing.** `FileFetcher`'s semaphore of 20 limits concurrency, not the rate. Use a pacer (the phone uses 10 requests per second) and retry later on 408, 429 and 5xx; stop a loop after 5 failures in a row.
10. **Print code table.** Reading 4,391 set files takes 4 to 20 s at each start. Store them once (see 11) or load by set when needed.
11. **A SQLite store.** The phone's schema (`CardStoreSql`, version 1: card, artwork, konami, konami_answer, card_name, card_set, card_fact, print_code, fetch_log, meta) and `SqlCardStore` run over any SQL engine; a JDBC `SqlExecutor` exists in `tools/carddata_test/JdbcSqlExecutor.kt`.
    Replacing `CardDatabaseManager`, `KonamiIdToNames`, `PrintCodeToKonamiId` and the JSON caches by it would also remove the "messy" map code. Measured on the JVM: 15,000 cards with 25 facts each save in 1.2 s, load in 0.2 s, 21 MB.
12. **Compact OuicheList.** (a) Add a comment line `#card data <date>` after the format line (readers ignore unknown `#` lines): lets the phone warn when the artwork numbers may differ. (b) When a card has a pass code the print code (edition) is not written: decide if the compact file may carry it.
    (c) The real file contains a line `20xnull` (20 copies of a card whose code was the text `null`): the save defect `[S4-63]`.
13. **Retire the mobile JSON export** (`[S4-81]`) once you confirm the phone reads the compact file.
14. Optional: `ArtworkDump.java` (now in the Desktop repository, `src/test/java/tools/`; artwork order is `card_images` order by construction; it only matters if the two apps read different cardinfo versions).
