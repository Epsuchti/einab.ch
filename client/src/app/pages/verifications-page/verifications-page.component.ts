import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ConfirmationService, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { catchError, finalize, map, of, switchMap } from 'rxjs';

import { MyVerificationOverviewResponse, NewcomerStage, UserService, VerificationResponse, VerificationService } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { AuthFacadeService } from '../../core/auth-facade.service';
import { SessionService } from '../../core/session.service';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { confirmAction } from '../../core/confirm-action';
import { I18nService } from '../../core/i18n.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { VerificationDateCardComponent } from './verification-date-card.component';

/**
 * "Freie Verifikationen": for users an admin released for the verification. They read the Bezirk's description and
 * book one of the dates; once booked, the page shows their date instead.
 */
@Component({
  selector: 'app-verifications-page',
  standalone: true,
  imports: [RouterLink, ButtonModule, CardModule, MarkdownViewComponent, SkeletonComponent, SkeletonRegionDirective, VerificationDateCardComponent],
  templateUrl: './verifications-page.component.html',
  styleUrl: './verifications-page.component.scss'
})
export class VerificationsPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);
  private readonly verificationApi = inject(VerificationService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly messageService = inject(MessageService);
  private readonly authFacade = inject(AuthFacadeService);
  private readonly sessionService = inject(SessionService);
  private readonly userApi = inject(UserService);
  private readonly dateTime = new ZurichDateTimePipe();

  protected readonly overview = signal<MyVerificationOverviewResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly busyId = signal<string | null>(null);
  protected readonly canBook = computed(() => {
    const overview = this.overview();
    return !!overview && overview.enabled && overview.allowed && !overview.verified;
  });

  /** Not released yet but all EinAbs done: only the admins' release is missing, so no link to the free EinAbs. */
  protected readonly einAbsComplete = signal(false);

  ngOnInit(): void {
    this.load();
  }

  protected confirmBook(verification: VerificationResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('verifications.confirmBook.title'),
      acceptLabel: this.i18n.t('verifications.book'),
      message: this.i18n.t('verifications.confirmBook.message').replace('{date}', this.formatted(verification)),
      accept: () => this.run(verification, 'book')
    });
  }

  protected confirmCancel(verification: VerificationResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('verifications.confirmCancel.title'),
      acceptLabel: this.i18n.t('verifications.cancel'),
      message: this.i18n.t('verifications.confirmCancel.message').replace('{date}', this.formatted(verification)),
      destructive: true,
      accept: () => this.run(verification, 'cancel')
    });
  }

  private run(verification: VerificationResponse, action: 'book' | 'cancel'): void {
    const params = { bezirkSlug: this.bezirkContext.currentSlug(), verificationId: verification.id, language: this.i18n.language() };
    this.busyId.set(verification.id);
    const request = action === 'book' ? this.verificationApi.bookMyVerification(params) : this.verificationApi.cancelMyVerification(params);
    request.pipe(finalize(() => this.busyId.set(null))).subscribe({
      next: (overview) => {
        this.overview.set(overview);
        this.messageService.add({ severity: 'success', summary: this.i18n.t(action === 'book' ? 'verifications.bookedToast' : 'verifications.cancelledToast') });
      },
      error: (error) => {
        this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
        this.load();
      }
    });
  }

  private load(): void {
    const bezirkSlug = this.bezirkContext.currentSlug();
    this.verificationApi.getMyVerifications({ bezirkSlug, language: this.i18n.language() })
      .pipe(
        // The EinAb progress only matters for the "not released yet" text; fetch it just then, before the page shows.
        switchMap((overview) => overview.enabled && !overview.allowed && !overview.verified && !overview.booking
          ? this.userApi.getMyProgress({ bezirkSlug }).pipe(
              map((progress) => ({ overview, einAbsComplete: progress.stage === NewcomerStage.Complete })),
              catchError(() => of({ overview, einAbsComplete: false })))
          : of({ overview, einAbsComplete: false })),
        finalize(() => this.loading.set(false))
      )
      .subscribe({
        next: ({ overview, einAbsComplete }) => {
          this.einAbsComplete.set(einAbsComplete);
          this.overview.set(overview);
          // Released or verified meanwhile: keep the navigation ("Freie Verifikationen" / "Freie EinAbs") in step,
          // but only ask the server again when the stored session disagrees with what this page just loaded.
          const bookingOpen = overview.enabled && overview.allowed && !overview.verified;
          if (bookingOpen !== this.sessionService.verificationBookingOpenIn(bezirkSlug)) {
            this.authFacade.refreshSession(true);
          }
        },
        error: (error) => this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) })
      });
  }

  private formatted(verification: VerificationResponse): string {
    return `${this.dateTime.transform(verification.startDateTime, 'date')} ${this.dateTime.transform(verification.startDateTime, 'time')}`;
  }
}
