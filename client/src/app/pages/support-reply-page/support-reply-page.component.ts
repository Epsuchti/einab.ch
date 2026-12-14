import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Meta } from '@angular/platform-browser';
import { ActivatedRoute } from '@angular/router';
import { ButtonModule } from 'primeng/button';
import { TagModule } from 'primeng/tag';
import { TextareaModule } from 'primeng/textarea';
import { finalize } from 'rxjs';

import { SupportReplyEntry, SupportReplyThreadResponse, SupportRequestCategory, SupportRequestStatus, SupportService } from '../../api';
import { I18nService } from '../../core/i18n.service';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';

/**
 * The reporter's view of a support request (/support/:token), opened from the link in our support messages: the
 * conversation so far and a field to answer. No sign-in; the secret token is the access. Kept out of search engines.
 */
@Component({
  selector: 'app-support-reply-page',
  standalone: true,
  imports: [FormsModule, ButtonModule, TagModule, TextareaModule, SkeletonComponent, SkeletonRegionDirective, ZurichDateTimePipe],
  templateUrl: './support-reply-page.component.html',
  styleUrl: './support-reply-page.component.scss'
})
export class SupportReplyPageComponent implements OnInit, OnDestroy {
  readonly i18n = inject(I18nService);
  private readonly supportApi = inject(SupportService);
  private readonly route = inject(ActivatedRoute);
  private readonly meta = inject(Meta);

  protected readonly maxLength = 4000;
  protected readonly thread = signal<SupportReplyThreadResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly missing = signal(false);
  protected readonly sending = signal(false);
  protected readonly sent = signal(false);
  protected readonly error = signal<string | null>(null);
  protected message = '';
  private token = '';

  ngOnInit(): void {
    this.meta.updateTag({ name: 'robots', content: 'noindex, nofollow' });
    this.token = this.route.snapshot.paramMap.get('token') ?? '';
    this.supportApi.getSupportReplyThread({ replyToken: this.token }).subscribe({
      next: (thread) => {
        this.thread.set(thread);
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
  }

  send(): void {
    const text = this.message.trim();
    if (!text || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.error.set(null);
    this.supportApi.replyToSupportRequest({ replyToken: this.token, supportReplyCreateRequest: { message: text } })
      .pipe(finalize(() => this.sending.set(false)))
      .subscribe({
        next: (thread) => {
          this.thread.set(thread);
          this.message = '';
          this.sent.set(true);
        },
        error: (error) => this.error.set(this.i18n.t(error?.status === 429 ? 'supportReply.tooMany' : 'supportReply.sendFailed'))
      });
  }

  protected categoryLabel(category: SupportRequestCategory): string {
    return this.i18n.t(category === SupportRequestCategory.Problem ? 'help.categoryProblem' : category === SupportRequestCategory.Idea ? 'help.categoryIdea' : 'help.categoryQuestion');
  }

  protected statusLabel(status: SupportRequestStatus): string {
    return this.i18n.t(status === SupportRequestStatus.Done ? 'adminSupport.done' : status === SupportRequestStatus.InProgress ? 'adminSupport.inProgress' : 'adminSupport.open');
  }

  protected statusSeverity(status: SupportRequestStatus): 'success' | 'info' | 'warn' {
    return status === SupportRequestStatus.Done ? 'success' : status === SupportRequestStatus.InProgress ? 'info' : 'warn';
  }

  protected entryText(entry: SupportReplyEntry): string {
    if (entry.message) {
      return entry.message;
    }
    return entry.statusChange === SupportRequestStatus.Done ? this.i18n.t('supportReply.markedDone')
      : entry.statusChange === SupportRequestStatus.InProgress ? this.i18n.t('supportReply.markedInProgress') : '';
  }
}
