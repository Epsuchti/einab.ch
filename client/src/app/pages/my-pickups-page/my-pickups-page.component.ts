import { CommonModule } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription, switchMap, timer } from 'rxjs';

import { MyPickupListResponse, MyPickupResponse, MyPickupStoreResponse, UserService } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { confirmAction } from '../../core/confirm-action';
import { I18nService } from '../../core/i18n.service';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { TagModule } from 'primeng/tag';
import { ConfirmationService, MessageService } from 'primeng/api';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';

/** While the server reads newer pickups in the background, the page asks again this often, at most this many times. */
const REFRESH_POLL_MS = 4_000;
const REFRESH_POLL_ATTEMPTS = 5;

@Component({
  selector: 'app-my-pickups-page',
  standalone: true,
  imports: [SkeletonComponent, SkeletonRegionDirective, CommonModule, ZurichDateTimePipe, ButtonModule, CardModule, TagModule],
  templateUrl: './my-pickups-page.component.html',
  styleUrl: './my-pickups-page.component.scss',
})
export class MyPickupsPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  protected readonly stores = signal<MyPickupStoreResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly savingKey = signal<string | null>(null);

  private readonly userApi = inject(UserService);
  private readonly bezirkContext = inject(BezirkContextService);
  private readonly messageService = inject(MessageService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly destroyRef = inject(DestroyRef);
  private refreshPoll: Subscription | null = null;

  ngOnInit(): void {
    this.userApi.getMyPickups({ bezirkSlug: this.bezirkContext.currentSlug() }).subscribe({
      next: (response) => {
        this.apply(response);
        this.pollWhileRefreshing(response, REFRESH_POLL_ATTEMPTS);
      },
      error: (error) => {
        this.loading.set(false);
        this.messageService.add({ severity: 'error', summary: resolveApiError(error, this.i18n) });
      },
    });
  }

  private pollWhileRefreshing(response: MyPickupListResponse, attemptsLeft: number): void {
    if (!response.refreshing || attemptsLeft <= 0) {
      return;
    }
    this.refreshPoll = timer(REFRESH_POLL_MS).pipe(
      switchMap(() => this.userApi.getMyPickups({ bezirkSlug: this.bezirkContext.currentSlug() })),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      next: (newer) => {
        this.apply(newer);
        this.pollWhileRefreshing(newer, attemptsLeft - 1);
      },
      error: () => { /* the pickups already shown stay */ }
    });
  }

  protected key(store: MyPickupStoreResponse, pickup: MyPickupResponse): string {
    return `${store.storeId}|${pickup.pickupDate}`;
  }

  protected isPast(pickup: MyPickupResponse): boolean {
    return new Date(pickup.pickupDate).getTime() <= Date.now();
  }

  confirmAddSlot(store: MyPickupStoreResponse, pickup: MyPickupResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('pickups.addSlot'),
      acceptLabel: this.i18n.t('confirmDialog.addSlot.accept'),
      message: this.i18n.t('pickups.addSlotConfirm'),
      accept: () => this.addSlot(store, pickup),
    });
  }

  private addSlot(store: MyPickupStoreResponse, pickup: MyPickupResponse): void {
    // The answer to adding the slot is newer than any poll still running.
    this.refreshPoll?.unsubscribe();
    this.savingKey.set(this.key(store, pickup));
    this.userApi
      .addMyPickupExtraSlot({
        bezirkSlug: this.bezirkContext.currentSlug(),
        addPickupExtraSlotRequest: { storeId: store.storeId, pickupDate: pickup.pickupDate },
      })
      .subscribe({
        next: (response) => {
          this.savingKey.set(null);
          this.apply(response);
          this.messageService.add({ severity: 'success', summary: this.i18n.t('pickups.addSlotSuccess') });
        },
        error: (error) => {
          this.savingKey.set(null);
          this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
        },
      });
  }

  private apply(response: MyPickupListResponse): void {
    this.stores.set(response.stores);
    this.loading.set(false);
  }
}
