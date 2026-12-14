# Pot of Greed Manager — OuicheList

**Status: DRAFT.** Inventory of the tab (header, computation, display, persistence,
sync, interactions), extracted from code. Everything is `[CONFIRM]` (deduced from
code) unless marked confirmed by you. The navigation menu, middle tree, right pane,
card cell, shortcuts and filter are shared and live in `shared-layout.md`.

## Role

The OuicheList lists **all cards wanted by Decks and Collections** (confirmed). The
ones you already own can be hidden ("Hide owned cards"). It is **computed**, not
edited data: a deep copy of Decks and Collections whose slots carry a status.

## Statuses (per wanted slot)

| Status | Meaning |
|---|---|
| MISSING | no owned copy available for this slot |
| OWNED_SUBSTANDARD | an owned copy was matched but is below the required condition or rarity; the slot keeps the WANTED condition and rarity and remembers the matched owned copy (`CardElement.getMatchedOwnedCopy()`, transient), in Loose Collections too |
| OWNED | an owned copy fully satisfies the slot |

Statuses are never saved in the model files.

## Header controls (inventory from `SharedCollectionTab`, `OuicheListGenerationService`)

| Control | Behavior today |
|---|---|
| Generate OuicheList – Decks and Collections | Loads My Collection and Decks if not loaded, **recomputes the full detailed list**, writes into `<app folder>/../Output/Lists/`: "Detailed OuicheList - List.html", "Detailed OuicheList - Mosaic.html", and the "Available Cards" pages; marks the tab dirty; plays the laugh sound. No view refresh was found in this path, so the tree may keep showing the old list until another refresh. `[CONFIRM]` |
| Save | Writes `<output folder>OuicheList.txt` (UTF-8, all cards of the detailed list, owned ones included, in a file layout of `===Collection===`, `---Deck---`, `---Collection---`, `===Decks===` headers) and clears the dirty mark. If nothing is generated: only a log line, no message. Also Ctrl+S. |
| Generate OuicheList – Type of cards | Builds the "compact" lists from the detailed list (recomputing it only if missing) and writes many HTML pages ("Available Cards", "OuicheList", a mosaic page, "MonsterList", "SpellList", "TrapList", about 25 monster-type lists, 14 monster-kind lists, 6 spell lists, 3 trap lists); marks the tab dirty; laugh sound. |
| Generate All Lists | In order: load My Collection, export its HTML, load Decks and Collections, export their HTML, generate the OuicheList, generate the Type-of-cards lists. Errors only logged. |
| Compact / Detailed toggle | Label "Compact mode" at startup; switches between the **Detailed** tree view (default) and the **Compact** view (see below). |
| Mosaic / List toggle | Hidden at startup in Detailed mode; becomes visible after toggling to Compact and back (**confirmed bug:** the button must be visible from launch in Detailed mode). In Detailed mode, "List" offers the list rows, "Mosaic" offers the mosaic. In Compact mode it switches between the compact list (default) and the compact mosaic. |
| Hide owned cards | Toggle, off at startup; label becomes "Show owned cards". See display. |
| Show condition / rarity | Toggle, on by default (confirmed by you), shared flag. |
| OuicheList mobile | Recomputes the OuicheList (no HTML), then writes `<Output folder>/OuicheListMobile_<yyyy-MM-dd>.txt` for the Android app, and shows a result dialog (see `mobile-export.md`, section 6). Sets no dirty mark. `[CONFIRM]` proposed, not yet confirmed by you. |
| (Load) | **There is no Load button on this tab.** Loading an `OuicheList.txt` is done from the **Friend's Collection** tab header ("OuicheList" field + Browse + Load). It keeps only MISSING cards and **replaces the same in-memory OuicheList** this tab displays. Nothing is loaded at startup. |

No dialogs: errors and results go to the log only.

## Computation (inventory from `OuicheListComputer`)

