import { Injectable, effect, inject, signal } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

import { SupportRequestStatus, SupportService, UserPermission } from '../api';
import { SessionService } from './session.service';

/** Look again at most this often while admins move around the app. */
const REFRESH_MS = 60_000;

/**
 * Support requests that need the admin, shown as a small badge on "Admin" and on its "Support" tab: every open request
 * plus the ones in progress assigned to the admin.
 */
@Injectable({ providedIn: 'root' })
export class SupportBadgeService {
  private readonly supportApi = inject(SupportService);
  private readonly session = inject(SessionService);
  readonly count = signal(0);
  private lastRefresh = 0;

  constructor() {
    inject(Router).events
      .pipe(filter((event) => event instanceof NavigationEnd))
      .subscribe(() => this.refresh());
    // Signing in or out (or getting the permission) updates the badge right away.
    // Only when who is signed in or their permission changes, not on every session refresh.
    let lastKey: string | null = null;
    effect(() => {
      this.session.session();
      const key = `${this.session.isAuthenticated()}:${this.session.hasPermission(UserPermission.CanManageUsers)}`;
      if (key !== lastKey) {
        lastKey = key;
        this.refresh(true);
      }
    });
  }

  refresh(force = false): void {
    if (!this.session.isAuthenticated() || !this.session.hasPermission(UserPermission.CanManageUsers)) {
      this.count.set(0);
      return;
    }
    // A forced refresh right after another one (e.g. sign-in and the first navigation together) adds nothing.
    if (Date.now() - this.lastRefresh < (force ? 2_000 : REFRESH_MS)) {
      return;
    }
    this.lastRefresh = Date.now();
    this.supportApi.listSupportRequests({ status: SupportRequestStatus.Open, page: 0, size: 1 }).subscribe({
      next: (response) => this.count.set(response.myCount),
      error: () => { /* the badge just stays as it was */ }
    });
  }

  /** The support tab already knows the exact number after loading or changing a request. */
  set(count: number): void {
    this.count.set(Math.max(0, count));
    this.lastRefresh = Date.now();
  }
}
