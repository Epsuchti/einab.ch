# Proposal: "Was Neulinge jetzt brauchen" says what the blocked newcomers are missing

Date: 2026-12-14. Mockup: `docs/design/2026-12-14-newcomer-help.html` (open in a browser, no network needed).
Scope: `client/src/app/pages/newcomer-funnel-page/newcomer-needs.component.{ts,html,scss}` and the `needs.*` i18n keys. Design only, no product code changed.

## Problem

The headline says "7 Neulinge finden gerade keinen einzigen Platz", but nothing says why. Below it, every card
repeats "4 davon können sonst nichts buchen". It is the same 4 people each time, and the other 3 (who need a
Fairteiler visit) never appear. A footnote has to explain the double counting. Givers cannot tell which single
EinAb would get the 7 booking again.

The backend now sends `funnel.blocked` (reason and count, each person once) and `need.unblocks` (blocked newcomers
this need frees that no higher-ranked need already frees). The design uses only those unique counts for the red numbers.

## Structure (top to bottom)

1. Label `needs.title`, headline as today ("**7 Neulinge** finden gerade ...").
2. New: reason list "Woran es liegt", one row per `blocked` entry: count, icon, plain sentence. Counts add up to the headline.
3. Sub line, bar and legend as today.
4. Label `needs.howToHelp`, then the cards:
   - Cards with `unblocks > 0` come first, tinted as today's top card. Each has a bold line with a lock-open icon:
     first card "4 der 7 können damit wieder buchen" (or "Alle 7 ..."), later cards "3 weitere können damit wieder buchen".
     Second line: "Hilft insgesamt 55 Neulingen", then the facts line as today.
   - Combined card: when a category need and the Fairteiler need both have `unblocks > 0`, they merge into rank 1,
     "Grossabholung-EinAb mit Fairteiler-Besuch anbieten", "Alle 7 können damit wieder buchen", small line
     "4 über die Kategorie, 3 über den Fairteiler-Besuch". The two single EinAbs stay reachable as text links
     under "Oder einzeln:", each with its own unique count ("4 der 7", "3 der 7").
   - If the shown unblock counts do not reach the headline number: one muted line `needs.unblockRest`.
   - Cards with `unblocks = 0` follow under a small label "Auch hier fehlen Plätze", neutral border, wording as today
     ("Hilft 53 Neulingen", facts). No "davon" anymore.
5. Footnote removed. The Fairteiler tip box only shows when no Fairteiler or combined card is in the list.

## States

| State | Condition | What shows |
|---|---|---|
| Blocked (main) | `newcomersWithoutPlace > 0` | headline, reason list, bar, unblocking cards, then "Auch hier fehlen Plätze" |
| Blocked, combined | plus category need and Fairteiler need with `unblocks > 0` | rank 1 is the combined card |
| Blocked, 1 person | `newcomersWithoutPlace = 1` | singular wording; "Damit kann er oder sie wieder buchen" |
| Short | nobody blocked, needs with severity not OK | `needs.headlineShort`, bar, neutral cards, tip if Fairteiler required |
| Covered | nobody blocked, no short needs | green box as today |
| Nobody | `newcomersNeedingEinAbs = 0` | green box as today |
| Cannot create | `canCreate = false` | same content, no buttons; "Oder einzeln" rows are plain text |

Card limit: `maxActions` counts cards after merging (widget 3, page all). Unblocking cards are never cut in favour of others.

## Visual spec (tokens from `client/src/styles.scss`)

- Reason list `.needs__why`: `border-left: 3px solid var(--app-danger)`, background `color-mix(in srgb, var(--app-danger) 5%, var(--app-surface))`,
  radius `0 var(--app-radius-sm) var(--app-radius-sm) 0`, padding `0.6rem 0.8rem`, rows `0.92rem`, gap `0.3rem`.
  Count in `var(--app-danger)`, bold, tabular numbers, right-aligned in a `1.7rem` column; icon `var(--app-text-muted)`.
  Title `0.82rem`, weight 650, `var(--app-text-muted)`.
- Unblocking card `.need--unblocks`: exactly today's `.need--top:not(.need--low)` (danger 35% border, danger 4% background).
  Applies to every card with `unblocks > 0`, not only rank 1.
- Unblock line `.need__unblocks`: `0.98rem`, weight 700, `var(--app-text)`; icon `pi pi-lock-open` in `var(--app-danger)`.
  Split line under it: `0.85rem`, weight 500, `var(--app-text-muted)`.
- "Oder einzeln" `.need__alt`: `border-top: 1px dashed var(--app-border-strong)`, `0.86rem`, links in `var(--app-primary-strong)` weight 600.
- Rest line and second label reuse `.need__facts` / `.needs__label`. Rank badge, `p-tag` "Gibst du bereits", buttons unchanged:
  filled green on rank 1, outlined on the others.
