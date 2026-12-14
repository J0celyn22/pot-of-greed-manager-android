# Mobile export contract (Desktop to Mobile)

Status: DRAFT 5, 05/12/2026 (DRAFT 4 plus the owner answers of 05/12 and the Desktop implementation: `.txt` file name, entries merged whatever their status, base passcode, the slot that remembers the owned copy, the "OuicheList mobile" button). Written for the V1 Android app (roadmap of 26/11/2026). Items marked `[CONFIRM]` are
proposals of the author, not owner decisions. Desktop facts below were read in `master` at commit `1771fb7`
(`OuicheListComputer`, `OuicheListUpdater`, `OuicheList`, `CardElement`, `CardCondition`, `CardRarity`). The Model part of the
Desktop change (sections 4 and 7) was compiled and tested offline (OuicheList tests, exporter tests); the button was run by the owner on real data on 05/12/2026 (2025 entries written, 38 wanted cards skipped, see section 7).

## 1. Purpose and scope

The Desktop writes one file from the computed OuicheList; the phone imports it, offline, and tells for a scanned card
whether it is still wanted. Direction Desktop to Mobile only. The file holds only what is wanted and with which
requirements; card properties (names, later images) belong to a card database, which is a separate piece of work (see
section 7). Until then the phone shows the name of the classifier label. The phone identifies a card by its **passcode** (the number at the end of the classifier label,
checked on one card by the owner). The scanner does **not** read or check the edition (a later OCR mode may). When the
Desktop wants a specific edition, the file carries its print code and the phone shows it as text for the user to compare.

## 2. File

- JSON, UTF-8 (a BOM is tolerated), one object. `[CONFIRM]` JSON.
- File name written by the Desktop: `OuicheListMobile_<yyyy-MM-dd>.txt`. The extension is `.txt` although the content is JSON, because the Android file picker hides `.json` files and shows `.txt` files (roadmap, risk "Sélecteur de fichiers Android"). The reader never relies on the extension: it checks the `format` field (section 5). Confirmed by you (05/12/2026): JSON content, `.txt` extension, `format_version`, a file that cannot be read is refused. `[S4-56]`
- Unknown fields are ignored by the reader (forward compatibility). Field order is free.

| Field | Type | Meaning |
| --- | --- | --- |
| `format` | string | Always `pot-of-greed-ouichelist-mobile`. |
| `format_version` | integer | `1`. The reader refuses a higher value ("update the app"). Incremented only for a breaking change. |
| `exported_at` | string | ISO-8601 UTC, e.g. `2026-12-03T18:30:00Z`. Shown on the phone (stale-list warning). |
| `skipped_without_passcode` | integer, optional | Number of wanted copies (sum of the compact counts) the exporter could not write because the card has no usable passcode (0 if absent). The Desktop always writes it. The phone warns when it is above 0. `[CONFIRM]` copies, not lines. |
| `entries` | array | See below. Order = Desktop display order. |

## 3. Entries

One entry per distinct (`passcode`, `print_code`, `artwork`, `condition`, `rarity`) of the Desktop's compact OuicheList. **The status and the place where the card is wanted are not part of this key** (confirmed by you, 05/12/2026: wanted copies are grouped even if they are not sorted to the same place, and whether a copy is missing or only substandard does not split the entry). `[S4-57]` Entries are written in this order: all `missing` lines in compact-list order, then all `substandard` lines in compact-list order (the order of the Desktop compact view, "Cards to acquire" then "Copies to upgrade"). `[CONFIRM]` order. The Desktop writes every field of the table for every entry (an absent value is `null`), except `owned`, which only `substandard` entries carry; the reader still accepts a missing optional field.

