import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { ActivatedRouteSnapshot, NavigationEnd, NavigationStart, Router } from '@angular/router';

import { environment } from '../../environments/environment';
import { SupportRequestCategory } from '../api';
import { clientPlatform } from './client-info';
import { ConnectionStatusService } from './connection-status.service';
import { HttpActivityService } from './http-activity.service';
import { SessionService } from './session.service';

const OPT_OUT_KEY = 'einab.visitStatisticsOff';
/** Pages that took longer were most likely left open in a sleeping tab, not loading. */
const MAX_LOAD_MS = 60_000;

/**
 * Everything that can be counted besides page views: category, action and an optional name. A fixed list, so no free
 * text (search terms, messages, names) can end up in the statistics. Extend the privacy policy before adding a new kind.
 */
type VisitEvent =
  | ['booking', 'list_empty', 'all' | 'filtered']
  | ['booking', 'details_opened' | 'login_needed' | 'submitted' | 'booked']
  | ['login', 'link_requested' | 'link_opened' | 'signed_in' | 'link_incomplete' | 'link_rejected']
  | ['onboarding', 'step_shown' | 'step_done', 'consent' | 'phone' | 'info']
  | ['onboarding', 'finished']
  | ['help', 'video_played' | 'cheat_sheet_opened']
  | ['help', 'support_sent', SupportRequestCategory];

/** Answers to "How easy was that?" after a booking; the average in Matomo runs from 1 (hard) to 3 (easy). */
export type EaseRating = 1 | 2 | 3;

/**
 * Counts page views and a fixed list of events with our own Matomo (server/deploy/matomo). Calls Matomo's tracking endpoint directly instead of
 * loading its script, so only what is listed in `send` leaves the browser: no cookies, no visitor id, no referrer.
 *
 * Never send a real address: several contain secret tokens (login, company portal, support, documents). Only the route
 * pattern from app.routes.ts is sent, e.g. /firmenportal/:token. What is sent must match the privacy policy.
 *
 * Off until environment.visitStatistics.siteId is set, and only on the live host.
 */
@Injectable({ providedIn: 'root' })
export class VisitStatisticsService {
  private readonly router = inject(Router);
  private readonly session = inject(SessionService);
  private readonly connection = inject(ConnectionStatusService);
  private readonly activity = inject(HttpActivityService);

  readonly enabled = signal(!readOptOut());
  /** The browser asks sites not to track; nothing is recorded, whatever the switch says. */
  readonly doNotTrack = navigator.doNotTrack === '1';

  private readonly live = environment.visitStatistics.siteId !== null && window.location.hostname === environment.visitStatistics.host;
  /** Something is recorded in this browser. The question after a booking is only shown then. */
  readonly active = computed(() => this.live && this.enabled() && !this.doNotTrack);

  private lastPath: string | null = null;
  /** Errors already counted on the open page, so a request that repeats in the background counts once. */
  private readonly countedErrors = new Set<string>();
  /** The first page is measured from the moment the address was opened (0), later ones from the click. */
  private navigationStartedAt = 0;
  /** Page whose loading time is being measured: opened, but its requests may still be running. */
  private readonly loadingPage = signal<{ pattern: string; startedAt: number } | null>(null);

  constructor() {
    if (!this.live) {
      return;
    }
    effect(() => {
      const page = this.loadingPage();
      if (page && !this.activity.busy()) {
        untracked(() => this.countLoadingTime(page));
      }
    });
    // While the connection is gone nothing can be sent, so the interruption is counted once it is over.
    effect(() => {
      if (this.connection.recovered()) {
        untracked(() => this.countError('CONNECTION_LOST'));
      }
    });
  }

  start(): void {
    if (!this.live) {
      return;
    }
    let first = true;
    this.router.events.subscribe((event) => {
      if (event instanceof NavigationStart) {
        this.navigationStartedAt = first ? 0 : performance.now();
        first = false;
        this.loadingPage.set(null);
      } else if (event instanceof NavigationEnd) {
        this.countPage();
      }
    });
  }

  count(...[category, action, name]: VisitEvent): void {
    this.sendEvent(category, action, name);
  }

  rateBooking(rating: EaseRating): void {
    this.sendEvent('feedback', 'booking_ease', undefined, rating);
  }