- Icons (PrimeIcons): Fairteiler `pi-heart`, no place `pi-calendar-times`, experience `pi-star`, giver `pi-user`.
- Dark: the app has no dark theme (`darkModeSelector: 'none'`). The mockup's dark toggle is a sketch only; all new parts use tokens and `color-mix`, so they follow if a dark theme arrives.

## Labels and i18n keys

Reused unchanged: `needs.title`, `newcomers*`, `headlineWithoutPlace*`, `headlineShort`, `missingPlaces*`, `placesButWrongKind`, `barLabel`, `free*`, `needed`,
`howToHelp`, `actionCategory`, `helps*`, `fairteilerNewcomers*`, `placesFree*`, `places*`, `waitingLong*`, `fairteilerHint`, `givesAlready`, `createCategory`,
`createFairteiler`, `covered`, `coveredDetail`, `nobody`, `allCategories`, `fairteilerTip`.
Remove: `needs.footnote`, `needs.ofThemWithoutPlaceOne`, `needs.ofThemWithoutPlaceMany`.

| Key (`needs.`) | de | en | gws |
|---|---|---|---|
| `actionFairteiler` (changed) | EinAb mit Fairteiler-Besuch anbieten | Offer an EinAb with a Fairteiler visit | EinAb mit Fairteiler-Bsuech abiete |
| `blockedTitle` | Woran es liegt | What's in the way | A was es liit |
| `blockedFairteilerOne` | braucht als Nächstes einen Fairteiler-Besuch, dafür ist kein Platz frei | needs a Fairteiler visit next, and no such place is free | bruucht als Nächschts en Fairteiler-Bsuech, defür isch kei Platz frei |
| `blockedFairteilerMany` | brauchen als Nächstes einen Fairteiler-Besuch, dafür ist kein Platz frei | need a Fairteiler visit next, and no such place is free | bruuched als Nächschts en Fairteiler-Bsuech, defür isch kei Platz frei |
| `blockedNoPlaceInCategoryOne` | findet keinen freien Platz in den Kategorien, die ihm oder ihr noch fehlen | finds no free place in the categories they still need | findet kei freie Platz i de Kategorie, wo ihm oder ihre no fehled |
| `blockedNoPlaceInCategoryMany` | finden keinen freien Platz in den Kategorien, die ihnen noch fehlen | find no free place in the categories they still need | findet kei freie Platz i de Kategorie, wo ine no fehled |
| `blockedExperienceOne` | findet nur Plätze, für die mehr Erfahrung nötig ist | only finds places that require more experience | findet nur Plätz, wo meh Erfahrig bruuched |
| `blockedExperienceMany` | finden nur Plätze, für die mehr Erfahrung nötig ist | only find places that require more experience | findet nur Plätz, wo meh Erfahrig bruuched |
| `blockedGiverOne` | findet nur Plätze bei EinAb-Gebenden, bei denen er oder sie schon war | only finds places with EinAb givers they have already had | findet nur Plätz bi EinAb-Gebende, wo er oder sie scho gsi isch |
| `blockedGiverMany` | finden nur Plätze bei EinAb-Gebenden, bei denen sie schon waren | only find places with EinAb givers they have already had | findet nur Plätz bi EinAb-Gebende, wo sie scho gsi sind |
| `unblocksAllOne` | Damit kann er oder sie wieder buchen | They can book again with this | Demit cha er oder sie wieder bueche |
| `unblocksAllMany` | Alle {total} können damit wieder buchen | All {total} can book again with this | Alli {total} chönd demit wieder bueche |
| `unblocksOne` | {count} der {total} kann damit wieder buchen | {count} of the {total} can book again with this | {count} vo de {total} cha demit wieder bueche |
| `unblocksMany` | {count} der {total} können damit wieder buchen | {count} of the {total} can book again with this | {count} vo de {total} chönd demit wieder bueche |
| `unblocksMoreOne` | {count} weitere Person kann damit wieder buchen | {count} more can book again with this | {count} wiiteri Person cha demit wieder bueche |
| `unblocksMoreMany` | {count} weitere können damit wieder buchen | {count} more can book again with this | {count} wiiteri chönd demit wieder bueche |
| `unblockRestOne` | Für {count} weitere Person reicht eine neue EinAb allein nicht. | For {count} more, a new EinAb alone is not enough. | Für {count} wiiteri Person langet e neui EinAb elei nöd. |
| `unblockRestMany` | Für {count} weitere reicht eine neue EinAb allein nicht. | For {count} more, a new EinAb alone is not enough. | Für {count} wiiteri langet e neui EinAb elei nöd. |
| `helpsTotalOne` | Hilft insgesamt {count} Neuling | Helps {count} newcomer in total | Hilft insgesamt {count} Neuling |
| `helpsTotalMany` | Hilft insgesamt {count} Neulingen | Helps {count} newcomers in total | Hilft insgesamt {count} Neulinge |
| `actionCombined` | {category}-EinAb mit Fairteiler-Besuch anbieten | Offer a {category} EinAb with a Fairteiler visit | {category}-EinAb mit Fairteiler-Bsuech abiete |
| `createCombined` | {category}-EinAb mit Fairteiler erstellen | Create {category} EinAb with Fairteiler | {category}-EinAb mit Fairteiler erstelle |
| `combinedSplit` | {categoryCount} über die Kategorie, {fairteilerCount} über den Fairteiler-Besuch | {categoryCount} through the category, {fairteilerCount} through the Fairteiler visit | {categoryCount} über d Kategorie, {fairteilerCount} über de Fairteiler-Bsuech |
| `orSeparately` | Oder einzeln: | Or separately: | Oder einzeln: |
| `alsoShort` | Auch hier fehlen Plätze | Places are short here too | Au da fehlet Plätz |

