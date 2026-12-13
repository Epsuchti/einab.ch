import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';

import { MyVerificationOverviewResponse, NewcomerNextStep, NewcomerProgressResponse, NewcomerStage, UserService } from '../../api';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { I18nService } from '../../core/i18n.service';
import { ButtonModule } from 'primeng/button';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';

/** 'waiting': the EinAbs are done, an admin still has to release the person for a verification date. */
type StepState = 'done' | 'booked' | 'waiting' | 'open';

interface ProgressStep {
  label: string;
  state: StepState;
  fairteiler: boolean;
}

/** Shows a newcomer how far they are on the way to verification. Hidden when the progress cannot be loaded. */
@Component({
  selector: 'app-newcomer-progress-card',
  standalone: true,
  imports: [SkeletonComponent, SkeletonRegionDirective, CommonModule, RouterLink, ButtonModule],
  templateUrl: './newcomer-progress-card.component.html',
  styleUrl: './newcomer-progress-card.component.scss',
})
export class NewcomerProgressCardComponent implements OnInit {
  private static readonly RING_RADIUS = 52;

  readonly i18n = inject(I18nService);
  readonly NewcomerNextStep = NewcomerNextStep;
  protected readonly bezirkContext = inject(BezirkContextService);
  /** The person's verification state; when the Bezirk uses verification dates, booking one is its own step. */
  readonly verification = input<MyVerificationOverviewResponse | null>(null);
  protected readonly verificationDates = computed(() => !!this.verification()?.enabled);
  protected readonly progress = signal<NewcomerProgressResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly ringCircumference = 2 * Math.PI * NewcomerProgressCardComponent.RING_RADIUS;
  protected readonly ringRadius = NewcomerProgressCardComponent.RING_RADIUS;

  protected readonly steps = computed<ProgressStep[]>(() => {
    const progress = this.progress();
    if (!progress) {
      return [];
    }
    const steps: ProgressStep[] = [];
    for (let index = 0; index < progress.targetEinAbs; index++) {
      const state: StepState = index < progress.countedEinAbs
        ? 'done'
        : index < progress.countedEinAbs + progress.upcomingEinAbs ? 'booked' : 'open';
      steps.push({
        label: this.i18n.t('progress.einAbNumber').replace('{number}', String(index + 1)),
        state,
        fairteiler: false
      });
    }
    if (progress.fairteilerRequired) {
      steps.push({
        label: this.i18n.t('progress.fairteilerVisit'),
        state: progress.fairteilerDone ? 'done' : progress.fairteilerBooked ? 'booked' : 'open',
        fairteiler: true
      });
    }
    const verification = this.verification();
    if (verification?.enabled) {
      const booking = verification.booking;
      steps.push({
        label: this.i18n.t('progress.verificationDate'),
        state: progress.verified || booking?.attended === true
          ? 'done'
          : booking ? 'booked' : this.waitingForRelease() ? 'waiting' : 'open',
        fairteiler: false
      });
    }
    steps.push({
      label: this.i18n.t('progress.verified'),
      state: progress.verified
        ? 'done'
        : !verification?.enabled && progress.stage === NewcomerStage.Complete ? 'booked' : 'open',
      fairteiler: false
    });
    return steps;
  });

  /** All EinAbs done, the Bezirk uses verification dates, and no admin has released the person yet. */
  protected readonly waitingForRelease = computed(() => {
    const verification = this.verification();
    return !!verification?.enabled && !verification.allowed && !verification.booking
      && !this.progress()?.verified && this.progress()?.nextStep === NewcomerNextStep.WaitForVerification;
  });

  /** Share of the needed EinAbs done, 0..1, matching the "2/3" in the ring. Verified fills the ring. */
  protected readonly ratio = computed(() => {
    const progress = this.progress();
    if (!progress) {
      return 0;
    }
    if (progress.verified) {
      return 1;
    }
    return progress.targetEinAbs ? Math.min(1, progress.countedEinAbs / progress.targetEinAbs) : 0;
  });

  protected readonly ringOffset = computed(() => this.ringCircumference * (1 - this.ratio()));

  protected readonly nextStepText = computed(() => {
    const progress = this.progress();
    if (!progress) {
      return '';
    }
    switch (progress.nextStep) {
      case NewcomerNextStep.BookEinab:
        return this.i18n.t('progress.next.bookEinAb');
      case NewcomerNextStep.BookFairteilerEinab:
        return this.i18n.t('progress.next.bookFairteilerEinAb');
      case NewcomerNextStep.AttendBooked:
        return this.i18n.t('progress.next.attendBooked');
      case NewcomerNextStep.WaitForVerification: {
        const verification = this.verification();
        if (verification?.enabled) {
          if (verification.booking) {
            return this.i18n.t('progress.next.attendVerification');
          }
          return verification.allowed ? this.i18n.t('progress.next.bookVerification') : this.i18n.t('progress.next.waitForRelease');
        }
        return this.i18n.t('progress.next.waitForVerification');
      }
      default:
        return this.i18n.t('progress.next.done');
    }
  });

  private readonly userApi = inject(UserService);

  ngOnInit(): void {
    this.reload();
  }

  reload(): void {
    this.userApi.getMyProgress({ bezirkSlug: this.bezirkContext.currentSlug() }).pipe(finalize(() => this.loading.set(false))).subscribe({
      next: (progress) => this.progress.set(progress),
      error: () => this.progress.set(null)
    });
  }

  protected stepStateLabel(state: StepState): string {
    switch (state) {
      case 'done':
        return this.i18n.t('progress.state.done');
      case 'booked':
        return this.i18n.t('progress.state.booked');
      case 'waiting':
        return this.i18n.t('progress.state.waiting');
      default:
        return this.i18n.t('progress.state.open');
    }
  }
}
