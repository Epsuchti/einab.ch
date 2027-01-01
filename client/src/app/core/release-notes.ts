/**
 * What changed in each release, shown on the release notes page (link behind the version number in the footer).
 *
 * When you bump server/deploy/version.txt, add an entry for the new version at the TOP of this list:
 * - `version`: the new number in version.txt.
 * - `createdAt`: when the version was created, ISO 8601 with the Zurich offset (e.g. 2026-12-06T16:28:00+01:00).
 * - `changes`: a few short, user-friendly sentences per language (de, en, gws = Swiss German). Describe what people
 *   notice in the app, not code; no class names, endpoints or ticket numbers. Write all three languages.
 * The production build (scripts/build.mjs) stops when version.txt has no entry here.
 */
export interface ReleaseNote {
  version: string;
  createdAt: string;
  changes: Record<ReleaseNoteLanguage, string[]>;
}

export type ReleaseNoteLanguage = 'de' | 'en' | 'gws';

/** Newest first. */
export const RELEASE_NOTES: ReleaseNote[] = [
  {
    version: '108',
    createdAt: '2027-01-01T20:41:00+01:00',
    changes: {
      de: [
        'Bei den Automationen zeigt der Tab «Metriken» jetzt, wann und wie lange foodsharing.network offline war. Erfasst werden Ausfälle ab dieser Version.'
      ],
      en: [
        'In the automations, the “Metrics” tab now shows when and for how long foodsharing.network was offline. Outages are recorded from this version on.'
      ],
      gws: [
        'Bi de Automatione zeigt de Tab «Metrike» jetzt, wänn und wie lang foodsharing.network offline gsi isch. Erfasst werded Uusfäll ab dere Version.'
      ]
    }
  },
  {
    version: '107',
    createdAt: '2026-12-30T13:39:00+01:00',
    changes: {
      de: [
        'Beim Speichern einer EinAb kam manchmal die Meldung «categoryId: must not be null», weil im Browser noch eine alte Version der App offen war. Die App lädt eine neue Version jetzt früher, meist gleich beim Öffnen oder Zurückkehren.',
        'Hast du schon etwas eingegeben, bleibt es stehen. Passt die alte Version nicht mehr, sagt dir die App jetzt klar, dass du die Seite neu laden sollst.'
      ],
      en: [
        'Saving an EinAb sometimes failed with “categoryId: must not be null” because an old version of the app was still open in the browser. The app now loads a new version sooner, usually right when you open it or come back to it.',
        'If you have already entered something, it stays there. If the old version no longer works, the app now clearly tells you to reload the page.'
      ],
      gws: [
        'Bim Spichere vonere EinAb isch mängisch d Mäldig «categoryId: must not be null» cho, will im Browser no en alti Version vo de App offe gsi isch. D App ladt e neui Version jetzt früener, meischtens grad bim Uftue oder Zruggcho.',
        'Häsch scho öppis iigäh, bliibt s staa. Passt di alt Version nüme, seit der d App jetzt klar, dass du d Site neu lade söllsch.'
      ]
    }
  },
  {
    version: '106',
    createdAt: '2026-12-29T22:12:00+01:00',
    changes: {
      de: [
        'Der Spickzettel heisst jetzt «EinAb-Geber:innen Info».',
        'Auf der Hilfe-Seite steht über dem Text deines Bezirks kein zusätzlicher Titel mehr.',
        'Das PDF der «EinAb-Geber:innen Info» lässt sich jetzt auch in der Handy-App öffnen und vergrössern.',
        'In den Bezirk-Einstellungen steht jetzt, dass der Text der Info mit einem eigenen Titel beginnen soll.'
      ],
      en: [
        'The cheat sheet is now called “EinAb giver info”.',
        'On the help page, there is no longer an extra title above the text of your district.',
        'The PDF of the “EinAb giver info” can now also be opened and enlarged in the phone app.',
        'The district settings now say that the text of the info should start with its own title.'
      ],
      gws: [
        'De Spickzettel heisst jetzt «EinAb-Geber:inne Info».',
        'Uf de Hilf-Siite staht über em Text vo dim Bezirk kein zuesätzliche Titel meh.',
        'S PDF vo de «EinAb-Geber:inne Info» chasch jetzt au i de Handy-App uftue und grösser mache.',
        'I de Bezirk-Iistellige staht jetzt, dass de Text vo de Info mit emene eigene Titel aafange söll.'
      ]
    }
  },
  {
    version: '105',
    createdAt: '2026-12-27T17:38:00+01:00',
    changes: {
      de: [
        'Die Einladung in den Reinigungs-Betrieb funktioniert wieder. Foodsharing nimmt niemanden mehr direkt ins Team auf: Die Person bekommt eine Einladung und muss sie auf Foodsharing annehmen.',
        'EinAbs, die schon begonnen haben, können nicht mehr gebucht werden.'
      ],
      en: [
        'Inviting people to the cleaning store works again. Foodsharing no longer adds anyone to a team directly: the person gets an invitation and has to accept it on Foodsharing.',
        'EinAbs that have already started can no longer be booked.'
      ],
      gws: [
        'D Iiladig in Putz-Betrieb funktioniert wieder. Foodsharing nimmt niemer meh diräkt is Team uf: D Person überchunt e Iiladig und mues si uf Foodsharing aanäh.',
        'EinAbs, wo scho aagfange händ, chönd nümm buecht werde.'
      ]
    }
  },
  {
    version: '104',
    createdAt: '2026-12-23T07:37:00+01:00',
    changes: {
      de: [
        'Kategorien können jetzt «Freiwillig, zählt nicht» sein: Neulinge können sie immer buchen, sie zählen aber nicht zu den nötigen EinAbs. Kategorien, die bisher ohne Buchungsprüfung waren, sind automatisch so eingestellt.',
        'Mit den neuen Kategorien verliert niemand Fortschritt: Bereits gemachte oder gebuchte Fairteiler-Reinigungen und doppelte Kategorien zählen weiter wie bisher.',
        'Schon geplante freie Plätze in gelöschten Kategorien bleiben buchbar, solange jemand noch EinAbs aus der Gruppe braucht.',
        'Firmenportal: Werden auf Foodsharing alle Abholungen gelöscht, zeigt das Portal das nach einigen Stunden an. Änderungen an einer Abholung, die gerade geprüft wird, gehen nicht mehr verloren.',
        'Auf dem Handy werden die Slot-Automation und die Reiter im Firmenportal nicht mehr abgeschnitten.',
        'Wer beim Spickzettel eine ungültige PDF-Datei hochlädt, sieht jetzt eine verständliche Meldung.'
      ],
      en: [
        'Categories can now be «Voluntary, does not count»: newcomers can always book them, but they do not count towards the EinAbs needed. Categories that had no booking checks before are set this way automatically.',
        'Nobody loses progress with the new categories: Fairteiler cleanings already done or booked and repeated categories keep counting as before.',
        'Free places already planned in deleted categories can still be booked by anyone who needs more EinAbs from the group.',
        'Company portal: if all pickups are deleted on Foodsharing, the portal shows this after a few hours. Changes to a pickup that is being checked are no longer lost.',
        'On phones, the slot automation page and the tabs in the company portal are no longer cut off.',
        'Uploading an invalid PDF file for the cheat sheet now shows a clear message.'
      ],
      gws: [
        'Kategorie chönd jetzt «Freiwillig, zellt nöd» sii: Neuling chönd si immer bueche, si zelled aber nöd zu de nötige EinAbs. Kategorie, wo bisher ohni Buechigsprüefig gsi sind, sind automatisch so iigstellt.',
        'Mit de neue Kategorie verlüürt niemert Fortschritt: Fairteiler-Putz, wo scho gmacht oder buecht isch, und doppleti Kategorie zelled wiiter wie bisher.',
        'Scho planti freii Plätz i glöschte Kategorie bliibed buechbar, solang öpper no EinAbs us de Gruppe bruucht.',
        'Firmeportal: Werded uf Foodsharing alli Abholige glöscht, zeigt s Portal das nach es paar Stund aa. Änderige a nere Abholig, wo grad prüeft wird, gönd nüme verlore.',
        'Uf em Handy werded d Slot-Automation und d Reiter im Firmeportal nüme abgschnitte.',
        'Wer bim Spickzettel e ungültigi PDF-Datei ufeladet, gseht jetzt e verständlichi Mäldig.'
      ]
    }
  },
  {
    version: '103',
    createdAt: '2026-12-22T16:20:00+01:00',
    changes: {
      de: [
        'Jeder Bezirk hat jetzt eigene EinAb-Kategorien. Admins können in den Bezirk-Einstellungen Kategorien hinzufügen, umbenennen, verschieben, löschen und wiederherstellen.',
        'Kategorien lassen sich in Gruppen zusammenfassen, zum Beispiel «3 EinAbs aus dieser Gruppe». Kategorien ohne Gruppe sind Pflicht für alle.',
        'Pro Kategorie ist einstellbar, ob die gleiche EinAb-Geber:in erlaubt ist, ob sie mehrfach buchbar ist und ob sie online stattfindet.',
        'Der Fairteiler-Besuch kann nicht verlangt, während einer EinAb oder als eigene Kategorie gemacht werden. Wird er separat gemacht, kommt er zu den anderen EinAbs dazu.',
        'Neulinge sehen unter «Meine Buchungen» genau, was ihnen noch fehlt und woraus sie wählen können.',
        'EinAbs in gelöschten Kategorien zählen weiter. Wer den Bezirk wechselt, beginnt mit den EinAbs von vorne.'
      ],
      en: [
        'Every district now has its own EinAb categories. Admins can add, rename, move, delete and restore categories in the district settings.',
        'Categories can be combined into groups, for example «3 EinAbs from this group». Categories without a group are mandatory for everyone.',
        'For each category you can set whether the same EinAb giver is allowed, whether it can be booked repeatedly and whether it takes place online.',
        'The Fairteiler visit can be not required, done during an EinAb or be a category of its own. A separate visit is added to the other EinAbs.',
        'Under «My bookings» newcomers see exactly what they still need and what they can choose from.',
        'EinAbs in deleted categories keep counting. Anyone who changes district starts again with the EinAbs.'
      ],
      gws: [
        'Jede Bezirk het jetzt eigeni EinAb-Kategorie. Admins chönd i de Bezirk-Iistellige Kategorie dezuetue, umbenänne, verschiebe, lösche und wiederherstelle.',
        'Kategorie cha me i Gruppe zämefasse, zum Biispil «3 EinAbs us dere Gruppe». Kategorie ohni Gruppe sind Pflicht für alli.',
        'Pro Kategorie cha me iistelle, öb di gliich EinAb-Geber:in erlaubt isch, öb si mehrfach buechbar isch und öb si online stattfindet.',
        'De Fairteiler-Bsuech cha nöd verlangt sii, während ere EinAb oder als eigeni Kategorie gmacht werde. Wird er separat gmacht, chunnt er zu de andere EinAbs dezue.',
        'Neuling gsehnd bi «Mini Buechige» genau, was ihne no fehlt und us was si chönd wähle.',
        'EinAbs i glöschte Kategorie zelled wiiter. Wer de Bezirk wächslet, fangt mit de EinAbs vo vorne aa.'
      ]
    }
  },
  {
    version: '102',
    createdAt: '2026-12-22T16:07:00+01:00',
    changes: {
      de: [
        'Der Spickzettel auf der Hilfeseite gehört jetzt zu deinem Bezirk: Admins können in den Bezirk-Einstellungen einen eigenen Text schreiben und ein PDF hochladen. Sichtbar ist er nur für EinAb-Geber:innen.',
        'Im Firmenportal können die Verantwortlichen zusätzliche Informationen für den Betrieb schreiben. Sie stehen zuoberst im Portal.',
        'Slot-Automation: Pro Betrieb lässt sich festlegen, wie viele Abholungen eine Person in einem Zeitraum höchstens haben darf.',
        'Slot-Automation: Jeder Bezirk bestimmt selbst, ab wie vielen Tagen vor einer Abholung Anmeldungen ohne Regeln bestätigt werden. Bisher waren es immer zwei.',
        'Die Schweizer Feiertage werden in der Slot-Automation nicht mehr automatisch berücksichtigt. Trage Feiertage, die du selbst prüfen willst, als manuelle Daten ein.',
        'Ausnahmen von der Putzregel findest du neu in den Bezirk-Einstellungen unter «Fairteiler-Reinigung».',
        'Viele Seiten laden schneller, vor allem «Meine EinAbs», «Abholungen» und die Admin-Seiten.'
      ],
      en: [
        'The cheat sheet on the help page now belongs to your district: admins can write their own text and upload a PDF in the district settings. Only EinAb givers can see it.',
        'In the company portal, the people responsible can write additional information for the store. It is shown at the top of the portal.',
        'Slot automation: for each store you can set how many pickups a person may have within a period.',
        'Slot automation: each district decides from how many days before a pickup sign-ups are confirmed without rules. Until now it was always two.',
        'Slot automation no longer takes Swiss public holidays into account automatically. Add holidays you want to check yourself as manual dates.',
        'Exemptions from the cleaning rule are now in the district settings under «Fairteiler cleaning».',
        'Many pages load faster, especially «My EinAbs», «Pickups» and the admin pages.'
      ],
      gws: [
        'De Spickzettel uf de Hilfssiite ghört jetzt zu dim Bezirk: Admins chönd i de Bezirk-Iistellige en eigene Text schriibe und es PDF ufelade. Gseh tüend en nume d EinAb-Geber:inne.',
        'Im Firmeportal chönd d Verantwortliche zuesätzlichi Informatione für de Betrieb schriibe. Si stönd zoberscht im Portal.',
        'Slot-Automation: Pro Betrieb cha me festlegge, wie vill Abholige e Person innerhalb vomene Ziitruum höchstens ha dörf.',
        'Slot-Automation: Jede Bezirk bestimmt sälber, ab wie vill Täg vor ere Abholig Aamäldige ohni Regle bestätigt werded. Bis jetzt sinds immer zwei gsi.',
        'D Schwiizer Fiirtig werded i de Slot-Automation nümm automatisch berücksichtigt. Träg Fiirtig, wo du sälber prüefe wotsch, als manuelli Date ii.',
        'Usnahme vo de Putzregle findsch neu i de Bezirk-Iistellige under «Fairteiler putze».',
        'Vill Siite laded schnäller, vor allem «Mini EinAbs», «Abholige» und d Admin-Siite.'
      ]
    }
  },
  {
    version: '101',
    createdAt: '2026-12-21T13:36:00+01:00',
    changes: {
      de: [
        'Wird eine Abholung direkt auf Foodsharing gelöscht, öffnet das Firmenportal sie nicht mehr still wieder. Sie wird rot markiert, und du entscheidest, ob sie wieder geöffnet wird oder gelöscht bleibt.',
        'Die Verantwortlichen werden auch über solche Löschungen auf Foodsharing benachrichtigt.'
      ],
      en: [
        'When a pickup is deleted directly on Foodsharing, the company portal no longer quietly opens it again. It is marked in red, and you decide whether it is opened again or stays deleted.',
        'The people responsible are also notified about such deletions on Foodsharing.'
      ],
      gws: [
        'Wänn e Abholig diräkt uf Foodsharing glöscht wird, macht s Firmeportal si nümm still wieder uf. Si wird rot markiert, und du entscheidsch, ob si wieder ufgmacht wird oder glöscht bliibt.',
        'D Verantwortliche werded au über settigi Löschige uf Foodsharing benachrichtigt.'
      ]
    }
  },
  {
    version: '100',
    createdAt: '2026-12-19T11:01:00+01:00',
    changes: {
      de: [
        'Eine Abholung, die du im Firmenportal gelöscht hast, bleibt gelöscht, auch wenn sich danach die Zeit im Wochenplan ändert.',
        'Wird im Firmenportal direkt auf Foodsharing etwas geändert, siehst du es rot markiert: eine gelöschte Abholung, die wieder geöffnet wurde, eine dort hinzugefügte Abholung oder ein geänderter Wochenplan. Mit einem Klick entscheidest du, ob das Portal gilt oder Foodsharing übernommen wird.',
        'Die Verantwortlichen werden über solche Änderungen auf Foodsharing benachrichtigt, wenn möglich mit dem Namen der Person, die sie gemacht hat.',
        'Sind auf Foodsharing die wöchentlichen Abholungen ausgeschaltet, zeigt das Firmenportal einen Hinweis und legt keine an.',
        'Speicherst du den Wochenplan unverändert, bekommt das Team auf Foodsharing keine Benachrichtigung mehr. «Noch nicht buchbar» wird neutral statt als Warnung angezeigt.'
      ],
      en: [
        'A pickup you deleted in the company portal stays deleted, even when the time in the weekly plan changes afterwards.',
        'When something is changed directly on Foodsharing, the company portal marks it in red: a deleted pickup opened again, a pickup added there, or a changed weekly plan. With one click you decide whether the portal applies or Foodsharing is taken over.',
        'The people responsible are notified about such changes on Foodsharing, with the name of the person who made them when it is known.',
        'When weekly pickups are switched off on Foodsharing, the company portal shows a note and creates none.',
        'Saving an unchanged weekly plan no longer notifies the team on Foodsharing. «Not bookable yet» is shown in a neutral colour instead of as a warning.'
      ],
      gws: [
        'E Abholig, wo du im Firmeportal glöscht häsch, bliibt glöscht, au wänn sich nachher d Ziit im Wocheplan änderet.',
        'Wird diräkt uf Foodsharing öppis gänderet, markiert s Firmeportal das rot: e glöschti Abholig, wo wieder ufgmacht worde isch, e det dezuecho Abholig oder en gänderete Wocheplan. Mit eim Klick entscheidsch du, öb s Portal gilt oder Foodsharing übernoh wird.',
        'D Verantwortliche wärded über settigi Änderige uf Foodsharing benachrichtigt, wänn möglich mit em Name vo de Person, wo sie gmacht hät.',
        'Sind uf Foodsharing di wöchentliche Abholige usgschaltet, zeigt s Firmeportal en Hiiwiis und leit kei aa.',
        'Speichersch de Wocheplan unveränderet, überchunnt s Team uf Foodsharing kei Benachrichtigung meh. «No nid buechbar» wird neutral statt als Warnig aazeigt.'
      ]
    }
  },
  {
    version: '99',
    createdAt: '2026-12-16T14:44:00+01:00',
    changes: {
      de: [
        'Im Firmenportal können die Verantwortlichen den Wochenplan für den Betrieb ausblenden. Der Betrieb sieht dann nur noch den Kalender mit den einzelnen Abholungen.',
        'Neue Nachrichten im Chat des Firmenportals werden sofort gemeldet: Verantwortliche bekommen eine Foodsharing-Nachricht und auf Wunsch eine Telegram-Nachricht, der Betrieb auf Wunsch eine E-Mail.',
        'Unter «Einstellungen» im Firmenportal schaltest du deine Benachrichtigungen ein oder aus und siehst, welche E-Mail-Adressen des Betriebs benachrichtigt werden.',
        'Klappt der Abgleich eines Firmenportals mit Foodsharing nicht, steht der Grund jetzt verständlich da statt als technischer Fehlercode.',
        'Der Betrieb sieht in diesem Fall einen kurzen Hinweis und kann sich bei Fragen im Chat an die verantwortliche Person wenden.'
      ],
      en: [
        'In the company portal, the people responsible can hide the weekly plan from the store. The store then only sees the calendar with the single pickups.',
        'New messages in the company portal chat are announced right away: the people responsible get a Foodsharing message and, if they like, a Telegram message; the store can get an email.',
        'Under «Settings» in the company portal you turn your notifications on or off and see which email addresses of the store are notified.',
        'When a company portal cannot sync with Foodsharing, the reason is now shown in plain words instead of a technical error code.',
        'The store then sees a short note and can ask the responsible person in the chat.'
      ],
      gws: [
        'Im Firmeportal chönd d Verantwortliche de Wochenplan für de Betrieb uusblände. De Betrieb gseht dänn nur no de Kaländer mit de einzelne Abholige.',
        'Neui Nachrichte im Chat vom Firmeportal werded sofort gmäldet: Verantwortlichi überchömed e Foodsharing-Nachricht und uf Wunsch e Telegram-Nachricht, de Betrieb uf Wunsch e E-Mail.',
        'Under «Iistellige» im Firmeportal schaltisch dini Benachrichtigige ii oder uus und gsehsch, weli E-Mail-Adrässe vom Betrieb benachrichtigt werded.',
        'Wänn de Abglich vomene Firmeportal mit Foodsharing nöd klappt, staht de Grund jetzt verständlich da statt als technische Fählercode.',
        'De Betrieb gseht dänn en churze Hiwiis und cha bi Frage im Chat de verantwortliche Person schriibe.'
      ]
    }
  },
  {
    version: '98',
    createdAt: '2026-12-15T17:52:00+01:00',
    changes: {
      de: [
        'Unter «Meine EinAbs» erscheinen die Abholungen aus deinem Kalender erst, wenn klar ist, für welche du schon eine EinAb erstellt hast. Bis dahin siehst du einen Platzhalter, statt kurz alle Abholungen.',
        'In der App für Android und iPhone kannst du jetzt auf jeder Seite oben nach unten ziehen, um sie neu zu laden.',
        'Auf dem Handy ist der Knopf zum Auf- und Zuklappen bei Personen in der Verwaltung jetzt wieder rund.'
      ],
      en: [
        'Under «My EinAbs», the pickups from your calendar only appear once it is clear which ones already have an EinAb from you. Until then you see a placeholder instead of briefly seeing all pickups.',
        'In the Android and iPhone app you can now pull down at the top of any page to reload it.',
        'On phones, the button that opens and closes a person in the admin area is round again.'
      ],
      gws: [
        'Under «Mini EinAbs» chömed d Abholige us dim Kaländer erscht, wänn klar isch, für weli du scho e EinAb erstellt häsch. Bis dänn gsehsch en Platzhalter, statt churz alli Abholige.',
        'I de App für Android und iPhone chasch jetzt uf jedere Siite obe abe zieh, zum sie neu lade.',
        'Ufem Handy isch de Chnopf zum Uf- und Zuetue bi Persone i de Verwaltig jetzt wieder rund.'
      ]
    }
  },
  {
    version: '97',
    createdAt: '2026-12-14T16:32:00+01:00',
    changes: {
      de: [
        'Unter «Was Neulinge jetzt brauchen» siehst du jetzt, woran es liegt, wenn Neulinge keinen Platz finden: zum Beispiel ein fehlender Fairteiler-Besuch oder keine freien Plätze in ihren Kategorien.',
        '«So hilfst du am meisten» zeigt zuerst die EinAb, mit der diese Neulinge wieder buchen können. Jede Person wird nur einmal gezählt. Wenn es hilft, wird eine EinAb mit Fairteiler-Besuch vorgeschlagen, die allen auf einmal hilft.',
        'Kategorien, in denen du schon kommende EinAbs hast, werden dir dort nicht mehr vorgeschlagen.'
      ],
      en: [
        'Under «What newcomers need now» you now see why newcomers cannot find a place, for example a missing Fairteiler visit or no free places in their categories.',
        '«How you can help most» first shows the EinAb that lets these newcomers book again. Each person is counted only once. Where it helps, it suggests an EinAb with a Fairteiler visit that helps all of them at once.',
        'Categories you already have upcoming EinAbs in are no longer suggested to you there.'
      ],
      gws: [
        'Under «Was Neulinge jetzt bruuched» gsehsch jetzt, a was es liit, wänn Neulinge kei Platz finded: zum Biispiel en fehlende Fairteiler-Bsuech oder kei freii Plätz i ihrne Kategorie.',
        '«So hilfsch am meischte» zeigt zerscht d EinAb, mit dere die Neulinge wieder chönd bueche. Jedi Person wird nur eimal zellt. Wänn s hilft, wird e EinAb mit Fairteiler-Bsuech vorgschlage, wo allne uf eimal hilft.',
        'Kategorie, wo du scho chömendi EinAbs häsch, werded dir det nüme vorgschlage.'
      ]
    }
  },
  {
    version: '96',
    createdAt: '2026-12-14T14:00:00+01:00',
    changes: {
      de: [
        'Geteilte Dokumente mit langen Codezeilen oder breiten Tabellen passen jetzt auf dem Handy auf den Bildschirm. Auch die Buttons «Bearbeiten» und «Löschen» bei den Dokumenten bleiben sichtbar.',
        'Ältere EinAbs am gleichen Tag und Ort lassen sich wieder bearbeiten, solange Tag, Kategorie und Betrieb gleich bleiben.',
        'Auf der Antwortseite einer Support-Anfrage kannst du jetzt mehr als ein paar Nachrichten pro Stunde schreiben.'
      ],
      en: [
        'Shared documents with long code lines or wide tables now fit the screen on phones. The «Edit» and «Delete» buttons on documents stay visible too.',
        'Older EinAbs on the same day and at the same place can be edited again, as long as the day, category and business stay the same.',
        'On the reply page of a support request you can now write more than a few messages an hour.'
      ],
      gws: [
        'Teilti Dokumänt mit lange Codezeile oder breite Tabälle passed jetzt ufem Handy uf de Bildschirm. Au d Knöpf «Bearbeite» und «Lösche» bi de Dokumänt bliibed sichtbar.',
        'Älteri EinAbs am gliiche Tag und Ort chasch wieder bearbeite, solang Tag, Kategorie und Betrieb gliich bliibed.',
        'Uf de Antwortsiite vo ere Support-Aafrag chasch jetzt meh als es paar Nachrichte pro Stund schriibe.'
      ]
    }
  },
  {
    version: '95',
    createdAt: '2026-12-14T13:33:00+01:00',
    changes: {
      de: [
        'Wenn wir auf eine Support-Anfrage antworten, enthält die Nachricht jetzt einen Link zu deiner Anfrage. Dort siehst du alle Antworten und kannst uns direkt zurückschreiben.',
        'Antworten im Foodsharing-Chat lesen wir nicht. Die Nachricht sagt das jetzt auch.',
        'Admins sehen die Antworten im Verlauf der Anfrage und bekommen eine Nachricht. Eine erledigte Anfrage wird dabei wieder geöffnet.'
      ],
      en: [
        'When we reply to a support request, the message now contains a link to your request. There you see all replies and can write back to us directly.',
        'We do not read replies in the Foodsharing chat. The message now says so too.',
        'Admins see the replies in the request history and get a message. A request that was done opens again.'
      ],
      gws: [
        'Wenn mir uf e Support-Aafrag antworted, hät d Nachricht jetzt en Link zu dinere Aafrag. Det gsehsch alli Antworte und chasch eus diräkt zruggschriibe.',
        'Antworte im Foodsharing-Chat läsed mir nöd. D Nachricht seit das jetzt au.',
        'Admins gsehnd d Antworte im Verlauf vo de Aafrag und überchömed e Nachricht. E erledigti Aafrag gaht dänn wieder uf.'
      ]
    }
  },
  {
    version: '94',
    createdAt: '2026-12-14T13:18:00+01:00',
    changes: {
      de: [
        'Messe-EinAbs und Grossabholungen lassen sich wieder buchen. Vorher brach die Buchung mit einem Fehler ab.'
      ],
      en: [
        'Fair/event EinAbs and large pickups can be booked again. Before, the booking stopped with an error.'
      ],
      gws: [
        'Messe-EinAbs und Grossabholige chasch wieder bueche. Vorher isch d Buechig mit emne Fehler abbroche.'
      ]
    }
  },
  {
    version: '93',
    createdAt: '2026-12-14T09:30:00+01:00',
    changes: {
      de: [
        'Die Nachricht bei Verifizierung und die Einladung in den Reinigungs-Betrieb gibt es jetzt auch, wenn jemand auf foodsharing.network verifiziert wurde, solange das weniger als 3 Monate her ist.',
        'Wer schon länger verifiziert ist, bekommt keine Nachricht.'
      ],
      en: [
        'The verification message and the invite to the cleaning store now also go out when someone was verified on foodsharing.network, as long as that was less than 3 months ago.',
        'People verified longer ago get no message.'
      ],
      gws: [
        'D Nachricht bi de Verifizierig und d Iiladig in Reinigungs-Betrieb gits jetzt au, wänn öpper uf foodsharing.network verifiziert worde isch, solang das weniger als 3 Mönet her isch.',
        'Wer scho länger verifiziert isch, überchunnt kei Nachricht.'
      ]
    }
  },
  {
    version: '92',
    createdAt: '2026-12-13T21:40:00+01:00',
    changes: {
      de: [
        'Verifikationstermine zeigen jetzt einen Link zur Karte, eine Beschreibung, wie man den Ort findet, und ein Bild vom Ort.',
        'Tippe auf das Bild, um es gross anzusehen.',
        'Admins übernehmen beim neuen Termin automatisch den Ort vom letzten Termin.',
        'In den Verifikations-Einstellungen des Bezirks könnt ihr die Nachricht bei der Freigabe selbst schreiben oder ausschalten.',
        'Neu gibt es eine Nachricht, wenn jemand in einab.ch verifiziert wird. Ihr schaltet sie ein und schreibt sie selbst.',
        'Ihr wählt, wann Personen in den Reinigungs-Betrieb eingeladen werden: bei der Freigabe, bei der Verifizierung oder nie.',
        'Im Admin-Bereich gibt es neu «Dokumente»: interne Anleitungen und Vorlagen, die alle Admins lesen und bearbeiten. Mit einem Link könnt ihr ein Dokument auch anderen zum Lesen schicken.'
      ],
      en: [
        'Verification dates now show a map link, a description of how to find the place and a picture of it.',
        'Tap the picture to see it large.',
        'For a new date, admins start with the place of the last date.',
        'In the Bezirk verification settings you can write your own release message or switch it off.',
        'New: a message when someone is verified in einab.ch. You switch it on and write it yourselves.',
        'You choose when people are invited to the cleaning store: on release, on verification or never.',
        'The admin area has a new “Documents” tab: internal how-tos and templates that all admins read and edit. With a link you can also send a document to others to read.'
      ],
      gws: [
        'Verifikationstermin zeigend jetzt en Link zur Charte, e Beschriibig, wie mer de Ort findet, und es Bild vom Ort.',
        'Tipp ufs Bild, zum s gross aaluege.',
        'Admins übernähnd bim neue Termin automatisch de Ort vom letschte Termin.',
        'I de Verifikations-Iistellige vom Bezirk chönd ihr d Nachricht bi de Freigab sälber schriibe oder abstelle.',
        'Neu gits e Nachricht, wänn öpper i einab.ch verifiziert wird. Ihr stelled si ii und schriibed si sälber.',
        'Ihr wähled, wänn Persone in Reinigungs-Betrieb iiglade werded: bi de Freigab, bi de Verifizierig oder nie.',
        'Im Admin-Bereich gits neu «Dokument»: interni Aaleitige und Vorlage, wo alli Admins läsed und bearbeited. Mit eme Link chönd ihr es Dokument au anderne zum Läse schicke.'
      ]
    }
  },
  {
    version: '91',
    createdAt: '2026-12-13T07:17:00+01:00',
    changes: {
      de: [
        'Teacher und Admins sehen unter «Freie EinAbs» jetzt alle freien Plätze, auch solche mit einer Mindestanzahl Abholungen.',
        'Für Foodsaver bleibt alles wie bisher: Sie sehen nur die EinAbs, die sie auch buchen dürfen.'
      ],
      en: [
        'Teachers and admins now see every free slot under «Open EinAbs», including EinAbs that require a minimum number of pickups.',
        'Nothing changes for foodsavers: they still only see the EinAbs they are allowed to book.'
      ],
      gws: [
        'Teacher und Admins gsehnd under «Freii EinAbs» jetzt alli freie Plätz, au die mit ere Mindestaazahl Abholige.',
        'Für Foodsaver bliibt alles wie bis jetzt: Si gsehnd nur d EinAbs, wo si au chönd bueche.'
      ]
    }
  },
  {
    version: '90',
    createdAt: '2026-12-12T15:59:00+01:00',
    changes: {
      de: [
        'Bezirke können Verifikationstermine in der App anbieten. Admins schalten das in den Einstellungen ein und schreiben eine Beschreibung für alle Termine.',
        'Wer die EinAbs abgeschlossen hat, wird von den Admins für die Verifikation freigegeben und bekommt eine Nachricht. Danach siehst du «Freie Verifikationen» statt «Freie EinAbs» und buchst einen Termin.',
        'Admins legen die Termine mit Ort und maximaler Anzahl Personen an und tragen danach ein, wer da war. Damit ist die Person verifiziert.'
      ],
      en: [
        'Bezirke can offer verification dates in the app. Admins switch this on in the settings and write one description for all dates.',
        'Once you have completed your EinAbs, the admins release you for the verification and you get a message. You then see «Open verifications» instead of «Open EinAbs» and book a date.',
        'Admins create the dates with a location and a maximum number of people, and afterwards record who attended. That verifies the person.'
      ],
      gws: [
        'Bezirk chönd Verifikationstermin i de App aabiete. Admins schaltet das i de Iistellige ii und schriibed e Beschriibig für alli Termin.',
        'Wer d EinAbs abgschlosse hät, wird vo de Admins für d Verifikation freigeh und überchunt e Nachricht. Dänn gsehsch «Freii Verifikatione» statt «Freii EinAbs» und buechsch en Termin.',
        'Admins leged d Termin mit Ort und maximaler Aazahl Persone aa und treit nachher ii, wer da gsi isch. Dänn isch d Person verifiziert.'
      ]
    }
  },
  {
    version: '89',
    createdAt: '2026-12-12T15:16:00+01:00',
    changes: {
      de: [
        'EinAb-Geber:innen können eine bestehende EinAb im Menü mit «EinAb duplizieren» kopieren. Alle Angaben sind übernommen, nur das Datum wählst du neu.',
        'Die gleiche EinAb (gleiche Art, gleicher Betrieb) kann pro Tag nur noch einmal erfasst werden. So entstehen keine doppelten EinAbs mehr.'
      ],
      en: [
        'EinAb givers can copy an existing EinAb with «Duplicate EinAb» in its menu. All details are copied, you only choose a new date.',
        'The same EinAb (same type, same store) can now only be created once per day, so no more double EinAbs.'
      ],
      gws: [
        'EinAb-Geber:inne chönd e bestehendi EinAb im Menü mit «EinAb dupliziere» kopiere. Alli Aagabe sind übernoh, nur s Datum wählsch neu.',
        'Di gliich EinAb (gliichi Art, gliiche Betrieb) chasch pro Tag nur no eimal erfasse. So git s kei doppleti EinAbs meh.'
      ]
    }
  },
  {
    version: '88',
    createdAt: '2026-12-10T17:09:00+01:00',
    changes: {
      de: [
        'Wenn EinAb-Geber:innen eine gebuchte EinAb absagen, müssen sie jetzt einen Grund angeben.',
        'Die gebuchte Person bekommt eine kurze Nachricht mit dem Datum und dem Grund – ohne Adresse und weitere Details der EinAb.',
        'EinAb-Geber:innen sehen bei einer Buchung unter «Frühere Kommentare», was andere EinAb-Geber:innen bei früheren EinAbs über diese Person geschrieben haben. Die Kommentare erscheinen auch beim Schreiben eines neuen Kommentars.'
      ],
      en: [
        'When EinAb givers cancel a booked EinAb, they now have to give a reason.',
        'The booked person gets a short message with the date and the reason, without the address or other details of the EinAb.',
        'EinAb givers can open «Earlier comments» on a booking to see what other EinAb givers wrote about this person at earlier EinAbs. The comments also show up when writing a new comment.'
      ],
      gws: [
        'Wänn EinAb-Geber:inne e buechti EinAb absäged, müend si jetzt en Grund aagäh.',
        'D buechti Person überchunnt e churzi Nachricht mit em Datum und em Grund – ohni Adrässe und wiiteri Details vo de EinAb.',
        'EinAb-Geber:inne gsehnd bi ere Buechig under «Früeneri Kommentär», was anderi EinAb-Geber:inne bi früenere EinAbs über die Person gschribe händ. D Kommentär chömed au, wänn du en neue Kommentar schriibsch.'
      ]
    }
  },
  {
    version: '87',
    createdAt: '2026-12-10T11:20:00+01:00',
    changes: {
      de: [
        'Wenn Admins im Admin eine vergangene EinAb erfassen, können sie jetzt wählen, wer sie gegeben hat. Ohne Auswahl bist wie bisher du die EinAb-Geber:in.',
        'Zur Auswahl stehen alle aktiven EinAb-Geber:innen des Bezirks. Die Wahl bleibt nach dem Erfassen stehen, damit du mehrere Personen derselben EinAb nacheinander eintragen kannst.'
      ],
      en: [
        'When admins record a past EinAb in the admin area, they can now choose who gave it. If you choose no one, you are the giver, as before.',
        'You can choose any active EinAb giver of the region. The choice stays after saving, so you can enter several people of the same EinAb one after the other.'
      ],
      gws: [
        'Wänn Admins im Admin e vergangni EinAb erfassed, chönd si jetzt uswähle, wer si gäh het. Ohni Uswahl bisch wie bis jetzt du d EinAb-Geber:in.',
        'Zur Uswahl stönd alli aktive EinAb-Geber:inne vom Bezirk. D Wahl bliibt nach em Erfasse stah, damit du mehreri Persone vo de gliiche EinAb nachenand iitrage chasch.'
      ]
    }
  },
  {
    version: '86',
    createdAt: '2026-12-10T08:00:00+01:00',
    changes: {
      de: [
        'In der Nutzer:innen-Liste im Admin zeigt der neue Filter «Aktiv in den letzten 30 Tagen» nur Personen, die sich in den letzten 30 Tagen angemeldet, eine EinAb gebucht oder eine EinAb gemacht haben. Er ist von Anfang an eingeschaltet.',
        'Ein Firmenportal sehen jetzt alle Betriebsverantwortlichen des Betriebs mit Firmenportal-Berechtigung, ebenso Botschafter:innen des Bezirks, die den Betrieb auf Foodsharing bearbeiten dürfen. Alle können damit dasselbe tun wie die Person, die es erstellt hat.',
        'Bei den Metriken holt «Daten aktualisieren» die Abholungen jetzt wirklich neu von Foodsharing, ausser sie wurden erst vor wenigen Minuten geladen.'
      ],
      en: [
        'In the admin user list, the new "Active in the last 30 days" filter shows only people who logged in, booked an EinAb or did an EinAb in the last 30 days. It is on by default.',
        'A company portal is now visible to every store manager of the store who has the company portal permission, and to Botschafter:innen of the region who may edit the store on Foodsharing. They can all do the same as the person who created it.',
        'In the metrics, "Refresh data" now really fetches the pickups from Foodsharing again, unless they were loaded only a few minutes ago.'
      ],
      gws: [
        'I de Nutzer:inne-Lischte im Admin zeigt de neu Filter «Aktiv i de letschte 30 Täg» nur Persone, wo sich i de letschte 30 Täg aagmeldet, e EinAb buecht oder e EinAb gmacht händ. Er isch vo Aafang aa iigschaltet.',
        'Es Firmeportal gsehnd jetzt alli Betriebsverantwortliche vom Betrieb mit Firmeportal-Berächtigung, und au Botschafter:inne vom Bezirk, wo de Betrieb uf Foodsharing bearbeite dörfed. Alli chönd demit s Gliiche mache wie d Person, wo\'s erstellt het.',
        'Bi de Metrike holt «Daten aktualisieren» d Abholige jetzt würkli neu vo Foodsharing, usser si sind erst vor es paar Minute glade worde.'
      ]
    }
  },
  {
    version: '85',
    createdAt: '2026-12-09T15:10:00+01:00',
    changes: {
      de: [
        'Im Firmenportal kann ein neuer Wochenplan jetzt auch ab einem bestimmten Datum gelten, z. B. wenn ab Januar zu einer anderen Zeit abgeholt wird.',
        'Bis dahin bleibt alles, wie es ist. Ab dem Datum werden die Abholungen einzeln umgestellt und eingetragene Foodsaver*innen informiert; am Stichtag wird der neue Wochenplan auf Foodsharing übernommen. Ein geplanter Wochenplan lässt sich bis dahin noch ändern oder verwerfen.'
      ],
      en: [
        'In company portals a new weekly plan can now start on a chosen date, e.g. when pickups move to another time from January.',
        'Until then everything stays as it is. From that date the pickups are changed one by one and foodsavers who booked are told; on that day the new weekly plan is applied on Foodsharing. A planned weekly plan can still be changed or discarded until then.'
      ],
      gws: [
        'Im Firmeportal cha en neue Wochenplan jetzt au ab emne bestimmte Datum gälte, z. B. wänn ab Januar zu nere andere Ziit abgholt wird.',
        'Bis dänn bliibt alles, wie\'s isch. Ab em Datum werded d Abholige einzeln umgstellt und iitreiti Foodsaver*inne informiert; am Stichtag wird de neu Wochenplan uf Foodsharing übernoh. En planete Wochenplan cha mer bis dänn no ändere oder verwerfe.'
      ]
    }
  },
  {
    version: '84',
    createdAt: '2026-12-09T14:15:00+01:00',
    changes: {
      de: [
        'Wer ein Firmenportal erstellt hat, kann die Abholungen jetzt auch selbst verschieben, hinzufügen oder entfernen und die wöchentlichen Abholungen anpassen, ohne den Link des Betriebs zu öffnen.',
        'Diese Änderungen stehen mit dem eigenen Namen im Verlauf, damit der Betrieb sieht, wer was geändert hat.'
      ],
      en: [
        'Whoever created a company portal can now move, add or remove pickups and change the weekly pickups themselves, without opening the store\'s link.',
        'These changes appear under their own name in the activity log, so the store sees who changed what.'
      ],
      gws: [
        'Wer es Firmeportal erstellt het, cha d Abholige jetzt au sälber verschiebe, hinzuefüege oder entferne und di wöchentliche Abholige aapasse, ohni de Link vom Betrieb z öffne.',
        'Die Änderige stönd mit em eigete Name im Verlauf, damit de Betrieb gseht, wer was gänderet het.'
      ]
    }
  },
  {
    version: '83',
    createdAt: '2026-12-08T16:10:00+01:00',
    changes: {
      de: [
        'Neu: Firmenportale. Wer auf Foodsharing für einen Betrieb verantwortlich ist, kann dem Personal einen Link geben. Damit legt der Betrieb selbst fest, wann und mit wie vielen Plätzen abgeholt wird, und kann Abholungen verschieben, hinzufügen oder entfernen, z. B. an Feiertagen.',
        'Die Änderungen werden automatisch auf Foodsharing übernommen. Eingetragene Foodsaver*innen erhalten eine Nachricht mit dem Grund; das Personal sieht nur, wie viele Plätze gebucht sind, nicht von wem.',
        'Im Portal gibt es ein Aktivitätsprotokoll und einen Chat zwischen Betrieb und verantwortlicher Person. Der Link kann jederzeit widerrufen oder neu erstellt werden.'
      ],
      en: [
        'New: company portals. Whoever is responsible for a store on Foodsharing can give its staff a link. With it the store sets when and with how many slots pickups happen, and can move, add or remove pickups, e.g. on holidays.',
        'Changes are applied on Foodsharing automatically. Foodsavers who booked get a message with the reason; the staff only see how many slots are booked, not by whom.',
        'The portal has an activity log and a chat between the store and the responsible person. The link can be revoked or renewed at any time.'
      ],
      gws: [
        'Neu: Firmeportal. Wer uf Foodsharing für en Betrieb verantwortlich isch, cha em Personal en Link geh. Dänn leit de Betrieb sälber fescht, wänn und mit wie vill Plätz abgholt wird, und cha Abholige verschiebe, hinzuefüege oder entferne, z. B. a Fiirtäg.',
        'D Änderige werded automatisch uf Foodsharing übernoh. Iitreiti Foodsaver*inne überchömed e Nachricht mit em Grund; s Personal gseht nur, wie vill Plätz buecht sind, nöd vo wem.',
        'Im Portal git’s es Aktivitätsprotokoll und en Chat zwüsche Betrieb und verantwortlicher Person. De Link cha jederziit widerrüeft oder neu erstellt werde.'
      ]
    }
  },
  {
    version: '82',
    createdAt: '2026-12-08T13:05:00+01:00',
    changes: {
      de: [
        'Die Bezirk-Einstellungen im Admin-Bereich sind jetzt in Gruppen aufgeteilt: Fairteiler-Reinigung, Kategorien, Buchungen und Daten von foodsharing.network. So findest du schneller, was du suchst.'
      ],
      en: [
        'The district settings in the admin area are now split into groups: Fairteiler cleaning, categories, bookings and data from foodsharing.network, so you find what you are looking for faster.'
      ],
      gws: [
        'D Bezirk-Iistellige im Admin-Bereich sind jetzt i Gruppe ufteilt: Fairteiler putze, Kategorie, Buechige und Date vo foodsharing.network. So findsch schneller, was du suechsch.'
      ]
    }
  },
  {
    version: '81',
    createdAt: '2026-12-08T12:11:00+01:00',
    changes: {
      de: [
        'Jeder Bezirk kann jetzt in den Bezirk-Einstellungen selbst festlegen, in welchem Zeitraum Mitglieder einmal einen Fairteiler reinigen müssen. Standard sind 12 Monate.',
        'Ebenfalls pro Bezirk einstellbar: ab wie vielen freien Reinigungsslots trotz fehlender Reinigung keine Ausnahme mehr gemacht wird (Standard 4) und nach wie vielen Monaten neue Mitglieder an die Reinigung erinnert werden (Standard 6).'
      ],
      en: [
        'Each district can now set in its district settings how often members need to clean a Fairteiler. The default is once every 12 months.',
        'Also per district: below how many free cleaning slots people may keep a pickup despite a missing cleaning (default 4), and after how many months new members are reminded to clean (default 6).'
      ],
      gws: [
        'Jede Bezirk chan jetzt i de Bezirk-Iistellige sälber feschtlege, i welem Ziitruum Mitglieder emal en Fairteiler putze müend. Standard sind 12 Mönet.',
        'Au pro Bezirk iistellbar: unter wie vill freie Putzslots mer trotz fehlender Putzete i de Abholig bliibe chan (Standard 4) und nach wie vill Mönet neui Mitglieder a s Putze erinneret werded (Standard 6).'
      ]
    }
  },
  {
    version: '80',
    createdAt: '2026-12-07T22:43:00+01:00',
    changes: {
      de: [
        'Abholungen, die Erfahrung im Betrieb brauchen: Eine bestätigte Abholung im gleichen Betrieb, die vorher stattfindet, zählt jetzt als Erfahrung, auch wenn sie noch bevorsteht.',
        'Wer sich also diese Woche zum ersten Mal einträgt, kann sich schon jetzt für eine spätere Abholung eintragen.'
      ],
      en: [
        'Pickups that need experience in the store: a confirmed pickup in the same store that comes earlier now counts as experience, even if it is still coming up.',
        'So if your first pickup is this week, you can already sign up for a later one.'
      ],
      gws: [
        'Abholige, wo Erfahrig im Betrieb bruuched: E bestätigti Abholig im gliiche Betrieb, wo vorher isch, zellt jetzt als Erfahrig, au wänn sie no bevorstaht.',
        'Wänn du dich also die Wuche s erschte Mal iitreisch, chasch dich scho jetzt für e spöteri Abholig iitrage.'
      ]
    }
  },
  {
    version: '79',
    createdAt: '2026-12-07T17:22:00+01:00',
    changes: {
      de: [
        'Neu: Diese Seite mit den Neuerungen jeder Version. Du erreichst sie über die Versionsnummer unten auf der Seite.',
        'Wenn eine Anmeldung wegen der Abstandsregel entfernt wird, nennt die Nachricht jetzt die Abholung, die zu nahe liegt, und ab wann du wieder abholen kannst.'
      ],
      en: [
        'New: this page with what changed in each version. Open it from the version number at the bottom of the page.',
        'When a sign-up is removed because of the gap rule, the message now names the pickup that is too close and the first day you can pick up again.'
      ],
      gws: [
        'Neu: Die Siite mit de Neuerige vo jedere Version. Du findsch sie über d Versionsnummere ganz une uf de Siite.',
        'Wänn en Iitrag wäg de Abstandsregle entfernt wird, seit d Nachricht jetzt, weli Abholig z nöch isch und ab wänn du wieder chasch abhole.'
      ]
    }
  },
  {
    version: '78',
    createdAt: '2026-12-06T16:28:00+01:00',
    changes: {
      de: [
        'Bei deinen Buchungen gibt es jetzt einen Link, um deine EinAb-Geber:in direkt auf Foodsharing anzuschreiben.',
        'Auf dem Handy sind Angaben wie Ort, Zeit und Kontakt besser lesbar: die Bezeichnung steht oben, der Wert darunter.',
        'Die Abstandsregeln berücksichtigen jetzt auch vergangene und kurz bevorstehende Abholungen.',
        'Support-Anfragen haben einen Status (offen, in Bearbeitung, erledigt) und du wirst informiert, wenn sich jemand darum kümmert.',
        'Botschafter:innen können in der Statistik nach Name oder Foodsharing-ID suchen.'
      ],
      en: [
        'Your bookings now have a link to contact your EinAb giver directly on Foodsharing.',
        'On phones, details like place, time and contact are easier to read: the label is on top, the value below.',
        'The gap rules now also take past and upcoming pickups in the next few days into account.',
        'Support requests now have a status (open, in progress, done), and you are told when someone takes care of yours.',
        'Ambassadors can search the statistics by name or Foodsharing ID.'
      ],
      gws: [
        'Bi dine Buechige hätts jetzt en Link, zum dim EinAb-Geber:in diräkt uf Foodsharing schriibe.',
        'Ufem Handy sind Aagabe wie Ort, Ziit und Kontakt besser läsbar: d Bezeichnig staht obe, de Wert drunder.',
        'D Abstandsregle zähled jetzt au vergangeni und baldigi Abholige mit.',
        'Support-Aafrage händ en Status (offe, i Arbeit, erledigt), und du wirsch informiert, wänn sich öpper drum kümmeret.',
        'Botschafter:inne chönd i de Statistik nach Name oder Foodsharing-ID sueche.'
      ]
    }
  },
  {
    version: '77',
    createdAt: '2026-12-06T11:55:00+01:00',
    changes: {
      de: [
        'EinAb-Geber:innen und Botschafter:innen können nach einem EinAb für jede Person festhalten, ob sie beim Fairteiler war.',
        'In der Benutzerverwaltung bleibt die geöffnete Person offen, nachdem du eine Aktion ausgeführt hast.'
      ],
      en: [
        'After an EinAb, EinAb givers and ambassadors can record for each person whether they visited the Fairteiler.',
        'In the user administration, the person you opened stays open after you take an action.'
      ],
      gws: [
        'EinAb-Geber:inne und Botschafter:inne chönd nach emne EinAb für jedi Person feschthalte, öb sie bim Fairteiler gsi isch.',
        'I de Benutzerverwaltig blibt di offnig Person offe, au nachdem du öppis gmacht häsch.'
      ]
    }
  },
  {
    version: '76',
    createdAt: '2026-12-04T13:44:00+01:00',
    changes: {
      de: [
        'Wenn du eine Buchung stornierst, gibst du jetzt einen Grund an. Deine EinAb-Geber:in sieht ihn in der Nachricht.',
        'Neu verifizierte Foodsaver:innen werden automatisch ins Reinigungsteam ihres Bezirks aufgenommen.',
        'Botschafter:innen sehen Stornierungen und können nach verifizierten Personen und Zeitraum filtern.'
      ],
      en: [
        'When you cancel a booking, you now give a reason. Your EinAb giver sees it in the message.',
        'Newly verified foodsavers are added to their district\'s cleaning team automatically.',
        'Ambassadors see cancellations and can filter by verified people and time period.'
      ],
      gws: [
        'Wänn du e Buechig absagsch, gisch jetzt en Grund aa. Dis EinAb-Geber:in gseht ihn i de Nachricht.',
        'Neu verifizierti Foodsaver:inne chömed automatisch is Putzteam vo ihrem Bezirk.',
        'Botschafter:inne gsehnd Absage und chönd nach verifizierte Persone und Ziitruum filtere.'
      ]
    }
  },
  {
    version: '75',
    createdAt: '2026-12-02T10:37:00+01:00',
    changes: {
      de: [
        'Botschafter:innen sehen, wenn jemand zwei zählende EinAbs in derselben Kategorie hat.',
        'Die Aktionen bei einer Person sind übersichtliche Knöpfe, auf dem Handy in einem ⋮-Menü.',
        'Neuer Knopf, um eine Person direkt auf Foodsharing anzuschreiben.'
      ],
      en: [
        'Ambassadors see when someone has two counting EinAbs in the same category.',
        'The actions for a person are now clear buttons, on phones in a ⋮ menu.',
        'New button to message a person directly on Foodsharing.'
      ],
      gws: [
        'Botschafter:inne gsehnd, wänn öpper zwei zählendi EinAbs i de gliiche Kategorie hät.',
        'D Aktione bi enere Person sind jetzt übersichtlichi Chnöpf, ufem Handy imne ⋮-Menü.',
        'Neue Chnopf, zum e Person diräkt uf Foodsharing aaschriibe.'
      ]
    }
  },
  {
    version: '74',
    createdAt: '2026-12-02T00:21:00+01:00',
    changes: {
      de: [
        'Bei den freien EinAbs siehst du nur noch die, für die du schon genug Erfahrung hast.',
        'Für die erforderliche Erfahrung zählen jetzt alle EinAbs, die du vor dem neuen EinAb besuchst, auch wenn sie noch bevorstehen.'
      ],
      en: [
        'The list of free EinAbs only shows the ones you already have enough experience for.',
        'For the required experience, every EinAb you attend before the new one now counts, even if it is still coming up.'
      ],
      gws: [
        'Bi de freie EinAbs gsehsch nur no die, für wo du scho gnueg Erfahrig häsch.',
        'Für di nötig Erfahrig zälled jetzt alli EinAbs, wo du vor em neue EinAb machsch, au wänn sie no bevorstönd.'
      ]
    }
  },
  {
    version: '73',
    createdAt: '2026-12-01T23:34:00+01:00',
    changes: {
      de: [
        'Vergangene Buchungen werden als «Erledigt» angezeigt statt als «Gebucht».',
        'Für die Verifizierung braucht jeder zählende EinAb einen eigenen Kommentar der EinAb-Geber:in.'
      ],
      en: [
        'Past bookings now show as "Done" instead of "Booked".',
        'For verification, every counting EinAb needs its own comment from the EinAb giver.'
      ],
      gws: [
        'Vergangeni Buechige zeiged jetzt «Erledigt» statt «Buechet».',
        'Für d Verifizierig bruucht jede zählendi EinAb en eigete Kommentar vom EinAb-Geber:in.'
      ]
    }
  },
  {
    version: '72',
    createdAt: '2026-12-01T23:18:00+01:00',
    changes: {
      de: [
        'Alle Daten werden einheitlich angezeigt, z. B. 16.11.2026 18:00.',
        'Botschafter:innen können Personen kommentieren, Kommentare bearbeiten und sehen, wer noch auf etwas wartet.',
        'Neue Filter «Nur ToDo\'s» und «Probleme» in der Benutzerverwaltung.',
        'Jede Foodsharing-ID hat einen Knopf zum Kopieren.'
      ],
      en: [
        'All dates now look the same, e.g. 16.11.2026 18:00.',
        'Ambassadors can comment on people, edit comments and see who is still waiting for something.',
        'New "ToDos only" and "Problems" filters in the user administration.',
        'Every Foodsharing ID has a copy button.'
      ],
      gws: [
        'Alli Datum gsehnd jetzt gliich us, z. B. 16.11.2026 18:00.',
        'Botschafter:inne chönd Persone kommentiere, Kommentar bearbeite und gsehnd, wer no uf öppis wartet.',
        'Neui Filter «Nur ToDo\'s» und «Problem» i de Benutzerverwaltig.',
        'Jedi Foodsharing-ID hät en Chnopf zum Kopiere.'
      ]
    }
  },
  {
    version: '70',
    createdAt: '2026-11-29T22:02:00+01:00',
    changes: {
      de: [
        'Beim Laden siehst du jetzt eine Vorschau der Seite statt eines Ladekreises.',
        'Die Bananen-Animation beim Laden wirkt natürlicher.',
        'Wenn du einen Filter änderst, zeigt die EinAb-Liste nicht mehr kurz die alten Ergebnisse.'
      ],
      en: [
        'While loading, you now see a preview of the page instead of a spinner.',
        'The banana loading animation looks more natural.',
        'When you change a filter, the EinAb list no longer briefly shows the old results.'
      ],
      gws: [
        'Bim Lade gsehsch jetzt e Vorschau vo de Siite statt emne Ladechreis.',
        'D Banane-Animation bim Lade gseht natürlicher us.',
        'Wänn du en Filter änderisch, zeigt d EinAb-Lischte nüme churz di alte Resultat.'
      ]
    }
  },
  {
    version: '69',
    createdAt: '2026-11-23T20:11:00+01:00',
    changes: {
      de: [
        'Erste öffentliche Version von Einab.ch: EinAbs finden und buchen, Buchungen verwalten und Neulinge bis zur Verifizierung begleiten.'
      ],
      en: [
        'First public version of Einab.ch: find and book EinAbs, manage bookings and guide newcomers to verification.'
      ],
      gws: [
        'Erschti öffentlichi Version vo Einab.ch: EinAbs finde und bueche, Buechige verwalte und Neulinge bis zur Verifizierig begleite.'
      ]
    }
  }
];
