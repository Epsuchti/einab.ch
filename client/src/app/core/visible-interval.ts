import { Observable } from 'rxjs';

/**
 * Emits every `periodMs` while the page is visible. Hidden tabs do not poll; when the tab becomes visible again it
 * emits right away if a period has passed since the last emission, so data is fresh without polling in the background.
 */
export function visibleInterval(periodMs: number, options: { immediate?: boolean } = {}): Observable<void> {
  return new Observable<void>((subscriber) => {
    let last = options.immediate ? 0 : Date.now();
    let timerId: ReturnType<typeof setTimeout> | undefined;
    const tick = () => {
      clearTimeout(timerId);
      if (document.visibilityState !== 'visible') {
        return;
      }
      const wait = last + periodMs - Date.now();
      if (wait > 0) {
        timerId = setTimeout(tick, wait);
        return;
      }
      last = Date.now();
      timerId = setTimeout(tick, periodMs);
      subscriber.next();
    };
    document.addEventListener('visibilitychange', tick);
    tick();
    return () => {
      clearTimeout(timerId);
      document.removeEventListener('visibilitychange', tick);
    };
  });
}
