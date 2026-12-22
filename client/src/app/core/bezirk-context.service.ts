import { Injectable, inject, signal } from '@angular/core';
import { Router, UrlTree } from '@angular/router';
import { Observable, finalize, map, of, shareReplay, tap } from 'rxjs';

import { BezirkResponse, EinAbCategory, FairteilerVisitMode, PublicService } from '../api';

@Injectable({ providedIn: 'root' })
export class BezirkContextService {
  readonly bezirke = signal<BezirkResponse[]>([]);
  readonly selectedBezirk = signal<BezirkResponse | null>(null);

  private readonly publicApi = inject(PublicService);
  private readonly router = inject(Router);

  loadBezirke(): Observable<BezirkResponse[]> {
    const current = this.bezirke();
    if (current.length) {
      return of(current);
    }
    // Callers that ask while the first request is still running share it instead of sending their own.
    this.pending ??= this.publicApi.getBezirke().pipe(
      map((response) => response.bezirke),
      tap((bezirke) => this.bezirke.set(bezirke)),
      finalize(() => this.pending = null),
      shareReplay({ bufferSize: 1, refCount: false })
    );
    return this.pending;
  }

  private pending: Observable<BezirkResponse[]> | null = null;

  /** Fetches the list again, e.g. after an admin created or disabled a Bezirk or changed its categories. */
  reloadBezirke(): Observable<BezirkResponse[]> {
    return this.publicApi.getBezirke().pipe(
      map((response) => response.bezirke),
      tap((bezirke) => {
        this.bezirke.set(bezirke);
        const selected = bezirke.find((bezirk) => bezirk.slug === this.selectedBezirk()?.slug);
        if (selected) {
          this.selectedBezirk.set(selected);
        }
      })
    );
  }

  selectBezirk(slug: string | null): Observable<true | UrlTree> {
    if (!slug) {
      this.selectedBezirk.set(null);
      return of(this.router.createUrlTree(['/']));
    }
    return this.loadBezirke().pipe(
      map((bezirke) => {
        const bezirk = bezirke.find((entry) => entry.slug === slug);
        if (!bezirk) {
          this.selectedBezirk.set(null);
          return this.router.createUrlTree(['/']);
        }
        this.selectedBezirk.set(bezirk);
        rememberBezirk(slug);
        return true as const;
      })
    );
  }

  /**
   * Categories offered for selection in the given Bezirk. `keep` is the category of an existing EinAb: it stays in the
   * list even when it was deleted, and as the EinAb has it, so the EinAb can still be shown and saved unchanged.
   */
  categories(slug: string | null | undefined, keep?: EinAbCategory | null): EinAbCategory[] {
    const categories = this.bezirke().find((entry) => entry.slug === slug)?.categories ?? [];
    if (!keep) {
      return categories;
    }
    return categories.some((category) => category.id === keep.id)
      ? categories.map((category) => category.id === keep.id ? keep : category)
      : [...categories, keep];
  }

  /** Whether EinAbs of this Bezirk can be marked "mit Fairteiler". Otherwise that switch, filter and label are hidden. */
  visitDuringEinAb(slug: string | null | undefined): boolean {
    const mode = this.bezirke().find((entry) => entry.slug === slug)?.fairteilerVisitMode;
    return mode === FairteilerVisitMode.DuringEinab || mode === FairteilerVisitMode.Either;
  }

  /** Whether the Fairteiler visit can be recorded for an EinAb of this category: not online and not the visit itself. */
  canRecordVisit(slug: string | null | undefined, category: EinAbCategory | null | undefined): boolean {
    return this.visitDuringEinAb(slug) && !!category && !category.online && !category.fairteilerVisit;
  }

  /** After the Bezirk settings were saved: the menu and the help page offer the info page only when there is one. */
  setInfoAvailable(slug: string, infoAvailable: boolean): void {
    this.patchBezirk(slug, { infoAvailable });
  }

  private patchBezirk(slug: string, patch: Partial<BezirkResponse>): void {
    const update = (bezirk: BezirkResponse) => bezirk.slug === slug ? { ...bezirk, ...patch } : bezirk;
    this.bezirke.update((bezirke) => bezirke.map(update));
    const selected = this.selectedBezirk();
    if (selected) {
      this.selectedBezirk.set(update(selected));
    }
  }

  currentSlug(): string {
    const slug = this.selectedBezirk()?.slug;
    if (!slug) {
      throw new Error('No Bezirk is selected.');
    }
    return slug;
  }

  /** The Bezirk this browser opened last, so the landing page can offer it first. */
  lastBezirk(): BezirkResponse | null {
    let slug: string | null = null;
    try {
      slug = localStorage.getItem(LAST_BEZIRK_KEY);
    } catch {
      return null;
    }
    return this.bezirke().find((entry) => entry.slug === slug) ?? null;
  }

  route(...segments: string[]): string[] {
    const slug = this.selectedBezirk()?.slug;
    return slug ? ['/bezirke', slug, ...segments] : ['/'];
  }
}

const LAST_BEZIRK_KEY = 'foodsharing.lastBezirk';

function rememberBezirk(slug: string): void {
  try {
    localStorage.setItem(LAST_BEZIRK_KEY, slug);
  } catch {
    // Storage can be unavailable (private mode); the landing page then just shows the full list.
  }
}
