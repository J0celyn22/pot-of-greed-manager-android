# Desktop version: changes to the card database (from the Mobile conversation)

Status: 16/12/2026, **owner's decisions recorded** (section G; decision numbers `[S4-91]` to `[S4-93]`). The target
behaviour is `docs/spec/card-database.md`; this file is the list of changes and their evidence. Written after the
phone's card database was built, tested on the JVM and validated on the owner's phone. Facts about the Desktop were read
in `master` (snapshot of 12/12/2026);
class and method names are exact, line numbers are indicative. Evidence and numbers:
`docs/spec/mobile-card-database.md`. Reference implementation (pure Kotlin, tested):
`app/src/main/java/io/github/j0celyn22/potofgreedmanager/carddata/source/`
and `tools/carddata_test/`. **Decision: port the logic to Java** (the Desktop is Java 17); the Kotlin tests and fixtures
are the acceptance tests (see section H for the file map).

## A. Bugs in the update (small, independent, do first)

**B1, B2, B3 (join part): done 19/12/2026** (`[S4-100]`; `konami_answer` table waits for the SQLite store). **A1, A2, A3: done 18/12/2026** (see `card-database.md` section 8 for the code state and the known limits).

| #  | Problem (where)                                                                                                                                                                                       | Change                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
|----|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| A1 | `DataBaseUpdate.updateCache()` is **never called** by the application: its only caller is `IntegrationTest`. Nothing marks `cardinfo.json` stale, so it is never refreshed unless deleted by hand.    | Call it at start-up, off the JavaFX thread, with a progress notice.                                                                                                                                                                                                                                                                                                                                                                                           |
| A2 | In `updateCache()` one exception (revision unreadable in `getRemoteRevision()`, a manifest in `fetchManifest()`) skips everything after it, including `checkTimeBasedUpdates()`.                      | Make the steps independent (ygoprodeck files, ygoresources revision, manifests, refetch). Advance the revision only when every manifest was read and every file it named was fetched. Reference: `CardDataUpdater.run`, `UpdatePolicy.plan`.                                                                                                                                                                                                                  |
| A3 | A refreshed `cardinfo.json` is read at the **next start** only (the maps are built once: `CardDatabaseManager.createDatabaseMaps`, `Database.createAllCardsList`).                                    | Download to a temporary file, parse it completely (refuse a damaged or empty file), rebuild the maps, swap them in one step, then replace the file and delete the old one last. Reference: `downloadCardInfo`, `buildAndSave`, the `onIndex` hand-over.                                                                                                                                                                                                       |
| A4 | `checkTimeBasedUpdates()` re-downloads `cardinfo.json`, `archetypes.json` and `cards_Lite.json` every day (`MAX_AGE_DAYS = 1`) because "these databases have no revision system". ygoprodeck has one. | `GET https://db.ygoprodeck.com/api/v7/checkDBVer.php` returns `[{"database_version":"148.34","last_update":"2026-12-13 00:05:44"}]`. A ygoprodeck file is stale when either value differs from the pair stored at the last download (compare as text, no time zone). If the check fails and a file is held, keep it. Reference: `UpdatePolicy.cardInfoStale`, `CardInfoVersionReader`. (`cards_Lite.json` is MDPro3's, not covered: keep a time rule for it.) |
| A5 | `FileFetcher` uses `Semaphore(MAX_CALLS_PER_SECOND = 20)` released when a request ends: it limits **concurrency**, not the rate.                                                                      | A real pacer (the phone: 10 requests per second, shared by all threads). Retry later on 408, 429, 5xx and network errors; stop a loop after 5 failures in a row. Reference: `RequestPacer`, `DownloadPolicy`.                                                                                                                                                                                                                                                 |
| A6 | `NotFoundCache` retries "not found" after `RETRY_DAYS = 7`.                                                                                                                                           | Keep the answer until the source changes: key it with the ygoprodeck `database_version` (a new version allows one more try; a manifest naming a Konami ID clears it). No timer. Reference: `NegativeCache`.                                                                                                                                                                                                                                                   |
| A7 | Downloaded files are re-requested more often than needed.                                                                                                                                             | Rule: a file that is held and not invalidated is used as it is and never requested again (ygoresources by revision and manifest, ygoprodeck by A4).                                                                                                                                                                                                                                                                                                           |

## B. Better joins and more data (cardinfo, Konami IDs, print codes)

| #  | Change                                                                                                                                                                                                                                                                                                                                      | Why / evidence                                                                                                                                                                                               |
|----|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| B1 | Ask `cardinfo.php?misc=yes`. `misc_info[0]` then has `konami_id`, `tcg_date`, `ocg_date`, `formats` (array: TCG, OCG, Master Duel, Duel Links, Edison, ...), `md_rarity`, `has_effect`, `beta_name`, `beta_id`, `question_atk`, `question_def`, `staple`, `treated_as`. Join cards to Konami IDs by this field first.                       | 14,519 of 14,734 cards have it: **14,448 field joins**. The English-name join becomes the fallback and a cross-check (77 more joins). Skip `views`, `viewsweek`, `upvotes`, `downvotes` (they change daily). |
| B2 | Every Konami ID listed for a card's English name belongs to the card. Fill `konamiIdToPassCode` with all of them.                                                                                                                                                                                                                           | `CardDatabaseManager` builds `konamiIdToOtherKonamiIds` and **nothing reads it**; `completeKonamiIdToPassCode` then asks the network for each non-first ID, one request each.                                |
| B3 | Network completion only for Konami IDs that no card reaches, once, and keep the answer (a table `konami_answer`).                                                                                                                                                                                                                           | 31 IDs today (known to ygoresources, not to ygoprodeck); the others were avoidable requests. Ignore IDs `<= 0` (91 placeholders such as `-86` in the name index).                                            |
| B4 | Join what is left through print codes: each `card_sets[].set_code` (e.g. `LOB-EN005`) through the print code table gives a Konami ID.                                                                                                                                                                                                       | An ID join, no request.                                                                                                                                                                                      |
| B5 | Normalise names for the fallback join: decode HTML entities (`&amp;`), drop Latin accents, case and punctuation; accept a match only if exactly one English name has that form.                                                                                                                                                             | 11 normalised joins; never guess when ambiguous.                                                                                                                                                             |
| B6 | Report what stays unjoined (count and list) instead of failing silently.                                                                                                                                                                                                                                                                    | 209 today: tokens, Skill Cards, unreleased cards (`1004xxxxx`, `3002xxxxx`) and the placeholder `149694341 ???`. They keep their English name.                                                               |
| B7 | Genesys points: `cardinfo.php?misc=yes&format=genesys` and `...&format=genesys%20ocg` (a second `format` replaces the first: one request each). Points are in `misc_info.genesys_points` and `misc_info.genesys_ocg_points`. Merge into the base cards without losing the base values.                                                      | Reference: `CardInfoOverlay.merge`.                                                                                                                                                                          |
| B8 | Store the facts the Desktop does not read today: `banlist_info.ban_tcg/ban_ocg/ban_goat`, release dates, `formats`, Genesys points, `md_rarity`, etc. (the Desktop reads `desc`, `type`, `race`, `atk`, `def`, `level`, `rank`, `attribute`, `linkval`, `linkmarkers`, `scale`, `archetype`, `typeline`, rarity codes, `cardmarket_price`). | The phone keeps every scalar of the card, `banlist_info` and `misc_info` as key and value (`CardInfoReader`): a new ygoprodeck field needs no code change.                                                   |
| B9 | Read `cardinfo.json` as a stream.                                                                                                                                                                                                                                                                                                           | The tree reader needs hundreds of MB; `JsonPullReader` reads 20 MB in constant memory and refuses a truncated file.                                                                                          |

## C. Restructure: one SQLite store (decided for the phone, recommended for the Desktop)

The Desktop's database code is hard to follow (`CardDatabaseManager`, `KonamiIdToNames`, `PrintCodeToKonamiId`, JSON
caches, maps rebuilt at each start). The phone's replacement:

