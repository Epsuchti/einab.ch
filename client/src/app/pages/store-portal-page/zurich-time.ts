/** Date and time helpers for Swiss local time, independent of the time zone of the browser. */

const ZONE = 'Europe/Zurich';

function zurichParts(date: Date): Record<string, number> {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23'
  }).formatToParts(date);
  const result: Record<string, number> = {};
  for (const part of parts) {
    if (part.type !== 'literal') {
      result[part.type] = Number(part.value);
    }
  }
  return result;
}

/** "2026-12-24" of the instant in Swiss time. */
export function zurichDate(value: string | Date): string {
  const p = zurichParts(new Date(value));
  return `${p['year']}-${pad(p['month'])}-${pad(p['day'])}`;
}

/** "18:30" of the instant in Swiss time. */
export function zurichTime(value: string | Date): string {
  const p = zurichParts(new Date(value));
  return `${pad(p['hour'])}:${pad(p['minute'])}`;
}

/** ISO instant of a Swiss local date ("2026-12-24") and time ("18:30"). */
export function zurichToIso(date: string, time: string): string {
  const [year, month, day] = date.split('-').map(Number);
  const [hour, minute] = time.split(':').map(Number);
  const asUtc = Date.UTC(year, month - 1, day, hour, minute);
  // Swiss time is UTC+1 or UTC+2: correct the guess by the offset at that moment (twice, for the DST switch).
  let guess = asUtc;
  for (let i = 0; i < 2; i++) {
    const p = zurichParts(new Date(guess));
    const shown = Date.UTC(p['year'], p['month'] - 1, p['day'], p['hour'], p['minute']);
    guess += asUtc - shown;
  }
  return new Date(guess).toISOString();
}

/** ISO weekday (1 = Monday) of the instant in Swiss time. */
export function zurichWeekday(value: string | Date): number {
  const [year, month, day] = zurichDate(value).split('-').map(Number);
  const weekday = new Date(Date.UTC(year, month - 1, day)).getUTCDay();
  return weekday === 0 ? 7 : weekday;
}

function pad(value: number): string {
  return String(value).padStart(2, '0');
}
