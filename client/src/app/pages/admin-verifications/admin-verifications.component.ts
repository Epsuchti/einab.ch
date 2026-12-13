import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ConfirmationService, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { DatePickerModule } from 'primeng/datepicker';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { TagModule } from 'primeng/tag';
import { TextareaModule } from 'primeng/textarea';
import { finalize } from 'rxjs';

import { AdminVerificationParticipant, AdminVerificationResponse, VerificationImageUploadRequestContentTypeEnum, VerificationService } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { confirmAction } from '../../core/confirm-action';
import { CopyIdButtonComponent } from '../../core/copy-id-button.component';
import { I18nService } from '../../core/i18n.service';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { VerificationImagesService } from '../verifications-page/verification-images.service';
import { VerificationLocationComponent } from '../verifications-page/verification-location.component';
import { shrinkImage } from './shrink-image';

/**
 * Admin tab "Verifikationen": post verification dates with a maximum number of participants, see who booked, and
 * record after the date who attended (attending verifies the person).
 */
@Component({
  selector: 'app-admin-verifications',
  standalone: true,
  imports: [NgTemplateOutlet, FormsModule, ButtonModule, DatePickerModule, DialogModule, InputNumberModule, InputTextModule, TagModule,
    TextareaModule, CopyIdButtonComponent, VerificationLocationComponent, SkeletonComponent, SkeletonRegionDirective, ZurichDateTimePipe],
  templateUrl: './admin-verifications.component.html',
  styleUrl: './admin-verifications.component.scss'
})
export class AdminVerificationsComponent implements OnInit {
  readonly i18n = inject(I18nService);
  private readonly verificationApi = inject(VerificationService);
  private readonly bezirkContext = inject(BezirkContextService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly messageService = inject(MessageService);
  private readonly images = inject(VerificationImagesService);
  private readonly dateTime = new ZurichDateTimePipe();

  protected readonly verifications = signal<AdminVerificationResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly upcoming = computed(() => this.verifications().filter((verification) => !verification.past));
  protected readonly past = computed(() => this.verifications().filter((verification) => verification.past));
  protected readonly busyBookingId = signal<string | null>(null);

  // Create / edit dialog
  protected readonly dialogVisible = signal(false);
  protected readonly editing = signal<AdminVerificationResponse | null>(null);
  protected readonly formDate = signal<Date | null>(null);
  protected readonly formTime = signal('18:00');
  protected readonly formLocation = signal('');
  protected readonly formLocationUrl = signal('');
  protected readonly formLocationDescription = signal('');
  protected readonly formImageId = signal<string | null>(null);
  protected readonly imageUploading = signal(false);
  /** A new date starts with the location of the latest date; the dialog says so. */
  protected readonly prefilled = signal(false);
  protected readonly formImageUrl = computed(() => {
    const id = this.formImageId();
    return id ? this.images.url(id)() : null;
  });
  /** A link the admin typed without https:// gets it added; anything else that is no web link is refused. */
  protected readonly normalizedUrl = computed(() => {
    const value = this.formLocationUrl().trim();
    if (!value) {
      return '';
    }
    const withScheme = /^[a-z][a-z0-9+.-]*:/i.test(value) ? value : `https://${value}`;
    try {
      const url = new URL(withScheme);
      return (url.protocol === 'https:' || url.protocol === 'http:') && url.hostname.includes('.') ? withScheme : null;
    } catch {
      return null;
    }
  });
  protected readonly formMax = signal<number | null>(10);
  protected readonly formSubmitted = signal(false);
  protected readonly saving = signal(false);
  protected readonly minDate = new Date();
  protected readonly formStart = computed(() => {
    const date = this.formDate();
    const time = this.formTime();
    if (!date || !/^\d{2}:\d{2}$/.test(time)) {
      return null;
    }
    const [hours, minutes] = time.split(':').map(Number);
    const start = new Date(date);
    start.setHours(hours, minutes, 0, 0);
    return start;
  });

  ngOnInit(): void {
    this.load();
  }

  protected openCreate(): void {
    this.editing.set(null);
    this.formDate.set(null);
    this.formTime.set('18:00');
    const latest = [...this.verifications()].sort((a, b) => b.startDateTime.localeCompare(a.startDateTime))[0];
    this.formLocation.set(latest?.location ?? '');
    this.formLocationUrl.set(latest?.locationUrl ?? '');
    this.formLocationDescription.set(latest?.locationDescription ?? '');
    this.formImageId.set(latest?.locationImageId ?? null);
    this.prefilled.set(!!latest && !!(latest.location || latest.locationUrl || latest.locationDescription || latest.locationImageId));
    this.formMax.set(latest?.maxParticipants ?? 10);
    this.formSubmitted.set(false);
    this.dialogVisible.set(true);
  }

  protected openEdit(verification: AdminVerificationResponse): void {
    const start = new Date(verification.startDateTime);
    this.editing.set(verification);
    this.formDate.set(start);
    this.formTime.set(`${String(start.getHours()).padStart(2, '0')}:${String(start.getMinutes()).padStart(2, '0')}`);
    this.formLocation.set(verification.location ?? '');
    this.formLocationUrl.set(verification.locationUrl ?? '');
    this.formLocationDescription.set(verification.locationDescription ?? '');
    this.formImageId.set(verification.locationImageId ?? null);
    this.prefilled.set(false);
    this.formMax.set(verification.maxParticipants);
    this.formSubmitted.set(false);
    this.dialogVisible.set(true);
  }

  protected save(): void {
    this.formSubmitted.set(true);
    const start = this.formStart();
    const max = this.formMax();
    const locationUrl = this.normalizedUrl();
    if (!start || !max || max < 1 || locationUrl === null || this.imageUploading()) {
      return;
    }
    const request = {
      startDateTime: start.toISOString(),
      location: this.formLocation().trim() || null,
      locationUrl: locationUrl || null,
      locationDescription: this.formLocationDescription().trim() || null,
      locationImageId: this.formImageId(),
      maxParticipants: max
    };
    const bezirkSlug = this.bezirkContext.currentSlug();
    const editing = this.editing();
    this.saving.set(true);
    const call = editing
      ? this.verificationApi.updateAdminVerification({ bezirkSlug, verificationId: editing.id, verificationRequest: request })
      : this.verificationApi.createAdminVerification({ bezirkSlug, verificationRequest: request });
    call.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: (saved) => {
        this.replace(saved);
        this.dialogVisible.set(false);
        this.messageService.add({ severity: 'success', summary: this.i18n.t('common.saved') });
      },
      error: (error) => this.toastError(error)
    });
  }

  protected async pickImage(input: HTMLInputElement): Promise<void> {
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    if (!file.type.startsWith('image/')) {
      this.messageService.add({ severity: 'error', summary: this.i18n.t('error.VERIFICATION_IMAGE_INVALID') });
      return;
    }
    this.imageUploading.set(true);
    try {
      const shrunk = await shrinkImage(file);
      this.verificationApi.uploadAdminVerificationImage({
        bezirkSlug: this.bezirkContext.currentSlug(),
        verificationImageUploadRequest: { contentType: VerificationImageUploadRequestContentTypeEnum.ImageJpeg, data: shrunk.base64 }
      }).pipe(finalize(() => this.imageUploading.set(false))).subscribe({
        next: (image) => {
          this.images.remember(image.id, shrunk.blob);
          this.formImageId.set(image.id);
        },
        error: (error) => this.toastError(error)
      });
    } catch {
      this.imageUploading.set(false);
      this.messageService.add({ severity: 'error', summary: this.i18n.t('error.VERIFICATION_IMAGE_INVALID') });
    }
  }

  protected confirmDelete(verification: AdminVerificationResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminVerifications.deleteTitle'),
      acceptLabel: this.i18n.t('common.delete'),
      message: this.i18n.t('adminVerifications.deleteMessage').replace('{date}', this.formatted(verification.startDateTime)),
      destructive: true,
      accept: () => this.verificationApi.deleteAdminVerification({ bezirkSlug: this.bezirkContext.currentSlug(), verificationId: verification.id })
        .subscribe({
          next: () => this.verifications.update((list) => list.filter((item) => item.id !== verification.id)),
          error: (error) => this.toastError(error)
        })
    });
  }

  protected confirmRemove(verification: AdminVerificationResponse, participant: AdminVerificationParticipant): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminVerifications.removeTitle'),
      acceptLabel: this.i18n.t('adminVerifications.remove'),
      message: this.i18n.t('adminVerifications.removeMessage').replace('{name}', participant.name).replace('{date}', this.formatted(verification.startDateTime)),
      destructive: true,
      accept: () => this.verificationApi.removeAdminVerificationBooking({ verificationBookingId: participant.bookingId })
        .subscribe({ next: (saved) => this.replace(saved), error: (error) => this.toastError(error) })
    });
  }

  protected setAttendance(participant: AdminVerificationParticipant, attended: boolean | null): void {
    if (participant.attended === attended || (attended === null && participant.attended == null)) {
      return;
    }
    this.busyBookingId.set(participant.bookingId);
    this.verificationApi.setAdminVerificationAttendance({ verificationBookingId: participant.bookingId, verificationAttendanceRequest: { attended } })
      .pipe(finalize(() => this.busyBookingId.set(null)))
      .subscribe({
        next: (saved) => {
          this.replace(saved);
          if (attended) {
            this.messageService.add({ severity: 'success', summary: this.i18n.t('adminVerifications.verifiedToast').replace('{name}', participant.name) });
          }
        },
        error: (error) => this.toastError(error)
      });
  }

  protected placesLabel(verification: AdminVerificationResponse): string {
    return this.i18n.t('adminVerifications.places')
      .replace('{booked}', '' + verification.participants.length)
      .replace('{max}', '' + verification.maxParticipants);
  }

  protected profileUrl(foodsharingId: string): string {
    return `https://foodsharing.network/profile/${foodsharingId}`;
  }

  private load(): void {
    this.verificationApi.getAdminVerifications({ bezirkSlug: this.bezirkContext.currentSlug() })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({ next: (response) => this.verifications.set(response.verifications), error: (error) => this.toastError(error) });
  }

  /** Puts a saved date in place (or adds it), keeping upcoming dates soonest first and past dates latest first. */
  private replace(saved: AdminVerificationResponse): void {
    this.verifications.update((list) => {
      const others = list.filter((item) => item.id !== saved.id);
      const all = [...others, saved];
      const upcoming = all.filter((item) => !item.past).sort((a, b) => a.startDateTime.localeCompare(b.startDateTime));
      const past = all.filter((item) => item.past).sort((a, b) => b.startDateTime.localeCompare(a.startDateTime));
      return [...upcoming, ...past];
    });
  }

  private formatted(value: string): string {
    return `${this.dateTime.transform(value, 'date')} ${this.dateTime.transform(value, 'time')}`;
  }

  private toastError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n), life: 10000 });
  }
}