- One SQLite file; schema version 1 in `PRAGMA user_version` (`CardStoreSql`): `meta`, `fetch_log` ("not found" with
  epoch), `card`, `artwork` (image id, number = position in `card_images`), `konami` (with claim order),
  `konami_answer`, `card_name` (per language), `card_set`, `card_fact` (key, value), `print_code` (256,000 rows).
- A `CardStore` interface (`saveIndex` / `loadIndex` in one transaction, `putPrintCodes` per set file, Konami answers,
  negatives, meta, `inTransaction`) over a tiny `SqlExecutor`; the Desktop needs a JDBC executor (an example:
  `tools/carddata_test/JdbcSqlExecutor.kt`, `sqlite-jdbc`).
- Measured on the JVM: 15,000 cards with 25 facts each save in about 1.2 s and load in 0.2 s (21 MB); the Desktop's
  print code table currently takes 4 to 21 s to read at each start.
- The same store would later hold the Collection, the Decks and Collections and the OuicheList.
- Keep as plain files: `cardinfo.json` and its format overlays, the name indexes, the images.
- `Database.createAllCardsList` (one `Card` per image id, `artNumber = j + 1`) keeps the rule "artwork N =
  `card_images[N - 1]`"; it can read from the store instead of the JSON.

## D. OuicheList files

