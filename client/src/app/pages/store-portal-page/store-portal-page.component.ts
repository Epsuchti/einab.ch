import { CommonModule } from '@angular/common';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { visibleInterval } from '../../core/visible-interval';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';
import { MessageService } from 'primeng/api';

import {
  StorePortalActivityItem,
  StorePortalDetail,
  StorePortalDifferenceRequestResolutionEnum,
  StorePortalEmailSubscription,
  StorePortalFoodsharingDifference,
  StorePortalOwnerNotification,
  StorePortalPickupItem,
  StorePortalService,
  StorePortalSyncStatus,
  StorePortalWeeklySlot
} from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { I18nService } from '../../core/i18n.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { zurichDate, zurichTime, zurichToIso, zurichWeekday } from './zurich-time';
import { storePortalSyncErrorText } from './store-portal-sync-error';

type PortalTab = 'calendar' | 'weekly' | 'activity' | 'chat' | 'settings';

interface PickupDay {
  day: string;
  pickups: StorePortalPickupItem[];
}

interface PickupForm {
  id: string | null;
  date: string;
  time: string;
  totalSlots: number;
  description: string;
  reason: string;
  bookedSlots: number;
  originalDate: string | null;
  foodsharingDate?: string | null;
}

interface WeeklyRow {
  weekday: number;
  startTime: string;
  totalSlots: number;
  description: string;
}

/**
 * The company portal of a store. Opened with the secret link (/firmenportal/:token) the store staff manage the
 * pickups; opened by the responsible person (/bezirke/:slug/store-portals/:portalId) they can change the same things,
 * logged under their name. Bookings are shown as numbers only, never who booked.
 */
