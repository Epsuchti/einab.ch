import { Component, computed, inject, input, output } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { TagModule } from 'primeng/tag';

import { VerificationResponse } from '../../api';
import { I18nService } from '../../core/i18n.service';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { VerificationLocationComponent } from './verification-location.component';

/** One verification date, as a card to book (Freie Verifikationen) or as the user's own booking (Meine Buchungen). */
@Component({
  selector: 'app-verification-date-card',
  standalone: true,
  imports: [ButtonModule, TagModule, ZurichDateTimePipe, VerificationLocationComponent],
  templateUrl: './verification-date-card.component.html',
  styleUrl: './verification-date-card.component.scss'
})
export class VerificationDateCardComponent {
  readonly i18n = inject(I18nService);
  readonly verification = input.required<VerificationResponse>();
  /** 'book': a free date with a book button; 'booked': the user's own booking. */
  readonly mode = input<'book' | 'booked'>('book');
  readonly busy = input(false);
  /** Booking another date is not possible (the user already has one). */
  readonly bookingBlocked = input(false);
  readonly cancellable = input(false);
  /** Attendance recorded by an admin for the user's own booking. */
  readonly attended = input<boolean | undefined>(undefined);
  readonly book = output<VerificationResponse>();
  readonly cancel = output<VerificationResponse>();

  protected readonly when = computed(() => {
    const date = new Date(this.verification().startDateTime);
    const locale = this.i18n.language() === 'en' ? 'en-CH' : 'de-CH';
    const part = (options: Intl.DateTimeFormatOptions) =>
      new Intl.DateTimeFormat(locale, { ...options, timeZone: 'Europe/Zurich' }).format(date);
    return {
      weekday: part({ weekday: 'short' }).replace('.', ''),
      day: part({ day: 'numeric' }),
      month: part({ month: 'short' }).replace('.', '')
    };
  });
  protected readonly past = computed(() => new Date(this.verification().startDateTime).getTime() <= Date.now());
  protected readonly full = computed(() => this.verification().freePlaces <= 0 && !this.verification().bookedByMe);
  protected readonly placesLabel = computed(() => this.i18n.t('verifications.freePlaces')
    .replace('{free}', '' + this.verification().freePlaces)
    .replace('{max}', '' + this.verification().maxParticipants));
}
