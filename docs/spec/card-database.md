# Pot of Greed Manager — Card database (Desktop)

Status: DRAFT 3, 19/12/2026 (revision rule, progress count, join by `konami_id` in code, `[S4-100]`). DRAFT 2, 18/12/2026 (A1 to A3 implemented, section 3 and "Code state"; decisions `[S4-97]` to `[S4-99]`). DRAFT 1, 16/12/2026. Decision `[S4-93]` (owner, 13-16/12/2026): the Desktop card database is reworked with the
logic that the Mobile
conversation wrote, tested and validated on a phone, **ported to Java**, with a **SQLite store**. This file is the
target behaviour; the list of
changes with their evidence is `docs/desktop_database_changes.md`; the phone's version of the same design is
`docs/spec/mobile-card-database.md`
(reference implementation in Kotlin, with its JVM tests, in the Android repository: `carddata/source/` and
`tools/carddata_test/`).

Facts about the current code were read in `master` (12-15/12/2026): `DataBaseUpdate`, `FileFetcher`, `NotFoundCache`,
`CardDatabaseManager`,
`KonamiIdToNames`, `PrintCodeToKonamiId`, `Database.createAllCardsList`, `addresses.json`.

## 1. Role

One place that knows, for every card: its main pass code, its artworks in order (image id per artwork), its names in the
supported languages,
its Konami ID, its print codes, and its facts (type, attributes, banlists, release dates, formats, Genesys points).
Everything else (collection,
decks, OuicheList, scan) asks it.

## 2. Sources

| Id  | Source                                                                                                               | Content                                                                                                                                                                                     | Invalidated by                 |
|-----|----------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------|
| S1  | `https://db.ygoprodeck.com/api/v7/cardinfo.php?misc=yes`                                                             | cards: `id` (main pass code), `name`, `card_images[]` (image ids in artwork order), `card_sets[]`, facts, `banlist_info`, `misc_info` (`konami_id`, `tcg_date`, `ocg_date`, `formats`, ...) | S7                             |
| S1b | the same with `&format=genesys` and `&format=genesys%20ocg` (one request each: a second `format` replaces the first) | `misc_info.genesys_points`, `misc_info.genesys_ocg_points` for the cards of the format                                                                                                      | S7                             |
| S7  | `https://db.ygoprodeck.com/api/v7/checkDBVer.php`                                                                    | `[{"database_version":"148.34","last_update":"2026-12-13 00:05:44"}]`                                                                                                                       | -                              |
| S2  | `https://db.ygoresources.com/data/idx/card/name/<lang>` (`en fr de es it pt ja ko`)                                  | name -> Konami IDs                                                                                                                                                                          | S6                             |
| S3  | `https://db.ygoresources.com/data/idx/printcode/_sets` and `.../printcode/<setcode>`                                 | set codes; per set: suffix -> Konami ID (print code = set code + suffix)                                                                                                                    | S6                             |
| S4  | `https://db.ygoprodeck.com/api/v7/cardinfo.php?konami_id=<id>`                                                       | one card (answers for the Konami IDs that no card reaches)                                                                                                                                  | S7                             |
| S5  | `https://images.ygoprodeck.com/images/cards/<imageId>.jpg`                                                           | the image                                                                                                                                                                                   | never (immutable per image id) |
| S6  | `https://db.ygoresources.com/manifest/0` (header `X-Cache-Revision`) and `/manifest/<revision>`                      | revision and changed names (third level of the object)                                                                                                                                      | -                              |

## 3. Rules

**Files are kept.** A file that is held and not invalidated is used as it is and never requested again. A "not found"
answer is kept too, keyed by the
ygoprodeck `database_version`: no timer; a new version allows one more try; a manifest naming the key clears it.

**Staleness.** A ygoprodeck file is stale when it is not held, or when `database_version` or `last_update` differs from
the pair stored at the last
download (compared as text). If the check fails and a file is held, nothing is downloaded and the next run asks again.
ygoresources files follow their
revision and manifests (a held file named by a manifest is downloaded again).

**Independent steps.** ygoprodeck files, revision, manifests, names, set files and Konami requests are separate steps; a
failure in one never cancels
another. The revision advances as soon as the remote revision and every manifest were read and the list of stale files is saved on
disk (`[S4-100]`, confirmed by you, 19/12/2026): that saved list, not the revision, is the queue of files still to fetch, so
a run cut short is continued by the next launch and never replays the manifests. A file that cannot be fetched stays in
the list. Stale files are fetched with the card file last, so it is built with the newest name files.

