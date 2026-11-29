import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';
import { MessageService } from 'primeng/api';

import { I18nService } from './i18n.service';

/** Small icon button next to a foodsharing ID that copies it to the clipboard. */
@Component({
  selector: 'app-copy-id-button',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      class="copy-id-button"
      [class.copy-id-button--done]="copied()"
      [attr.aria-label]="i18n.t('common.copyFoodsharingId') + ': ' + value()"
      [attr.title]="i18n.t('common.copyFoodsharingId')"
      (click)="copy($event)"
    >
      <i class="pi" [class.pi-copy]="!copied()" [class.pi-check]="copied()" aria-hidden="true"></i>
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
      vertical-align: middle;
    }

    .copy-id-button {
      display: inline-grid;
      place-items: center;
      width: 1.6rem;
      height: 1.6rem;
      padding: 0;
      border: 0;
      border-radius: 0.4rem;
      background: transparent;
      color: var(--app-text-muted, #627167);
      cursor: pointer;
      transition:
        background-color 150ms ease,
        color 150ms ease;
    }

    .copy-id-button:hover,
    .copy-id-button:focus-visible {
      background: rgb(23 49 38 / 8%);
      color: var(--app-text, #173126);
    }

    .copy-id-button--done {
      color: var(--p-green-600, #16a34a);
    }

    .pi {
      font-size: 0.85rem;
    }
  `
})
export class CopyIdButtonComponent {
  readonly value = input.required<string | number | null | undefined>();

  protected readonly i18n = inject(I18nService);
  private readonly messageService = inject(MessageService);
  protected readonly copied = signal(false);
  private resetTimer: ReturnType<typeof setTimeout> | undefined;

  async copy(event: Event): Promise<void> {
    // The ID often sits inside clickable rows and cards; copying must not expand or select them.
    event.stopPropagation();
    const text = String(this.value() ?? '').trim();
    if (!text) {
      return;
    }
    try {
      await navigator.clipboard.writeText(text);
      this.messageService.add({ severity: 'success', summary: this.i18n.t('common.foodsharingIdCopied'), detail: text, life: 2500 });
      this.copied.set(true);
      clearTimeout(this.resetTimer);
      this.resetTimer = setTimeout(() => this.copied.set(false), 1500);
    } catch {
      this.messageService.add({ severity: 'warn', summary: this.i18n.t('common.copyFailed') });
    }
  }
}
