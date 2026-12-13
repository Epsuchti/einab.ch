import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';
import { ActivatedRoute } from '@angular/router';

import { DocumentService, PublicDocumentResponse } from '../../api';
import { I18nService } from '../../core/i18n.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';

/** A document an admin shared by link (/dokument/:token): read-only, no sign-in, kept out of search engines. */
@Component({
  selector: 'app-shared-document-page',
  standalone: true,
  imports: [MarkdownViewComponent, SkeletonComponent, SkeletonRegionDirective, ZurichDateTimePipe],
  templateUrl: './shared-document-page.component.html',
  styleUrl: './shared-document-page.component.scss'
})
export class SharedDocumentPageComponent implements OnInit, OnDestroy {
  readonly i18n = inject(I18nService);
  private readonly documentApi = inject(DocumentService);
  private readonly route = inject(ActivatedRoute);
  private readonly meta = inject(Meta);
  private readonly title = inject(Title);
  private readonly previousTitle = this.title.getTitle();

  protected readonly document = signal<PublicDocumentResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly missing = signal(false);

  ngOnInit(): void {
    this.meta.updateTag({ name: 'robots', content: 'noindex, nofollow' });
    const token = this.route.snapshot.paramMap.get('token') ?? '';
    this.documentApi.getPublicDocument({ token }).subscribe({
      next: (document) => {
        this.document.set(document);
        this.title.setTitle(document.title);
        this.loading.set(false);
      },
      error: () => {
        this.missing.set(true);
        this.loading.set(false);
      }
    });
  }

  ngOnDestroy(): void {
    this.meta.removeTag("name='robots'");
    this.title.setTitle(this.previousTitle);
  }
}