@Component({
  selector: 'app-store-portal-page',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink, ButtonModule, CardModule, DialogModule, InputTextModule, TextareaModule, MarkdownViewComponent, ZurichDateTimePipe, SkeletonComponent, SkeletonRegionDirective],
  templateUrl: './store-portal-page.component.html',
  styleUrl: './store-portal-page.component.scss'
})
export class StorePortalPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(StorePortalService);
  private readonly messageService = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly token = signal<string | null>(null);
  protected readonly portalId = signal<string | null>(null);
  /** The store staff may change the calendar; the responsible person only reads it and chats. */
  /** Opened by the store staff through the link (otherwise by the responsible person, signed in). */
  protected readonly isStore = computed(() => this.token() !== null);
  /** Both the store staff and the responsible person can change the calendar. */
  protected readonly canEdit = computed(() => this.token() !== null || this.portalId() !== null);

  protected readonly portal = signal<StorePortalDetail | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly tab = signal<PortalTab>('calendar');
  protected readonly unread = signal(0);
  protected readonly showRemoved = signal(true);

  protected readonly pickupForm = signal<PickupForm | null>(null);
  protected readonly removeTarget = signal<StorePortalPickupItem | null>(null);
  protected readonly removeReason = signal('');
  protected readonly weeklyRows = signal<WeeklyRow[]>([]);
  protected readonly weeklyDirty = signal(false);
  /** First day the edited weekly plan applies (yyyy-mm-dd); empty: at once. */
  protected readonly weeklyFrom = signal('');
  protected readonly today = zurichDate(new Date());
  protected readonly weeklyFromLater = computed(() => this.weeklyFrom() > this.today);
  protected readonly chatBody = signal('');
  protected readonly chatName = signal(localStorage.getItem('storePortal.chatName') ?? '');

  protected readonly weekdays = [1, 2, 3, 4, 5, 6, 7];

  /** The store staff on the link do not see the weekly plan when the responsible people hid it. */
  protected readonly weeklyVisible = computed(() => !(this.isStore() && this.portal()?.weeklyPlanHidden));

  // Settings of the responsible people (owner view only).
  protected readonly notification = signal<StorePortalOwnerNotification | null>(null);
  protected readonly emailSubscriptions = signal<StorePortalEmailSubscription[]>([]);
  protected readonly settingsBusy = signal(false);
  /** Edited, not yet saved information text; null when unchanged, so a refresh never overwrites what is being typed. */
  protected readonly infoDraft = signal<string | null>(null);
  protected readonly infoText = computed(() => this.infoDraft() ?? this.portal()?.infoText ?? '');
  protected readonly infoDirty = computed(() => this.infoText().trim() !== (this.portal()?.infoText ?? ''));
  protected readonly infoPreview = signal(false);

  // Email notifications of the store staff (chat on the link).
  protected readonly staffEmail = signal('');
  protected readonly staffEmailBusy = signal(false);

  protected readonly days = computed<PickupDay[]>(() => {
    const portal = this.portal();
    if (!portal) {
      return [];
    }
    const groups = new Map<string, StorePortalPickupItem[]>();
    for (const pickup of portal.pickups) {
      // A pickup changed on Foodsharing is always shown, also when it is deleted in the portal.
      if (!this.showRemoved() && pickup.removed && !pickup.foodsharingDifference) {
        continue;
      }
      const day = zurichDate(pickup.pickupDate);
      groups.set(day, [...(groups.get(day) ?? []), pickup]);
    }
    return [...groups.entries()].map(([day, pickups]) => ({ day, pickups }));
  });

  protected readonly summary = computed(() => {
    const pickups = (this.portal()?.pickups ?? []).filter((pickup) => !pickup.removed && new Date(pickup.pickupDate) > new Date());
    const totalSlots = pickups.reduce((sum, pickup) => sum + pickup.totalSlots, 0);
    const booked = pickups.reduce((sum, pickup) => sum + Math.min(pickup.bookedSlots, pickup.totalSlots), 0);
    return { pickups: pickups.length, totalSlots, booked };
  });

  ngOnInit(): void {
    const params = this.route.snapshot.paramMap;
    this.token.set(params.get('token'));
    this.portalId.set(params.get('portalId'));
    const tab = this.route.snapshot.queryParamMap.get('tab');
    if (tab === 'chat' || tab === 'activity' || tab === 'weekly' || tab === 'calendar' || (tab === 'settings' && !this.isStore())) {
      this.tab.set(tab);
    }
    if (this.tab() === 'settings') {
      this.loadSettings();
    }
    this.load(true);
    // Keeps booking numbers, sync states and the chat current while the page is open.
    visibleInterval(60_000).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      if (!this.busy() && !this.pickupForm() && !this.removeTarget()) {
        this.load(false);
      }
    });
  }

  load(showSpinner: boolean): void {
    if (showSpinner) {
      this.loading.set(true);
    }
    const token = this.token();
    const portalId = this.portalId();
    // Messages only count as read while the chat is open, not when the calendar refreshes.
    const chatOpen = this.tab() === 'chat';
    const request = token
      ? this.api.getPublicStorePortal({ token, chatOpen })
      : this.api.getStorePortal({ portalId: portalId ?? '', chatOpen });
    request.subscribe({
      next: (portal) => this.apply(portal),
      error: (error) => {
        this.loading.set(false);
        if (!this.portal()) {
          this.loadError.set(resolveApiError(error, this.i18n));
        }
      }
    });
  }

  selectTab(tab: PortalTab): void {
    this.tab.set(tab);
    if (tab === 'settings') {
      this.loadSettings();
    }
    if (tab === 'chat' && this.unread() > 0) {
      this.unread.set(0);
      this.load(false);
    }
  }

  // ---------------------------------------------------------------- calendar

  openAdd(): void {
    const tomorrow = new Date(Date.now() + 24 * 60 * 60 * 1000);
    this.pickupForm.set({ id: null, date: zurichDate(tomorrow), time: '18:00', totalSlots: 2, description: '', reason: '', bookedSlots: 0, originalDate: null });
  }

  openEdit(pickup: StorePortalPickupItem): void {
    this.pickupForm.set({
      id: pickup.id,
      date: zurichDate(pickup.pickupDate),
      time: zurichTime(pickup.pickupDate),
      totalSlots: pickup.totalSlots,
      description: pickup.description ?? '',
      reason: '',
      bookedSlots: pickup.bookedSlots,
      originalDate: pickup.pickupDate,
      // After an earlier small time change the pickup keeps its older time on Foodsharing; the server measures from it.
      foodsharingDate: pickup.foodsharingDate ?? pickup.pickupDate
    });
  }

  updateForm(patch: Partial<PickupForm>): void {
    const form = this.pickupForm();
    if (form) {
      this.pickupForm.set({ ...form, ...patch });
    }
  }

  /** What happens to the foodsavers who booked, depending on how far the pickup moves. */
  protected readonly moveImpact = computed<'none' | 'notify' | 'signOut'>(() => {
    const form = this.pickupForm();
    if (!form?.id || !form.originalDate || form.bookedSlots === 0 || !form.date || !form.time) {
      return 'none';
    }
    const wanted = new Date(zurichToIso(form.date, form.time)).getTime();
    if (wanted === new Date(form.originalDate).getTime()) {
      return 'none';
    }
    const shift = Math.abs(wanted - new Date(form.foodsharingDate ?? form.originalDate).getTime());
    if (shift === 0) {
      // Back at the time on Foodsharing: who heard about another time gets a message.
      return 'notify';
    }
    return shift < 2 * 60 * 60 * 1000 ? 'notify' : 'signOut';
  });

  protected readonly pickupFormValid = computed(() => {
    const form = this.pickupForm();
    const slots = Number(form?.totalSlots);
    return !!form?.date && !!form.time && Number.isInteger(slots) && slots >= 1 && slots <= 50;
  });

  savePickup(): void {
    const form = this.pickupForm();
    const token = this.token();
    const portalId = this.portalId() ?? '';
    if (!form || !this.canEdit() || !this.pickupFormValid()) {
      return;
    }
    const body = {
      pickupDate: zurichToIso(form.date, form.time),
      totalSlots: Number(form.totalSlots),
      description: form.description.trim() || undefined,
      reason: form.reason.trim() || undefined
    };
    this.run(
      form.id
        ? token
          ? this.api.updateStorePortalPickup({ token, pickupId: form.id, storePortalPickupRequest: body })
          : this.api.updateStorePortalPickupAsOwner({ portalId, pickupId: form.id, storePortalPickupRequest: body })
        : token
          ? this.api.addStorePortalPickup({ token, storePortalPickupRequest: body })
          : this.api.addStorePortalPickupAsOwner({ portalId, storePortalPickupRequest: body }),
      () => {
        this.pickupForm.set(null);
        this.toast(form.id ? 'storePortal.pickupSaved' : 'storePortal.pickupAdded');
      }
    );
  }

  openRemove(pickup: StorePortalPickupItem): void {
    this.removeReason.set('');
    this.removeTarget.set(pickup);
  }

  confirmRemove(): void {
    const pickup = this.removeTarget();
    const token = this.token();
    const reason = this.removeReason().trim();
    if (!pickup || !this.canEdit() || !reason) {
      return;
    }
    const request = { reason };
    const call = token
      ? this.api.removeStorePortalPickup({ token, pickupId: pickup.id, storePortalRemovePickupRequest: request })
      : this.api.removeStorePortalPickupAsOwner({ portalId: this.portalId() ?? '', pickupId: pickup.id, storePortalRemovePickupRequest: request });
    this.run(call, () => {
      this.removeTarget.set(null);
      this.toast('storePortal.pickupRemoved');
    });
  }

  restore(pickup: StorePortalPickupItem): void {
    const token = this.token();
    if (!this.canEdit()) {
      return;
    }
    const call = token
      ? this.api.restoreStorePortalPickup({ token, pickupId: pickup.id })
      : this.api.restoreStorePortalPickupAsOwner({ portalId: this.portalId() ?? '', pickupId: pickup.id });
    this.run(call, () => this.toast('storePortal.pickupRestored'));
  }

  protected readonly Resolution = StorePortalDifferenceRequestResolutionEnum;
  protected readonly Difference = StorePortalFoodsharingDifference;

  /** Text of the red note on a pickup changed directly on Foodsharing. */
  differenceText(pickup: StorePortalPickupItem): string {
    const key = pickup.foodsharingDifference === StorePortalFoodsharingDifference.ReopenedOnFoodsharing
      ? 'storePortal.difference.reopened'
      : pickup.foodsharingDifference === StorePortalFoodsharingDifference.RemovedOnFoodsharing
        ? 'storePortal.difference.removed'
        : 'storePortal.difference.added';
    return this.i18n.t(key)
      .replace('{by}', this.differenceBy(pickup.foodsharingDifferenceBy))
      .replace('{slots}', String(pickup.totalSlots))
      .replace('{count}', String(pickup.bookedSlots));
  }

  /** Deleted on Foodsharing and not settled yet: it is shown as removed there, not as booked or synced. */
  goneOnFoodsharing(pickup: StorePortalPickupItem): boolean {
    return pickup.foodsharingDifference === StorePortalFoodsharingDifference.RemovedOnFoodsharing;
  }

  differenceBy(name: string | undefined | null): string {
    return name ? this.i18n.t('storePortal.difference.by').replace('{0}', name) : '';
  }

  /** Settles a pickup changed on Foodsharing: KEEP_PORTAL sets Foodsharing back, ACCEPT_FOODSHARING takes it over. */
  resolveDifference(pickup: StorePortalPickupItem, resolution: StorePortalDifferenceRequestResolutionEnum): void {
    const token = this.token();
    if (!this.canEdit()) {
      return;
    }
    const request = { resolution };
    const call = token
      ? this.api.resolveStorePortalPickupDifference({ token, pickupId: pickup.id, storePortalDifferenceRequest: request })
      : this.api.resolveStorePortalPickupDifferenceAsOwner({ portalId: this.portalId() ?? '', pickupId: pickup.id, storePortalDifferenceRequest: request });
    this.run(call, () => this.toast('storePortal.difference.resolved'));
  }

  /** Settles weekly pickups changed on Foodsharing: the portal's are sent again, or Foodsharing's taken over. */
  resolveWeeklyPlanDifference(resolution: StorePortalDifferenceRequestResolutionEnum): void {
    const token = this.token();
    if (!this.canEdit()) {
      return;
    }
    const request = { resolution };
    const call = token
      ? this.api.resolveStorePortalWeeklyPlanDifference({ token, storePortalDifferenceRequest: request })
      : this.api.resolveStorePortalWeeklyPlanDifferenceAsOwner({ portalId: this.portalId() ?? '', storePortalDifferenceRequest: request });
    this.run(call, () => this.toast('storePortal.difference.resolved'));
  }

  isPast(pickup: StorePortalPickupItem): boolean {
    return new Date(pickup.pickupDate) <= new Date();
  }

  syncErrorText(error: string): string {
    return storePortalSyncErrorText(error, this.i18n, this.isStore());
  }

  syncLabel(status: StorePortalSyncStatus): string {
    return this.i18n.t(`storePortal.sync.${status}`);
  }

  syncSeverity(pickup: StorePortalPickupItem): string {
    if (pickup.removed) {
      return 'muted';
    }
    switch (pickup.syncStatus) {
      case StorePortalSyncStatus.Synced:
        return 'success';
      case StorePortalSyncStatus.Failed:
        return 'danger';
      case StorePortalSyncStatus.TimeChangeNotified:
        return 'info';
      case StorePortalSyncStatus.WaitingForRelease:
        // Normal: the pickup lies beyond Foodsharing's booking window and is sent once its date opens.
        return 'muted';
      default:
        return 'warning';
    }
  }

  bookedLabel(pickup: StorePortalPickupItem): string {
    return this.i18n.t('storePortal.bookedOf').replace('{0}', String(pickup.bookedSlots)).replace('{1}', String(pickup.totalSlots));
  }

  bookedRatio(pickup: StorePortalPickupItem): number {
    return pickup.totalSlots > 0 ? Math.min(100, Math.round((pickup.bookedSlots / pickup.totalSlots) * 100)) : 0;
  }

  syncNow(): void {
    const token = this.token();
    const portalId = this.portalId();
    this.run(token ? this.api.syncStorePortal({ token }) : this.api.syncStorePortalAsOwner({ portalId: portalId ?? '' }), () => this.toast('storePortal.synced'));
  }

  // ---------------------------------------------------------------- weekly slots

  addWeeklyRow(): void {
    const rows = this.weeklyRows();
    const last = rows[rows.length - 1];
    this.weeklyRows.set([...rows, { weekday: last ? Math.min(7, last.weekday + 1) : 1, startTime: last?.startTime ?? '18:00', totalSlots: last?.totalSlots ?? 2, description: '' }]);
    this.weeklyDirty.set(true);
  }

  updateWeeklyRow(index: number, patch: Partial<WeeklyRow>): void {
    this.weeklyRows.set(this.weeklyRows().map((row, i) => (i === index ? { ...row, ...patch } : row)));
    this.weeklyDirty.set(true);
  }

  removeWeeklyRow(index: number): void {
    this.weeklyRows.set(this.weeklyRows().filter((_, i) => i !== index));
    this.weeklyDirty.set(true);
  }

  resetWeekly(): void {
    this.weeklyRows.set(this.toWeeklyRows(this.portal()?.weeklySlots ?? []));
    this.weeklyFrom.set('');
    this.weeklyDirty.set(false);
  }

  /** Loads the planned weekly plan into the editor. */
  editPlannedWeekly(): void {
    const portal = this.portal();
    if (!portal?.plannedWeeklySlotsFrom) {
      return;
    }
    this.weeklyRows.set(this.toWeeklyRows(portal.plannedWeeklySlots ?? []));
    this.weeklyFrom.set(portal.plannedWeeklySlotsFrom);
    this.weeklyDirty.set(true);
  }

  discardPlannedWeekly(): void {
    const token = this.token();
    if (!this.canEdit()) {
      return;
    }
    const call = token
      ? this.api.discardStorePortalPlannedWeeklySlots({ token })
      : this.api.discardStorePortalPlannedWeeklySlotsAsOwner({ portalId: this.portalId() ?? '' });
    this.run(call, () => {
      this.resetWeekly();
      this.toast('storePortal.weeklyPlanDiscarded');
    });
  }

  saveWeekly(): void {
    const token = this.token();
    if (!this.canEdit()) {
      return;
    }
    const slots: StorePortalWeeklySlot[] = this.weeklyRows().map((row) => ({
      weekday: Number(row.weekday),
      startTime: row.startTime,
      totalSlots: Number(row.totalSlots),
      description: row.description.trim() || undefined
    }));
    const planned = this.weeklyFromLater();
    const request = { slots, validFrom: planned ? this.weeklyFrom() : undefined };
    const call = token
      ? this.api.saveStorePortalWeeklySlots({ token, storePortalWeeklySlotsRequest: request })
      : this.api.saveStorePortalWeeklySlotsAsOwner({ portalId: this.portalId() ?? '', storePortalWeeklySlotsRequest: request });
    this.run(call, () => {
      this.weeklyDirty.set(false);
      this.weeklyFrom.set('');
      this.weeklyRows.set(this.toWeeklyRows(this.portal()?.weeklySlots ?? []));
      this.toast(planned ? 'storePortal.weeklyPlanned' : 'storePortal.weeklySaved');
    });
  }

  weekdayLabel(weekday: number): string {
    return this.i18n.t(`storePortal.weekday.${weekday}`);
  }

  weekdayOf(value: string): string {
    return this.i18n.t(`storePortal.weekdayShort.${zurichWeekday(value)}`);
  }

  // ---------------------------------------------------------------- activity and chat

  activityText(activity: StorePortalActivityItem): string {
    const count = activity.affectedCount ?? 0;
    return this.i18n.t(`storePortal.activity.${activity.action}`)
      .replace('{count}', String(count))
      .replace('{slots}', String(activity.totalSlots ?? ''));
  }

  actorLabel(activity: StorePortalActivityItem): string {
    if (activity.actorName) {
      return activity.actorName;
    }
    return this.i18n.t(`storePortal.actor.${activity.actor}`);
  }

  activityIcon(activity: StorePortalActivityItem): string {
    switch (activity.action) {
      case 'PICKUP_REMOVED':
        return 'pi-calendar-minus';
      case 'PICKUP_ADDED':
      case 'PICKUP_RESTORED':
        return 'pi-calendar-plus';
      case 'PICKUP_CHANGED':
        return 'pi-pencil';
      case 'WEEKLY_SLOTS_CHANGED':
      case 'WEEKLY_PLAN_APPLIED':
        return 'pi-sync';
      case 'WEEKLY_SLOTS_PLANNED':
        return 'pi-calendar-clock';
      case 'WEEKLY_PLAN_DISCARDED':
        return 'pi-times-circle';
      case 'FOODSAVERS_SIGNED_OUT':
        return 'pi-user-minus';
      case 'FOODSAVERS_NOTIFIED':
        return 'pi-send';
      case 'SYNC_FAILED':
        return 'pi-exclamation-triangle';
      case 'LINK_REVOKED':
        return 'pi-lock';
      case 'WEEKLY_PLAN_HIDDEN':
        return 'pi-eye-slash';
      case 'INFO_TEXT_CHANGED':
        return 'pi-pencil';
      case 'WEEKLY_PLAN_SHOWN':
        return 'pi-eye';
      case 'FOODSHARING_PICKUP_REOPENED':
      case 'FOODSHARING_PICKUP_ADDED':
      case 'FOODSHARING_PICKUP_REMOVED':
      case 'FOODSHARING_WEEKLY_PLAN_CHANGED':
      case 'FOODSHARING_REGULAR_PICKUPS_OFF':
        return 'pi-exclamation-triangle';
      case 'FOODSHARING_REGULAR_PICKUPS_ON':
        return 'pi-sync';
      case 'FOODSHARING_DIFFERENCE_RESOLVED':
        return 'pi-check-circle';
      default:
        return 'pi-info-circle';
    }
  }

  sendMessage(): void {
    const body = this.chatBody().trim();
    if (!body) {
      return;
    }
    const token = this.token();
    const portalId = this.portalId();
    const name = this.chatName().trim();
    if (token) {
      localStorage.setItem('storePortal.chatName', name);
    }
    this.run(
      token
        ? this.api.sendStorePortalStoreMessage({ token, storePortalMessageRequest: { body, authorName: name || undefined } })
        : this.api.sendStorePortalOwnerMessage({ portalId: portalId ?? '', storePortalMessageRequest: { body } }),
      () => this.chatBody.set('')
    );
  }

  isOwnMessage(author: string): boolean {
    return this.isStore() ? author === 'STORE' : author === 'OWNER';
  }

  messageAuthor(author: string, authorName?: string | null): string {
    if (authorName) {
      return authorName;
    }
    return this.i18n.t(`storePortal.actor.${author}`);
  }

  // ---------------------------------------------------------------- settings (responsible people)

  loadSettings(): void {
    const portalId = this.portalId();
    if (!portalId || this.isStore()) {
      return;
    }
    this.api.getMyStorePortalNotification({ portalId }).subscribe({
      next: (notification) => this.notification.set(notification),
      error: (error) => this.showError(error)
    });
    this.api.getStorePortalEmailSubscriptions({ portalId }).subscribe({
      next: (subscriptions) => this.emailSubscriptions.set(subscriptions),
      error: (error) => this.showError(error)
    });
  }

  setWeeklyPlanHidden(hidden: boolean): void {
    const portalId = this.portalId();
    if (!portalId) {
      return;
    }
    this.busy.set(true);
    this.api.saveStorePortalSettings({ portalId, storePortalSettingsRequest: { weeklyPlanHiddenForStore: hidden } }).subscribe({
      next: (portal) => {
        this.busy.set(false);
        this.apply(portal);
        this.toast(hidden ? 'storePortal.settings.weeklyHidden' : 'storePortal.settings.weeklyShown');
      },
      error: (error) => {
        this.busy.set(false);
        // Puts the checkbox back to the saved state.
        const portal = this.portal();
        if (portal) {
          this.portal.set({ ...portal });
        }
        this.showError(error);
      }
    });
  }

  saveInfoText(): void {
    const portalId = this.portalId();
    if (!portalId || !this.infoDirty()) {
      return;
    }
    const infoText = this.infoText().trim();
    this.run(this.api.saveStorePortalInfoText({ portalId, storePortalInfoTextRequest: { infoText } }), () => {
      this.infoDraft.set(null);
      this.toast('storePortal.settings.saved');
    });
  }

  saveNotification(patch: { enabled?: boolean; telegramChatId?: string }): void {
    const portalId = this.portalId();
    const current = this.notification();
    if (!portalId || !current) {
      return;
    }
    const enabled = patch.enabled ?? current.enabled;
    const telegramChatId = patch.telegramChatId !== undefined ? patch.telegramChatId : current.telegramChatId ?? '';
    this.settingsBusy.set(true);
    this.api.saveMyStorePortalNotification({
      portalId,
      storePortalOwnerNotificationRequest: { enabled, telegramChatId: telegramChatId || undefined }
    }).subscribe({
      next: (notification) => {
        this.settingsBusy.set(false);
        this.notification.set(notification);
        this.toast('storePortal.settings.saved');
      },
      error: (error) => {
        this.settingsBusy.set(false);
        // Puts the controls back to the saved state.
        this.notification.set({ ...current });
        this.showError(error);
      }
    });
  }

  removeEmailSubscription(subscription: StorePortalEmailSubscription): void {
    const portalId = this.portalId();
    if (!portalId) {
      return;
    }
    this.settingsBusy.set(true);
    this.api.deleteStorePortalEmailSubscription({ portalId, subscriptionId: subscription.id }).subscribe({
      next: () => {
        this.settingsBusy.set(false);
        this.emailSubscriptions.set(this.emailSubscriptions().filter((item) => item.id !== subscription.id));
        this.toast('storePortal.settings.emailRemoved');
      },
      error: (error) => {
        this.settingsBusy.set(false);
        this.showError(error);
      }
    });
  }

  // ---------------------------------------------------------------- email notifications (store staff)

  subscribeStaffEmail(): void {
    this.staffEmailRequest(true);
  }

  unsubscribeStaffEmail(): void {
    this.staffEmailRequest(false);
  }

  private staffEmailRequest(subscribe: boolean): void {
    const token = this.token();
    const email = this.staffEmail().trim();
    if (!token || !email) {
      return;
    }
    const request = { email, language: this.i18n.language() };
    this.staffEmailBusy.set(true);
    const call = subscribe
      ? this.api.subscribeStorePortalEmail({ token, storePortalEmailSubscriptionRequest: request })
      : this.api.unsubscribeStorePortalEmail({ token, storePortalEmailSubscriptionRequest: request });
    call.subscribe({
      next: () => {
        this.staffEmailBusy.set(false);
        this.staffEmail.set('');
        this.messageService.add({
          severity: 'success',
          summary: this.i18n.t(subscribe ? 'storePortal.email.subscribed' : 'storePortal.email.unsubscribed'),
          detail: subscribe ? this.i18n.t('storePortal.email.subscribedDetail') : undefined
        });
      },
      error: (error) => {
        this.staffEmailBusy.set(false);
        this.showError(error);
      }
    });
  }

  // ---------------------------------------------------------------- helpers

  private showError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
  }

  private run(request: Observable<StorePortalDetail>, done: () => void): void {
    this.busy.set(true);
    request.subscribe({
      next: (portal) => {
        this.busy.set(false);
        this.apply(portal);
        done();
      },
      error: (error) => {
        this.busy.set(false);
        this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
      }
    });
  }

  private apply(portal: StorePortalDetail): void {
    this.portal.set(portal);
    // A hidden weekly plan is not shown on the link, also not through ?tab=weekly.
    if (this.tab() === 'weekly' && this.isStore() && portal.weeklyPlanHidden) {
      this.tab.set('calendar');
    }
    this.loading.set(false);
    this.loadError.set(null);
    // The server counts every message since the chat was last open, so its number replaces ours.
    this.unread.set(this.tab() === 'chat' ? 0 : portal.unreadMessages);
    if (!this.weeklyDirty()) {
      this.weeklyRows.set(this.toWeeklyRows(portal.weeklySlots));
    }
  }

  private toWeeklyRows(slots: StorePortalWeeklySlot[]): WeeklyRow[] {
    return slots.map((slot) => ({ weekday: slot.weekday, startTime: slot.startTime, totalSlots: slot.totalSlots, description: slot.description ?? '' }));
  }

  private toast(key: string): void {
    this.messageService.add({ severity: 'success', summary: this.i18n.t(key) });
  }
}
