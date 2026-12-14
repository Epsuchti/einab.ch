import { AfterViewInit, Component, ElementRef, OnInit, computed, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable, finalize } from 'rxjs';
import { ButtonModule } from 'primeng/button';
import { CheckboxModule } from 'primeng/checkbox';
import { PaginatorModule, PaginatorState } from 'primeng/paginator';
import { SelectModule } from 'primeng/select';
import { TagModule } from 'primeng/tag';
import { TextareaModule } from 'primeng/textarea';
import { MessageService } from 'primeng/api';

import { SupportAssigneeChange, SupportClientPlatform, SupportCommentReporterMessage, SupportRequestComment, SupportRequestAssignee, SupportRequestCategory, SupportRequestResponse, SupportRequestStatus, SupportService } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { I18nService } from '../../core/i18n.service';
import { SupportBadgeService } from '../../core/support-badge.service';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { CopyIdButtonComponent } from '../../core/copy-id-button.component';

/** MINE: in progress and assigned to the signed-in admin. */
type StatusFilter = 'OPEN' | 'IN_PROGRESS' | 'MINE' | 'DONE' | 'ALL';

/** History entries shown before "show earlier"; reporter messages longer than this many characters start folded. */
const VISIBLE_HISTORY = 3;
const LONG_MESSAGE = 420;

/** Admin tab "Support": questions, problems and ideas sent from the help page, with the release and device the sender used. */
@Component({
  selector: 'app-admin-support-page',
  standalone: true,
  imports: [CopyIdButtonComponent, SkeletonComponent, SkeletonRegionDirective, FormsModule, ButtonModule, CheckboxModule, PaginatorModule, SelectModule, TagModule, TextareaModule, ZurichDateTimePipe],
  templateUrl: './admin-support-page.component.html',
  styleUrl: './admin-support-page.component.scss'
})
export class AdminSupportPageComponent implements OnInit, AfterViewInit {
  /** Shown as a tab inside the Admin page: no own page frame or heading. */
  readonly embedded = input(false);
  readonly i18n = inject(I18nService);
  private readonly supportApi = inject(SupportService);
  private readonly messageService = inject(MessageService);
  private readonly supportBadge = inject(SupportBadgeService);

  protected readonly pageSize = 20;
  protected readonly filters: { value: StatusFilter; label: string }[] = [
    { value: 'OPEN', label: 'adminSupport.filterOpen' },
    { value: 'MINE', label: 'adminSupport.filterMine' },
    { value: 'IN_PROGRESS', label: 'adminSupport.filterInProgress' },
    { value: 'DONE', label: 'adminSupport.filterDone' },
    { value: 'ALL', label: 'adminSupport.filterAll' }
  ];
  protected readonly filter = signal<StatusFilter>('OPEN');
  protected readonly page = signal(0);
  protected readonly requests = signal<SupportRequestResponse[]>([]);
  protected readonly totalElements = signal(0);
  protected readonly openCount = signal(0);
  protected readonly inProgressCount = signal(0);
  /** In progress and assigned to me (the badge counts these plus the open ones). */
  protected readonly mineCount = signal(0);
  protected readonly assignees = signal<SupportRequestAssignee[]>([]);
  protected readonly assigneeOptions = computed(() => [
    { label: this.i18n.t('adminSupport.unassigned'), value: null as string | null },
    ...this.assignees().map((admin) => ({ label: admin.name, value: admin.userId as string | null }))
  ]);
  protected readonly loading = signal(true);
  protected readonly updatingId = signal<string | null>(null);
  protected readonly Status = SupportRequestStatus;
  protected readonly ReporterMessage = SupportCommentReporterMessage;
  protected readonly commentMaxLength = 4000;
  /** Unsent comment per request id. */
  protected readonly drafts: Record<string, { message: string; sendToReporter: boolean }> = {};
  protected readonly commentingId = signal<string | null>(null);
  /** Requests whose whole history or whole message is shown. */
  protected readonly expandedHistory = signal<ReadonlySet<string>>(new Set());
  protected readonly expandedMessage = signal<ReadonlySet<string>>(new Set());
  protected readonly visibleHistory = VISIBLE_HISTORY;
  /** The filter row scrolls sideways on phones; the edges fade only where there is more to see. */
  private readonly filterRow = viewChild<ElementRef<HTMLElement>>('filterRow');
  protected readonly filterFadeStart = signal(false);
  protected readonly filterFadeEnd = signal(false);