- **Wanted slots**, in this order: normal Collections (with their linked-deck groups), standalone Decks, then Loose Collections.
- **Owned pool:** every owned copy, flattened across all Boxes and Categories (sub-boxes ignored). **The category a copy sits in is not considered**: a copy is available to any slot, whether or not it is already placed in a deck-named category.
- **Matching** is by **Konami ID** (card identity); a slot with a specific artwork (`*`) matches by artwork first. Print code and pass code are not used to match; print code is only part of the grouping key.
- **Two rounds:** round 1 requires the quality (status OWNED); round 2 fills remaining MISSING slots with any copy (status OWNED_SUBSTANDARD). In round 2 the wanted slot stays in place and remembers the owned copy taken from the pool; before the mobile export change, Loose Collections replaced the slot by the owned copy in round 2 (wanted condition, rarity, artwork and print code lost), and non-loose slots forgot the owned copy (verified at commit `1771fb7`, now fixed and tested).
- **Quality check:** the owned condition must be as good as or better than the required one, where an **unset condition counts as Good on both sides**; if the slot has a rarity, the owned rarity must equal it. So an owned Played copy does **not** satisfy a slot with no stated condition (it becomes OWNED_SUBSTANDARD). This matches the principle you stated (unset = default Good); the code's own comment says otherwise (stale).
- **Within a group:** copies of the same card shared by several decks of the same linked group are counted once (maximum, not sum); "don't remove" (`+`) cards count on top.
- **Loose Collections** are filled last, first from a full fresh pool, then from what is left. Their "don't remove" slots are never matched; their specific-artwork slots have no fallback to Konami ID matching (non-loose ones do). **General rule (confirmed by you), Loose or not:** a "Don't remove" (`+`) card must **appear in the OuicheList when it is not present in the Collection, even if a card of a deck already validates it** (a "don't remove" slot is not satisfied by a copy that serves another slot). Today Loose Collections' "don't remove" slots are never matched at all, so they always show as missing even when owned (code differs). "The Collection" is **My Collection** (confirmed by you): the card must be **physically present there, in addition to the copy that serves the Deck**. `[S4-44]` **Specific artwork (confirmed by you), Loose or not:** a slot with a specific artwork (`*`) is matched **only by that artwork**, with **no fallback** to another version of the card. Round 2 is not a fallback to another version: it only validates the slots for which **no specific artwork is requested**. Today: for non-loose Collections and Decks, an artwork slot that finds no artwork match falls back to Konami ID matching (`OuicheListComputer`, KonamiId sub-pass); Loose Collections have no such fallback (code differs for the non-loose case).
- **Compact lists:** per card key (artwork, print code, condition, rarity), counts: maximum within a deck group, sum across groups, a Collection's own card list shares with its decks (maximum), standalone decks count one per slot, Loose Collections only add cards not already listed.

## Display (inventory from `OuicheListController`, `CardTreeCell`)

- **Detailed view (default):** a tree of the Collections that have at least one slot not OWNED, then standalone Decks, Loose Collections last; Decks and sections as on the Decks tab, but **without** the "Archetypes" and "Cards not to add" sections. If nothing is missing: the label "Nothing missing!".
- **Stats label** on Collection and Deck rows: `(missing/total - missingPrice€/totalPrice€ - owned%)`; OWNED_SUBSTANDARD counts as missing.
- **Mosaic:** owned cards are grayed; OWNED_SUBSTANDARD gets a red glow and the hover warning ("⚠ The copy you own does not meet the condition or rarity requirements."); condition/rarity badges per the toggle.
- **List rows:** thumbnail, name (EN, FR fallback), border white (missing) or red (substandard), grayed if owned; substandard rows add "Required condition: …" and "Required rarity: …".
- **Compact view:** two sections, **"Cards to acquire"** (MISSING) and **"Copies to upgrade (owned but below required quality)"** (OWNED_SUBSTANDARD). Rows show FR, EN and JA names, "×N", unit price and "= total€"; substandard rows are orange with "Req. condition: …" (always the effective condition) and "Req. rarity: …". The left-pane filter applies to both sections. If both are empty after filtering: "OuicheList is empty."
- **Hide owned cards:** Detailed view hides OWNED slots (OWNED_SUBSTANDARD slots stay visible); the predicate is applied to **all** registered groups, not only this tab. Compact view hides, in "Cards to acquire", cards found in your owned collection right now; the upgrade section is never hidden.
- **Navigation menu:** the Collections and Decks that have missing cards, always highlighted ("This collection has missing cards." / "This deck has missing cards.").

