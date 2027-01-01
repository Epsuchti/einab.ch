import { Component, ElementRef, ViewEncapsulation, computed, effect, inject, input, model, signal, untracked, viewChild } from '@angular/core';
import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy, RenderTask } from 'pdfjs-dist';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';

import { I18nService } from './i18n.service';

/** The address of a public PDF, or a file that was loaded with the sign-in. */
export type PdfSource = string | Blob;

const ZOOM_STEPS = [1, 1.5, 2, 3];
/** iOS refuses larger canvases and shows them empty. */
const MAX_CANVAS_PIXELS = 16_000_000;

interface PageView {
  page: PDFPageProxy;
  element: HTMLElement;
  visible: boolean;
  task?: RenderTask;
}

/**
 * Shows a PDF inside the page. For the store app: its web view cannot show PDFs (Android) or has no way back from one
 * (iOS). Opens while `source` is set and clears it on close. pdf.js is only loaded when the first PDF is opened.
 */
@Component({
  selector: 'app-pdf-viewer',
  standalone: true,
  imports: [ButtonModule, DialogModule],
  encapsulation: ViewEncapsulation.None,
  template: `
    <p-dialog
      [visible]="source() !== null"
      (visibleChange)="$event || source.set(null)"
      [modal]="true"
      [dismissableMask]="true"
      [draggable]="false"
      [resizable]="false"
      [header]="title()"
      styleClass="pdf-viewer"
      [style]="{ width: 'min(64rem, 98vw)' }">
      @if (source()) {
        <div class="pdf-viewer__bar">
          <button pButton type="button" severity="secondary" [text]="true" icon="pi pi-search-minus" [attr.aria-label]="i18n.t('pdfViewer.zoomOut')" [disabled]="state() !== 'ready' || zoomIndex() === 0" (click)="zoomBy(-1)"></button>
          <span aria-live="polite">{{ zoomPercent() }}</span>
          <button pButton type="button" severity="secondary" [text]="true" icon="pi pi-search-plus" [attr.aria-label]="i18n.t('pdfViewer.zoomIn')" [disabled]="state() !== 'ready' || zoomIndex() === lastZoomIndex" (click)="zoomBy(1)"></button>
        </div>
        @if (state() === 'loading') {
          <p class="pdf-viewer__message" role="status"><i class="pi pi-spin pi-spinner" aria-hidden="true"></i> {{ i18n.t('common.loading') }}</p>
        } @else if (state() === 'failed') {
          <p class="pdf-viewer__message field-error" role="alert">{{ i18n.t('pdfViewer.failed') }}</p>
        }
        <div #pages class="pdf-viewer__pages" tabindex="0" role="region" [attr.aria-label]="title()"></div>
      }
    </p-dialog>
  `,
  styles: `
    .pdf-viewer .p-dialog-content { padding: 0; }
    .pdf-viewer__bar {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 0.5rem;
      border-bottom: 1px solid var(--app-border);
      color: var(--app-text-muted);
      font-size: 0.9rem;
    }
    .pdf-viewer__message { margin: 0; padding: 1.5rem; text-align: center; }
    .pdf-viewer__pages {
      overflow: auto;
      max-height: calc(100dvh - 12rem);
      background: var(--app-surface-muted);
      -webkit-overflow-scrolling: touch;
    }
    .pdf-viewer__page { margin: 0 auto 0.5rem; background: #fff; }
    .pdf-viewer__page canvas { display: block; width: 100%; height: 100%; }
  `
})
export class PdfViewerComponent {
  protected readonly i18n = inject(I18nService);
  readonly source = model<PdfSource | null>(null);
  readonly title = input('');

  protected readonly state = signal<'loading' | 'ready' | 'failed'>('loading');
  protected readonly zoomIndex = signal(0);
  protected readonly lastZoomIndex = ZOOM_STEPS.length - 1;
  protected readonly zoomPercent = computed(() => `${ZOOM_STEPS[this.zoomIndex()] * 100} %`);
  private readonly container = viewChild<ElementRef<HTMLElement>>('pages');
  private views: PageView[] = [];
  private layoutWidth = 0;

  constructor() {
    effect((onCleanup) => {
      const source = this.source();
      const container = this.container()?.nativeElement;
      if (source && container) {
        onCleanup(untracked(() => this.show(source, container)));
      }
    });
  }