  ngOnInit(): void {
    this.load();
    this.supportApi.listSupportRequestAssignees().subscribe({
      next: (admins) => this.assignees.set(admins),
      error: (error) => this.toastError(error)
    });
  }

  ngAfterViewInit(): void {
    this.updateFilterFade();
  }

  updateFilterFade(): void {
    const row = this.filterRow()?.nativeElement;
    if (!row) {
      return;
    }
    this.filterFadeStart.set(row.scrollLeft > 2);
    this.filterFadeEnd.set(row.scrollLeft + row.clientWidth < row.scrollWidth - 2);
  }

  countFor(filter: StatusFilter): number {
    switch (filter) {
      case 'OPEN':
        return this.openCount();
      case 'IN_PROGRESS':
        return this.inProgressCount();
      case 'MINE':
        return this.mineCount();
      default:
        return 0;
    }
  }

  setFilter(value: StatusFilter, button?: HTMLElement): void {
    button?.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' });
    this.filter.set(value);
    this.page.set(0);
    this.load();
  }

  onPageChange(event: PaginatorState): void {
    this.page.set(event.page ?? 0);
    this.load();
  }

  /** {@code quiet}: refresh after a change without the loading skeleton. */
  load(quiet = false): void {
    if (!quiet) {
      this.loading.set(true);
    }
    const filter = this.filter();
    const status = filter === 'ALL' ? undefined : filter === 'MINE' ? SupportRequestStatus.InProgress : (filter as SupportRequestStatus);
    this.supportApi.listSupportRequests({
      status,
      assignedToMe: filter === 'MINE',
      page: this.page(),
      size: this.pageSize
    }).pipe(finalize(() => this.loading.set(false))).subscribe({
      next: (response) => {
        this.requests.set(response.requests);
        this.totalElements.set(response.totalElements);
        this.openCount.set(response.openCount);
        this.inProgressCount.set(response.inProgressCount);
        this.mineCount.set(Math.max(0, response.myCount - response.openCount));
        this.supportBadge.set(response.myCount);
      },
      error: (error) => this.toastError(error)
    });
  }

  setStatus(request: SupportRequestResponse, status: SupportRequestStatus): void {
    this.update(request, this.supportApi.updateSupportRequestStatus({ supportRequestId: request.id, supportRequestStatusUpdateRequest: { status } }));
  }

  assign(request: SupportRequestResponse, assigneeUserId: string | null): void {
    if ((request.assigneeUserId ?? null) === assigneeUserId) {
      return;
    }
    this.update(request, this.supportApi.assignSupportRequest({ supportRequestId: request.id, supportRequestAssignRequest: { assigneeUserId } }));
  }

  draft(request: SupportRequestResponse): { message: string; sendToReporter: boolean } {
    return this.drafts[request.id] ??= { message: '', sendToReporter: false };
  }

  addComment(request: SupportRequestResponse): void {
    const draft = this.draft(request);
    const message = draft.message.trim();
    if (!message) {
      return;
    }
    this.commentingId.set(request.id);
    this.supportApi.addSupportRequestComment({
      supportRequestId: request.id,
      supportRequestCommentCreateRequest: { message, sendToReporter: draft.sendToReporter }
    }).pipe(finalize(() => this.commentingId.set(null))).subscribe({
      next: (comment) => {
        this.requests.update((list) => list.map((entry) => entry.id === request.id ? { ...entry, comments: [...(entry.comments ?? []), comment] } : entry));
        this.drafts[request.id] = { message: '', sendToReporter: false };
        this.warnIfSendFailed(request, [comment]);
      },
      error: (error) => this.toastError(error)
    });
  }