| Field | Type | Meaning |
| --- | --- | --- |
| `passcode` | string | Decimal digits, no leading zero (the reader strips them anyway). Never the print code. The Desktop database gives each artwork variant of a card its own passcode (`CardDatabaseManager.getPassCodeToOtherPassCodes`, artwork order). The file always carries the passcode of the first artwork of the card and gives the variant in `artwork`, so that all variants group under the passcode the phone identifies. `[CONFIRM]` base passcode: read in `CardDatabaseManager`, the roadmap (05/12/2026, `label_check`) reports that all 13,961 distinct classifier label ids are main passcodes of `cardinfo.json`, which supports this choice; the Desktop database itself has not been compared with the labels, and a real scan of a multi-artwork card is still to do. `[S4-62]` |
| `print_code` | string or null | Specific edition wanted (e.g. `LOB-EN005`), `null` = any edition. Shown as text only, never checked by the scanner. Free text for the reader. The Desktop writes the print code of the wanted card when it has one (a deck or collection line written with a print code); `[CONFIRM]` deduced from `CardFactory` and the file formats, not run on a real list. |
| `artwork` | integer or null | `CardElement.artwork` (the `*N` of the files), written only when the slot has the "specific artwork" flag and N >= 1. `null` = any artwork. N >= 1 = that artwork is required. The phone cannot tell artworks apart: it only shows "artwork #N required". N is the Desktop's own numbering; it identifies an image on the phone only if the card data of the phone is produced with the same numbering (section 7). |
| `count` | integer 1..999 | Copies still wanted = the compact OuicheList count for this line (Desktop rules 1 to 3 already applied). Authoritative for "x N left". |
| `condition` | string or null | Code of `CardCondition`: `M`, `NM`, `EX`, `GD`, `PL`, `PO`, `DM`. Required condition, **that or better** (Desktop: owned ordinal <= required ordinal). `null` = no requirement shown, the card counts as fine whatever its condition (owner decision, 04/12/2026; the Desktop treats it as `GD`). The phone shows unknown codes as they are. |
| `rarity` | string or null | Code of `CardRarity` (e.g. `R`, `SR`, `UR`). The Desktop requires exactly this rarity. `null` = none. |
| `status` | string | `missing`: at least one wanted copy is not owned at all. `substandard`: every wanted copy is covered by an owned copy that fails the condition/rarity requirement (Desktop `OWNED_SUBSTANDARD`). An entry that groups both kinds is `missing`; its `owned` array still lists the lower quality copies. Substandard lines are exported (owner decision, 04/12/2026). `[CONFIRM]` how a mixed entry is labelled: it is the author's reading of the 05/12 answer, and the phone of DRAFT 4 shows nothing from `owned` for `missing`. |
| `owned` | array, optional | For `substandard` entries, and for a `missing` entry that also groups substandard copies: the owned copies that do not fill the slot, objects `{ "condition": string or null, "rarity": string or null }` (the owned copy's own values, `null` = not set on that copy). At most `count` objects, in display order of the slots. The phone shows them ("you own: condition PL, rarity C"). Empty or absent: the phone only says a lower quality copy is owned (the Desktop writes an empty array when it does not know the copy, which can happen after an incremental update, see section 4 rule 3). Not written when no owned copy is involved. |
| `origins` | array | Where the card is wanted: objects `{ "collection": string or null, "deck": string or null }`. `collection` only: the collection's own cards. `deck` only: a standalone deck. Both: a deck of a collection. Information only, **not** a split of `count`. May be empty. |

## 4. Exporter rules (Desktop)

1. Source: the compact OuicheList (`maOuicheList` with `maOuicheListCounts`, status `MISSING`) and the substandard
   compact list (`maOuicheListSubstandard` with counts). Owned slots are never exported.
2. The Desktop compact key is `imagePath|printCode|condition|rarity`: it maps directly to the entry (no merging across
   print codes). `print_code` is `null` when the Desktop wants no specific edition. Compact keys (from the missing list and from the
   substandard list) that give the same (`passcode`, `print_code`, `artwork`, `condition`, `rarity`) (they differ only by the image path
   or by the status) are written as one entry: counts added (capped at 999), origins and owned copies concatenated. `[S4-57]`
3. For `substandard` lines, `owned` is filled with the condition and rarity of the owned copy matched to each slot.
   **Desktop change, done (commit `1771fb7` plus this change):** before it, `OuicheListComputer` marked the slot
   `OWNED_SUBSTANDARD` either by only changing its status (non-loose: the slot kept the wanted condition/rarity and forgot
   the owned copy) or by replacing the slot with the owned pool copy (Loose Collections: the wanted condition, rarity,
   artwork and print code were lost and the compact key was built from the owned values). Now the wanted slot always stays in
   place and `CardElement.getMatchedOwnedCopy()` remembers the owned copy (a transient field, never saved, not copied by the
   copy constructor, cleared whenever the status changes away from `OWNED_SUBSTANDARD`). `OuicheListUpdater` sets it in
   `onOwnedCardAdded` and `onDeckCardAdded` and transfers it when a missing slot displaces a substandard one.
   Detection of the substandard status at generation is required (confirmed by you, 05/12/2026: if it could not be done it would be a bug), and the owned copy is only a transient value of the slot, not part of the saved OuicheList data. `[S4-61]` Known limit: the incremental updates do not follow edits of an owned copy's condition or rarity (see `ouichelist.md`,
   "Synchronisation"), so the remembered values can be stale until the OuicheList is recomputed; the export button recomputes it first.
4. `origins` are collected from the detailed OuicheList: every collection card list, deck and standalone deck that holds
   a non-owned slot (missing or substandard) with the same compact key as a line of the entry, without duplicates, in display order.
