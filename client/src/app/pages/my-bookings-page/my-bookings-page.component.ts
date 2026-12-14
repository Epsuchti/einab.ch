import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';

import { BookingDetailResponse, BookingListResponse, MyVerificationOverviewResponse, SlotStatus, UserService, VerificationService } from '../../api';
import { VerificationDateCardComponent } from '../verifications-page/verification-date-card.component';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { downloadBookingIcs } from '../../core/booking-ics';
import { I18nService } from '../../core/i18n.service';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { CardModule } from 'primeng/card';
import { ButtonModule } from 'primeng/button';
import { PaginatorModule } from 'primeng/paginator';
import { TagModule } from 'primeng/tag';
import { MessageService } from 'primeng/api';
import { DialogModule } from 'primeng/dialog';
import { TextareaModule } from 'primeng/textarea';
import { FormsModule } from '@angular/forms';
import { NewcomerProgressCardComponent } from './newcomer-progress-card.component';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';

@Component({
  selector: 'app-my-bookings-page',
  standalone: true,
  imports: [SkeletonComponent, SkeletonRegionDirective,

    CommonModule,
    RouterLink,
    ZurichDateTimePipe,
    CardModule,
    ButtonModule,
    PaginatorModule,
    TagModule,
    DialogModule,
    TextareaModule,
    FormsModule,
    NewcomerProgressCardComponent,
    VerificationDateCardComponent,
  ],
  templateUrl: './my-bookings-page.component.html',
  styleUrl: './my-bookings-page.component.scss',
})
export class MyBookingsPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  readonly SlotStatus = SlotStatus;
  protected readonly bookings = signal<BookingDetailResponse[]>([]);
  protected readonly bookingsPage = signal<BookingListResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly pageSize = 20;
  protected readonly expanded = signal<ReadonlySet<string>>(new Set());
  /** Upcoming bookings, soonest first; the first one shows its details right away. */
  protected readonly upcoming = computed(() => this.bookings()
    .filter((booking) => !this.isPast(booking.startDateTime) && booking.status !== SlotStatus.Done)
    .sort((a, b) => a.startDateTime.localeCompare(b.startDateTime)));
  /** Past bookings, newest first, folded away below. */
  protected readonly past = computed(() => this.bookings()
    .filter((booking) => !this.upcoming().includes(booking))
    .sort((a, b) => b.startDateTime.localeCompare(a.startDateTime)));
  protected readonly maxCancelReasonLength = 1000;
  protected readonly cancelTarget = signal<BookingDetailResponse | null>(null);
  protected readonly cancelReason = signal('');
  protected readonly cancelSubmitted = signal(false);
  protected readonly cancelling = signal(false);
  private readonly progressCard = viewChild(NewcomerProgressCardComponent);

  private readonly userApi = inject(UserService);
  private readonly verificationApi = inject(VerificationService);
  /** The verification part of "Meine Buchungen": the booked date, or a hint to book one once released. */
  protected readonly verification = signal<MyVerificationOverviewResponse | null>(null);
  /** Released people book verification dates, not EinAbs, so they get no link to the free EinAbs. */
  protected readonly releasedForVerification = computed(() => {
    const overview = this.verification();
    return !!overview && overview.enabled && overview.allowed && !overview.verified;
  });
  protected readonly showVerification = computed(() => {
    const overview = this.verification();
    return !!overview && overview.enabled && (!!overview.booking || (overview.allowed && !overview.verified));
  });
  protected readonly bezirkContext = inject(BezirkContextService);
  private readonly messageService = inject(MessageService);
  private readonly dateTime = new ZurichDateTimePipe();

  ngOnInit(): void {
    this.reload();
    this.verificationApi.getMyVerifications({ bezirkSlug: this.bezirkContext.currentSlug(), language: this.i18n.language() })
      .subscribe({ next: (overview) => this.verification.set(overview), error: () => this.verification.set(null) });
  }

  /** Opens the cancel dialog; the person has to say why they cancel, the admins see the reason. */
  confirmCancel(booking: BookingDetailResponse): void {
    this.cancelReason.set('');
    this.cancelSubmitted.set(false);
    this.cancelTarget.set(booking);
  }

  protected closeCancelDialog(): void {
    if (!this.cancelling()) {
      this.cancelTarget.set(null);
    }
  }

  protected submitCancel(): void {
    const booking = this.cancelTarget();
    const reason = this.cancelReason().trim();
    this.cancelSubmitted.set(true);
    if (!booking || !reason || this.cancelling()) {
      return;
    }
    this.cancelling.set(true);
    this.userApi
      .cancelMyBooking({
        bezirkSlug: this.bezirkContext.currentSlug(),
        slotId: booking.slotId,
        cancelMyBookingRequest: { reason },
      })
      .pipe(finalize(() => this.cancelling.set(false)))
      .subscribe({
        next: () => {
          this.cancelTarget.set(null);
          this.reload();
          this.progressCard()?.reload();
        },
        error: (error) =>
          this.messageService.add({
            severity: 'error',
            summary: resolveApiError(error, this.i18n),
          }),
      });
  }

  protected cancelWhen(): string {
    const booking = this.cancelTarget();
    return booking ? this.dateTime.transform(booking.startDateTime, 'medium') : '';
  }

  /** Date tile of a booking card: day and short month, e.g. "4" / "Dez". */
  protected dateParts(startDateTime: string): { day: string; month: string } {
    const date = new Date(startDateTime);
    const locale = this.i18n.language() === 'en' ? 'en-CH' : 'de-CH';
    const part = (options: Intl.DateTimeFormatOptions) =>
      new Intl.DateTimeFormat(locale, { ...options, timeZone: 'Europe/Zurich' }).format(date);
    return {
      day: part({ day: 'numeric' }),
      month: part({ month: 'short' }).replace('.', ''),
    };
  }

  protected mapsLink(address: string): string {
    return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(address)}`;
  }

  /** Calendar file for one booking, built in the browser (assumes a 90-minute EinAb). */
  protected downloadIcs(booking: BookingDetailResponse): void {
    downloadBookingIcs(booking, this.i18n);
  }

  protected isExpanded(slotId: string): boolean {
    return this.expanded().has(slotId);
  }

  protected toggleDetails(slotId: string): void {
    const next = new Set(this.expanded());
    if (!next.delete(slotId)) {
      next.add(slotId);
    }
    this.expanded.set(next);
  }

  onPageChange(event: { page?: number }): void {
    this.loadPage(event.page ?? 0);
  }

  protected isPast(startDateTime: string): boolean {
    return new Date(startDateTime).getTime() <= Date.now();
  }

  private reload(): void {
    this.loadPage(this.bookingsPage()?.page ?? 0);
  }

  private loadPage(page: number): void {
    this.userApi
      .getMyBookings({ bezirkSlug: this.bezirkContext.currentSlug(), page, size: this.pageSize })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => {
          this.bookings.set(response.bookings);
          this.bookingsPage.set(response);
        },
        error: (error) =>
          this.messageService.add({
            severity: 'error',
            summary: resolveApiError(error, this.i18n),
          }),
      });
  }
}
