import { Component, effect, inject, signal, untracked } from '@angular/core';
import { ConfirmationService, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { Subscription, finalize } from 'rxjs';

import { AdminCheatSheetResponse, CheatSheetPdfInfo, CheatSheetService } from '../../api';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { openBlobInNewTab } from '../../core/blob-files';
import { confirmAction } from '../../core/confirm-action';
import { ErrorNotifierService } from '../../core/error-notifier.service';
import { I18nService } from '../../core/i18n.service';
import { isNativeApp } from '../../core/native-app';
import { PdfSource, PdfViewerComponent } from '../../core/pdf-viewer.component';
import { LanguageTexts, MarkdownTextsEditorComponent } from './markdown-texts-editor.component';

const MAX_PDF_BYTES = 10 * 1024 * 1024;

/** Bezirk setting: the cheat sheet EinAb-Geber:innen see on the help page, as Markdown text and/or PDF. */
@Component({
  selector: 'app-admin-cheat-sheet',
  standalone: true,
  imports: [ButtonModule, CardModule, MarkdownTextsEditorComponent, PdfViewerComponent],
  templateUrl: './admin-cheat-sheet.component.html',
  styleUrl: './admin-cheat-sheet.component.scss'
})
export class AdminCheatSheetComponent {
  readonly i18n = inject(I18nService);
  private readonly cheatSheetApi = inject(CheatSheetService);
  private readonly bezirkContext = inject(BezirkContextService);
  private readonly messageService = inject(MessageService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly errorNotifier = inject(ErrorNotifierService);

  /** The editor only shows once the saved texts are there, so saving never overwrites them with empty ones. */
  protected readonly state = signal<'loading' | 'ready' | 'failed'>('loading');
  protected readonly texts = signal<LanguageTexts>({ de: '', gws: '', en: '' });
  protected readonly pdf = signal<CheatSheetPdfInfo | null>(null);
  protected readonly saving = signal(false);
  protected readonly pdfBusy = signal(false);
  protected readonly viewerPdf = signal<PdfSource | null>(null);
  private request?: Subscription;

  constructor() {
    effect((onCleanup) => {
      this.bezirkContext.selectedBezirk()?.slug;
      untracked(() => this.load());
      onCleanup(() => this.request?.unsubscribe());
    });
  }

  protected load(): void {
    this.state.set('loading');
    this.request = this.cheatSheetApi.getAdminCheatSheet({ bezirkSlug: this.bezirkContext.currentSlug() }).subscribe({
      next: (sheet) => {
        this.texts.set({ de: sheet.markdown, gws: sheet.markdownGws, en: sheet.markdownEn });
        this.pdf.set(sheet.pdf ?? null);
        this.state.set('ready');
      },
      error: () => this.state.set('failed')
    });
  }

  protected save(): void {
    const texts = this.texts();
    this.saving.set(true);
    this.cheatSheetApi.updateAdminCheatSheet({
      bezirkSlug: this.bezirkContext.currentSlug(),
      updateCheatSheetRequest: { markdown: texts.de, markdownGws: texts.gws, markdownEn: texts.en }
    }).pipe(finalize(() => this.saving.set(false))).subscribe({
      next: () => this.toastSaved(),
      error: (error) => this.showError(error)
    });
  }

  protected async pickPdf(input: HTMLInputElement): Promise<void> {
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    if (file.size > MAX_PDF_BYTES || !(file.type === 'application/pdf' || file.name.toLowerCase().endsWith('.pdf'))) {
      this.messageService.add({ severity: 'error', summary: this.i18n.t('error.CHEAT_SHEET_PDF_INVALID') });
      return;
    }
    const bezirkSlug = this.bezirkContext.currentSlug();
    this.pdfBusy.set(true);
    try {
      const data = await readBase64(file);
      this.cheatSheetApi.uploadAdminCheatSheetPdf({ bezirkSlug, cheatSheetPdfUploadRequest: { fileName: file.name.slice(-255), data } })
        .pipe(finalize(() => this.pdfBusy.set(false)))
        .subscribe({ next: (sheet) => this.pdfChanged(sheet), error: (error) => this.showError(error) });
    } catch {
      this.pdfBusy.set(false);
      this.messageService.add({ severity: 'error', summary: this.i18n.t('error.CHEAT_SHEET_PDF_INVALID') });
    }
  }

  protected openPdf(): void {
    const file = this.cheatSheetApi.getCheatSheetPdf({ bezirkSlug: this.bezirkContext.currentSlug() });
    const onError = (error: unknown) => this.showError(error);
    if (isNativeApp()) {
      file.subscribe({ next: (blob) => this.viewerPdf.set(blob), error: onError });
    } else {
      openBlobInNewTab(file, onError);
    }
  }

  protected confirmRemovePdf(fileName: string): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('admin.cheatSheet.removeTitle'),
      acceptLabel: this.i18n.t('admin.cheatSheet.remove'),
      message: this.i18n.t('admin.cheatSheet.removeMessage').replace('{name}', () => fileName),
      destructive: true,
      accept: () => {
        this.pdfBusy.set(true);
        this.cheatSheetApi.deleteAdminCheatSheetPdf({ bezirkSlug: this.bezirkContext.currentSlug() })
          .pipe(finalize(() => this.pdfBusy.set(false)))
          .subscribe({ next: (sheet) => this.pdfChanged(sheet), error: (error) => this.showError(error) });
      }
    });
  }

  protected pdfSize(bytes: number): string {
    return bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  }

  /** Only the PDF: texts the admin is still writing stay in the editor. */
  private pdfChanged(sheet: AdminCheatSheetResponse): void {
    this.pdf.set(sheet.pdf ?? null);
    this.toastSaved();
  }

  private toastSaved(): void {
    this.messageService.add({ severity: 'success', summary: this.i18n.t('common.saved') });
  }

  private showError(error: unknown): void {
    this.errorNotifier.notify(error);
  }
}

function readBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve((reader.result as string).split(',', 2)[1] ?? '');
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
}
