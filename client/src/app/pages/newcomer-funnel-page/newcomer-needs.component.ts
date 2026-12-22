import { Component, computed, inject, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';

import { NewcomerBlockReason, NewcomerFunnelResponse, NewcomerGapSeverity, NewcomerNeed, NewcomerNeedKind } from '../../api';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { I18nService } from '../../core/i18n.service';
import { ButtonModule } from 'primeng/button';

type NeedsState = 'withoutPlace' | 'short' | 'covered' | 'nobody';

/** One card in "So hilfst du am meisten": a need, its rank and, for a combined need, the two single EinAbs. */
interface NeedCard {
  need: NewcomerNeed;
  rank: number;
  /** Position among the cards that let blocked newcomers book again, or -1. */
  unblockIndex: number;
  alternatives: NewcomerNeed[];
}

const REASON_KEYS: Record<NewcomerBlockReason, string> = {
  [NewcomerBlockReason.Fairteiler]: 'needs.blockedFairteiler',
  [NewcomerBlockReason.NoPlaceInCategory]: 'needs.blockedNoPlaceInCategory',
  [NewcomerBlockReason.Experience]: 'needs.blockedExperience',
  [NewcomerBlockReason.Giver]: 'needs.blockedGiver'
};

const REASON_ICONS: Record<NewcomerBlockReason, string> = {
  [NewcomerBlockReason.Fairteiler]: 'pi-heart',
  [NewcomerBlockReason.NoPlaceInCategory]: 'pi-calendar-times',
  [NewcomerBlockReason.Experience]: 'pi-star',
  [NewcomerBlockReason.Giver]: 'pi-user'
};

/**
 * What newcomers need right now, for EinAb givers: the newcomers who cannot book any place and why, free versus
 * needed places, and the EinAbs that would help most. EinAbs that let blocked newcomers book again come first, each
 * blocked newcomer counted on one card only; the rest follow under "Auch hier fehlen Plätze".
 */
@Component({
  selector: 'app-newcomer-needs',
  standalone: true,
  imports: [NgTemplateOutlet, RouterLink, ButtonModule],
  templateUrl: './newcomer-needs.component.html',
  styleUrl: './newcomer-needs.component.scss'
})
export class NewcomerNeedsComponent {
  readonly funnel = input.required<NewcomerFunnelResponse>();
  /** Most cards to show; null shows all. Cards that let blocked newcomers book again are never cut. */
  readonly maxActions = input<number | null>(3);
  /** Whether the viewer may give EinAbs, which shows the create buttons. */
  readonly canCreate = input(true);
  /**
   * Short form for the dashboard widget: no free/needed bar, no "Oder einzeln" links and, when some EinAb frees
   * blocked newcomers, only those cards. The full page shows everything.
   */
  readonly compact = input(false);

  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);
  protected readonly NewcomerNeedKind = NewcomerNeedKind;

  protected readonly state = computed<NeedsState>(() => {
    const f = this.funnel();
    if (f.newcomersNeedingEinAbs === 0) {
      return 'nobody';
    }
    if (f.newcomersWithoutPlace > 0) {
      return 'withoutPlace';
    }
    return this.otherCards().length ? 'short' : 'covered';
  });

  /** Single needs already offered as "Oder einzeln" under a combined card, unless they free someone on their own. */
  private readonly alternativesByCombined = computed(() => {
    const needs = this.funnel().needs;
    const map = new Map<NewcomerNeed, NewcomerNeed[]>();
    for (const combined of needs.filter((need) => need.kind === NewcomerNeedKind.Combined && need.unblocks > 0)) {
      map.set(combined, needs.filter((need) =>
        (need.kind === NewcomerNeedKind.Category && need.category?.id === combined.category?.id) || need.kind === NewcomerNeedKind.Fairteiler));
    }
    return map;
  });

  private readonly hidden = computed(() => {
    const hidden = new Set<NewcomerNeed>();
    this.alternativesByCombined().forEach((alternatives) =>
      alternatives.filter((need) => need.unblocks === 0).forEach((need) => hidden.add(need)));
    return hidden;
  });

  protected readonly unblockCards = computed<NeedCard[]>(() =>
    this.funnel().needs
      .filter((need) => need.unblocks > 0)
      .map((need, index) => ({ need, rank: index + 1, unblockIndex: index, alternatives: this.alternativesByCombined().get(need) ?? [] })));

  protected readonly otherCards = computed<NeedCard[]>(() => {
    const max = this.maxActions();
    const offset = this.unblockCards().length;
    const others = this.funnel().needs
      .filter((need) => need.unblocks === 0 && need.severity !== NewcomerGapSeverity.Ok && !this.hidden().has(need));
    const shown = max === null ? others : others.slice(0, Math.max(0, max - offset));
    return shown.map((need, index) => ({ need, rank: offset + index + 1, unblockIndex: -1, alternatives: [] }));
  });

  /** Blocked newcomers no new EinAb of this viewer would free. */
  protected readonly unblockRest = computed(() => {
    const freed = this.funnel().needs.reduce((sum, need) => sum + need.unblocks, 0);
    return Math.max(0, this.funnel().newcomersWithoutPlace - freed);
  });

  protected readonly showTip = computed(() =>
    this.funnel().fairteilerRequired
    && this.bezirkContext.visitDuringEinAb(this.bezirkContext.selectedBezirk()?.slug)
    && ![...this.unblockCards(), ...this.otherCards()].some((card) => card.need.kind !== NewcomerNeedKind.Category));

  protected readonly missingPlaces = computed(() => Math.max(0, this.funnel().einAbsStillNeeded - this.funnel().openSlots));

  /** Share of the needed places that are free, for the bar. */
  protected readonly coverage = computed(() => {
    const f = this.funnel();
    return f.einAbsStillNeeded <= 0 ? 100 : Math.min(100, Math.round((f.openSlots / f.einAbsStillNeeded) * 100));
  });

  /** "9 Neulinge", highlighted, then the rest of the headline. */
  protected headlineWho(): string {
    const count = this.funnel().newcomersWithoutPlace;
    return this.count('needs.newcomers', count);
  }

  protected headlineRest(): string {
    return this.plural('needs.headlineWithoutPlace', this.funnel().newcomersWithoutPlace);
  }

  protected reasonText(reason: NewcomerBlockReason, count: number): string {
    return this.plural(REASON_KEYS[reason], count);
  }

  protected reasonIcon(reason: NewcomerBlockReason): string {
    return REASON_ICONS[reason];
  }

  protected coveredText(): string {
    const f = this.funnel();
    return this.i18n.t('needs.coveredDetail')
      .replace('{free}', this.count('needs.places', f.openSlots))
      .replace('{needed}', String(f.einAbsStillNeeded))
      .replace('{days}', String(f.gapHorizonDays));
  }

  protected title(need: NewcomerNeed): string {
    switch (need.kind) {
      case NewcomerNeedKind.Fairteiler:
        return this.i18n.t('needs.actionFairteiler');
      case NewcomerNeedKind.Combined:
        return this.i18n.t('needs.actionCombined').replace('{category}', this.i18n.categoryLabel(need.category));
      default:
        return this.i18n.t('needs.actionCategory').replace('{category}', this.i18n.categoryLabel(need.category));
    }
  }

  /** "4 der 7 können damit wieder buchen", "Alle 7 …" or, after the first card, "3 weitere …". */
  protected unblocksText(card: NeedCard): string {
    const total = this.funnel().newcomersWithoutPlace;
    const count = card.need.unblocks;
    if (card.unblockIndex > 0) {
      return this.count('needs.unblocksMore', count);
    }
    if (count === total) {
      return this.plural('needs.unblocksAll', total).replace('{total}', String(total));
    }
    return this.count('needs.unblocks', count).replace('{total}', String(total));
  }

  protected combinedSplit(need: NewcomerNeed): string {
    return this.i18n.t('needs.combinedSplit')
      .replace('{categoryCount}', String(need.unblocks - need.unblocksViaFairteiler))
      .replace('{fairteilerCount}', String(need.unblocksViaFairteiler));
  }

  /** For an "Oder einzeln" link: how many of the blocked newcomers this single EinAb frees. */
  protected alternativeText(need: NewcomerNeed): string {
    const total = this.funnel().newcomersWithoutPlace;
    if (need.withoutPlace === total) {
      return this.plural('needs.unblocksAll', total).replace('{total}', String(total));
    }
    return this.count('needs.unblocks', need.withoutPlace).replace('{total}', String(total));
  }

  protected helpsText(card: NeedCard): string {
    const need = card.need;
    if (need.kind === NewcomerNeedKind.Fairteiler && card.unblockIndex < 0) {
      return this.count('needs.fairteilerNewcomers', need.newcomers);
    }
    return this.count(card.unblockIndex >= 0 ? 'needs.helpsTotal' : 'needs.helps', need.newcomers);
  }

  protected restText(): string {
    return this.count('needs.unblockRest', this.unblockRest());
  }

  protected factsText(need: NewcomerNeed): string {
    const parts = [this.count('needs.placesFree', need.openSlots)];
    if (need.waitingLong > 0) {
      parts.push(this.count('needs.waitingLong', need.waitingLong).replace('{days}', String(this.funnel().waitingLongDays)));
    }
    return parts.join(' · ');
  }

  protected createLabel(need: NewcomerNeed): string {
    switch (need.kind) {
      case NewcomerNeedKind.Fairteiler:
        return this.i18n.t('needs.createFairteiler');
      case NewcomerNeedKind.Combined:
        return this.i18n.t('needs.createCombined').replace('{category}', this.i18n.categoryLabel(need.category));
      default:
        return this.i18n.t('needs.createCategory').replace('{category}', this.i18n.categoryLabel(need.category));
    }
  }

  protected createQuery(need: NewcomerNeed): Record<string, string> {
    switch (need.kind) {
      case NewcomerNeedKind.Fairteiler:
        return { newEinAb: '', fairteiler: '1' };
      case NewcomerNeedKind.Combined:
        return { newEinAb: need.category?.id ?? '', fairteiler: '1' };
      default:
        return { newEinAb: need.category?.id ?? '' };
    }
  }

  protected track(need: NewcomerNeed): string {
    return need.kind + (need.category?.id ?? '');
  }

  private count(key: string, count: number): string {
    return this.plural(key, count).replace('{count}', String(count));
  }

  private plural(key: string, count: number): string {
    return this.i18n.t(count === 1 ? key + 'One' : key + 'Many');
  }
}