  protected zoomBy(step: number): void {
    const container = this.container()?.nativeElement;
    if (!container) {
      return;
    }
    const before = ZOOM_STEPS[this.zoomIndex()];
    this.zoomIndex.update((index) => Math.min(this.lastZoomIndex, Math.max(0, index + step)));
    const factor = ZOOM_STEPS[this.zoomIndex()] / before;
    const centerX = (container.scrollLeft + container.clientWidth / 2) * factor;
    const centerY = (container.scrollTop + container.clientHeight / 2) * factor;
    this.layout();
    container.scrollTo(centerX - container.clientWidth / 2, centerY - container.clientHeight / 2);
  }

  /** Loads the file into the container; the returned function stops everything and frees the memory. */
  private show(source: PdfSource, container: HTMLElement): () => void {
    let closed = false;
    let worker: Worker | undefined;
    let loading: PDFDocumentLoadingTask | undefined;
    this.state.set('loading');
    this.zoomIndex.set(0);

    // Only pages near the visible part are drawn, so long PDFs do not fill the phone's memory.
    const visibility = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        const view = this.views.find((candidate) => candidate.element === entry.target);
        if (view && view.visible !== entry.isIntersecting) {
          view.visible = entry.isIntersecting;
          this.draw(view);
        }
      }
    }, { root: container, rootMargin: '50% 0px' });
    // Turning the phone changes the width.
    const resize = new ResizeObserver(() => {
      if (container.clientWidth !== this.layoutWidth) {
        this.layout();
      }
    });

    const load = async (): Promise<void> => {
      const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
      const file = typeof source === 'string' ? { url: new URL(source, document.baseURI).href } : { data: await source.arrayBuffer() };
      if (closed) {
        return;
      }
      worker = new Worker(new URL('./pdf.worker', import.meta.url), { type: 'module' });
      loading = pdfjs.getDocument({ ...file, worker: pdfjs.PDFWorker.fromPort({ port: worker }), isEvalSupported: false });
      const pdf: PDFDocumentProxy = await loading.promise;
      const pages = await Promise.all(Array.from({ length: pdf.numPages }, (_, index) => pdf.getPage(index + 1)));
      if (closed) {
        return;
      }
      this.views = pages.map((page) => {
        const element = document.createElement('div');
        element.className = 'pdf-viewer__page';
        container.append(element);
        return { page, element, visible: false };
      });
      this.state.set('ready');
      this.layout();
      this.views.forEach((view) => visibility.observe(view.element));
      resize.observe(container);
    };
    load().catch(() => {
      if (!closed) {
        this.state.set('failed');
      }
    });

    return () => {
      closed = true;
      visibility.disconnect();
      resize.disconnect();
      this.views.forEach((view) => view.task?.cancel());
      this.views = [];
      container.replaceChildren();
      void Promise.resolve(loading?.destroy()).catch(() => undefined).finally(() => worker?.terminate());
    };
  }

  private layout(): void {
    const container = this.container()?.nativeElement;
    if (!container) {
      return;
    }
    this.layoutWidth = container.clientWidth;
    const width = this.layoutWidth * ZOOM_STEPS[this.zoomIndex()];
    for (const view of this.views) {
      const size = view.page.getViewport({ scale: 1 });
      view.element.style.width = `${width}px`;
      view.element.style.height = `${(width * size.height) / size.width}px`;
      this.draw(view);
    }
  }

  private draw(view: PageView): void {
    view.task?.cancel();
    view.task = undefined;
    if (!view.visible) {
      view.element.replaceChildren();
      return;
    }
    const size = view.page.getViewport({ scale: 1 });
    const wanted = (parseFloat(view.element.style.width) / size.width) * (window.devicePixelRatio || 1);
    const viewport = view.page.getViewport({ scale: Math.min(wanted, Math.sqrt(MAX_CANVAS_PIXELS / (size.width * size.height))) });
    const canvas = document.createElement('canvas');
    canvas.width = Math.floor(viewport.width);
    canvas.height = Math.floor(viewport.height);
    const canvasContext = canvas.getContext('2d');
    if (!canvasContext) {
      return;
    }
    const task = view.page.render({ canvasContext, viewport });
    view.task = task;
    // The old drawing stays until the new one is ready, so zooming does not flash.
    task.promise.then(() => {
      if (view.task === task) {
        view.element.replaceChildren(canvas);
      }
    }, () => undefined);
  }
}
