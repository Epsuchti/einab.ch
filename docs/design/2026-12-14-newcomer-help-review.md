# Review: built "Was Neulinge jetzt brauchen" (v97) against the proposal

Date: 2026-12-14. Proposal: `docs/design/2026-12-14-newcomer-help.md`. Reviewed: `newcomer-needs.component.{ts,html,scss}`,
the `needs.*` keys in de/en/gws, and the eight screenshots in `e2e/screenshots/review-v97/`. No product code changed.
Only German was captured; en and gws were checked in the JSON files, not on screen.

## Verdict

The build follows the proposal and the main goal is met: each blocked newcomer is counted once, the reasons add up to
the headline, and the first card says which EinAb frees them. The three deliberate differences (server-side COMBINED need,
union for "Hilft insgesamt", hiding single needs that are only offered under "Oder einzeln") are all better than what I
proposed and answer proposal questions 1 and 2. One layout bug must go before release; the rest is about length and order.

## Must fix

### 1. "Gibst du bereits" tag breaks the card head on phones

Seen: `mobile-combined-dashboard.png` card 1 (tag in three lines "Gibst / du / bereits", title pushed to three lines);
`mobile-combined-page.png` cards 1 to 3 and `mobile-partial-dashboard.png` card 1 (tag in two lines inside a stretched green
box, "Markt-EinAb / anbieten" wraps although there is room).
Cause: at `max-width: 640px` `.need__head` is `flex-wrap: nowrap`, so title and tag shrink against each other.
Change (scss only):

```scss
.need__head p-tag { flex: none; white-space: nowrap; }

@media (max-width: 640px) {
  .need__head {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr);
    align-items: start;
    gap: 0.3rem 0.55rem;
  }
  .need__head p-tag { grid-column: 2; justify-self: start; }
}
```

The tag then sits on its own line under the title, aligned with the title text, and never wraps. If the nowrap does not
reach PrimeNG's inner label, set it on `::ng-deep .p-tag-label`. Remove the now unused `flex-wrap: nowrap` in that block.
Why: this is the first card a giver sees, and en ("You already give these") is longer than de, so it gets worse there.

## Should fix

### 2. Dashboard widget is too long on a phone

Seen: `mobile-combined-dashboard.png` and `mobile-partial-dashboard.png` are about 3.2 times as tall as they are wide. A phone
screen is about 2.1 times, so the needs block alone is roughly 1.5 screens, below the widget header and the stepper.
Change: add an input `compact` (default false), set to true in `newcomer-funnel-widget.component.html`. In compact mode:
- hide `.needs__bar` and `.needs__legend`, keep the one sentence `needs.missingPlaces*` / `placesButWrongKind`;
- do not render `.need__alt` ("Oder einzeln");
- when `unblockCards().length > 0`, render no `otherCards` and no "Auch hier fehlen Plätze" label. When nobody is blocked
  (state `short`) keep up to 3 cards as today.
Why: the widget's job is the one action that frees people; everything else is one tap away through the "showMore" button
in the widget header. With these three cuts the combined case is headline, reasons, one card and one sentence, about one screen.
The page keeps everything.

### 3. Move the places sentence, bar and legend below the unblocking cards

Seen: all eight screenshots. The headline and "Woran es liegt" talk about 7 people, then "Insgesamt fehlen 123 EinAb-Plätze",
"6 Plätze frei" and "129 werden gebraucht" switch to places for all newcomers, then the cards return to the 7.
On `mobile-combined-page.png` this puts about 150 CSS px between the reasons and the card that solves them.
Change (state `withoutPlace` only; `short` stays as is). New order in the template:
headline, `.needs__why`, label `needs.howToHelp`, tip, unblocking `<ol>`, `needs-rest` line, label `needs.alsoShort`,
`.needs__sub`, `.needs__bar`, `.needs__legend`, other `<ol>`. Show the label and the sub sentence even when `otherCards` is empty.
Why: reasons and fix then sit next to each other, and the general shortage introduces exactly the cards it explains.
This changes point 3 of my own proposal ("Sub line, bar and legend as today"); seeing it built, that order was wrong.

### 4. "Oder einzeln" rows: wrapping and tap size

