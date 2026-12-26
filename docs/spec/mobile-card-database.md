# Mobile card database (built on the phone from the downloaded sources)

Status: DRAFT 8, 26/12/2026 (`[S4-144]`: English names from cardinfo, empty rarity codes ignored; `[S4-147]`: manual print code files, section 3). DRAFT 7, 21/12/2026 (`[S4-127]`: the price and the rarity codes are kept as facts, same keys as the Desktop, schema 1 unchanged, field inventory in section 14; `[S4-128]`: the manifest is read in its real shape and ONE request per update is enough, section 8; the Mobile decisions `[S4-107]` to `[S4-109]` of the previous conversation were renumbered `[S4-124]` to `[S4-126]` because the Desktop conversation had taken those numbers). DRAFT 6, 16/12/2026 (decision numbers `[S4-93]` to `[S4-95]` added; the Desktop's version of this design is `docs/spec/card-database.md`). DRAFT 5, 13/12/2026 (validated on the owner's phone: first-download question, build of about 5 minutes with the screen off, names in two languages and images; user data 2.15 GB of which a leftover old pack is suspected, see section 5). DRAFT 4, 12/12/2026 (DRAFT 3 plus the first real run, the owner's correction about `misc=yes`, files kept until invalidated, and the facts of a complete database; DRAFT 3 = DRAFT 2 plus the owner's answers of the second 12/12 round: the database is **complete from the first build** (no lazy repair), `checkDBVer.php` gives the cardinfo version, a downloaded cardinfo is used at once, and a SQLite store is proposed in section 13). Written by the Mobile conversation from the Desktop code in `master` (`addresses.json`,
`DataBaseUpdate`, `FileFetcher`, `CardDatabaseManager`, `KonamiIdToNames`, `PrintCodeToKonamiId`, `Database.createAllCardsList`,
`CardFactory`). Replaces the card pack of `mobile-display.md` DRAFT 4 (`[S4-77]`). Nothing here was run on a phone.
Marks: `[VERIFY]` = a fact about an online source that the author could not fetch from his environment (the owner can check it
in a browser in a minute); `[MEASURE]` = a size or duration to measure; `[CONFIRM]` = a proposal, not an owner decision.

## 1. Purpose

The phone needs, for a pass code read from the OuicheList or returned by the classifier: the card's names (up to 2 chosen
languages out of 8), its artworks in order, their images, and a way to turn a print code into a pass code. It builds this itself from
the public files the Desktop already uses. No pack, no hosting by the project, no Desktop export.

**Principle (owner, 12/12): a file that is on the phone is used as it is, and never requested again, until its source says it changed** (cardinfo version, ygoresources manifest).
This holds for every file: name indexes, set files, cardinfo, images, and also for the answers "not found": they are recorded (`NegativeCache`, persisted) and not asked again as long as the
source is the same (its `epoch` = the `database_version` of cardinfo); there is no timer. The database is small enough to keep everything.

## 2. Sources (as the Desktop uses them today, `addresses.json`)

