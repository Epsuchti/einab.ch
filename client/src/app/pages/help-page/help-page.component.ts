import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription, finalize } from 'rxjs';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';

import { CheatSheetResponse, CheatSheetService, SupportRequestCategory, SupportService, UserPermission } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { downloadBlob, openBlobInNewTab } from '../../core/blob-files';
import { CLIENT_RELEASE, clientPlatform } from '../../core/client-info';
import { I18nService } from '../../core/i18n.service';
import { ErrorNotifierService } from '../../core/error-notifier.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';
import { isNativeApp } from '../../core/native-app';
import { NavigationHistoryService } from '../../core/navigation-history.service';
import { SessionService } from '../../core/session.service';
import { VisitStatisticsService } from '../../core/visit-statistics.service';

/**
 * Help page (footer "Hilfe"): the guide for EinAb-Geber:innen (explainer video and cheat sheet, only for them) and the
 * "Feedback und Support" form. A request goes to the admins of the Bezirk as a Foodsharing message and onto their
 * support page, together with the release and platform the user had.
 */
@Component({
  selector: 'app-help-page',
  standalone: true,
  imports: [RouterLink, FormsModule, ButtonModule, DialogModule, InputTextModule, TextareaModule, MarkdownViewComponent],
  templateUrl: './help-page.component.html',
  styleUrl: './help-page.component.scss'
})
export class HelpPageComponent {
  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);
  protected readonly sessionService = inject(SessionService);
  protected readonly statistics = inject(VisitStatisticsService);
  private readonly supportApi = inject(SupportService);
  private readonly history = inject(NavigationHistoryService);

  protected readonly videoUrl = '/media/teacher-guide/einab-erklaervideo.mp4';
  protected readonly posterUrl = '/media/teacher-guide/einab-erklaervideo-poster.webp';
  protected readonly pdfUrl = '/media/teacher-guide/einab-spickzettel.pdf';
  protected readonly sheetImageUrl = '/media/teacher-guide/einab-spickzettel.webp';

  /** The guide is for EinAb-Geber:innen only. */
  protected readonly isTeacher = computed(() => this.sessionService.isAuthenticated() && this.sessionService.hasPermission(UserPermission.CanGiveEinAbs));
  /**
   * The app's web view cannot show PDFs (Android) or has no way back from one (iOS),
   * so there the cheat sheet is only shown as an image inside the page.
   */
  protected readonly showPdfLinks = !isNativeApp();
  protected readonly sheetZoomVisible = signal(false);

  private readonly cheatSheetApi = inject(CheatSheetService);
  private readonly errorNotifier = inject(ErrorNotifierService);
  /** The Bezirk's own cheat sheet; null while loading, without text and PDF the standard sheet is shown. */
  protected readonly cheatSheet = signal<CheatSheetResponse | null>(null);
  /** /help without a Bezirk in the address shows the sheet of the user's home Bezirk. */
  private readonly sheetBezirkSlug = computed(() => this.bezirkContext.selectedBezirk()?.slug ?? this.sessionService.homeBezirkSlug());
  protected readonly sheetTextExpanded = signal(false);
  /** A long text starts clipped, so the support form below stays easy to reach. */
  protected readonly sheetTextLong = computed(() => {
    const markdown = this.cheatSheet()?.markdown ?? '';
    return markdown.length > 1500 || markdown.split('\n').length > 30;
  });
  protected readonly pdfLoading = signal(false);

  protected readonly release = CLIENT_RELEASE;
  protected readonly categories = [
    { value: SupportRequestCategory.Question, label: 'help.categoryQuestion', icon: 'pi pi-question-circle' },
    { value: SupportRequestCategory.Problem, label: 'help.categoryProblem', icon: 'pi pi-exclamation-triangle' },
    { value: SupportRequestCategory.Idea, label: 'help.categoryIdea', icon: 'pi pi-lightbulb' }
  ];
  protected readonly category = signal<SupportRequestCategory>(SupportRequestCategory.Question);
  protected readonly message = signal('');
  protected readonly contactFoodsharingId = signal('');
  protected readonly contactName = signal('');
  protected readonly messagePlaceholder = computed(() => {
    switch (this.category()) {
      case SupportRequestCategory.Problem:
        return 'help.messagePlaceholderProblem';
      case SupportRequestCategory.Idea:
        return 'help.messagePlaceholderIdea';
      default:
        return 'help.messagePlaceholderQuestion';
    }
  });
  protected readonly sending = signal(false);
  protected readonly sent = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly canSend = computed(() =>
    !this.sending() && this.message().trim().length > 0
      && (this.sessionService.isAuthenticated() || this.contactFoodsharingId().trim().length > 0));

  constructor() {
    effect((onCleanup) => {
      const bezirkSlug = this.sheetBezirkSlug();
      const language = this.i18n.language();
      const teacher = this.isTeacher();
      let request: Subscription | undefined;
      untracked(() => {
        if (!teacher) {
          this.cheatSheet.set(null);
          return;
        }
        if (!bezirkSlug) {
          this.cheatSheet.set({ markdown: '' });
          return;
        }
        this.cheatSheet.set(null);
        request = this.cheatSheetApi.getCheatSheet({ bezirkSlug, language }).subscribe({
          next: (sheet) => this.cheatSheet.set(sheet),
          error: (error) => this.errorNotifier.notify(error)
        });
      });
      onCleanup(() => request?.unsubscribe());
    });
  }

  private videoCounted = false;

  /** Continuing after a pause also fires "play"; count the video once per visit to the page. */
  protected onVideoPlay(): void {
    if (!this.videoCounted) {
      this.videoCounted = true;
      this.statistics.count('help', 'video_played');
    }
  }

  protected openPdf(): void {
    const bezirkSlug = this.sheetBezirkSlug();
    if (bezirkSlug) {
      this.statistics.count('help', 'cheat_sheet_opened');
      this.pdfLoading.set(true);
      openBlobInNewTab(this.cheatSheetApi.getCheatSheetPdf({ bezirkSlug }).pipe(finalize(() => this.pdfLoading.set(false))),
        (error) => this.errorNotifier.notify(error));
    }
  }

  protected downloadPdf(fileName: string): void {
    const bezirkSlug = this.sheetBezirkSlug();
    if (bezirkSlug) {
      this.statistics.count('help', 'cheat_sheet_opened');
      this.pdfLoading.set(true);
      this.cheatSheetApi.getCheatSheetPdf({ bezirkSlug }).pipe(finalize(() => this.pdfLoading.set(false))).subscribe({
        next: (blob) => downloadBlob(blob, fileName),
        error: (error) => this.errorNotifier.notify(error)
      });
    }
  }

  send(): void {
    if (!this.canSend()) {
      return;
    }
    this.sending.set(true);
    this.error.set(null);
    const signedIn = this.sessionService.isAuthenticated();
    this.supportApi.createSupportRequest({
      supportRequestCreateRequest: {
        category: this.category(),
        message: this.message().trim(),
        bezirkSlug: this.bezirkContext.selectedBezirk()?.slug ?? null,
        contactFoodsharingId: signedIn ? null : this.contactFoodsharingId().trim(),
        contactName: signedIn ? null : this.contactName().trim() || null,
        clientVersion: this.release,
        platform: clientPlatform(),
        pageUrl: this.history.previousUrl(),
        userAgent: typeof navigator === 'undefined' ? null : navigator.userAgent.slice(0, 500)
      }
    }).pipe(finalize(() => this.sending.set(false))).subscribe({
      next: () => {
        this.sent.set(true);
        this.statistics.count('help', 'support_sent', this.category());
        this.message.set('');
      },
      error: (error) => this.error.set(resolveApiError(error, this.i18n))
    });
  }

  writeAnother(): void {
    this.sent.set(false);
    this.category.set(SupportRequestCategory.Question);
  }
}
