# Mobile recognition fallback (name, then print code) and options not built

Status: DRAFT 2, 17/12/2026 (owner's decisions `[S4-103]`, section 0). **Nothing here is built.** The idea and the order of the steps are the owner's (`mobile-display.md` section 7); every
other statement not listed in section 0 is a proposal `[CONFIRM]`.

## 0. Decisions `[S4-103]` (confirmed by the owner, 17/12)

- The fallback stays **outside V1**.
- The OCR is **the best performing one**; the licence of the library is not a selection criterion.
- The app tries the name first, then the print code; the print code is **built** first.
- It starts by itself after 3 s on a card that stays unrecognised, with no button.
- Neither "download all images" nor a foreground service for the first build is in V1.

## 1. Purpose

Identify a card that the classifier does not accept: a doubtful image, or a card without a classifier label (750 recent cards,
`mobile-display.md` section 7). It does not correct a card that the classifier accepts wrongly.

## 2. Steps `[CONFIRM]`

1. **Classifier** (today): detection of the card, then identification.
2. **Name.** A card that stays in place and is not accepted for 3 s (to tune) gets its name zone read: top of the card, then the bottom if the card
   is upside down.
3. **Print code.** If the name gives nothing, the sheet asks: "Move closer to read the print code". The code is read under the artwork on the right.
4. **Nothing found:** the sheet stays "Not sure", as today.

One card at a time. Reading stops as soon as the card is identified, leaves the view or moves. No automatic validation: the user presses Validate.

## 3. Matching `[CONFIRM]`

- **Name:** compare without case, accents, spaces and punctuation with the names of the eight languages (en, fr, de, es, it, pt, ja, ko). Accept one
  card only: an exact match, or a close match clearly ahead of the second one. Otherwise no result.
- **Print code:** read the shape `SET-XX000`, try the usual confusions (O and 0, I and 1), look up the print code table (no network). Accept only
  when all the variants that exist give the same card.
- The sheet says how the card was identified ("by name", "by print code").
- A print code also tells the edition: the sheet may show "this is the edition wanted" or "another edition". Not part of the first version.

## 4. OCR choice (to be measured, `[S4-103]`)

| Candidate | Notes |
|---|---|
| ML Kit Text Recognition, bundled | Offline; Latin, Japanese and Korean; about 4 MB per script per architecture; proprietary |
| PaddleOCR PP-OCRv5 mobile | Apache-2.0; ONNX versions exist, and the app already ships ONNX Runtime; Latin, Japanese and Korean models `[VERIFY]` on the phone |
| Tesseract | Apache-2.0; expected to read camera images less well |

Measured on the same photos of the owner's cards: share of names and of print codes read correctly, then time per read. The best one is taken.

The OCR sits behind a pure Kotlin interface (image zone in, text lines out), so it can be replaced; matching and state are pure Kotlin with JVM tests.

## 5. Order of work `[CONFIRM]`

1. A measurement on photos of the owner's cards: the comparison of section 4.
2. Print code (Latin script, exact answer).
3. Name, Latin languages first, then Japanese and Korean.
4. Binder mode.

## 6. Options not built

- **Download all images** (about 2.4 GB, `mobile-card-database.md` section 7): a button in Settings, Wi-Fi only, resumable. Not in V1 (`[S4-103]`).
- **Foreground service for the first build**: the build (about 5 minutes) runs while the app is open and resumes where it stopped. Not in V1 (`[S4-103]`).
