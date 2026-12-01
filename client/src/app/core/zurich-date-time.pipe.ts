import { Pipe, PipeTransform, inject } from '@angular/core';

import { I18nService } from './i18n.service';

/**
 * Dates always show as "13.11.2026" (no weekday, always with the year), and never with a comma before the time.
 * - `medium` (default): date and time, e.g. "13.11.2026 18:00".
 * - `short`: same as `medium`, e.g. "13.11.2026 18:00".
 * - `date`: date without time, e.g. "13.11.2026".
 * - `time`: time only, e.g. "18:00".
 * - `day`: "Heute" / "Morgen", otherwise the date, e.g. "13.11.2026" (for group headings).
 */
export type ZurichDateTimeVariant = 'short' | 'medium' | 'date' | 'time' | 'day';

@Pipe({
  name: 'zurichDateTime',
  standalone: true
})
export class ZurichDateTimePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(value: string | Date | null | undefined, variant: ZurichDateTimeVariant = 'medium'): string {
    if (!value) {
      return '';
    }

    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) {
      return '';
    }

    const locale = this.i18n.language() === 'en' ? 'en-CH' : 'de-CH';
    const timeZone = 'Europe/Zurich';
    const numericDate: Intl.DateTimeFormatOptions = { day: '2-digit', month: '2-digit', year: 'numeric', timeZone };

    const time = () => new Intl.DateTimeFormat(locale, { hour: '2-digit', minute: '2-digit', timeZone }).format(date);

    switch (variant) {
      case 'time':
        return time();
      case 'date':
        return new Intl.DateTimeFormat(locale, numericDate).format(date);
      case 'day': {
        const offset = dayOffset(date);
        if (offset === 0) {
          return capitalize(this.i18n.t('common.today'));
        }
        if (offset === 1) {
          return capitalize(this.i18n.t('common.tomorrow'));
        }
        return new Intl.DateTimeFormat(locale, numericDate).format(date);
      }
      case 'short':
      default:
        // Date and time put together by hand: Intl adds a comma between them ("13.11.2026, 18:00").
        return `${new Intl.DateTimeFormat(locale, numericDate).format(date)} ${time()}`;
    }
  }
}

/** Calendar date in Zurich as YYYY-MM-DD, for grouping and comparing days. */
export function zurichDayKey(value: string | Date): string {
  const date = value instanceof Date ? value : new Date(value);
  return new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'Europe/Zurich' }).format(date);
}

function dayOffset(date: Date): number {
  const day = Date.parse(zurichDayKey(date));
  const today = Date.parse(zurichDayKey(new Date()));
  return Math.round((day - today) / 86_400_000);
}

function capitalize(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1);
}
