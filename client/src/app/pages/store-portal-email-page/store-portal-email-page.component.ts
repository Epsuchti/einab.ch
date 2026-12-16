import { CommonModule } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { CardModule } from 'primeng/card';

import { StorePortalService } from '../../api';
import { I18nService } from '../../core/i18n.service';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';

/**
 * Opened from the emails of a company portal: confirms an email address of the store staff (?confirm=) or stops the
 * chat notifications for it (?unsubscribe=).
 */
@Component({
  selector: 'app-store-portal-email-page',
  standalone: true,
  imports: [CommonModule, CardModule, SkeletonComponent, SkeletonRegionDirective],
  templateUrl: './store-portal-email-page.component.html'
})
export class StorePortalEmailPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(StorePortalService);

  protected readonly loading = signal(true);
  protected readonly succeeded = signal(false);
  protected readonly title = signal('');
  protected readonly message = signal('');

  ngOnInit(): void {
    const query = this.route.snapshot.queryParamMap;
    const confirmToken = query.get('confirm');
    const unsubscribeToken = query.get('unsubscribe');
    if (confirmToken) {
      this.title.set(this.i18n.t('storePortalEmail.confirmTitle'));
      this.api.confirmStorePortalEmail({ storePortalEmailTokenRequest: { token: confirmToken } }).subscribe({
        next: () => this.finish(true, 'storePortalEmail.confirmed'),
        error: () => this.finish(false, 'storePortalEmail.confirmFailed')
      });
    } else if (unsubscribeToken) {
      this.title.set(this.i18n.t('storePortalEmail.unsubscribeTitle'));
      this.api.unsubscribeStorePortalEmailByToken({ storePortalEmailTokenRequest: { token: unsubscribeToken } }).subscribe({
        next: () => this.finish(true, 'storePortalEmail.unsubscribed'),
        error: () => this.finish(false, 'storePortalEmail.unsubscribeFailed')
      });
    } else {
      this.title.set(this.i18n.t('storePortalEmail.confirmTitle'));
      this.finish(false, 'storePortalEmail.missingToken');
    }
  }

  private finish(succeeded: boolean, key: string): void {
    this.succeeded.set(succeeded);
    this.message.set(this.i18n.t(key));
    this.loading.set(false);
  }
}