5. A slot whose card has no passcode (null, empty, not only decimal digits, or only zeros) is skipped and counted in `skipped_without_passcode` (by number of copies).
6. The file is written completely or not at all (temporary file in the same folder, then rename; the temporary file is deleted on failure).
7. Implementation: `Model.CardsLists.OuicheListMobileExporter` (builds and writes the file, reads the compact and the detailed OuicheList,
   changes nothing) and `Controller.OuicheListMobileExportService` (the button action, section 7). Tests: `OuicheListMobileExporterTest`,
   `OuicheListSubstandardMatchTest`.

## 5. Reader rules (Mobile)

(Unchanged from DRAFT 4. A file that cannot be read is refused as a whole with the reason shown, and the current list stays in place.)

- Refuses the whole file when: not JSON, `format` differs, `format_version` is missing or higher than supported,
  `exported_at` or `entries` is missing. A refused file never replaces the current list.
- Ignores (and counts, then reports) an entry that is not an object, has a non-numeric or missing `passcode`, `count`
  outside 1..999, `artwork` that is not null or an integer 1..99, or an unknown `status`.
- Matching: the scanned label's passcode is compared to `passcode` after removing leading zeros. All entries with that
  passcode are shown, in file order. No entry = "not in the OuicheList".
- A new import replaces the previous list entirely.

## 6. Desktop button (OuicheList tab)

Confirmed by you (05/12/2026): the button and its place, the output folder and file name, recomputing first, the result dialogs, no dirty mark. `[S4-58]` `[CONFIRM]` still open: it runs on the JavaFX thread without progress bar or Cancel (author's deviation from the proposal you accepted; see below).

- Button "OuicheList mobile", in the header of the OuicheList tab, under the Generate buttons (`SharedCollectionTab.buildOuicheListHeader`).
- Action: loads My Collection and Decks and Collections if they are not loaded, recomputes the detailed and the compact OuicheList (the same computation as the
  Generate buttons, without the HTML files), refreshes the OuicheList view, then writes `<Output folder>/OuicheListMobile_<yyyy-MM-dd>.txt`
  (the folder of `OuicheList.txt`, no file dialog; a file of the same day is replaced). It runs on the JavaFX thread like the Generate buttons, because the OuicheList lives
  in static state used by the view; no progress bar and no Cancel button for now (the spec's rule "progress bar with Cancel" for operations over ten seconds is not met if the recompute is slow: not measured). The time of the recompute and of the write is logged.
- Result: an information dialog with the path and the number of entries; a warning dialog when `skipped_without_passcode` is above 0 ("N wanted cards were not exported because they have no passcode."); an error dialog when anything fails (nothing is written then).
- No "dirty" mark and no sound: the export modifies nothing (`ouichelist.md`, S4-21).
- Texts are hard-coded in English (no language-file mechanism exists yet).

## 7. Open points

- Card data on the phone (names in the user's language, card image to compare with the scanned card): a
  separate file or pack keyed by passcode, with its own contract. Confirmed by you (05/12/2026): its source is the same database as the Desktop's, so the artwork numbers match. `[S4-59]` Size and update path still to decide. Not in V1 scope
  as written in the roadmap (decision of 29/11).
- `[CONFIRM]` Language: only expressed through the print code (e.g. `-EN`, `-FR`); no separate field.
- Artwork: a number says nothing to the user. The needed artwork must be shown as an image, which depends on the card
  database above (owner decision, 04/12/2026). Until then the phone shows "artwork #N required".
- Cards without passcode: the result dialog and the log list them with the reason (print code not in the database, Konami ID without passcode, unusable passcode). The first real export (05/12/2026) left out 38 wanted cards of 2025 entries. Cause given by you (05/12/2026): the export is right; an earlier save, made while those cards were not recognised, wrote lines with `null` instead of their codes, so the defect is in the save, not in the export. `[S4-60]` That save defect (codes dropped when a card is not recognised) is a data loss, not handled here, and Checked in code on 06/12/2026 (`OuicheListIO.ouicheListSave`, `CardElement.toString`, commit `1771fb7`): a card with neither passcode nor print code is written as an empty line, not as the text `null`; where the `null` lines come from (e.g. the collection save, `toCollectionString`) is not reproduced yet. You asked to identify the 38 cards first (the list is in the result dialog), then decide if it is a bug. `[S4-63]`
- Later, each card should have a condition on the Desktop (owner remark): `condition` null then disappears.
- Rarity is an exact match on the Desktop (`OuicheListComputer.ownedCopySatisfiesQuality`); the phone just displays it.