| Id | Source | Content | Used for |
| --- | --- | --- | --- |
| S1 | `https://db.ygoprodeck.com/api/v7/cardinfo.php` | One JSON object `data[]`. Per card: `id` (the card's **main pass code**), `name` (English), `card_images[]` (each with `id` = image id, `image_url`), `card_sets[]`, `archetype`, type fields | the card list, artworks and their order, English name |
| S2 | `https://db.ygoresources.com/data/idx/card/name/<lang>`, `lang` = `en fr ja es de it pt ko` | JSON object: card name in that language -> list of Konami IDs | names per language |
| S3 | `https://db.ygoresources.com/data/idx/printcode/_sets` and `.../printcode/<setcode>` (for example `LOB-EN`) | `_sets`: list of set codes. A set file: object suffix -> Konami ID; print code = set code + suffix | print code -> Konami ID |
| S4 | `https://db.ygoprodeck.com/api/v7/cardinfo.php?konami_id=<id>` | one card | Desktop only: completes Konami ID -> pass code when the join of S1 and S2 fails (one request per missing ID) |
| S7 | `https://db.ygoprodeck.com/api/v7/checkDBVer.php` | `[{"database_version":"148.34","last_update":"2026-12-13 00:05:44"}]` (answer seen by the owner, 12/12) | tells whether `cardinfo.json` changed, without downloading it |
| S5 | `https://images.ygoprodeck.com/images/cards/<imageId>.jpg` | the card image (421x614, about 163 KB on average, measured 05/12) | images |
| S6 | `https://db.ygoresources.com/manifest/0` (header `X-Cache-Revision`) and `/manifest/<revision>` | revision number; per revision, the files that changed | update check of S2 and S3 |

Chinese names have no source (the Desktop has none either). The Desktop also lists `cards_Lite.json` (MDPro3) in `addresses.json`: not used
by the phone, `[CONFIRM]` that nothing the phone needs is in it.

## 3. How the sources link together (Desktop logic, to keep; the Desktop code to be redone more cleanly)

```
pass code (S1 id) --- card_images[] ---> image ids (artwork 1 = card_images[0], artwork N = card_images[N-1])
       |
       +-- English name (S1 name) == key in S2/en ---> list of Konami IDs; the first one is the card's Konami ID
                                                         (every image id of the card maps to it)
Konami ID --- S2/<lang> (reverse lookup) ---> name in that language
print code --- S3 set file ---> Konami ID --- (above) ---> pass code
```

What the Desktop does, read in the code:

1. `CardDatabaseManager.createDatabaseMaps`: for each card of S1, the card's **English name** is looked up in the S2/en index
   to get its Konami IDs. Every image id of the card gets the first Konami ID; the Konami ID gets the card's first image id.
2. Names: `KonamiIdToNames` inverts each S2 file (Konami ID -> name), so a name in language L is found from the Konami ID.
3. `Database.createAllCardsList`: one `Card` per image id; `passCode` = S1 `id` (the same for all artworks), `imagePath` = the image id,
   `artNumber` = index in `card_images[]` plus 1.
4. Print code: `PrintCodeToKonamiId` reads `_sets` and each set file (every set file, at startup), giving print code -> Konami ID;
   `CardFactory.createCardFromPrintCode` then goes Konami ID -> pass code -> card.
5. Konami IDs of S2 that no card of S1 reached are completed one by one through S4 (`completeKonamiIdToPassCode`, with a
   `NotFoundCache` so a 4xx answer is not asked again for a retry window).

Weak points (reasons to do it more cleanly, on the phone first):

- The join of S1 and S2 is by **English name string**. A renamed card, a name with an HTML entity (`&amp;`, seen in the classifier labels) or a different
  spelling between the two sources breaks it silently; S4 is then the only repair, one network request per card.
- Reading every print-code file at startup is slow on the Desktop because it is done on every start; on the phone they are read once into the store and kept.
- `*N` means "the N-th entry of `card_images[]` of S1 at the time the Desktop database was downloaded": if S1 reorders or adds an image
  between the Desktop download and the phone download, N shifts. Nothing detects it today.

**`misc=yes` and the `konami_id` (owner's correction, 12/12):** the first card of the file is a placeholder without these data, which had hidden the field; with `cardinfo.php?misc=yes`
`misc_info` carries the Konami ID (and the TCG and OCG release dates). If it is there for the real cards, the join becomes an **ID join** and the name join is only the fallback and a cross-check.
`CardInfoReader` reads `misc_info[0].konami_id` and `CardIndexBuilder` claims it first (join kind `KONAMI_FIELD`); where the field and the name index disagree the field wins and the card is
listed in the report (`fieldNameDisagreements`). To measure: download `cardinfo.php?misc=yes` once into a separate folder and run `tools/carddata_test` on it. The file is larger: size to measure.

**First real run (owner, 12/12, cardinfo without `misc=yes`):** 14,234 exact joins, 11 normalised, 5 by print code, **461 unjoined**, 93 unreached Konami IDs (6 of the first 15 are placeholders `<= 0`, now ignored),
3 Konami ID conflicts (now listed with their cards). The unjoined cards seen are very recent (`Abyss Vagrada the Abyssal Cubic Lord`, `Amazoness Dramatic Rescue`, ...) or placeholders (`???`): ygoresources
does not know them yet, so neither the name index nor the print code table can join them; only the `konami_id` of ygoprodeck (if present for them) or a later ygoresources revision can. They keep their English name.
**Second real run (owner, 12/12, `cardinfo.php?misc=yes`, 14,734 cards):** **14,448 cards join by the `konami_id` field** (an ID join), 77 more by exact name, **209 unjoined** (was 461), 31 unreached Konami IDs (was 87),
91 placeholder IDs ignored, 3 Konami ID conflicts, 1 disagreement between the field and the name index (`24672129 Aroma Strategy`, field 23581, name index `-2`: a placeholder in the index, the field wins). 14,519 cards have a `konami_id`.
The 209 that remain are, by their names, tokens (`Army Ant Token`), Skill Cards (`Aroma Strategy (Skill Card)`), cards with passcodes of the `1004xxxxx` and `3002xxxxx` kind (not released yet or OCG-only) and the `???` placeholder:
they have no Konami ID in either source, so they keep their English name, which is what the classifier needs. The 31 unreached IDs are known to ygoresources and not to ygoprodeck (the one-request-each step, results kept).
The 3 conflicts are two cards sharing one name index entry; the refused card has its own `konami_id`, so nothing is lost (they are no longer counted when the refused card is already joined by the field).
Fact keys found: `misc_info.beta_id`, `beta_name`, `has_effect`, `konami_id`, `md_rarity`, `ocg_date`, `tcg_date`, `question_atk`, `question_def`, `staple`, `treated_as`, and the card fields; `misc_info.formats` was missing from that
list because the build used then skipped arrays (fixed in delivery 6).
Conclusion: **ask ygoprodeck for `misc=yes`** (the phone and, for the same reason, the Desktop); the name join stays as fallback and cross-check.

The print code table: 4,391 sets, 255,961 print codes, read in 21.6 s on the Desktop JVM: too slow to redo at every start of the phone, which is a reason for the store of section 13.

**How the phone makes the join sturdier (implemented in `carddata/source/CardIndexBuilder`, tested):**

1. *Every* Konami ID listed for the card's English name belongs to the card. The Desktop keeps the first and then asks the network for the others
   one request each (the "one request per card"); the phone needs no request for them. A Konami ID claimed by two cards stays with the first and is counted.
2. A name with no exact match is matched again after a normalisation (HTML entities decoded, Latin accents removed, case, punctuation). It is used
   only when exactly one English name has that normal form; otherwise the card stays unjoined (never a guess).
3. A card that still does not join keeps its cardinfo English name, appears in the report (count and list in Settings), and is not repaired at start-up.
4. Still alone after that: the card's own print codes (`card_sets` of cardinfo, `LOB-EN005`) go through the print code table to a Konami ID, which is an ID join
   (no name involved). The table is complete (point 6), so this costs no request.
5. Konami IDs of the English index that no card reached are asked once to `cardinfo.php?konami_id=<id>` (one request each, paced), the answer is **kept on disk**
   (`konami` table) and never asked again; a 404 is recorded in the negative cache (no timer, see the principle in section 1). This is the Desktop's completion, but run once, from the persisted answers.
6. **The database is built complete and correct from the first run, even if the first build is long** (owner, 12/12): all set files of `_sets` (4,392 on the Desktop) are
   downloaded and read into the print code table, all unreached Konami IDs are asked, then the build runs. At 10 requests per second the set files alone take about 7 to 8 minutes;
   the number of Konami requests is shown by the first real run (`unreached Konami IDs`). The work is resumable (a file or an answer already stored is not asked again) and runs in
   the background with a progress notice. The compact file never needs the network to resolve a print code.
7. `real files` run of `tools/carddata_test` prints exact / normalised / print code / unjoined / unreached counts, so the quality of the join is measured on the owner's data, not guessed.

The two "other ids" lists of the Desktop (`CardDatabaseManager`): `passCodeToOtherPassCodes` (all the image ids of a card) is used (`ThemeCollection`, `CardToHtml`, the mobile exporter) and is
`BuiltCard.imageIds` on the phone. `konamiIdToOtherKonamiIds` (all the Konami IDs of a name) is built but **nothing reads it** (its getter has no caller); it holds exactly the information
that the completion loop then asks the network for, so the Desktop pays one request per non-first Konami ID for something it already has. The phone's `BuiltCard.konamiIds` is that list, and it is used.

Not decided here (Desktop): whether the Desktop also uses points 1 to 4 (it would remove its network completion at start-up).

**Names and rarity codes (`[S4-144]`, owner, 25/12/2026).** The English name of a card is the one of cardinfo; the English name index is used
only when cardinfo gives none. Empty rarity codes are ignored. A store already on the phone is rebuilt once from the held `cardinfo.json`
(meta `facts_format` = 3), with no download of it.

**Manual print code files (`[S4-147]`, owner, 26/12/2026).** The phone uses the files of `J0celyn22/pot-of-greed-manager-printcodes` (format and
rules: `card-database.md`, Desktop repo, `[S4-133]` to `[S4-137]`). They win over the set files; `null` is ignored; an unreadable file is skipped.
When the phone holds none (`files/carddata/printcode_manual/`), an update run downloads the repository as one ZIP, under the network rule of
section 8, and rebuilds the index. There is no version or manifest check: held files are not downloaded again (possible later).
A print code that names several cards gives the first one that reaches a card `[CONFIRM]`; choosing between them on the phone is not built.
The values are read from the files and are not written to the store (schema unchanged).

## 4. Artwork order (parity with the Desktop)

Rule: artwork N = `card_images[N - 1]` of S1 (1-based), image id = `card_images[N - 1].id`. Both apps use this rule on their own copy of S1.
The Desktop file that carries the number is the compact file: `code,*N`.

- Parity holds **by construction** when both apps read the same cardinfo: the Desktop sets `artNumber = j + 1` for the j-th `card_images` entry (`Database.createAllCardsList`),
  the phone uses the same index. What can break it is **drift** (two downloads of different dates, below), not the rule. `ArtworkDump.java` (it lives in the Desktop repository, `src/test/java/tools/ArtworkDump.java`, because it needs the
  Desktop classpath: run it from IntelliJ, not with `java File.java`) is therefore **optional**; with its `ArtworkOrder.csv`, `tools/carddata_test` compares both orders.
  Fallback of `[S4-78]` if a difference is ever found: name the artwork by its image id (a format change to decide together then).
- Drift between the two downloads (section 8): the compact file carries no database date today. **Request to the Desktop `[CONFIRM]`:** a comment line
  `#card data 2026-12-12` (the date of the S1 file used) after the format line; readers ignore unknown `#` lines, so it breaks nothing. The phone then
  warns when its own S1 is more than N days apart `[CONFIRM]` or when artwork numbers above 1 are used with different dates.

## 5. What is stored on the phone (`files/carddata/`, app-private)

| Path | Content | Size |
| --- | --- | --- |
| `source/cardinfo.json` + `cardinfo.meta` | S1 as downloaded, with the date and the HTTP validators (`ETag`, `Last-Modified`) | 20.5 MB on the Desktop (owner, 12/12); never loaded as a tree (section 6) |
| `source/names/<lang>.json` | S2: all 8 languages (`CardDataConfig.languages`; the Desktop has `en`, `fr`, `ja` so far) | about 4 MB for 8 languages (estimate of 06/12, `[MEASURE]`) |
| `source/printcode/_sets.txt`, `source/printcode/<setcode>.json` | S3, **all of them** (4,392 on the Desktop, read into the print code table; with the SQLite store of section 13 only rows are kept) | `[MEASURE]` |
| `source/konami_answers` | pass code answered by `cardinfo.php?konami_id=` for each Konami ID no card reached, kept for good | KB |
| `source/revision.txt` | last S6 revision seen | bytes |
| `carddata.db` (SQLite, section 13) | the built index, the print code table, the Konami answers, the "not found" answers, the card facts | `[MEASURE]` |
| `images/small/<imageId>.jpg`, `images/full/<imageId>.jpg` | downloaded images (section 7) | see below |
| `images/missing.txt` | image ids answered 404, with the epoch (not asked again while the epoch is the same) | KB |

**Size to expect:** the database file (about 20 to 60 MB with the facts and 256,000 print codes), the three cardinfo files (tens of MB each), the name indexes (about 4 MB) and the images: the full image of the needed artwork of
each list line is about 160 KB, so about 330 MB for 2,000 lines, plus small images. That is **about 0.5 GB**. The owner measured 2.15 GB of user data on 13/12: the difference is most probably the ZIP of the abandoned card pack
(`card_pack.zip`, about 2 GB, in the app's files folder or pushed by hand into its external files folder). `CardDataService.removeLegacyPack()` deletes exactly these files once, at start, and the notice line says how many MB were freed.
Afterwards the figure should be about 0.5 GB; a figure that stays near 2 GB would mean something else (to investigate: the `carddata/images` folder size).

Everything is written to a temporary name and renamed when complete. A file that does not look like what was asked (HTML error or rate-limit page
instead of JSON, empty file) is refused and the old one stays (the Desktop's `isPlausibleContent` does the same check).

## 6. Build

Input: the S1 file and the 8 S2 files. Output: the index, in memory as pure Kotlin objects (`CardDatabase`, `CardRecord`, no `android.*`) and on disk
so that the next start does not parse S1 again.

- S1 is read by a **streaming parser** written in pure Kotlin (the current `MiniJson` builds the whole tree in memory; fine for the OuicheList, not for S1).
  The builder keeps only, per card: pass code, English name, image ids in order, Konami ID, set codes if needed. About 14,700 cards.
- Record: `passcode`, `konamiId?`, `names[8]` (`null` = unknown; the phone falls back to English then to the classifier label name, as today), `artworks[]`.
- Lookups the app needs: pass code -> record; image id -> pass code and artwork number (an OuicheList code may be an image id, see `CompactListConverter`);
  print code -> pass code through the print code table (`PrintCodeTable`, no network).
- **Card facts** (a complete database like the Desktop's): `CardInfoReader` keeps, per card, every scalar field of cardinfo (`type`, `race`, `attribute`, `atk`, `def`, `level`, `rank`, `linkval`, `scale`,
  `archetype`, `desc`, arrays such as `typeline` and `linkmarkers` joined by `|`), those of `banlist_info.*` and of `misc_info.*` (release dates `tcg_date`, `ocg_date`, `konami_id`, and whatever else ygoprodeck adds, for
  example Genesys points), the distinct rarity codes of `card_sets`. Keys are kept as ygoprodeck writes them (a table of key and value per card in the store), so a new field needs no code change;
  daily counters (`views`, `viewsweek`, `upvotes`, `downvotes`) and prices are dropped. The Desktop today reads `desc`, `type`, `race`, `atk`, `def`, `level`, `rank`, `attribute`, `linkval`, `linkmarkers`, `scale`,
  `archetype`, `typeline`, the rarity codes and `cardmarket_price`; it reads **no** banlist, release date or Genesys data. The V1 display needs none of them (names and images only).
  **Genesys points** need the `format` argument: `cardinfo.php?misc=yes&format=genesys` and `...&format=genesys%20ocg` (owner, 12/12). A second `format` replaces the first, so each format is a separate download and the
  base file stays `cardinfo.php?misc=yes`. In the answer the points are in `misc_info`: `genesys_points` (format `genesys`) and `genesys_ocg_points` (format `genesys ocg`), 0 for a card without points (owner's sample of 12/12).
  `misc_info` also carries `formats` (an array: `TCG`, `OCG`, `Master Duel`, `Duel Links`, `Edison`, `Common Charity`, ...), `tcg_date`, `ocg_date`, `konami_id`, `md_rarity`, `has_effect`, `beta_name`: all kept as facts
  (`misc_info.<key>`, arrays joined by `|`). `CardInfoOverlay.merge(base, overlay, "genesys")` adds a fact the base lacks under its own key (`misc_info.genesys_points`), marks the card `overlay.genesys = true`, and
  keeps a fact that differs from the base as `genesys.<key>` (nothing is lost). Whether an overlay answer lacks data the base has is to be seen on the real files.
  Invalidation: the ygoprodeck files (base, overlays, `archetypes.json`) by the `checkDBVer.php` verdict; the ygoresources files (name indexes, `_sets`, set files) by their own revision and manifests (`UpdatePolicy.plan`).
  Images also expose `image_url_small` and `image_url_cropped` (the artwork only, `cards_cropped/<id>.jpg`), seen in the owner's sample; the cropped image may help the scanned-artwork detection of `mobile-display.md` section 6.
  Also `[VERIFY]`: ygoprodeck's `language` argument (fr, de, it, pt) could give names for cards that ygoresources does not know yet.
- Build phases and what each needs: see section 3. The build is a pure function of the files (`CardIndexBuilder.build`), repeatable and tested; the downloader only fills the files.
- Build time and memory on the Redmi Note 13 Pro+: `[MEASURE]`. Risk R1 of the roadmap: if the build is too slow, it runs once after each download in a
  background service with a progress notice, and the index file is what the app opens afterwards.
- The classifier label is `Name-ID` with ID = main pass code; a card with no record is shown by the label name (like a card without pack today).

## 7. Images and download policy

- **Nothing is downloaded in bulk by default.** The list loaded in V1 is the compact OuicheList, not "all cards", so only these are needed:
  1. when a list is imported: the **full** image of the needed artwork of every line (artwork 1 when any artwork), about 2,000 lines `[MEASURE]`,
     in the background, resumable;
  2. the **small** image of every other artwork of those cards (the artwork row), then on demand;
  3. any other card (scanned but not in the list): on demand when it is shown, then kept.
  Option "download all images" (the full set is about 2.4 GB): **not built**, to add if wanted.
- Small images: S1 `card_images[].image_url_small` (present, checked by the owner 12/12); if absent, the app shrinks the full image after download.
- Rate: the Desktop has **no per-second limit**: `FileFetcher` uses a semaphore of 20, released when a request ends, so it caps how many run at the
  same time, not how many start per second (the real rate depends on latency and threads). The phone uses `RequestPacer`, a real spacing:
  default **10 requests per second** at most, whatever the number of threads (one shared `RequestPacer`; half of the 20 per second that the author remembers as the ygoprodeck limit `[VERIFY]`),
  a retry later after HTTP 408, 429, 5xx or a network error (never a tight loop), no retry of a 404 while the source is unchanged (`NegativeCache`, no timer),
  Wi-Fi only by default. ygoprodeck asks for images to be stored and not hotlinked `[VERIFY]`: an image is never loaded from the web at display time without being kept.
- Offline: whatever is on the phone is used; a missing image shows the card name on a plain background and the sheet works as today without a pack.

## 8. Update

Principle (owner, 12/12): a file that is on the phone is not downloaded again until its source says it changed.

- Start of the app and the "Update now" button; automatic only on an unmetered connection unless the setting allows mobile data (network rule below), at each start of the app (the check itself is two small requests, so no daily limit is needed). Each step below is independent: a failed step never cancels the others
  (in the Desktop, an error reading the remote revision skips everything, including cardinfo).
- S1 `cardinfo.json`: the version is known without downloading it, by `checkDBVer.php` (S7). Stale when the file is not held, or when `database_version` or `last_update`
  differs from the pair stored at the last download (compared as text, so no time zone to guess; `UpdatePolicy.cardInfoStale`). If the check itself fails and a file is held, nothing is
  downloaded and the next run asks again. This is also what the Desktop should do instead of downloading the file every day (the same rule can invalidate any source that
  has a version or a date).
- **A new cardinfo is used as soon as it is downloaded, not after a restart.** Order: download to a temporary name; parse it completely (a damaged file is refused and the old one stays);
  build the new index; swap the index in memory in one step (the sheet reads the new one from its next lookup); store the new file and the new version pair; delete the old file last.
  The previous file is never removed before the new one has been proved good.
- S2 and S3 (`[S4-128]`): the revision of S6 (`manifest/0`, header `x-cache-revision`) against the stored revision. When the stored one is behind, **one** request is made: `manifest/<stored revision>`. It lists every path
  changed since that revision, so the manifests of the revisions in between add nothing (the earlier loop, one request per revision, is removed). Real shape (manifests 32999 to 33652, kept in `tools/carddata_test/fixtures/manifests`):
  `{"data":{"card":{"<konami id>":1},"idx":{"card":{"name":{"<language>":1}},"printcode":{"_sets":1,"<set code>":1}},"meta":{},"qa":{}}}`. `ManifestReader.read` takes `data.idx.card.name.<language>`,
  `data.idx.printcode._sets`, `data.idx.printcode.<set code>` and `data.card.<konami id>`, and skips the rest; the value is not looked at (a `0` marks a set that no longer exists and the Desktop invalidates it as well).
  The earlier reader took the keys of the third level and, on these manifests, read `card`, `printcode`, `index`... instead of `ja` or `VJMP-JP`, so no name index and no set file was ever invalidated by a manifest.
  The phone downloads again the languages it wants and the set list when `_sets` is named, and the set files it holds that are named (`UpdatePlan.setFilesToDownload`, which also lists the set files not held yet), then rebuilds
  the index and swaps it as above. A Konami ID or a set file named by the manifest is removed from the "not found" answers (`NegativeCache.forget`), so it is asked once more. The revision is advanced only when the manifest was read
  and everything asked was stored.
  Proof that one request is enough: manifests 33000, 33650 and 33651 were fetched on 19/12 and each lists a subset of the one before (1,374, 56 and 52 cards; 33651 is contained in 33650, itself contained in 33000); 32999 and 33000 are identical.
  `CardDataUpdaterTest` checks this on the real files. One limit: no pair of manifests fetched at the same time held a language or a set file in the later one (only 33000 does), so the proof for those paths is the Desktop's `[S4-101]`.
- Offline or error: the old files stay in use, the next run tries again (the Desktop's persisted "stale" set; the phone keeps it as `source/stale.txt`).
- After an update the open list is not touched; images are looked up again by image id.
- Notice line under the top bar: "card data from <date>, updating..." / "update failed, using <date>".

**Implemented and tested on the JVM (delivery 8):** `CardDataUpdater` (one run: version check, cardinfo and overlays, ygoresources names, set list and set files, build, save, Konami requests), `HttpSource` and
`HttpUrlConnectionSource` (java.net, body kept only when received completely), `CardDataFiles` (atomic installs), `ManifestReader`, `UpdateReport`. Behaviour fixed by tests (`CardDataUpdaterTest`, fake server on both stores,
and a local HTTP server for the real connection code):
- first run: 19 requests for the small fixture, all through `RequestPacer`; second run with nothing new: 2 requests (`checkDBVer.php` and `manifest/0`), no rebuild, no hand-over;
- a new `database_version` downloads cardinfo and the overlays, rebuilds and hands the new index to the app at once (`onIndex`); the "not found" answers of the old epoch are asked once more;
- a damaged or refused cardinfo (HTML page, 503) leaves the held file, the stored version and the index untouched;
- a manifest that names a language and a set file downloads only those two; the revision advances only when everything asked was stored; three revisions behind still costs one manifest request;
- a store built before `[S4-127]` is rebuilt once from the held `cardinfo.json` (meta `facts_format` = 2), with no download;
- an unreadable revision does not cancel the cardinfo update (the Desktop's `updateCache` would stop);
- a stopped run (cancel, or 5 "try later" answers in a row) keeps what it stored; the next run asks only for the missing set files, and cardinfo is not downloaded again (building is local and runs even after a cancel, so the downloaded version is recorded);
- the unreached Konami IDs are kept in the store (`unreached_konami`), so an interrupted run resumes the one-request-each step.
Still to write for the phone: the Android side that owns the run (a foreground service or work request, Wi-Fi only, notification with the progress notices), and the call of `store.loadIndex()` at application start.

**Network rule (owner, 12/12), `UpdateGate`:**
- Nothing is downloaded on a **metered** connection (mobile data, limited hotspot; Android `NET_CAPABILITY_NOT_METERED` decides, not the word "Wi-Fi") unless the setting **"Also use mobile data for card data"** is on (off by default).
  The rule is the same for the first download and for the updates, and it is polled between requests, so a run stops by itself when the unmetered network is lost (the next run continues).
- The first download shows a **one-time warning** (number of requests and minimum duration from `FirstDownloadEstimates`, sizes once measured) with "Download now" and "Later". "Later" is remembered: nothing starts or asks by itself
  until the person presses "Update now" in Settings (the dialog is then shown again). "Download now" is remembered too. On a metered connection with the setting off, the dialog can offer "Use mobile data this time only".
- Updates are small (a conditional version check, then only what changed), so an update on mobile data is a choice for the switch, not for a dialog.
- Both answers live in the store (`first_download_confirmed`, `first_download_deferred`), the setting with the app's other settings. Tested in `CardDataTest` (13 checks on the verdicts).

## 9. Rights

The phone fetches the same public files as the Desktop, from the same sites, for the owner's own use; the project hosts nothing and distributes nothing
(so there is no hosting decision to take now, and the "do not publish a pack" rule of `mobile-display.md` DRAFT 4 stays true for the images). Card images and names are
Konami's and YGOPRODeck's / YGOResources' data: their terms apply to any distribution of the app, `[VERIFY]` before it leaves the owner's phone.

## 10. Tests (JVM, pure Kotlin)

`tools/carddata_test/CardDataTest.kt` (115 checks pass with the real `cardinfo.json`, `CardDataUpdaterTest` 40 on the in-memory store; with real files it also prints the join report and compares the artwork order with `ArtworkOrder.csv`): the streaming reader, the builder on a small fixture of S1 and S2 (a card with 3 artworks, a renamed card, a name with `&amp;`, a card absent from S2,
a Konami ID absent from S1), the streaming reader on a truncated file, the artwork-order comparison with `ArtworkOrder.csv` (run on the real files by the owner), the print code
resolution (set code split by longest prefix of `_sets`), the update decision (revision and age).

## 11. What was found in the Desktop code (for the Desktop conversation)

- `DataBaseUpdate.updateCache()` is **never called** by the application (only its helpers by `IntegrationTest`): nothing marks `cardinfo.json` as stale, so it is never refreshed
  unless the file is deleted. This is very probably why the owner had to remove it by hand.
- In `updateCache`, an error while reading the remote revision (or any manifest) aborts the whole method, including the daily check of `cardinfo.json` (`checkTimeBasedUpdates`).
- `markStaleIfOlderThan` refreshes the whole 20 MB file every day (acceptable only because nothing told the version; S7 now does), and the new file is read at the next start only (the maps are built once at start-up): the downloaded file must be used at once, with the previous one kept until the new one is parsed and the maps rebuilt.
- `FileFetcher`'s semaphore limits concurrency, not the request rate (section 7).
- The join of cardinfo and the name index uses the first Konami ID only for `konamiIdToPassCode`; the others are completed by one request each, although `konamiIdToOtherKonamiIds` (built, never read) already lists them.
- Cards that do not join by name could be joined by their `card_sets` print codes through the print code table (no request), which the Desktop does not do.

## 12. Open points

- Decisions: the phone's download rules are `[S4-94]` (files kept until the source changes, "not found" answers kept without a timer, nothing on a metered connection unless the setting allows it, a question before the first download).
  The Desktop adopts the same logic and a SQLite store, ported to Java (`[S4-93]`).

- `cardinfo.php?misc=yes`: run the test on it (konami_id present for real cards? disagreements with the name join? size?) and decide whether the phone and the Desktop ask for it.
- Genesys: download the two overlay files and send the fact keys the test prints.

- Sizes and durations marked `[MEASURE]`: the owner can send `ls -l` of the Desktop `Database` folder (cardinfo, `ygoresources/name`, number of files in `ygoresources/printcode`).
- `#card data <date>` line in the compact file (section 4): Desktop decision.
- Compact file loses the edition (print code) when the card has a pass code: the phone cannot show "edition LOB-EN005 wanted" any more (V1 display change, `mobile-display.md`).
- The Desktop fixes (call the update, use a new cardinfo at once, version check by S7, join without the network completion, print code join, real pacing) are collected in a task list at the end of the conversation, for the Desktop conversation.

## 13. Persistent store: SQLite (decided by the owner, 12/12)

Decision: **SQLite for the derived data**, behind the `CardStore` interface (pure Kotlin), with `CardIndex` (in memory, about 15,000 cards) as the structure the display uses. The goal is also that the
Desktop does the same later, "more cleanly", with this same file format and code (`SqlCardStore` runs over any SQL engine through `SqlExecutor`: `AndroidSqlExecutor` on the phone, a JDBC executor on the Desktop).

Why: the first build is long and must be resumable and transactional; an update touches only what changed (one set file = its rows, a new cardinfo = one transaction, the swap of section 8 is one commit); lookups are indexed instead of
thousands of small files; the index is loaded in a fraction of a second at start instead of being rebuilt; and later the Collection and the OuicheList can live in the same file.

What the store holds (`CardStoreSql`, schema version 1 in `user_version`): `meta`, `fetch_log` (the "not found" answers with their epoch), `card`, `artwork`, `konami` (with the claim order), `konami_answer` (answers of
`cardinfo.php?konami_id=`, kept across rebuilds), `card_name`, `card_set`, `card_fact` (key and value per card), `print_code` (the whole print code table). What stays as plain files: `cardinfo.json` (and its format overlays), the name
indexes, the images. `CardStore` offers: `saveIndex` / `loadIndex` (one transaction, replaces the whole index), `facts`, `putPrintCodes` / `removePrintCodes` / `loadPrintCodeTable` (a changed set file replaces its rows), the Konami answers,
the negatives, `meta` and `inTransaction`. A schema newer than the app is refused ("update the app").

Tests (`tools/carddata_test/CardStoreTest.kt`): one contract run on `InMemoryCardStore` and on `SqlCardStore` over sqlite-jdbc (save, reload, reopen the file, replace, rollback, newer schema). The SQL driver is only a test
dependency on the JVM: download `sqlite-jdbc-3.41.2.2.jar` from https://github.com/xerial/sqlite-jdbc/releases (newer versions also need `slf4j-api`). First measure on the JVM (owner's Desktop will tell): 15,000 cards with 25 facts each saved in
about 1.2 s, loaded in about 0.4 s, file about 21 MB `[MEASURE on the phone]`. `AndroidSqlExecutor` is not compiled by the author.

Costs: a schema version to maintain; a Desktop dependency (`sqlite-jdbc`) when the Desktop adopts it.


## 14. Fields: the Desktop's store and the phone's (`[S4-127]`, 21/12/2026)

Both read the same `cardinfo.php?misc=yes` with the same rules (`CardInfoReader`: top-level scalars as facts under their own key, an array of scalars joined by `|`, `banlist_info.<key>` and the first `misc_info`
object as `misc_info.<key>`, `views`, `viewsweek`, `upvotes` and `downvotes` dropped) and the same schema version 1 (`card_fact` = key and value per card; the phone's `CardStoreSql` and the Desktop's
`card-store-schema-v1.sql` have identical text, 11 statements). Checked on `cardinfo.json` of database version 148.34 (14,735 cards).

| Field | Source | Desktop key | Phone key | Status |
| --- | --- | --- | --- | --- |
| Main pass code, artworks | `id`, `card_images[].id` in file order | `card`, `artwork` rows | same | same (125 cards with several artworks, 172 extra images) |
| English name | `name` | `card.name` | same | same |
| Konami ID | `misc_info[0].konami_id` | `konami` rows (first claimant wins) + `misc_info.konami_id` | same | same: 287 cards have no usable id (216 without one, 71 with an id `<= 0`); ids `<= 0` are never claimed, every Konami ID of a name belongs to the card, a claimed one stays with the first card (the phone claimed placeholders of the name indexes before `[S4-127]`, now fixed) |
| Other names, print codes | ygoresources S2, S3 | `card_name`, `print_code` | same | same |
| Set codes | `card_sets[].set_code` | `card_set` rows | same | same |
| Text and type | `desc`, `type`, `humanReadableCardType`, `frameType`, `race`, `typeline` (joined) | same keys | same | same |
| Monster values | `atk`, `def`, `level`, `attribute`, `scale`, `linkval`, `linkmarkers` (joined), `pend_desc`, `monster_desc` | same keys | same | same (the Desktop also reads a `rank` fact, which ygoprodeck does not send) |
| Archetype | `archetype` | `archetype` | same | same |
| Banlist | `banlist_info.*` | same keys | same | same |
| Other misc | `misc_info.tcg_date`, `ocg_date`, `formats`, `md_rarity`, `has_effect`, `beta_name`, `beta_id`, `treated_as`, `staple`, `question_atk`, `question_def`, Genesys points from the overlays | same keys, `overlay.<format>` | same | same |
| Rarity codes | `card_sets[].set_rarity_code`, distinct, file order, joined by `\|` (an empty code is kept: 1,490 entries of the file have one) | `rarity_codes` | `rarity_codes` | **added now** (14,178 cards, the ones with sets); the overlay never adds a second one |
| Cardmarket price | `card_prices[0].cardmarket_price` (`0.0` when the entry has none) | `cardmarket_price` | `cardmarket_price` | **added now** (every card has the fact; 522 are `0.00`, meaning no price) |
| Other prices | `tcgplayer_price`, `ebay_price`, `amazon_price`, `coolstuffinc_price` | dropped | dropped | same, on purpose |
| Per-print data | `set_name`, `set_rarity`, `set_price` | dropped | dropped | same: the rarity is a card-level list, not per print |
| Link to the card page | `ygoprodeck_url` | dropped | dropped | same |

Key names: the Desktop spec (`card-database.md`, `[S4-99]` and `[S4-121]`) and its code in `master` both say `rarity_codes` and `cardmarket_price`; the phone follows them (`FactKeys`). Nothing here needs a schema change;
version 2 stays a decision for when a field really needs a column. The facts are all there for filters later; no interface for them now. The price is shown on the sheet since `[S4-129]` (section 15).

## 15. Price on the sheet (`[S4-129]`, 21/12/2026)

- The Cardmarket price of an identified card is shown in the header of the sheet, under the names: `Cardmarket 0.35€`. The amount is written as the store has it (`cardmarket_price`, two decimals from ygoprodeck, a dot).
- A price of 0 (`0.00`, `0.0`, `0`) means the card is not sold on Cardmarket at the moment. It is **never hidden**: it shows `0€` entirely greyed, the `0` and the `€` (522 cards of the file of 13/12). A card with no `cardmarket_price` fact (a store not yet rebuilt, an unknown card, no catalog) and a value that is not a number or is negative show no price line.
- Source: the store only, nothing downloaded and no query while scanning. `CardIndex` holds one string per card (`cardmarketPrice`, about 15,000 short strings), filled by the builder after an update and by `SqlCardStore.loadIndex` (one query on `card_fact` for the key `cardmarket_price`, no schema change). `CardCatalog.cardmarketPrice` gives it to the display; `CardPrice.from` (pure Kotlin, `display/CardPrice.kt`) decides what is shown; `CardSheet.price` carries it for every kind of sheet.
- Not done on purpose: a price per edition or rarity (the store has the card's price only), another currency, a decimal comma, the date of the price. Tests: `tools/display_test` (5 checks), `CardDataUpdaterTest` (the loaded index carries the price).