  /** A failed backend call: only our own error code or the status, never the address or the message. */
  countHttpError(error: HttpErrorResponse): void {
    // 0 is a lost connection (counted when it is back), 401 an expired session, which is normal.
    if (error.status === 0 || error.status === 401) {
      return;
    }
    const code: unknown = typeof error.error === 'object' ? error.error?.code : null;
    this.countError(typeof code === 'string' && /^[A-Z][A-Z_]{2,60}$/.test(code) ? code : `HTTP_${error.status}`);
  }

  /** A programming error in the page itself. Its message can contain anything, so only the fact is counted. */
  countAppError(): void {
    this.countError('APP_ERROR');
  }

  setEnabled(enabled: boolean): void {
    this.enabled.set(enabled);
    try {
      if (enabled) {
        localStorage.removeItem(OPT_OUT_KEY);
      } else {
        localStorage.setItem(OPT_OUT_KEY, '1');
      }
    } catch {
      // Storage can be unavailable (private mode); the choice then holds until the page is closed.
    }
  }

  private countPage(): void {
    const { pattern, path } = this.currentPage();
    // Filters and tabs change only the query: still the same page.
    if (path === this.lastPath) {
      return;
    }
    this.lastPath = path;
    this.countedErrors.clear();
    this.send(path, { action_name: pattern });
    // The page sends its own requests right after it is shown; start watching once they are on their way.
    const page = { pattern, startedAt: this.navigationStartedAt };
    setTimeout(() => {
      if (path === this.lastPath) {
        this.loadingPage.set(page);
      }
    });
  }

  private countLoadingTime(page: { pattern: string; startedAt: number }): void {
    this.loadingPage.set(null);
    const duration = Math.round(performance.now() - page.startedAt);
    // Browsers slow down hidden tabs, which would only distort the average.
    if (document.visibilityState === 'visible' && duration <= MAX_LOAD_MS) {
      this.sendEvent('speed', page.startedAt === 0 ? 'first_page_ready' : 'page_ready', page.pattern, duration);
    }
  }

  private countError(code: string): void {
    if (!this.countedErrors.has(code)) {
      this.countedErrors.add(code);
      this.sendEvent('error', code, this.currentPage().pattern);
    }
  }

  private sendEvent(category: string, action: string, name?: string, value?: number): void {
    this.send(this.currentPage().path, {
      ca: '1',
      e_c: category,
      e_a: action,
      ...(name === undefined ? {} : { e_n: name }),
      ...(value === undefined ? {} : { e_v: String(value) })
    });
  }

  private currentPage(): { pattern: string; path: string } {
    const { pattern, bezirkSlug } = currentRoute(this.router.routerState.snapshot.root);
    // A Bezirk may have a single ambassador: for people with a role the Bezirk is left out, so nobody can be singled out.
    const path = bezirkSlug && this.session.permissions().length === 0
      ? pattern.replace(':bezirkSlug', encodeURIComponent(bezirkSlug))
      : pattern;
    return { pattern, path };
  }

  private send(path: string, details: Record<string, string>): void {
    if (!this.active()) {
      return;
    }
    const { url, siteId, host } = environment.visitStatistics;
    const body = new URLSearchParams({
      idsite: String(siteId),
      rec: '1',
      apiv: '1',
      send_image: '0',
      url: `https://${host}${path}`,
      // Custom dimension 1 (scope: visit) in Matomo: website, installed web app or store app.
      dimension1: clientPlatform(),
      ...details
    });
    // Statistics must never disturb the app: a blocked or unreachable Matomo is ignored.
    void fetch(`${url}/matomo.php`, {
      method: 'POST',
      body,
      mode: 'no-cors',
      credentials: 'omit',
      referrerPolicy: 'no-referrer',
      keepalive: true
    }).catch(() => undefined);
  }
}

/** The matched pattern of the open page, with placeholders instead of the values in the address. */
function currentRoute(root: ActivatedRouteSnapshot): { pattern: string; bezirkSlug: string | null } {
  const segments: string[] = [];
  let bezirkSlug: string | null = null;
  for (let route: ActivatedRouteSnapshot | null = root; route; route = route.firstChild) {
    if (route.routeConfig?.path) {
      segments.push(route.routeConfig.path);
    }
    bezirkSlug = route.paramMap.get('bezirkSlug') ?? bezirkSlug;
  }
  return { pattern: `/${segments.join('/')}`, bezirkSlug };
}

function readOptOut(): boolean {
  try {
    return localStorage.getItem(OPT_OUT_KEY) === '1';
  } catch {
    return false;
  }
}
