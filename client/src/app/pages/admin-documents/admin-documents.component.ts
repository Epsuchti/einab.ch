import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { ConfirmationService, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';
import { Observable, finalize } from 'rxjs';

import { AdminDocumentResponse, DocumentService } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { confirmAction } from '../../core/confirm-action';
import { I18nService } from '../../core/i18n.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';

/**
 * Admin tab "Dokumente": internal documents (title and Markdown) that all admins read, create, change and delete.
 * The open document is in the address (?doc=…), so admins can send each other a link to it.
 */
@Component({
  selector: 'app-admin-documents',
  standalone: true,
  imports: [FormsModule, ButtonModule, InputTextModule, TextareaModule, MarkdownViewComponent, SkeletonComponent,
    SkeletonRegionDirective, ZurichDateTimePipe],
  templateUrl: './admin-documents.component.html',
  styleUrl: './admin-documents.component.scss'
})
export class AdminDocumentsComponent implements OnInit {
  readonly i18n = inject(I18nService);
  private readonly documentApi = inject(DocumentService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly messageService = inject(MessageService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly maxTitleLength = 200;
  protected readonly maxContentLength = 32600;
  protected readonly documents = signal<AdminDocumentResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly search = signal('');
  protected readonly selectedId = signal<string | null>(null);
  protected readonly selected = computed(() => this.documents().find((document) => document.id === this.selectedId()) ?? null);
  protected readonly filtered = computed(() => {
    const query = this.search().trim().toLowerCase();
    return query
      ? this.documents().filter((document) => document.title.toLowerCase().includes(query) || document.content.toLowerCase().includes(query))
      : this.documents();
  });

  /** 'view' shows the open document; 'edit' changes it; 'create' writes a new one. */
  protected readonly mode = signal<'view' | 'edit' | 'create'>('view');
  protected readonly draftTitle = signal('');
  protected readonly draftContent = signal('');
  protected readonly preview = signal(false);
  protected readonly submitted = signal(false);
  protected readonly saving = signal(false);
  protected readonly editing = computed(() => this.mode() !== 'view');
  protected readonly dirty = computed(() => {
    if (this.mode() === 'create') {
      return !!this.draftTitle().trim() || !!this.draftContent().trim();
    }
    const document = this.selected();
    return this.mode() === 'edit' && !!document
      && (this.draftTitle() !== document.title || this.draftContent() !== document.content);
  });
  /** On phones the list and the document take turns; this says which one shows. */
  protected readonly showingDocument = computed(() => this.editing() || !!this.selected());

  ngOnInit(): void {
    this.load(this.route.snapshot.queryParamMap.get('doc'));
  }

  protected open(document: AdminDocumentResponse): void {
    if (document.id === this.selectedId() && !this.editing()) {
      return;
    }
    this.leaveEditing(() => this.select(document.id));
  }

  protected backToList(): void {
    this.leaveEditing(() => this.select(null));
  }

  protected startCreate(): void {
    this.leaveEditing(() => {
      this.draftTitle.set('');
      this.draftContent.set('');
      this.preview.set(false);
      this.submitted.set(false);
      this.mode.set('create');
    });
  }

  protected startEdit(): void {
    const document = this.selected();
    if (!document) {
      return;
    }
    this.draftTitle.set(document.title);
    this.draftContent.set(document.content);
    this.preview.set(false);
    this.submitted.set(false);
    this.mode.set('edit');
  }

  protected cancelEdit(): void {
    this.leaveEditing(() => this.mode.set('view'));
  }

  protected save(): void {
    this.submitted.set(true);
    const title = this.draftTitle().trim();
    if (!title) {
      return;
    }
    const content = this.draftContent();
    const editingDocument = this.mode() === 'edit' ? this.selected() : null;
    this.saving.set(true);
    const call = editingDocument
      ? this.documentApi.updateAdminDocument({ documentId: editingDocument.id, adminDocumentRequest: { title, content, version: editingDocument.version } })
      : this.documentApi.createAdminDocument({ adminDocumentRequest: { title, content } });
    call.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: (saved) => {
        this.documents.update((list) => this.sorted([...list.filter((item) => item.id !== saved.id), saved]));
        this.mode.set('view');
        this.select(saved.id);
        this.messageService.add({ severity: 'success', summary: this.i18n.t('common.saved') });
      },
      error: (error) => {
        this.toastError(error);
        if (error?.status === 409) {
          // Someone else saved in between: show their version; the admin's text stays in the editor to copy.
          this.reloadKeepingDraft();
        }
      }
    });
  }

  protected confirmDelete(): void {
    const document = this.selected();
    if (!document) {
      return;
    }
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminDocuments.deleteTitle'),
      acceptLabel: this.i18n.t('common.delete'),
      message: this.i18n.t('adminDocuments.deleteMessage').replace('{title}', document.title),
      destructive: true,
      accept: () => this.documentApi.deleteAdminDocument({ documentId: document.id }).subscribe({
        next: () => {
          this.documents.update((list) => list.filter((item) => item.id !== document.id));
          this.mode.set('view');
          this.select(null);
          this.messageService.add({ severity: 'success', summary: this.i18n.t('adminDocuments.deleted') });
        },
        error: (error) => this.toastError(error)
      })
    });
  }

  protected readonly linkBusy = signal(false);

  protected shareLink(document: AdminDocumentResponse): string {
    return document.shareToken ? `${window.location.origin}/dokument/${document.shareToken}` : '';
  }

  protected async copyLink(document: AdminDocumentResponse): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.shareLink(document));
      this.messageService.add({ severity: 'success', summary: this.i18n.t('adminDocuments.linkCopied') });
    } catch {
      this.messageService.add({ severity: 'warn', summary: this.i18n.t('surveys.copyFailed') });
    }
  }

  /** Creates the link and copies it straight away, since sending it is why an admin creates one. */
  protected createLink(document: AdminDocumentResponse): void {
    this.changeLink(this.documentApi.renewAdminDocumentShareLink({ documentId: document.id }), (saved) => void this.copyLink(saved));
  }

  protected confirmRenewLink(document: AdminDocumentResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminDocuments.renewLinkTitle'),
      acceptLabel: this.i18n.t('adminDocuments.renewLink'),
      message: this.i18n.t('adminDocuments.renewLinkMessage'),
      destructive: true,
      accept: () => this.changeLink(this.documentApi.renewAdminDocumentShareLink({ documentId: document.id }), (saved) => void this.copyLink(saved))
    });
  }

  protected confirmRevokeLink(document: AdminDocumentResponse): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminDocuments.revokeLinkTitle'),
      acceptLabel: this.i18n.t('adminDocuments.revokeLink'),
      message: this.i18n.t('adminDocuments.revokeLinkMessage'),
      destructive: true,
      accept: () => this.changeLink(this.documentApi.revokeAdminDocumentShareLink({ documentId: document.id }),
        () => this.messageService.add({ severity: 'success', summary: this.i18n.t('adminDocuments.linkRevoked') }))
    });
  }

  private changeLink(call: Observable<AdminDocumentResponse>, done: (saved: AdminDocumentResponse) => void): void {
    this.linkBusy.set(true);
    call.pipe(finalize(() => this.linkBusy.set(false))).subscribe({
      next: (saved) => {
        this.documents.update((list) => list.map((item) => (item.id === saved.id ? saved : item)));
        done(saved);
      },
      error: (error) => this.toastError(error)
    });
  }

  protected authorLine(document: AdminDocumentResponse): string {
    const name = document.updatedByName || document.createdByName;
    return name ? this.i18n.t('adminDocuments.updatedBy').replace('{name}', name) : '';
  }

  private load(openId: string | null): void {
    this.documentApi.getAdminDocuments()
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => {
          this.documents.set(this.sorted(response.documents));
          if (openId && response.documents.some((document) => document.id === openId)) {
            this.selectedId.set(openId);
          }
        },
        error: (error) => this.toastError(error)
      });
  }

  private reloadKeepingDraft(): void {
    this.documentApi.getAdminDocuments().subscribe({
      next: (response) => this.documents.set(this.sorted(response.documents)),
      error: (error) => this.toastError(error)
    });
  }

  /** Runs {@code next} at once, or after the admin agreed to drop unsaved changes. */
  private leaveEditing(next: () => void): void {
    if (!this.dirty()) {
      this.mode.set('view');
      next();
      return;
    }
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('adminDocuments.discardTitle'),
      acceptLabel: this.i18n.t('adminDocuments.discard'),
      message: this.i18n.t('adminDocuments.discardMessage'),
      destructive: true,
      accept: () => {
        this.mode.set('view');
        next();
      }
    });
  }

  private select(id: string | null): void {
    this.selectedId.set(id);
    void this.router.navigate([], { relativeTo: this.route, queryParams: { tab: 'documents', doc: id }, queryParamsHandling: 'merge', replaceUrl: true });
  }

  private sorted(list: AdminDocumentResponse[]): AdminDocumentResponse[] {
    return [...list].sort((a, b) => a.title.localeCompare(b.title, 'de', { sensitivity: 'base' }));
  }

  private toastError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n), life: 10000 });
  }
}
