import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { MessageService } from 'primeng/api';

import { ConnectionStatusService } from './connection-status.service';
import { I18nService } from './i18n.service';
import { isNativeApp } from './native-app';

/** Pull distance (px, after resistance) that reloads the page when the finger is lifted. */
const THRESHOLD = 72;
const MAX_PULL = 110;
/** The finger moves this far before the pull starts, so taps and sideways swipes are left alone. */
const START_SLOP = 8;

/**
 * Pull-to-refresh for the store apps: the web view has none of its own. Pulling down at the very top of any page
 * reloads it, like in a phone browser. Not shown on the website, where the browser does this itself.
 * Pulls that start in a dialog, the open menu, a map, a form field or another element that scrolls on its own are
 * ignored, and so are pulls while zoomed in. Unsaved input is lost, as with a browser reload. Offline, the page stays:
 * a reload would only show the app's "no connection" screen.
 */
@Component({
  selector: 'app-pull-to-refresh',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (enabled && (pull() > 0 || refreshing())) {
      <div
        class="ptr"
        [class.ptr--ready]="ready()"
        [class.ptr--refreshing]="refreshing()"
        [style.transform]="'translate(-50%, ' + offset() + 'px)'"
        [style.opacity]="refreshing() ? 1 : progress()"
        aria-hidden="true">
        <i class="pi" [class.pi-refresh]="!refreshing()" [class.pi-spinner]="refreshing()" [class.pi-spin]="refreshing()"
          [style.transform]="refreshing() ? null : 'rotate(' + progress() * 270 + 'deg)'" aria-hidden="true"></i>
      </div>
    }
  `,
  styles: `
    .ptr {
      position: fixed;
      top: calc(env(safe-area-inset-top, 0px) + 0.5rem);
      left: 50%;
      z-index: 1200;
      display: grid;
      place-items: center;
      width: 2.5rem;
      height: 2.5rem;
      border-radius: 50%;
      background: #fff;
      color: #1f7442;
      box-shadow: 0 4px 14px rgb(23 49 38 / 0.22);
      pointer-events: none;
    }

    .ptr--ready,
    .ptr--refreshing {
      background: #1f7442;
      color: #fff;
    }

    .ptr i {
      font-size: 1.1rem;
    }
  `
})
export class PullToRefreshComponent implements OnInit {
  protected readonly enabled = isNativeApp();
  protected readonly pull = signal(0);
  protected readonly refreshing = signal(false);
  protected readonly progress = computed(() => Math.min(1, this.pull() / THRESHOLD));
  protected readonly ready = computed(() => this.pull() >= THRESHOLD);
  protected readonly offset = computed(() => (this.refreshing() ? THRESHOLD : this.pull()) - 8);

  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private readonly connection = inject(ConnectionStatusService);
  private readonly messageService = inject(MessageService);
  private readonly i18n = inject(I18nService);
  private startX = 0;
  private startY = 0;
  /** null: no touch; false: touch seen but not (yet) a pull; true: pulling. */
  private pulling: boolean | null = null;

  ngOnInit(): void {
    if (!this.enabled) {
      return;
    }
    const doc = this.document;
    // No rubber band or glow at the top in the app: the pull indicator takes its place.
    doc.documentElement.style.overscrollBehaviorY = 'none';
    const start = (event: TouchEvent) => this.onStart(event);
    const move = (event: TouchEvent) => this.onMove(event);
    const end = () => this.onEnd();
    doc.addEventListener('touchstart', start, { passive: true });
    // Not passive, so a pull can stop the page from scrolling; it returns at once unless a pull may be starting.
    doc.addEventListener('touchmove', move, { passive: false });
    doc.addEventListener('touchend', end, { passive: true });
    doc.addEventListener('touchcancel', end, { passive: true });
    this.destroyRef.onDestroy(() => {
      doc.removeEventListener('touchstart', start);
      doc.removeEventListener('touchmove', move);
      doc.removeEventListener('touchend', end);
      doc.removeEventListener('touchcancel', end);
    });
  }

  private onStart(event: TouchEvent): void {
    this.pulling = null;
    if (this.refreshing() || event.touches.length !== 1 || !this.atTop() || this.blocked(event.target)) {
      return;
    }
    this.startX = event.touches[0].clientX;
    this.startY = event.touches[0].clientY;
    this.pulling = false;
  }

  private onMove(event: TouchEvent): void {
    if (this.pulling === null) {
      return;
    }
    if (event.touches.length !== 1) {
      this.cancel();
      return;
    }
    const touch = event.touches[0];
    const dy = touch.clientY - this.startY;
    const dx = touch.clientX - this.startX;
    if (this.pulling === false) {
      if (Math.abs(dx) > START_SLOP && Math.abs(dx) > Math.abs(dy)) {
        this.pulling = null;
        return;
      }
      if (dy < START_SLOP) {
        if (dy < -START_SLOP) {
          this.pulling = null;
        }
        return;
      }
      if (!this.atTop()) {
        this.pulling = null;
        return;
      }
      this.pulling = true;
      this.startY = touch.clientY;
    }
    const distance = touch.clientY - this.startY;
    if (distance < 0) {
      // The finger went back above where the pull started: hand the gesture back to normal scrolling.
      this.cancel();
      return;
    }
    if (event.cancelable) {
      event.preventDefault();
    }
    // Resistance: the indicator follows the finger at half speed and slows down further near the end.
    this.pull.set(Math.min(MAX_PULL, distance * 0.5 * (1 - Math.min(distance, 400) / 1200)));
  }

  private cancel(): void {
    this.pulling = null;
    this.pull.set(0);
  }

  private onEnd(): void {
    const wasPulling = this.pulling === true;
    this.pulling = null;
    if (!wasPulling) {
      return;
    }
    if (this.ready() && this.connection.state() === 'offline') {
      this.pull.set(0);
      this.messageService.add({ severity: 'warn', summary: this.i18n.t('error.OFFLINE') });
    } else if (this.ready()) {
      this.refreshing.set(true);
      this.pull.set(0);
      this.document.location.reload();
    } else {
      this.pull.set(0);
    }
  }

  private atTop(): boolean {
    const scroller = this.document.scrollingElement ?? this.document.documentElement;
    // Zoomed in with two fingers, dragging down moves the zoomed view, not the page: that is not a pull.
    const viewport = this.document.defaultView?.visualViewport;
    const zoomed = !!viewport && (viewport.scale > 1.01 || viewport.offsetTop > 0);
    return scroller.scrollTop <= 0 && !zoomed;
  }

  /** Touches in dialogs, menus, maps, form fields or anything that scrolls by itself do not start a pull. */
  private blocked(target: EventTarget | null): boolean {
    const doc = this.document;
    if (doc.querySelector('.p-dialog-mask, .p-drawer-mask, .p-overlay-mask, .mobile-menu')) {
      return true;
    }
    let element = target instanceof Element ? target : null;
    if (element?.closest('.p-dialog, .p-drawer, .p-overlay, .p-component-overlay, .p-menu-overlay, .p-select-overlay, .p-multiselect-overlay, .p-autocomplete-overlay, .p-datepicker-panel, .p-popover, .leaflet-container, .maplibregl-map, input, textarea, select, [contenteditable="true"]')) {
      return true;
    }
    const view = doc.defaultView;
    while (element && element !== doc.body && element !== doc.documentElement) {
      if (element.scrollTop > 0 && view) {
        const overflowY = view.getComputedStyle(element).overflowY;
        if (overflowY === 'auto' || overflowY === 'scroll') {
          return true;
        }
      }
      element = element.parentElement;
    }
    return false;
  }
}