- D1. Compact file: add a comment line after the format line, `#card data <date>` (the ygoprodeck `last_update` used).
  Readers ignore unknown `#` lines. The phone can then warn when its artwork numbers may differ.
- D2. **Done 17/12/2026.** **Decided (`[S4-91]`): the compact file carries the edition**, only when a specific one was asked for (same rule
  as the `print_code` of the old mobile export: a deck or collection line written with a print code). Format: an
  optional **fourth field**,
  `[Nx]code[,*N][|condition|rarity|printcode]`; empty fields before a present one are written empty, trailing empty
  fields are omitted (`12345678|||LOB-EN005`, `12345678|NM|R|LOB-EN005`, `12345678|NM`). Change
  `CardElement.toShoppingLine()` (today it
  writes `<code>[,*N][|condition[|rarity]]` and never the print code) and the compact key of `OuicheListComputer`/
  `OuicheList` (`imagePath|printCode|condition|rarity` already carries it). Do not repeat the print code when it is
  already the
  `code` (card without pass code). `docs/spec/ouichelist.md` ("Saved files: grammar") already describes it (16/12). The
  phone already reads this field (`CompactListParser`, tested) and shows it as the edition.
- D3. The real compact file contains `20xnull`: 20 copies of a card whose code was the text `null`. The save defect
  `[S4-63]` is still open; the phone reports such lines and counts them.
- D4. **Done 17/12/2026.** **Decided (`[S4-92]`): retire the mobile JSON export** (`[S4-81]`): the owner confirmed the phone reads
  `OuicheListCompact.txt`, and the phone no longer reads the JSON (removed 13/12). Remove
  `Model.CardsLists.OuicheListMobileExporter`,
  `Controller.OuicheListMobileExportService`, the "OuicheList mobile" button
  (`SharedCollectionTab.buildOuicheListHeader`), their tests (`OuicheListMobileExporterTest`) and
  `docs/spec/mobile-export.md` (keep what `ouichelist.md` needs).
  Keep `CardElement.getMatchedOwnedCopy()` and `OuicheListSubstandardMatchTest`: the detailed file's `S` flag needs the
  matched owned copy.
- D5. For later (phone reads Collection files): readers must accept both `#Loose` and `#Global`.

## E. Acceptance numbers (owner's real data, 12/12/2026)

`cardinfo.php?misc=yes`: 14,734 cards. Joins: 14,448 by `konami_id`, 77 exact name, 0 normalised, 0 by print code, **209
unjoined**; 31 Konami IDs reached by no card; 91 placeholder IDs ignored; 1 Konami ID conflict (`22523`: card
`56651978` keeps it, `101304014` refused); 1 field/name disagreement (`24672129 Aroma Strategy`: field 23581, name index
`-2`). Print code table: 4,391 sets, 255,961 print codes. Fact keys: `archetype`, `atk`, `attribute`, `def`, `desc`,
`frameType`,
`humanReadableCardType`, `level`, `linkmarkers`, `linkval`, `monster_desc`, `pend_desc`, `race`, `scale`, `type`,
`typeline`, `banlist_info.ban_goat/ban_ocg/ban_tcg`,
`misc_info.beta_id/beta_name/formats/has_effect/konami_id/md_rarity/ocg_date/question_atk/question_def/staple/tcg_date/treated_as`.
Run `tools/carddata_test` on the same files to compare any Desktop implementation against these figures.