Seen: `mobile-combined-page.png` and `mobile-combined-dashboard.png`. The count breaks mid-phrase ("· 4 der 7 können / damit
wieder buchen") and the two links are about 19px tall with 3px between them.
Change: wrap the count in a span and let it move as a whole; give the rows room on phones.

```html
<span class="need__alt-count">· {{ alternativeText(alternative) }}</span>
```
```scss
.need__alt-count { white-space: nowrap; }
@media (max-width: 640px) {
  .need__alt { gap: 0; }
  .need__alt a { display: inline-block; padding-block: 0.3rem; }
}
```

Why: two text links stacked this closely are easy to mis-tap, and the wrong one creates a different EinAb. 24px is the
WCAG 2.2 minimum target height.

### 5. Rest line: say whose EinAb, and detach it from card 2

Seen: `desktop-partial-page.png`, `mobile-partial-page.png`: "Für 2 weitere reicht eine neue EinAb allein nicht." directly
under the Bäckerei card, three lines after "2 finden nur Plätze bei EinAb-Gebenden, bei denen sie schon waren".
Read together this sounds as if no new EinAb from anyone helps, while the code computes it for this viewer.
Change, if the server count is indeed per viewer (please confirm):
- de `unblockRestOne`: "Für {count} weitere Person reicht eine neue EinAb von dir allein nicht."
- de `unblockRestMany`: "Für {count} weitere reicht eine neue EinAb von dir allein nicht."
- en (both): "For {count} more, a new EinAb from you alone is not enough."
- gws One/Many: "Für {count} wiiteri Person langet e neui EinAb vo dir elei nöd." / "Für {count} wiiteri langet e neui EinAb vo dir elei nöd."
Give the line its own class instead of `.need__facts`, with `margin-top: 0.15rem` and `padding-inline: 0.9rem`, so it lines
up with the card text and does not read as a caption of the last card.

## Nice to have

### 6. Unblocking cards: keep the red border, drop the red background

Seen: `desktop-partial-page.png` and `mobile-partial-page.png`: three tinted blocks in a row (reason box, card 1, card 2).
Change: `.need--unblocks { background: var(--app-surface); }`, border unchanged.
Why: the tint is light and not a real problem, but problem and solution currently look the same. With a white card the tinted
box means "what is wrong", the red border and lock line mean "this is for those people", and the green button stands out more.
The reason box itself is right as built; I would not reduce it.

### 7. Screen reader details in the reason list

`<span class="needs__why-title">` and the `aria-label` on the `<ul>` announce "Woran es liegt" twice. Give the span an `id`
and use `aria-labelledby` on the `<ul>`. Add `role="list"` to that `<ul>` and to both `.needs__actions` lists, because
`list-style: none` removes list semantics in Safari/VoiceOver.

### 8. "Oder einzeln" count when one EinAb alone frees everyone

`alternativeText()` always uses `needs.unblocks*`, so a single need with `withoutPlace === newcomersWithoutPlace` would read
"7 der 7 können damit wieder buchen". Use `needs.unblocksAll*` in that case, as `unblocksText()` does. Rare, cosmetic.

## Answers to the three questions

- Tag wrap: a bug, see item 1.
- Widget length: not OK on a phone. Do all three cuts in item 2; hiding the bar alone saves too little.
- Order and weight: order should change as in item 3. The reason box is not too heavy. The card tint is optional (item 6).

## Checked and fine

- Counts: reasons add up to the headline in both scenarios; "3 der 6", "1 weitere Person", "Für 2 weitere" add up to 6.
- Combined card: title, split line, "Hilft insgesamt 58 Neulingen", filled button, two-line button label at phone width.
- Compact phone rows with the round "+" for cards that free nobody; ranks continue across the two lists.
- Desktop at 1280px: nothing to change beyond items 3, 5 and 6.
- Test ids match the proposal. `needs.footnote` and `needs.ofThemWithoutPlace*` are gone from all three languages.

## Still open from the proposal

- Question 6: a native speaker should read the new gws strings (for example "A was es liit", "wo ine no fehled") before release.
- Not verified here: en and gws on a phone, the one-person state, `canCreate = false`, and the widget inside its real card padding
  at 360px. Worth one more screenshot run after item 1.
