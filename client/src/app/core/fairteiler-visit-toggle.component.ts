import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { I18nService } from './i18n.service';

/**
 * Switch for whether a booked person visited the Fairteiler, set after the EinAb by the EinAb-Geber:in or an admin.
 * Its tooltip shows what the EinAb planned.
 */
@Component({
  selector: 'app-fairteiler-visit-toggle',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      role="switch"
      class="fairteiler-visit"
      [class.fairteiler-visit--on]="visited()"
      [attr.aria-checked]="visited()"
      [attr.title]="title()"
      [disabled]="busy()"
      (click)="toggled.emit(!visited())"
    >
      <span class="fairteiler-visit__box" aria-hidden="true">
        @if (visited()) {
          <i class="pi pi-check"></i>
        }
      </span>
      <span>{{ i18n.t('fairteilerVisit.visited') }}</span>
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
      vertical-align: middle;
    }

    .fairteiler-visit {
      display: inline-flex;
      flex: 1 1 auto;
      align-items: center;
      justify-content: center;
      gap: 0.4rem;
      min-height: 1.9rem;
      padding: 0.2rem 0.65rem 0.2rem 0.4rem;
      border: 1px solid var(--app-border, #d7e2da);
      border-radius: 999px;
      background: #fff;
      color: var(--app-text-muted, #627167);
      font: inherit;
      font-size: 0.82rem;
      font-weight: 600;
      line-height: 1.2;
      white-space: nowrap;
      cursor: pointer;
      transition:
        background-color 150ms ease,
        border-color 150ms ease,
        color 150ms ease;
    }

    .fairteiler-visit:hover:not(:disabled),
    .fairteiler-visit:focus-visible {
      border-color: #9fb8a7;
      color: var(--app-text, #173126);
    }

    .fairteiler-visit:disabled {
      cursor: progress;
      opacity: 0.6;
    }

    .fairteiler-visit--on {
      border-color: #a9d3b6;
      background: #ecf7ef;
      color: #1f6b3a;
    }

    .fairteiler-visit__box {
      display: inline-grid;
      place-items: center;
      width: 1.05rem;
      height: 1.05rem;
      border: 1.5px solid currentColor;
      border-radius: 0.3rem;
      font-size: 0.65rem;
    }

    .fairteiler-visit--on .fairteiler-visit__box {
      border-color: #2f8a4f;
      background: #2f8a4f;
      color: #fff;
    }
  `
})
export class FairteilerVisitToggleComponent {
  protected readonly i18n = inject(I18nService);

  /** Whether the person visited the Fairteiler (recorded value, else the plan). */
  readonly visited = input.required<boolean>();
  /** Whether the EinAb planned a Fairteiler visit. */
  readonly planned = input.required<boolean>();
  readonly busy = input(false);
  readonly toggled = output<boolean>();

  protected readonly title = computed(() =>
    this.i18n.t(this.planned() ? 'fairteilerVisit.plannedYes' : 'fairteilerVisit.plannedNo')
  );
}