## F. Suggested order

1. A1, A2, A3 (the update works and a new file is used at once). 2. A4, A6, A7 (no needless download). 3. B1 to B6
   (better joins, fewer requests). 4. A5. 5. B7, B8. 6. C (the store), then B9. 7. D items as decided.

## F2. After the implementation and its tests (added 19/12/2026, not started)

1. **Real-database test suite** (owner's request, 17/12 and 19/12): with the real database, check that about 14,448 cards are
   joined by `konami_id` and the 209 unjoined and 31 unreached IDs match section E, and that no card with a real pass code is
   dropped from the compact OuicheList (the compact-key `null` finding).
2. **Missing print codes.** Hundreds of `createCardFromPrintCode: print code not in database` warnings appear (for example
   `CORI-FR095`); the owner checked that these cards should be in ygoresources and are not. Investigate first (is it the
   sets and print code files, or a concurrent read, see `card-database.md`), then, if ygoresources is really incomplete,
   build the missing entries from the official Konami database, as ygoresources does itself. **Do not start before the
   database work is implemented and tested.**

## G. Decisions taken (owner, 13/12/2026)

1. **Port to Java** (`[S4-93]`). 2. **SQLite: yes** (recommended below). 3. **The compact OuicheList carries the
   edition** (D2). 4. **Retire the JSON export** (D4).

Why SQLite is an improvement for the Desktop (not only a port of the phone's choice): one transactional file replaces
`CardDatabaseManager`'s map building, `KonamiIdToNames`, `PrintCodeToKonamiId` (4,391 files read at each start, 4 to 21
s),
the JSON caches and the persisted stale set; an update touches rows, not the whole in-memory state; "which cards, which
Konami ID, which print code" become indexed queries; and the Collection and OuicheList can later live in the same file.
Dependency: `org.xerial:sqlite-jdbc` in `pom.xml` (the tests of the phone ran on 3.41.2.2 and 3.51.1.0). Keep an escape
hatch: the logic works on the `CardStore` interface, so the in-memory implementation stays for tests.

## H. Java port: file map (reference Kotlin -> suggested Java)

| Kotlin (`carddata/source/`, `wanted/`)                                                    | Role                                                                                                 | Acceptance test (`tools/carddata_test/`, `tools/wanted_test/`) |
|-------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------|----------------------------------------------------------------|
| `JsonPullReader`                                                                          | streaming JSON (org.json has no pull parser: use a small one, or Jackson's streaming API if allowed) | `CardDataTest` (json checks)                                   |
| `SourceReaders` (`CardInfoReader`, `NameIndexReader`, `SetFileReader`), `CardInfoOverlay` | readers, facts, overlays                                                                             | `CardDataTest`, `CardStoreTest`                                |
| `CardIndex` (`CardIndexBuilder`, `BuiltCard`, `BuildReport`)                              | the join and the index                                                                               | `CardDataTest` (joins, conflicts, placeholders)                |
| `CodeResolution` (`PrintCodeTable`, `SetCodeSplitter`, `IndexCodeResolver`)               | print code to pass code                                                                              | `CardDataTest`                                                 |
| `CardStore`, `SqlCardStore`, `CardStoreSql`, `SqlExecutor`                                | the store (schema version 1)                                                                         | `CardStoreTest` (contract on memory and SQLite)                |
| `UpdatePolicy`, `CardDataUpdater`, `HttpSource`, `ManifestReader`                         | update plan and run                                                                                  | `CardDataUpdaterTest` (fake server, 48 checks)                 |
| `UpdateGate`, `ImagePlan`, `DownloadingImageSource`                                       | phone only (network rule, images): not needed on the Desktop except the pacer and the negative cache | -                                                              |
| `wanted/CompactList*`                                                                     | compact file reader (the Desktop writes it; useful for a round-trip test)                            | `CompactListTest`                                              |

Port order: A1-A3 (call the update, independent steps, immediate use) on the existing code first, then the store and the
join (B, C), so that each step ships on its own.

