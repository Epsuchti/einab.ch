import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { NavigationStart, Router } from '@angular/router';
import { SwUpdate } from '@angular/service-worker';
import { filter } from 'rxjs';

import { HttpActivityService } from './http-activity.service';
import { isNativeApp } from './native-app';
import { releaseState } from './release-state';

/** Look for a new release at most this often (when the tab or app comes back to the foreground). */
const CHECK_THROTTLE_MS = 5 * 60_000;
/** And regularly while the page stays open. */
const CHECK_INTERVAL_MS = 30 * 60_000;
/** A new release found this soon after opening the page or coming back to it may reload the page right away. */
const FRESH_VIEW_MS = 30_000;
/** Using one of these may leave something unsaved on the page (PrimeNG controls do not all fire "input"). */
const FORM_SELECTOR = 'form, input, textarea, select, [contenteditable], [role="combobox"], [role="option"], [role="switch"], [role="checkbox"]';
/** Something open on top of the page that a reload would close (closed dialogs leave an empty host element behind). */
const OVERLAY_SELECTOR = '.p-dialog-mask, .p-drawer-mask, .p-overlay-mask, .p-dialog, .mobile-menu';

/**
 * Keeps open pages on the newest release, so phone users never need a store update for web changes.
 *
 * - Browser: the Angular service worker caches the app and reports a new deployment (VERSION_READY).
 * - Store app: the page is loaded from einab.ch on every start and has no service worker; while it stays open it
 *   compares the server's release number (/actuator/info) with the one it started with.
 *
 * An old page must not stay open for long: it may send requests the new server no longer understands. A new release is
 * picked up by loading the page fresh
 * - right after opening the page or coming back to it, if nothing was clicked or entered and no dialog is open, or else
 * - on the next page change, so nobody loses what they typed.
 */
@Injectable({ providedIn: 'root' })
export class AppUpdateService {
  private readonly swUpdate = inject(SwUpdate);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly httpActivity = inject(HttpActivityService);
  private lastCheck = 0;
  private startVersion: string | null = null;
  private viewedSince = Date.now();
  /** Something may have been entered on this page. */
  private formUsed = false;
  /** Anything was clicked since the page was opened or came back; its result should stay visible. */
  private clickedInView = false;
  private reloading = false;
  private reloadTimer: ReturnType<typeof setTimeout> | undefined;

  start(): void {
    if (this.swUpdate.isEnabled) {
      this.swUpdate.versionUpdates
        .pipe(filter((event) => event.type === 'VERSION_READY'))
        .subscribe(() => this.onUpdateReady());
      // The cached app is broken (e.g. files of the old release are gone from the server): load it fresh.
      this.swUpdate.unrecoverable.subscribe(() => this.document.location.reload());
    } else if (isNativeApp()) {
      void this.serverVersion().then((version) => (this.startVersion = version));
    } else {
      return;
    }

    this.document.addEventListener('visibilitychange', () => {
      if (this.document.visibilityState === 'visible') {
        this.viewedSince = Date.now();
        this.clickedInView = false;
        this.reloadWhileFresh();
        this.check();
      }
    });
    setInterval(() => this.check(true), CHECK_INTERVAL_MS);

    const markFormUse = (event: Event) => {
      if (event.target instanceof Element && event.target.closest(FORM_SELECTOR)) {
        this.formUsed = true;
      }
    };
    this.document.addEventListener('input', markFormUse, true);
    this.document.addEventListener('click', (event) => {
      this.clickedInView = true;
      markFormUse(event);
    }, true);

    this.router.events
      .pipe(filter((event): event is NavigationStart => event instanceof NavigationStart))
      .subscribe((event) => {
        // Changed query parameters (e.g. a filter) keep the page and whatever was entered on it.
        if (event.url.split(/[?#]/)[0] !== this.router.url.split(/[?#]/)[0]) {
          this.formUsed = false;
        }
        if (releaseState.updateReady) {
          releaseState.updateReady = false;
          this.document.location.assign(event.url);
        }
      });
  }

  private onUpdateReady(): void {
    releaseState.updateReady = true;
    this.reloadWhileFresh();
  }

  /** Tries again for a moment, as the page may still be loading its data. */
  private reloadWhileFresh(): void {
    if (releaseState.updateReady && !this.reloading && Date.now() - this.viewedSince < FRESH_VIEW_MS) {
      this.reloadIfUnused();
      clearTimeout(this.reloadTimer);
      this.reloadTimer = setTimeout(() => this.reloadWhileFresh(), 1_000);
    }
  }

  /** Loads the new release, unless that could lose something the person entered or interrupt a request. */
  private reloadIfUnused(): void {
    if (!this.formUsed && !this.clickedInView && !this.httpActivity.busy() && !this.document.querySelector(OVERLAY_SELECTOR)) {
      // Only once: calling it again would restart a slow reload.
      this.reloading = true;
      this.document.location.reload();
    }
  }

  private check(force = false): void {
    if (releaseState.updateReady || (!force && Date.now() - this.lastCheck < CHECK_THROTTLE_MS)) {
      return;
    }
    this.lastCheck = Date.now();
    if (this.swUpdate.isEnabled) {
      this.swUpdate.checkForUpdate().catch(() => undefined);
      return;
    }
    void this.serverVersion().then((version) => {
      if (!this.startVersion) {
        this.startVersion = version;
      } else if (version && version !== this.startVersion) {
        this.onUpdateReady();
      }
    });
  }

  /** Release number of the running server (not an application API call; the actuator is outside the OpenAPI spec). */
  private async serverVersion(): Promise<string | null> {
    try {
      const response = await fetch('/actuator/info', { cache: 'no-store' });
      if (!response.ok) {
        return null;
      }
      const info = (await response.json()) as { app?: { version?: unknown } };
      return info.app?.version != null ? String(info.app.version) : null;
    } catch {
      return null;
    }
  }
}