**A new cardinfo is used at once.** Download to a temporary file, parse it completely (a damaged, empty, truncated or
HTML answer is refused and the held file stays), build the new in-memory state apart, replace the held file in one
atomic move (the old file disappears with it), then publish the new state in one step (the swap cannot fail, so it
comes after the file replace). A file that gives no card, or fewer than half the cards in use, is refused too
(`[CONFIRM]`, the author's guard against a half-read file). Cards already handed out (in the Collection, the Decks, the
OuicheList) keep the data they had until they are loaded again; the lookups and the right pane use the new data at
once (`[S4-97]`, confirmed by you, 17/12/2026).

**Start-up (`[S4-97]`).** The update runs once per launch, on a background thread, after the card database has been
loaded for the first time, so the JavaFX thread is never blocked. Its progress is one line in the window title
(`Pot of Greed Manager - Updating the card database (i/n)...`, i the file being fetched); when it ends the title is restored, or shows
`Card database update incomplete (see the log)` for 15 seconds if a step failed (`[CONFIRM]`: you accepted "a one-line
status label"; the title was chosen because the window has no free place for a label, see "Code state").

**Pacing.** One shared pacer (10 requests per second at most, whatever the number of threads); retry later on 408, 429,
5xx and network errors; a loop
stops after 5 failures in a row and the next run continues where it stopped. Everything already stored is not asked
again.

## 4. Joins

1. Card to Konami ID by `misc_info.konami_id` (an ID join). Ignore IDs `<= 0` (placeholders).
2. Else by English name: exact match, then after normalisation (HTML entities decoded, Latin accents removed, case and
   punctuation ignored), accepted only
   if exactly one English name has that form. **Every** Konami ID listed for the name belongs to the card.
3. Else through the card's print codes (`card_sets[].set_code` through the print code table).
4. Konami IDs that no card reaches: one request each to S4, once; the answer is kept in the store and the Konami ID is
   joined to the card.
5. What stays unjoined is reported (count and list), keeps its English name, and is not an error (tokens, Skill Cards,
   unreleased cards: 209 on 12/12/2026).
6. A Konami ID claimed by two cards stays with the first claimant (cards already joined by `konami_id` win); the refusal
   is logged.

Artwork N of a card is `card_images[N - 1]` of S1. The OuicheList `*N` uses it.

## 5. Store (SQLite)

One file, schema version in `PRAGMA user_version` (1). Tables: `meta` (versions, revision), `fetch_log` ("not found"
with epoch), `card` (pass code, English name,
join kind), `artwork` (image id, pass code, number), `konami` (Konami ID, pass code, claim order), `konami_answer`,
`card_name` (pass code, language, name),
`card_set` (pass code, set code), `card_fact` (pass code, key, value; every scalar of the card, `banlist_info.*` and
`misc_info.*`, arrays joined by `|`; daily counters
`views`, `viewsweek`, `upvotes`, `downvotes` are not kept; the rarity codes and the Cardmarket price **are** kept, `[S4-99]`), `print_code` (set code, suffix, Konami ID: about
256,000 rows). All of it is written in
transactions; saving the index replaces it whole in one transaction; one set file replaces its own rows.

Kept as plain files: `cardinfo.json` and its format overlays, the name indexes, the images. A schema newer than the
program is refused.

## 6. Acceptance (owner's data, 12/12/2026)

`cardinfo.php?misc=yes`: 14,734 cards; 14,448 joined by `konami_id`, 77 by exact name, 0 normalised, 0 by print code,
209 unjoined; 31 Konami IDs reached by no card;
91 placeholder IDs ignored; 4,391 sets and 255,961 print codes. The Mobile test program prints the same figures on the
same files (`tools/carddata_test`, `run_carddata_test.ps1`).

## 7. Points to validate

1. Whether the Collection, the Decks and Collections and the OuicheList also move into the store (after the card
   database; not decided).
2. Genesys overlays: the format arguments are `genesys` and `genesys ocg`; other `format` values (Master Duel, Duel
   Links, Speed Duel, Rush) may be wanted later.
3. ~~`cards_Lite.json` (MDPro3)~~ **Dropped (`[S4-98]`, confirmed by you, 17/12/2026):** the source can no longer be downloaded and
   nothing reads the file; its address and its daily rule are removed.
4. Whether the Desktop keeps the images where it keeps them today (the store only needs to know which ones exist).

## 8. Code state (18/12/2026) and decisions

Implemented (A1 to A3 of `desktop_database_changes.md`): `DatabaseUpdateRun` (independent steps, report, card file last),
`CardInfoRefresher` (temporary file, complete parse, atomic replace), `Database.prepareRefresh` (new maps and card list
built apart, published in one step, listeners told), `DataBaseUpdate.startInBackground` (one run at a time, daemon thread,
notices), timeouts on the revision and manifest requests (15 s connect, 30 s read; 120 s read for the card file). Called
from `RealMain.start` once the controller has loaded the database. `CardTextMatcher` drops its indexes and the right pane
is rebuilt (on the JavaFX thread) when a new card file is published.

Known limits `[CONFIRM]`: the refresh rebuilds `CardDatabaseManager`'s maps and the card list only; `KonamiIdToNames`,
`PrintCodeToKonamiId` and the archetype lists are not rebuilt until the next launch (they belong to the name and set files,
and to the rework of sections 4 and 5). While the new state is built both the old and the new card file tree are in memory
(the parsed file needs hundreds of MB until B9, streaming, replaces the tree reader). The first load at start-up
still downloads a stale or missing file on the calling thread (`Database`'s static initialiser), as before. The Desktop
reads two copies of `addresses.json` (`src/main/java/Model/Database/` in a source run, `resources/` in a package) and they
differ (the packaged one lists `es`, `de`, `it`, `pt`, `ko` name indexes, the other only `en`, `fr`, `ja`).

**Decisions of 17/12/2026 (confirmed by you).** `[S4-97]` progress notice and new data in use while the application runs
(see section 3). `[S4-98]` `cards_Lite.json` dropped. `[S4-99]` the rarity codes (`card_sets[].set_rarity_code`) and the
Cardmarket price (`card_prices[0].cardmarket_price`) are stored as `card_fact` keys, schema version 1 unchanged, because the
phone will show a reference price for a scanned card too; the key names (`rarity_codes`, `price_cardmarket`) are the
author's proposal `[CONFIRM]`, and the phone's `SourceReaders` (which drops prices today) must read the same two keys so the
two databases keep one layout.

**Decision of 19/12/2026 (confirmed by you).** `[S4-100]` The small per-card files (`<konamiId>.json`) are no longer
needed: the card file is asked with `misc=yes` and the cards are joined to their Konami IDs by `misc_info.konami_id`
first (B1), every Konami ID listed for the card's English name belongs to the card (B2), and the network is asked only for
IDs that no card reaches, once each, never for IDs `<= 0` (B3). A card file that carries the field for fewer than half of
its cards (downloaded before `misc=yes`) makes no network request at all, and a held file without `misc_info` is marked
stale once so that it is downloaded again. The answer table `konami_answer` of B3 comes with the SQLite store (task 5); until
then `NotFoundCache` keeps the "not found" answers. B4 to B9 are not done.

The real-database test `CardFileRefreshRealDatabaseTest` runs only with `-Dpogm.realDatabaseTests=true`.

**Manifest names (`[S4-100]`).** A name a manifest lists marks a file stale only when that file is held (an absent file is
downloaded when first needed), a name made only of digits (a Konami ID file) is ignored, and the stale list is saved once
per run, not once per name (saving after each of thousands of names rewrote the whole list every time).

**Old stale entries (`[S4-100]`).** Before fetching, a run drops from the saved stale list every entry whose file is not held
(except the card file) and every Konami ID file (digits only, `.json`): earlier versions left thousands of them in
`invalidated_paths.txt`. An entry leaves the list when its file is fetched successfully, or when a run drops it as above; a
file that cannot be fetched stays, so the next launch tries again.

**Manifests (`[S4-101]`, confirmed by you, 19/12/2026, with the pages 33000, 32999, 33650 and 33651).** `/manifest/<revision>`
holds **every** path changed since that revision (the ygoresources cache rule: store the latest `X-Cache-Revision`, ask the
manifest of the last known value, invalidate those paths, request them when needed). One request is enough: the run reads
the manifest of the held revision once (none when it equals the remote revision), never the ones in between. A manifest is
`{"data": {...}}`; the files of the Desktop are under `data.idx`: `card.name.<language>` (a name index) and `printcode.<code>`
(a print code file, `_sets` the set list); a value 0 means the path is gone and is not requested `[CONFIRM]`. `data.card`
(card ids), `data.qa`, `meta` and the other `idx` entries are not files of the Desktop. Earlier code read the third level
and so never found a name index or a print code; the old log warnings (`card`, `printcode`, `faq.js`...) were that.

**Writes are atomic (`[S4-101]`).** A downloaded file is written to a temporary file next to its target and moved over it in
one step. Before, `Files.write` could leave a half-written file that a reader on another thread (the maps are built on the
JavaFX thread while the update downloads) found as invalid JSON; `openJson` then skipped the whole set. This is a suspected
cause of the print codes reported missing on 19/12/2026 `[CONFIRM]`, not a verified one. A stale entry that is not a regular
file (a folder path such as `...\target\`) is dropped.
