import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subject, debounceTime, finalize } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  AvailableSlotResponse,
  AvailableSlotListResponse,
  BookSlotRequest,
  BookingDetailResponse,
  EinAbCategory,
  NotificationChannel,
  NotificationStatusResponse,
  PublicService,
  UserPermission,
  UserService
} from '../../api';
import { resolveApiError } from '../../core/api-error';
import { downloadBookingIcs } from '../../core/booking-ics';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { I18nService } from '../../core/i18n.service';
import { SessionService } from '../../core/session.service';
import { ZurichDateTimePipe, zurichDayKey } from '../../core/zurich-date-time.pipe';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { CheckboxModule } from 'primeng/checkbox';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { PaginatorModule } from 'primeng/paginator';
import { TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { ToastModule } from 'primeng/toast';
import { MessageService } from 'primeng/api';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { EaseRating, VisitStatisticsService } from '../../core/visit-statistics.service';

interface SlotGroup {
  key: string;
  slots: AvailableSlotResponse[];
}

interface SlotDay {
  key: string;
  date: string;
  groups: SlotGroup[];
}

@Component({
  selector: 'app-public-slots-page',
  standalone: true,
  imports: [SkeletonComponent, SkeletonRegionDirective,
    CommonModule,
    FormsModule,
    ReactiveFormsModule,
    RouterLink,
    ZurichDateTimePipe,
    TableModule,
    CardModule,
    ButtonModule,
    DialogModule,
    InputTextModule,
    CheckboxModule,
    SelectModule,
    PaginatorModule,
    TagModule,
    ToastModule
  ],
  templateUrl: './public-slots-page.component.html',
  styleUrl: './public-slots-page.component.scss'
})
export class PublicSlotsPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);

  protected readonly categoryOptions = computed(() => this.bezirkContext.categories(this.bezirkContext.selectedBezirk()?.slug).map((category) => ({
    value: category.id,
    label: this.i18n.categoryLabel(category)
  })));
  /** Only where EinAbs can include the Fairteiler visit; elsewhere the visit is a category of its own or not needed. */
  protected readonly fairteilerFilter = computed(() => this.bezirkContext.visitDuringEinAb(this.bezirkContext.selectedBezirk()?.slug));
  protected readonly canBookEinAbs = computed(() => !this.sessionService.hasPermission(UserPermission.CanGiveEinAbs));
  protected readonly slots = signal<AvailableSlotResponse[]>([]);
  protected readonly slotsPage = signal<AvailableSlotListResponse | null>(null);
  protected readonly loading = signal(false);
  /** The list on screen no longer matches the filters or page (it is being replaced), so show the skeleton instead. */
  protected readonly slotsStale = signal(false);
  /** Only the newest request may update the list; a slower, older one must not overwrite it. */
  private slotsRequest = 0;
  protected readonly bookingLoading = signal(false);
  protected readonly subscribeLoading = signal(false);
  protected slotDetailsVisible = false;
  protected selectedSlot: AvailableSlotResponse | null = null;
  /** Set after a successful booking: the dialog then shows the confirmation with all details. */
  protected readonly bookedDetail = signal<BookingDetailResponse | null>(null);
  /** How many free places the opened EinAb has (merged slots of the same EinAb). */
  protected selectedFreeCount = 1;
  /** Slots grouped by Zurich day, and slots of the same EinAb merged into one row. */
  protected readonly slotDays = computed<SlotDay[]>(() => {
    const days: SlotDay[] = [];
    for (const slot of this.slots()) {
      const dayKey = zurichDayKey(slot.startDateTime);
      let day = days.find((candidate) => candidate.key === dayKey);
      if (!day) {
        day = { key: dayKey, date: slot.startDateTime, groups: [] };
        days.push(day);
      }
      const groupKey = [slot.startDateTime, slot.category.id, slot.teacherId ?? slot.teacherName, slot.publicLocation ?? slot.location ?? '', slot.visitFairteiler].join('|');
      const group = day.groups.find((candidate) => candidate.key === groupKey);
      if (group) {
        group.slots.push(slot);
      } else {
        day.groups.push({ key: groupKey, slots: [slot] });
      }
    }
    return days;
  });
  private readonly searchChanges = new Subject<string>();
  /** Slot to open once the list is loaded (back from the login page). */
  private pendingSlotId: string | null = null;
  protected search = '';
  protected fairteilerOnly = false;
  /** Id of the category the list is filtered by. */
  protected selectedCategory?: string;
  protected readonly pageSize = 20;
  protected readonly subscriptionForm = inject(FormBuilder).nonNullable.group({
    channel: [NotificationChannel.Foodsharing as NotificationChannel, Validators.required],
    email: ['', [Validators.email]]
  });
  protected readonly channelOptions = computed(() => [
    { value: NotificationChannel.Foodsharing, label: this.i18n.t('slots.channel.FOODSHARING') },
    { value: NotificationChannel.Email, label: this.i18n.t('slots.channel.EMAIL') }
  ]);
  protected readonly notificationStatus = signal<NotificationStatusResponse | null>(null);
  protected readonly isAuthenticated = computed(() => this.sessionService.isAuthenticated());
  /** Released for the verification: point to "Freie Verifikationen" instead of the EinAbs. */
  protected readonly verificationOpen = computed(() => this.sessionService.verificationBookingOpenIn(this.bezirkContext.selectedBezirk()?.slug));

  private readonly publicApi = inject(PublicService);
  private readonly userApi = inject(UserService);
  private readonly route = inject(ActivatedRoute);
  private readonly sessionService = inject(SessionService);
  private readonly messageService = inject(MessageService);
  protected readonly statistics = inject(VisitStatisticsService);
  /** "How easy was that?" in the booking confirmation; the thank-you replaces the smileys. */
  protected readonly easeRated = signal(false);
  protected readonly easeOptions: { value: EaseRating; emoji: string; label: string }[] = [
    { value: 1, emoji: '🙁', label: 'book.ease.hard' },
    { value: 2, emoji: '😐', label: 'book.ease.okay' },
    { value: 3, emoji: '🙂', label: 'book.ease.easy' }
  ];

  constructor() {
    this.searchChanges.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => this.reloadFromFirstPage());
  }

  ngOnInit(): void {
    const bezirkRoute = this.route.parent;
    if (!bezirkRoute) {
      return;
    }
    // The newcomer progress card links here with ?fairteiler=1 to show only EinAbs with a Fairteiler visit.
    this.fairteilerOnly = this.route.snapshot.queryParamMap.get('fairteiler') === '1' && this.fairteilerFilter();
    // It links with ?category=... to the category a newcomer still needs.
    const category = this.route.snapshot.queryParamMap.get('category');
    this.selectedCategory = this.categoryOptions().find((option) => option.value === category)?.value;
    this.pendingSlotId = this.route.snapshot.queryParamMap.get('slot');
    bezirkRoute.paramMap.subscribe(() => {
      // Another Bezirk has other categories and may not offer the Fairteiler filter.
      if (!this.categoryOptions().some((option) => option.value === this.selectedCategory)) {
        this.selectedCategory = undefined;
      }
      this.fairteilerOnly = this.fairteilerOnly && this.fairteilerFilter();
      this.slotsPage.set(null);
      this.slotsStale.set(true);
      this.loadSlots();
      this.loadNotificationStatus();
    });
  }

  loadSlots(): void {
    const request = ++this.slotsRequest;
    this.loading.set(true);
    this.publicApi.getAvailableSlots({
      bezirkSlug: this.bezirkContext.currentSlug(),
      search: this.search || undefined,
      categoryId: this.selectedCategory,
      visitFairteiler: this.fairteilerOnly ? true : undefined,
      page: this.slotsPage()?.page ?? 0,
      size: this.pageSize
    }).pipe(finalize(() => {
      if (request === this.slotsRequest) {
        this.loading.set(false);
        this.slotsStale.set(false);
      }
    }))
      .subscribe({
        next: (response) => {
          if (request !== this.slotsRequest) {
            return;
          }
          this.slots.set(response.slots);
          this.slotsPage.set(response);
          if (!response.slots.length && this.canBookEinAbs()) {
            this.statistics.count('booking', 'list_empty', this.hasFilters() ? 'filtered' : 'all');
          }
          this.openPendingSlot();
        },
        error: (error) => {
          if (request === this.slotsRequest) {
            this.toastError(resolveApiError(error, this.i18n));
          }
        }
      });
  }

  onSlotsPageChange(event: { page?: number }): void {
    this.slotsStale.set(true);
    this.slotsPage.update((current) => current ? { ...current, page: event.page ?? 0 } : current);
    this.loadSlots();
  }

  onSearchChange(value: string): void {
    this.search = value;
    this.searchChanges.next(value);
  }

  selectCategory(category: string | undefined): void {
    this.selectedCategory = this.selectedCategory === category ? undefined : category;
    this.reloadFromFirstPage();
  }

  toggleFairteiler(): void {
    this.fairteilerOnly = !this.fairteilerOnly;
    this.reloadFromFirstPage();
  }

  resetFilters(): void {
    this.search = '';
    this.selectedCategory = undefined;
    this.fairteilerOnly = false;
    this.reloadFromFirstPage();
  }

  protected hasFilters(): boolean {
    return !!this.search.trim() || !!this.selectedCategory || this.fairteilerOnly;
  }

  /** Banner on top: hidden for verified users, who do not need it any more. */
  protected showNotificationBanner(): boolean {
    if (!this.canBookEinAbs()) {
      return false;
    }
    if (!this.isAuthenticated()) {
      return true;
    }
    const status = this.notificationStatus();
    return !!status && !status.verified;
  }

  protected freeLabel(count: number, category?: EinAbCategory): string {
    if (this.isOnline(category)) {
      return this.i18n.t('common.unlimited');
    }
    return this.i18n.t(count === 1 ? 'slots.freeOne' : 'slots.freeMany').replace('{0}', String(count));
  }

  protected mapsLink(address: string): string {
    return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(address)}`;
  }

  openSlotDetails(slot: AvailableSlotResponse, freeCount = 1): void {
    this.bookedDetail.set(null);
    this.selectedSlot = slot;
    this.selectedFreeCount = freeCount;
    this.slotDetailsVisible = true;
  }

  /** The user picked the EinAb from the list (not reopened after the login). */
  protected chooseSlot(slot: AvailableSlotResponse, freeCount: number): void {
    if (this.canBookEinAbs()) {
      this.statistics.count('booking', 'details_opened');
    }
    this.openSlotDetails(slot, freeCount);
  }

  protected rateEase(rating: EaseRating): void {
    this.easeRated.set(true);
    this.statistics.rateBooking(rating);
  }

  performBooking(): void {
    if (!this.selectedSlot || !this.isAuthenticated() || this.bookingLoading()) {
      return;
    }
    this.bookingLoading.set(true);
    this.statistics.count('booking', 'submitted');
    const bookSlotRequest: BookSlotRequest = {
      language: this.i18n.apiLanguage()
    };
    this.userApi.bookSlot({
      bezirkSlug: this.bezirkContext.currentSlug(),
      slotId: this.selectedSlot.slotId,
      bookSlotRequest
    }).pipe(finalize(() => this.bookingLoading.set(false)))
      .subscribe({
        next: (booking) => {
          this.easeRated.set(false);
          this.bookedDetail.set(booking);
          this.statistics.count('booking', 'booked');
          this.loadSlots();
        },
        error: (error) => this.toastError(resolveApiError(error, this.i18n))
      });
  }

  protected downloadIcs(booking: BookingDetailResponse): void {
    downloadBookingIcs(booking, this.i18n);
  }

  /** Back to this list after login; with a slot id the booking dialog opens again. */
  protected loginReturnUrl(slotId?: string): string {
    const base = `/bezirke/${this.bezirkContext.currentSlug()}`;
    return slotId ? `${base}?slot=${encodeURIComponent(slotId)}` : base;
  }

  private reloadFromFirstPage(): void {
    this.slotsStale.set(true);
    this.slotsPage.update((current) => current ? { ...current, page: 0 } : current);
    this.loadSlots();
  }

  private openPendingSlot(): void {
    if (!this.pendingSlotId) {
      return;
    }
    const slot = this.slots().find((candidate) => candidate.slotId === this.pendingSlotId);
    this.pendingSlotId = null;
    if (slot) {
      const group = this.slotDays().flatMap((day) => day.groups).find((candidate) => candidate.slots.includes(slot));
      this.openSlotDetails(slot, group?.slots.length ?? 1);
    }
  }

  subscribe(): void {
    const { channel, email } = this.subscriptionForm.getRawValue();
    if (channel === NotificationChannel.Email && !email.trim()) {
      this.toastError(this.i18n.t('slots.subscribeEmailRequired'));
      return;
    }
    this.subscribeLoading.set(true);
    this.userApi.subscribeMyNotifications({
      bezirkSlug: this.bezirkContext.currentSlug(),
      notificationSubscribeRequest: {
        language: this.i18n.apiLanguage(),
        channel,
        email: channel === NotificationChannel.Email ? email.trim() : undefined
      }
    })
      .pipe(finalize(() => this.subscribeLoading.set(false)))
      .subscribe({
        next: () => {
          this.messageService.add({ severity: 'success', summary: this.i18n.t('subscribe.success') });
          this.loadNotificationStatus();
        },
        error: (error) => this.toastError(resolveApiError(error, this.i18n))
      });
  }

  unsubscribe(): void {
    this.subscribeLoading.set(true);
    this.userApi.unsubscribeMyNotifications()
      .pipe(finalize(() => this.subscribeLoading.set(false)))
      .subscribe({
        next: () => {
          this.messageService.add({ severity: 'success', summary: this.i18n.t('subscribe.stopped') });
          this.loadNotificationStatus();
        },
        error: (error) => this.toastError(resolveApiError(error, this.i18n))
      });
  }

  private loadNotificationStatus(): void {
    if (!this.sessionService.isAuthenticated()) {
      this.notificationStatus.set(null);
      return;
    }
    this.userApi.getMyNotificationStatus().subscribe({
      next: (status) => this.notificationStatus.set(status),
      error: () => this.notificationStatus.set(null)
    });
  }

  private toastError(detail: string): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail });
  }

  protected displayPublicLocation(slot: AvailableSlotResponse | null | undefined): string {
    if (slot?.category?.online) {
      return this.i18n.t('category.online');
    }
    return slot?.publicLocation ?? slot?.location ?? '-';
  }

  /** Hides "Fairteiler-Besuch: Nein" where no EinAb can include the visit. */
  protected showsVisit(einAb: AvailableSlotResponse | BookingDetailResponse): boolean {
    return this.hasVisit(einAb) || this.bezirkContext.canRecordVisit(einAb.bezirk.slug, einAb.category);
  }

  protected hasVisit(einAb: AvailableSlotResponse | BookingDetailResponse): boolean {
    return !!einAb.visitFairteiler || !!einAb.category.fairteilerVisit;
  }

  protected isOnline(category: EinAbCategory | undefined): boolean {
    return !!category?.online;
  }
}