The reason key is `needs.blocked` + the enum member name (`Fairteiler`, `NoPlaceInCategory`, `Experience`, `Giver`) + `One`/`Many`.
The combined button links to the existing route with `?newEinAb=<CATEGORY>&fairteiler=1`, which the teacher dashboard already reads.

## Accessibility

- Red is never the only signal: reasons have an icon and a sentence, unblocking cards have the lock-open icon and the bold sentence, and the tint is extra.
- Reason list is a `<ul>` with `aria-label` = `needs.blockedTitle`; each row reads as one sentence ("3 brauchen als Nächstes ..."). Icons are `aria-hidden`.
- Cards stay in an `<ol>`; the rank badge stays `aria-hidden`. Bar keeps `role="img"` and `needs.barLabel`.
- Phone round "+" buttons keep the full label for screen readers (as today). "Oder einzeln" links carry the full create label as link text.
- Contrast: `--app-danger` on the 5% tint and `--app-text-muted` on white both stay above 4.5:1.

## Mobile (412px)

- Reason rows wrap inside their text column; count and icon stay on the first line.
- Unblocking cards and the combined card keep a full-width button, whose label may wrap to two lines.
- Cards with `unblocks = 0` use today's compact row with the round 2.75rem "+" button.
- "Oder einzeln" rows stack, one link per line. No horizontal scroll at 412px in any language.

## Test ids

The component has no `data-testid` today and the e2e folder does not reference its classes, so there is nothing to keep.
Proposed new ids: `needs`, `needs-headline`, `needs-blocked`, `needs-blocked-<Reason>`, `need-combined`, `need-<KIND><CATEGORY>`,
`need-unblocks`, `need-cta`, `needs-rest`. Keep the class names `.needs__*` and `.need__*`; rename `.need--top`/`.need--low` to `.need--unblocks`.

## Rejected alternatives

1. Chips on every card ("4 ohne Platz" tag per card, as today but as tags). Still repeats the same people on several cards and
   still needs the footnote; it only restyles the confusion.
2. A stacked, coloured segment bar for the 7 (one colour per reason, legend below). Relies on colour, needs a legend, and is
   harder to read on a phone than four short sentences. The numbers are small enough to say in words.

## Questions (with recommendation)

1. Can the client safely add the two `unblocks` for the combined card? It assumes the Fairteiler-blocked newcomers may book
   the top category when the EinAb includes a Fairteiler visit. Recommendation: have the backend confirm, or better send the
   combined count itself; until then show the combined card only with this confirmation, otherwise fall back to two separate cards ("4 der 7", "3 weitere").
2. Which total belongs on the combined card? The mockup shows the category need's `newcomers` (55) as "Hilft insgesamt". The true
   union with the Fairteiler group may be larger. Recommendation: keep the category number now; switch if the backend sends a union.
3. When is the rest line (`unblockRest`) expected? If `unblocks` always sums to `newcomersWithoutPlace`, drop the key.
   Recommendation: keep it as a safety net, since EXPERIENCE cases may not be solvable by a new EinAb from this viewer.
4. Keep the bar under the reason list? Recommendation: yes on the page; on the dashboard widget it could go to save height, but that is a separate change.
5. Rename "Fairteiler-Besuch einplanen" to "EinAb mit Fairteiler-Besuch anbieten"? Recommendation: yes, it matches the button and
   the "any category" meaning.
6. gws wording was written by analogy with the existing file. Recommendation: have a native speaker read the new gws strings before release.
