# Mobile display (result sheet and card data)

Status: DRAFT 14, 21/12/2026 (proposal for filters, section 8, not confirmed, nothing built; the decisions of DRAFT 13 are renumbered `[S4-M131]` and `[S4-M132]`, `[S4-M133]` for the card swap, because the Desktop had taken 124 to 126). DRAFT 13, 20/12/2026 (`[S4-M131]`: a scanned label code is resolved to the card's main pass code; `[S4-M132]`: artwork correspondence specified, section 6, to be proven before it is built). DRAFT 12, 19/12/2026 (decision numbers moved to `[S4-102]`–`[S4-106]`: the Desktop conversation had used `[S4-96]`–`[S4-101]`). DRAFT 11, 19/12/2026 (`[S4-106]`: retries reuse the card positions). DRAFT 10 (`[S4-105]`: several cards classified per detector run). DRAFT 9 (`[S4-104]`: no Live/Scan button, no Single/Binder button). DRAFT 8, 17/12/2026 (DRAFT 7 aligned on the saved-file grammar of `ouichelist.md` and on the Desktop code; `[S4-102]`, the detailed file is read: sections 1, 2 and 5). DRAFT 7, 16/12/2026 (DRAFT 6 plus: decisions `[S4-91]` to `[S4-95]`, the compact format 3 of the Desktop `[S4-90]`, the detailed file as next work, section 5.3). DRAFT 6, 13/12/2026: the new card data validated on the owner's phone, first-download question, build, names in two languages, images. Decisions of the design discussion (roadmap 06/12/2026, V1 Android app), revised for the owner's decisions of
11-12/12/2026: **no card pack from the Desktop** (`[S4-77]`), the phone builds its own card database, and it reads the **compact OuicheList**
`OuicheListCompact.txt` (`[S4-81]`). Version 4 of the app (`display_delivery_4_cumulative`) was built and run by the owner on the Redmi Note 13 Pro+
**without a card pack**: the sheet, marks, arrows and Settings work, small interface tweaks are expected. Everything involving card images
and names is `[UNTESTED]` on a phone, and its source changes (see `mobile-card-database.md`). The author cannot compile the Compose code; the pure Kotlin
modules (`carddata/`, `display/`, `wanted/`) are tested on the JVM by `tools/display_test` and `tools/wanted_test`.

Changes of DRAFT 5 against DRAFT 4: section 1 (Import reads the compact file; Settings), section 2 (no edition, origin or "you own" in V1), section 3
(states), section 4 (placement), sections 5 to 7 rewritten. The pack, `pack.json`, `card_data_version`, the 2.0 GB tests and the Desktop pack export are gone.

## 1. Screen

Full-screen camera, a thin top bar, a result sheet at the bottom. One display, no mode button (`[S4-104]`, owner, 19/12): the sheet is open at start, and every identified box carries a mark. When two or more cards are identified in view, the collapsed strip also shows the summary (total, needed, upgrade, done, not needed). The sheet opens and closes by tap or vertical drag on its handle.

Boxes: colour + text mark by status (never colour alone): `x2` needed (green), `sub` upgrade needed (amber), `done` (grey),
`no` not in the list (light grey); yellow `...` not identified yet, red `no match`. The shown card has a thick outline.
Tapping an identified box shows that card in the sheet. By default the shown card is the identified one nearest to the frame centre.
The last identified card stays in the sheet, dimmed with "last seen", until another card is identified (all modes). Validate still works on it.

Top bar: camera switch (the scan always runs while the camera is on; switching the camera off stops it), Import (the compact OuicheList, the detailed one or both, `[S4-102]`), Settings. A line under it shows the notices (models loading, import progress/result/failure, card data
updating or failed, list older than the card data); import notices stay while the work runs.
App icon: the Desktop's picture (`WokOfGreedSpirit.jpg`), the whole picture on the 72 dp area an adaptive icon shows, blurred copy behind it.
Settings: card name languages (up to 2), **Card data** (date, state, "Update now", number of cards that could not be joined, "download all images", the switch "Also use mobile data for card data", off by default; the first download shows a warning with "Download now" / "Later"),
**Lines that could not be used** (see section 3), messages, developer information, battery benchmark. The "Import card pack" entry is removed.

**Scan rate** (`[S4-105]`, owner, 19/12): there is no limit on scans per second. The detector runs on every frame; it slows to one run every
2 s only when the scene has not changed for 2 s and every card in view is identified or given up. A new card or a scene change brings the full rate
back. On each detector run the cards that are due are classified one after the other within a budget of 300 ms (at least one, the one waiting longest
first), so a page of cards is identified in a few runs instead of one run per card.

**Retries** (`[S4-106]`, owner, 19/12): a card that is not identified keeps its 5 tries (`maxAttempts`, spaced by `retryMillis`). While the scene is still (no change for 0.5 s) and every card was classified at least once, the retries reuse the card positions of the last detection instead of running the detector again; the detector runs again at least every 2 s, and at once on a scene change. Measured on the phone (19/12 recording): a frame was about 0.55 s of detection plus about 0.5 s of identification, so the retries of the cards that do not match now cost about half. A card that is not stable yet (its box jumped between two detector runs) waits for the next detector run: no frame converts the image without classifying (a spin of about 45 frames in a row seen in the 19/12 recording and removed). Tests: `tools/engine_test` (fake models, 58 checks).

## 2. Sheet (expanded)

1. Names: primary language (large), secondary (small, only if different). Badge: `x2 left` / `done` / `not in the list` / `no list imported`.
2. **Needed zone** (state NEEDED): large image of the needed artwork of the current line (artwork 1 when the line accepts any artwork),
   ‹ › arrows and a horizontal swipe on this zone move between the lines that still have copies to validate (done lines are skipped;
   arrows hidden with one line, dimmed at the ends). Next to the image: every non-empty field of the line: condition (`NM or better`), rarity, artwork `#N`.
   The **edition** is shown when the compact file carries it (optional fourth field, written by the Desktop only when a specific edition is required; decided 13/12). **With the detailed file only** (`[S4-102]`): the origins ("Collection > Deck", the first two and "+N more") and the owned
   copies of an upgrade line ("you own").
3. **Artwork row** (card has 2+ artworks): small images of all artworks, those the line accepts have an accent border. It scrolls
   horizontally and takes the swipe first. Tapping the large image or an artwork opens a full-screen viewer (arrows or swipe through
   the artworks, "(needed)" marked).
4. Validate (`x N left`). When a line reaches 0, the sheet moves to the next open line after it (file order), else the first.

Images come from the phone's own downloads (`mobile-card-database.md`, section 7): the needed artwork of the list's lines is fetched after the import,
the others when first shown; a missing image shows the name on a plain background.

Collapsed strip: name, and on one line every non-empty field (`1/2 | art #2 | EX | SR`), summary of the cards in view (two or more)
(`9 cards: 3 needed, 1 upgrade, 1 done, 4 not needed`), Validate.

## 3. States

| State | Sheet |
| --- | --- |
| No list imported | card name and image (if downloaded), badge `no list imported`, hint to import |
| Nothing identified yet | "No card identified yet" |
| Not sure (no card identified yet) | "Not sure: <best guess> (n%)" |
| Not wanted | badge red, artwork 1 + artwork row |
| Wanted, 1 or several lines | needed zone as above |
| Upgrade (`#Upgrade` line) | line shows "Upgrade needed: condition NM, rarity SR" (what is wanted; the owned copy is not in the compact file) |
| Done | grey, lines listed `done (n of n) | ...`, no Validate |
| Card left the view | same sheet, dimmed, "last seen" |

Lines of the file that give no card are **never dropped silently**: a code that is not a pass code and not in the print code table (including the text `null`
that an older Desktop save can leave), and a line that cannot be read (unknown flag, bad number). The import notice says how many copies, Settings lists them
with their line number, text and reason. The real file of 12/12/2026 has one such line (`20xnull`, 20 copies).

Not in V1: candidate list (top 3) for an uncertain identification, detection of the scanned artwork (see 6).

## 4. Logic placement

Pure Kotlin (no `android.*`, tested on the JVM): `wanted/` (compact reader `CompactListParser`, `CompactListConverter`, `WantedListReader`; the JSON reader is removed),
`carddata/` (the card database builder, streaming JSON reader, indexes, update decision, `CodeResolver` implementation), `display/` (session, sheet builder,
marks, hit test, settings). Android: the downloader and the file storage under `files/carddata/` (`HttpURLConnection`, background work), `CardImages`,
`ResultSheetUi`, `SettingsDialog`, `ScannerScreen`, `ScannerController`. `ZipCardPack`, `CardPackStore` and `PackCompatibility` are removed with the pack.

## 5. Input data

### 5.1 The list: the compact OuicheList

`OuicheListCompact.txt` is written by the Desktop (`ouichelist.md`, "Saved files: grammar", `[S4-80]`): first line `#OuicheList compact format 3` (`[S4-90]`), sections `#Missing`
(cards still to get) and `#Upgrade` (owned but below the required quality), one line per distinct card `[Nx]code[,*N][|condition|rarity[|printcode]]` (empty fields before a present one are written empty, trailing empty fields are omitted: `12345678|||LOB-EN005`, `12345678|NM`). The fourth field is decided (`[S4-91]`) and **not written yet** by the Desktop (checked in `CardElement.toShoppingLine`, `master`, 17/12/2026). It is moved to
the phone by hand, like the previous export (the Desktop writes it as `.txt`). The reader (`CompactListParser`, spec in the header of the file's code) refuses the whole file
when the first line is not the format line or its number is not readable; formats 2 (`#missing` / `#upgrade`) and 3 (`#Missing` / `#Upgrade`, Desktop `[S4-90]`, 15/12/2026) are known and read the same way (section names are matched without regard to case); a file of a **newer** format is read as format 3 and the import message carries a warning (the number is to disappear); ignores blank lines, a BOM and unknown `#` lines; reports a line it cannot read.
A new compact file replaces the previous list entirely, with its details.

Mapping to the sheet:

| Compact file | Phone |
| --- | --- |
| `#Missing` / `#Upgrade` | status MISSING / SUBSTANDARD (badge `x N left` / "upgrade") |
| `Nx` | copies still to validate (`count`); absent = 1 |
| `code` digits | pass code (leading zeros removed); an artwork image id is mapped to the card's main pass code through the card database |
| `code` other | a print code: pass code found through the print code table (complete, built with the database, no network: `mobile-card-database.md` section 3); unknown or raw text (`null`) = unresolved line (section 3) |
| `,*N` | artwork N = the N-th entry of the card's artwork list in the phone's database (parity with the Desktop: `mobile-card-database.md` section 4) |
| `\|condition\|rarity` | condition (`that or better`, codes of `CardCondition`), rarity (exact) |
| `\|condition\|rarity\|printcode` | the edition required (shown as text, emphasised; the scanner does not check it) |

The JSON export of `mobile-export.md` is **no longer read** (`[S4-92]`; the Desktop retires the button and the exporter, `mobile-export.md` is marked retired) (removed from the phone 13/12; the Desktop retires it). Not in the compact file: `origins`, `owned`, `exported_at`, `skipped_without_passcode`, `card_data_version` (the edition comes back as the fourth field). The list date shown to the user is the
file's modification date; the Desktop's card data date is not in the file (request in `mobile-card-database.md` section 4).

**`[S4-102]` (owner, 17/12), replaces the limit of `[S4-95]`:** V1 also reads the detailed file, as an optional addition (section 5.3). With the compact file alone the sheet shows no origin and no owned copy, as before.

### 5.3 The detailed file `OuicheListDetailed.txt` (format 3, `[S4-80]`, `[S4-90]`)

Written by the Desktop with the compact file (`ouichelist.md`, "Saved files: grammar", the reference). It holds what the compact file leaves out: **where** a card is wanted
(Collection, Deck) and **what is owned**. Layout: first line `#OuicheList format 3`; `===Name========` per Collection (followed by `#Global` for a Global Collection; `#Loose` is still read);
`---Name------------` per linked Deck; `##` between two groups of linked decks; `---Collection----------` for the Collection's own cards; a Deck's cards under `#main`, `#extra`, `!side`;
`===Decks===============` then `---Name-------` per standalone Deck; last section `#Available` (a file without it is incomplete). A part of a Deck with no card is not written, nor is `---Collection----------` for a Collection without own cards. Card line: `code[,flags][|cond|rarity|tags[|ownedCond|ownedRarity]]` (`code` = pass code, print code when there is none, else the code the card was read from; trailing empty fields are not written; tags separated by `;`);
flags, after one comma, written in the order `*N`, `O` or `S`, `D`, `+` and read in any order: `*N` (artwork, only when a specific one is required), `O` (owned), `S` (owned but substandard: replaces `O`; the two last fields are the owned copy's condition and rarity), `D` (in a deck), `+` (don't remove; in a Global Collection it is counted on its own, `[S4-82]`).
One line per **slot**, not per distinct card: the counts of the compact file are derived from it by the Desktop rules (linked decks of one group share copies, a Global Collection adds only keys not already counted), so counting slots does not give the compact counts.

**The detailed file does not carry the edition** (checked in `CardElement.toOuicheListLine`, `master`, 17/12/2026): a card that has a pass code is written with it, so a required print code is lost. The edition therefore cannot be part of the key used to attach the two files, and a list reloaded by the Desktop from this file cannot write the fourth field of `[S4-91]`. The fix belongs to the Desktop conversation. Proposal `[CONFIRM]`, no format change: on a line whose edition is required, write the print code instead of the pass code (the Desktop reader already accepts a print code as the code, and the phone resolves it with its print code table). The phone would then add the edition to the matching key for those lines; this is built once the Desktop writes it.

**Use (`[S4-102]`, confirmed by the owner 17/12):**

- The compact file is the list of needs. Its counts, computed by the Desktop with its validation rules, are authoritative: the phone never counts slots.
- The detailed file only adds origins and owned copies. A line and a slot match on section (missing / substandard), pass code, artwork (absent = 1),
  condition and rarity. Lines that differ only by edition show the same origins.
- Origins: every Collection or Deck with a matching slot, once each, in file order, including a Global Collection that adds nothing to the count.
- Import: one picker, one or two files, recognised by their first line. A new compact file drops the old details. A detailed file alone attaches to the
  current list and keeps the validated counts; it is refused when there is no list. When one of the picked files is refused, nothing is replaced.
- Different saves: a line without a matching slot, or two different `#saved <date time>` lines, gives "The two files may not come from the same save";
  what matches is still attached. The `#saved` line is a request to the Desktop, not written yet.
- The reader (`DetailedListParser`) refuses a file without `#Available` or older than format 3, accepts `#Global` and `#Loose`, and reports the card lines
  it cannot read. It does not keep the Available cards. Tests: `tools/wanted_test/DetailedListTest.kt`.

### 5.2 The card data: built on the phone

Names (8 languages), artworks in order, images and the print code table come from the downloaded source files, never from a pack. Full spec: `mobile-card-database.md`.
Requirements of the display on that database:

- Names: up to 2 languages chosen in Settings; fallback English, then the classifier label name.
- Artwork N of a line = entry N of the card's artwork list; images by image id.
- Every card of the classifier (14,000 labels) must be shown even when the database has no record (label name only).
- Nothing in the display waits for an image or for a download.

## 6. Open points

- **Origin and owned copies in V1**: dropped (see 5.1), to confirm with the owner.
- **Edition in the compact file: decided `[S4-91]`** (optional fourth field, only when a specific edition is required); until the Desktop writes it, no edition is shown.
- **Which artwork is on the table** (`[S4-M132]`, built, thresholds provisional). The classifier cannot tell artworks apart (`label_check.py`, 05/12/2026:
  13,968 labels, 13,961 distinct pass codes; one label per card). Only 125 of 14,735 cards have several artworks (172 extra images). A label code is resolved to the
  main pass code first (`[S4-M131]`).
  - **When it runs**: from the moment a track's identification is accepted, for every card that has two or more artworks and whose artwork images are all on
    the phone (small size, else full size). Never downloads; a card whose images are not all held yet is looked at again on a later frame.
    A new track (the same card put down again) is identified again: no memory of an earlier guess or tap.
  - **Refinement** (`ArtworkEvidence`, `ScanEngine.recropTrackIds`): one crop is often misled (glare, blur), so each new crop of the card adds its scores to the
    evidence and the guess is made from the average; a wrong first guess corrects itself and the sheet follows (the line is chosen again only when the artwork on the
    table changes). While the evidence is not sure, the engine crops the identified card again every 600 ms (`recropIntervalMillis`) while the scene is still: no detector
    run, no classifier call. Sure = the average is confident and the last 2 crops each point to the same artwork, or 6 crops were used (`MAX_ATTEMPTS`); a tap on an artwork
    also ends it. So at most 6 cheap crops per card, then nothing more is spent on it.
  - **Diagnostics**: Settings, "Save card crops" (off by default): saves the crop of each attempt with the scores of every artwork in `Android/data/.../files/crops`
    (`<passcode>_t<track>_a<attempt>.png`, `crops.csv`; the newest 40 pictures are kept), to tune the thresholds on real cards.
  - **How** (`ArtworkMatcher`, pure Kotlin on pixel arrays): the upright 224x224 crop the pipeline already gives to the classifier and each artwork's image are cut to the same
    window (x 14% to 86%, y 22% to 56% of the card: the part that is artwork for every frame type, so the phone does not need the frame type), reduced to a 24x24 grey grid
    and a 6x6 colour grid, normalised, and compared by correlation (70% grey, 30% colour). The scan is compared at 9 small shifts of the window (+-3% across, +-4% down)
    and the best score counts. Result: best artwork, its score, its margin over the second. Confident = margin >= 0.10 and score >= 0.30 (provisional).
  - **Display**: when confident, the guessed artwork is **preselected**: its image is the large image next to the name, it has a white border in the artworks row
    ("Artworks of this card (N) - looks like #k"). Not confident: nothing preselected, the sheet shows the needed artwork of the selected line, else artwork 1, as before.
  - **Artworks row**: a single tap on an artwork selects it (replaces the guess; the line is chosen again); a double tap opens the enlarged view (details pane).
    The large image next to the name still opens it with one tap.
  - **Lines and Validate**: with an artwork selected, the lines offered are the open lines that accept it: the lines asking for exactly this artwork first, then the lines that
    take any artwork (file order inside each group); the first one is selected, the arrows still move among them, a line chosen by hand stays while it accepts the artwork.
    Validate removes a copy of the selected line, so a specific line is used before an any-artwork line. If no open line accepts the artwork, the card is a **no match**
    (kind NO_MATCH: no Validate, message "No line asks for artwork #k"); tapping an artwork that a line asks for brings that line back.
  - **Measured, 20/12/2026** (phone photos of the Desktop's images shown on a screen, 36 artworks of 10 cards, each photo compared with the artworks of its own
    card, rectified automatically with OpenCV, so cruder than the app's pipeline): one fixed alignment 31/36 correct (not enough); with the 9 shifts 36/36, margin at least 0.15,
    score at least 0.34; with the true artwork removed, 2 of 26 cases still passed the thresholds (a wrong preselection is possible when the real artwork is not in the
    database; the user can tap the right one). Limit: the photographed image is the very pixels of the reference; a printed card (colours, foil, glare) will score lower.
    **To confirm on 3 or 4 printed cards, and set the thresholds again from them.**
- **7 passcodes have 2 labels** (renamed cards, plus one name with an HTML entity `&amp;`): harmless, the match is by passcode.
- **750 cards of cardinfo have no classifier label** (about 5%, recent cards): the scanner can never recognise them. The app tells at import how many wanted cards are in that case and lists them in Settings.
- **Recognition fallback (owner idea, to be specified, not built)**: Draw2 on the card rectangle; no match after a delay: read the name in the top/bottom zones; still nothing: move the camera close and read the print code,
  which settles it (the print code table is complete on the phone). Needs its own spec (see `mobile-recognition-fallback.md`).
- **Input formats, later**: the phone will read the Desktop's detailed file, then My Collection, the Decks and Collections (`#Loose`, to become `#Global`, both to be read), and finally compute the OuicheLists itself (port of about 3,000 lines of Java).
  Loading the saved list first, before any recomputation, is the intended behaviour on both sides.
- Thresholds, strip content, sizes: to tune on the phone.
- Card images and names are Konami's / YGOPRODeck's / YGOResources': the phone downloads them for the owner's own use, nothing is distributed.

## 7. State of the code (12/12/2026)

- Done and tested on the JVM: `wanted/` (`CompactList`, `CompactListConverter`, `WantedListReader`; `tools/wanted_test`, 68 checks incl. the real file; entry indexes are line positions so validated counts survive a later resolution),
  `carddata/source/` (streaming JSON, readers, `CardIndexBuilder`, `PrintCodeTable`, `IndexCodeResolver`, `UpdatePolicy`, `CardStore` + `SqlCardStore`, `CardDataUpdater`, `HttpUrlConnectionSource`, `UpdateGate`,
  `DownloadingImageSource`, `ImagePlan`; `tools/carddata_test`), `carddata/CardCatalog` (the interface the display reads; the old pack `CardDatabase` also implements it).
- **Android wiring written, not compiled (delivery 10):** `CardDataService` (SQLite store, network rule, update run, images), `CardDataDialogs`, `AndroidSqlExecutor`, and edits of `ScannerController` (`loadCardData`, `requestCardDataUpdate`,
  first-download question, mobile-data switch, images fetched after an import), `WantedListStore` (any list format, resolver), `SettingsDialog` ("Card data" section, switch, lines that could not be used), `ScannerScreen`, `MainActivity`,
  the manifest (INTERNET, ACCESS_NETWORK_STATE) and the backup rules (card data excluded).
- Removed (delivery 12): the whole pack code (`CardPackStore`, `CardDatabase` and its parser, `ZipCardPack`, `PackCompatibility`, the `card_data_version` check). `DisplayTest` now builds its card data like the phone does (53 checks, no pack file, own sample list `tools/display_test/display_sample.json`).
- Untested on a phone: everything above (first build, images, the dialogs, the Wi-Fi rule), and the 2,000 or so image downloads after an import.
- Not built: a foreground service for the first build (it runs while the app is open and resumes where it stopped), candidate list, scanned-artwork detection, recognition fallback, detailed file reader, Collection on the phone.

## 8. Filters on the phone (proposal, 21/12/2026, `[CONFIRM]` throughout, nothing built)

The phone has no list of cards today: it only shows the sheet of a scanned card. Filters therefore need a screen first:
a **"Wanted" list**, the lines of the imported OuicheList with name, image, copies still needed, condition, rarity,
edition and price. Its use is in a shop: "what can I look for here, and what does it cost".

One filter panel, all criteria combined with AND. No pages, no main and right pane flags (Desktop only).

| Order | Filter | Source | Notes |
| --- | --- | --- | --- |
| 1 | Name (substring, the two chosen languages) | card names in the index | same text rule as the Desktop: case-insensitive, not accent-insensitive |
| 1 | Missing / Upgrade | OuicheList section | |
| 2 | Set (prefix such as `LOB`) | `card_set` rows | "the card exists in this set", not "this edition is required" |
| 2 | Maximum Cardmarket price, and sort by price | `cardmarket_price` | a price of 0 means not sold: left out by a maximum, sorted last |
| 3 | Monster / Spell / Trap | `type`, `frameType` facts | |
| 3 | Rarity wanted | OuicheList line | the line's requirement, not the card's `rarity_codes` |
| 4 | Deck or Collection of origin | detailed file, when imported | |
| 5 | Attribute, monster type, level, archetype | facts | only if missed after use |

Not proposed: ATK, DEF, scale, link markers, effect text, pass code, Konami ID, word count, Genesys points, year.

Delivery order if built: the list alone, then 1, then 2, then the rest. Facts that are not held in memory (type,
attribute, level, archetype) are read when the list is opened, never while scanning. The matching logic is pure Kotlin
with checks in `tools/display_test`.