  /** Older entries fold away; the last few always show. */
  shownHistory(request: SupportRequestResponse): SupportRequestComment[] {
    const comments = request.comments ?? [];
    return this.expandedHistory().has(request.id) ? comments : comments.slice(-VISIBLE_HISTORY);
  }

  hiddenHistoryCount(request: SupportRequestResponse): number {
    return this.expandedHistory().has(request.id) ? 0 : Math.max(0, (request.comments?.length ?? 0) - VISIBLE_HISTORY);
  }

  isLongMessage(request: SupportRequestResponse): boolean {
    return request.message.length > LONG_MESSAGE || request.message.split('\n').length > 7;
  }

  toggle(set: typeof this.expandedHistory, id: string): void {
    set.update((ids) => {
      const next = new Set(ids);
      if (!next.delete(id)) {
        next.add(id);
      }
      return next;
    });
  }

  /** What a history entry did, e.g. "Übernommen von Anna". */
  entryLabel(comment: SupportRequestComment): string {
    const name = comment.assigneeName || this.i18n.t('adminSupport.unknownName');
    switch (comment.statusChange) {
      case SupportRequestStatus.Done:
        return this.i18n.t('adminSupport.historyDone');
      case SupportRequestStatus.Open:
        return this.i18n.t('adminSupport.historyReopened');
      case SupportRequestStatus.InProgress:
        return comment.assigneeName && comment.assigneeName !== comment.authorName
          ? this.i18n.t('adminSupport.historyAssigned').replace('{0}', name)
          : this.i18n.t('adminSupport.historyTaken').replace('{0}', comment.assigneeName || comment.authorName || name);
    }
    return comment.assigneeChange === SupportAssigneeChange.Unassigned
      ? this.i18n.t('adminSupport.historyUnassigned')
      : this.i18n.t('adminSupport.historyAssigned').replace('{0}', name);
  }

  entryIcon(comment: SupportRequestComment): string {
    if (comment.fromReporter) {
      return 'pi pi-reply';
    }
    if (comment.statusChange === SupportRequestStatus.Done) {
      return 'pi pi-check';
    }
    if (comment.statusChange === SupportRequestStatus.Open) {
      return 'pi pi-replay';
    }
    if (comment.statusChange || comment.assigneeChange === SupportAssigneeChange.Assigned) {
      return 'pi pi-user';
    }
    return comment.assigneeChange === SupportAssigneeChange.Unassigned ? 'pi pi-user-minus' : 'pi pi-comment';
  }

  isHistoryEvent(comment: SupportRequestComment): boolean {
    return !!comment.statusChange || !!comment.assigneeChange;
  }

  /** Tag next to an entry: comments always say whether the reporter got them; status entries only when a message went out or failed. */
  showReporterTag(comment: SupportRequestComment): boolean {
    if (comment.fromReporter) {
      return false;
    }
    return !this.isHistoryEvent(comment) || comment.reporterMessage !== SupportCommentReporterMessage.NotSent;
  }

  reporterMessageTitle(request: SupportRequestResponse, comment: SupportRequestComment): string | null {
    const name = request.userName || request.foodsharingId;
    switch (comment.reporterMessage) {
      case SupportCommentReporterMessage.Sent:
        return this.i18n.t('adminSupport.commentSentTo').replace('{0}', name);
      case SupportCommentReporterMessage.Failed:
        return this.i18n.t('adminSupport.commentSendFailedTo').replace('{0}', name);
      default:
        return null;
    }
  }