## Persistence and dirty state

- The OuicheList is **not loaded at startup** and not saved automatically. On the **first visit** to the tab it is fully regenerated (this overwrites a list loaded earlier from the Friend's Collection tab, since both use the same in-memory list), HTML files are written, the sound plays and the tab becomes dirty.
- `isGenerated` means the detailed list exists in memory.
- Dirty (`* OuicheList`) is set only by the two generate buttons; incremental updates never set it. Close with unsaved changes follows the same "Unsaved Changes" dialog as the other tabs.
- Load re-import: standalone Decks come back as a Collection named "Decks===============" (dead branch in the reader).

## Synchronisation (inventory from `OuicheListUpdater`)

**Forward (My Collection / Decks and Collections → OuicheList)**, only once the list is generated, incremental:
- Owned card **added**: fills the first eligible MISSING slot (OWNED first, then OWNED_SUBSTANDARD); otherwise kept in the spare pool.
- Owned card **removed**: removed from the spare pool, otherwise the last slot it fills is freed (for a normal Collection/Deck only if no category named like it still holds the card).
- Deck card **added / removed / moved**: slot inserted or removed, satisfied from or returned to the spare pool; **reordered** within a section: statuses are swapped between same-card slots.
- **Not covered:** edits of an owned copy's condition or rarity, owned card moves and reorders, renames of Decks/Collections, structural changes (see `decks-and-collections.md`). Removing a card does not undo free within-group sharing: siblings stay OWNED until the next full regeneration. There is no automatic full-regeneration fallback.
- Identical duplicate slots are told apart by a `sourceIndex`.

**Reverse (OuicheList → Decks and Collections):** the tab shows a deep copy. In the **mosaic** view, dropping cards redirects to the real Deck/Collection group and card (found by name and index), applies the change there, and the updater re-syncs the copy; if the real target is not found the drop is rejected. Dropping a card on the right pane removes the real Deck/Collection card only (never an owned card). Other editing actions are not available on this tab.

## Interactions on this tab

- **Drag and drop:** only in the Detailed mosaic view (cards, gaps between cards, right-pane removal). List and Compact views have none.
- **Context menus:** none (cards, titles).
- **Keyboard:** Ctrl+S, Ctrl+Shift+S, Ctrl+Tab, Esc and Ctrl+C work. Delete does nothing; Numpad and Enter quick-add are for My Collection and Decks only. Ctrl+X, Ctrl+D, Ctrl+V and "↑3" on this tab were not verified. **Confirmed target: Ctrl+X, Ctrl+V and Ctrl+D all act on this tab, on the real Decks and Collections, with the OuicheList updated accordingly** (with Delete, see point 5). `[S4-19]` **"↑3" (detail-pane button, confirmed by you):** target = **complete to three copies in the real Deck/Collection**, like on Decks and Collections. Today: the button is shown on this tab and wired to `handleCompleteToThree`, but the container lookup (`findDirectContainer`) only handles tabs 0 and 1, so nothing happens here (code differs).
- **Scanner:** the Camera button is enabled, but scanning does nothing beyond OCR here (see `shared-layout.md`; target: tell whether the scanned card is wanted).

## Known defects found (not investigated)

- Generate buttons do not obviously refresh the displayed tree.
- Owned-card edits (condition, rarity), moves and reorders do not update the OuicheList (confirmed as wrong by you).
- Removing cards leaves free-shared siblings OWNED until regeneration.
- Standalone Decks reload from a saved OuicheList as a bogus Collection; `OuicheListIO.ouicheListSave` still writes an empty line for a card with no codes.
- First-visit regeneration overwrites an OuicheList loaded from the Friend's Collection tab; the Mosaic/List button is hidden at startup in Detailed mode.
- Hide owned cards is global (all registered groups), not scoped to this tab.
- List view uses red for substandard; Compact view uses orange; labels differ ("Required condition" vs "Req. condition").
- Stale comments (`ownedCopySatisfiesQuality` says any condition is accepted; key description in `OuicheList`). `//TODO fenêtre erreur` x3.
- Duplicate overwritten button handlers in `SharedCollectionTab`.

## Points to validate

1. **OWNED_SUBSTANDARD and "Hide owned cards":** such a card (owned but below the required quality) stays visible (confirmed by you, matches the code).
2. **Owned-card edits** (condition, rarity), moves and reorders must update the OuicheList **incrementally** (confirmed by you). Today they do not: bug / missing feature.
3. **Unset required condition = Good** makes a Played copy "substandard" for an unconstrained slot. Consistent with your principle. **Confirmed by you: intended**, including for slots whose condition was never chosen: a Played copy does not satisfy a slot without a stated condition (it becomes OWNED_SUBSTANDARD).
4. **First generation and Load.** Confirmed by you (target): the **first visit to either the OuicheList tab or the Friend's Collection tab generates a first version**, which is then **kept up to date** incrementally; it is **not reloaded** unless you use the Load button. Code today: only the OuicheList tab generates on first visit (the Friend's Collection tab does nothing on first visit), and that generation overwrites a list loaded earlier from the Friend's tab's Load button (both use the same in-memory list). Generate buttons recompute the list from scratch on demand today.
   **Confirmed target:** once the list is kept fully up to date without bugs, the two Generate OuicheList buttons no longer exist. They are replaced by **Export to HTML** (see point 8). Until then they stay as a manual full recompute.
5. **Actions available on this tab:** confirmed by you: a **card context menu** and **Delete / Cut** on the keyboard must exist and update the real Decks and Collections (not implemented today; Delete does nothing here, no context menu). **Long-term, those actions are provided by detail-area buttons and a right-click quick move rather than a context menu** (see `shared-layout.md`). Paste and Duplicate: see the Keyboard bullet in "Interactions on this tab" (confirmed). `[S4-20]` **Drag and drop (confirmed by you):** it must also work in the **Detailed List view** (not implemented today); the **Compact view stays read-only** (the effect of a change there would not be intuitive to predict, even with precise rules).
6. **Generate buttons** should refresh the displayed tree. **Superseded:** the buttons are to disappear (point 4). **Confirmed by you: the refresh bug is not to be fixed**: the buttons are simply **renamed** and keep their current function, which is to **export to HTML**. **Target (confirmed by you):** the export button computes the list **only if it does not exist** (in theory never, since the list is always loaded before the tab content can display). **Interim:** the buttons keep their current behavior, including the full recompute, until you are sure the OuicheList update works without bugs. `[S4-21]` **Dirty mark and sound (confirmed by you):** the `* OuicheList` mark appears when the list is **generated or modified**; today only the two Generate buttons set it and incremental updates never do (code differs). **An export without any modification sets no mark (confirmed by you).** **Sound:** it only signals the end of the task; the export is now fast, so it **may be removed, not decided yet**.
7. **Hide owned** applies **only to the OuicheList tab** (confirmed by you). Today it is applied to all registered groups (code differs).
8. **Export buttons (confirmed by you).** The OuicheList tab gets an **Export to HTML** button in place of the Generate buttons. Button names must state what each one exports (e.g. detailed lists vs type-of-cards lists); if the export is fast enough, a **single** button replaces them. The export must not block the UI and shows a progress bar (rules in `shared-layout.md`, "Loading and background work"). **Confirmed by you: a single "Export to HTML" button if the export is fast enough, otherwise several** (named for what each exports). **"Generate All Lists" disappears**, replaced by the single export button (confirmed by you).