  /** "vor 3 Wochen"; the exact date is in the title. */
  age(value: string | undefined | null): string {
    if (!value) {
      return '';
    }
    const seconds = (new Date(value).getTime() - Date.now()) / 1000;
    const units: [Intl.RelativeTimeFormatUnit, number][] = [['year', 31536000], ['month', 2592000], ['week', 604800], ['day', 86400], ['hour', 3600], ['minute', 60]];
    const format = new Intl.RelativeTimeFormat(this.i18n.language() === 'en' ? 'en' : 'de', { numeric: 'auto' });
    for (const [unit, size] of units) {
      if (Math.abs(seconds) >= size) {
        return format.format(Math.round(seconds / size), unit);
      }
    }
    return format.format(0, 'minute');
  }

  reporterMessageLabel(value: SupportCommentReporterMessage): string {
    return this.i18n.t(value === SupportCommentReporterMessage.Sent ? 'adminSupport.commentSent' : value === SupportCommentReporterMessage.Failed ? 'adminSupport.commentSendFailed' : 'adminSupport.commentInternal');
  }

  reporterMessageSeverity(value: SupportCommentReporterMessage): 'success' | 'danger' | 'secondary' {
    return value === SupportCommentReporterMessage.Sent ? 'success' : value === SupportCommentReporterMessage.Failed ? 'danger' : 'secondary';
  }

  statusLabel(status: SupportRequestStatus): string {
    return this.i18n.t(status === SupportRequestStatus.Done ? 'adminSupport.done' : status === SupportRequestStatus.InProgress ? 'adminSupport.inProgress' : 'adminSupport.open');
  }

  /** Shows the change at once, then reloads the page quietly: the request may leave the filter and the counts change. */
  private update(request: SupportRequestResponse, call: Observable<SupportRequestResponse>): void {
    this.updatingId.set(request.id);
    call.pipe(finalize(() => this.updatingId.set(null))).subscribe({
      next: (updated) => {
        const known = new Set((request.comments ?? []).map((comment) => comment.id));
        this.warnIfSendFailed(updated, (updated.comments ?? []).filter((comment) => !known.has(comment.id)));
        this.requests.update((list) => list.map((entry) => entry.id === updated.id ? updated : entry));
        this.load(true);
      },
      error: (error) => this.toastError(error)
    });
  }

  categoryLabel(category: SupportRequestCategory): string {
    return this.i18n.t(category === SupportRequestCategory.Problem ? 'help.categoryProblem' : category === SupportRequestCategory.Idea ? 'help.categoryIdea' : 'help.categoryQuestion');
  }

  categoryIcon(category: SupportRequestCategory): string {
    return category === SupportRequestCategory.Problem ? 'pi pi-exclamation-circle' : category === SupportRequestCategory.Idea ? 'pi pi-lightbulb' : 'pi pi-question-circle';
  }

  /** A status or comment message that did not reach the reporter: say so, they won't see it in the history otherwise. */
  private warnIfSendFailed(request: SupportRequestResponse, added: SupportRequestComment[]): void {
    if (added.some((comment) => comment.reporterMessage === SupportCommentReporterMessage.Failed)) {
      this.messageService.add({
        severity: 'warn',
        summary: this.i18n.t('adminSupport.commentSendFailed'),
        detail: this.i18n.t('adminSupport.commentSendFailedTo').replace('{0}', request.userName || request.foodsharingId)
      });
    }
  }

  platformLabel(platform: SupportClientPlatform | undefined): string {
    switch (platform) {
      case SupportClientPlatform.AndroidApp:
        return this.i18n.t('adminSupport.platformAndroid');
      case SupportClientPlatform.IosApp:
        return this.i18n.t('adminSupport.platformIos');
      case SupportClientPlatform.Pwa:
        return this.i18n.t('adminSupport.platformPwa');
      case SupportClientPlatform.Web:
        return this.i18n.t('adminSupport.platformWeb');
      default:
        return '-';
    }
  }

  profileUrl(request: SupportRequestResponse): string {
    return `https://foodsharing.network/user/${encodeURIComponent(request.foodsharingId)}/profile`;
  }

  private toastError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
  }
}
