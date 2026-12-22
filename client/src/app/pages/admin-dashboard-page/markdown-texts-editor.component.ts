import { Component, computed, inject, input, model, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TextareaModule } from 'primeng/textarea';

import { I18nService } from '../../core/i18n.service';
import { MarkdownViewComponent } from '../../core/markdown-view.component';

export type TextLanguage = 'de' | 'gws' | 'en';
export type LanguageTexts = Record<TextLanguage, string>;

let nextId = 0;

/** A Markdown text in German, Swiss German and English, with an edit / preview switch. German is the fallback. */
@Component({
  selector: 'app-markdown-texts-editor',
  standalone: true,
  imports: [FormsModule, TextareaModule, MarkdownViewComponent],
  templateUrl: './markdown-texts-editor.component.html',
  styleUrl: './markdown-texts-editor.component.scss'
})
export class MarkdownTextsEditorComponent {
  readonly i18n = inject(I18nService);
  readonly texts = model.required<LanguageTexts>();
  readonly label = input.required<string>();
  readonly placeholder = input('');
  /** Shown in the preview when no language has a text, e.g. that the standard text is used. */
  readonly emptyPreview = input('');
  readonly rows = input(8);
  /** The server's limit for the text. */
  readonly maxLength = input(32600);

  protected readonly labelId = `markdown-texts-${nextId++}`;
  protected readonly languages: { value: TextLanguage; label: string }[] = [
    { value: 'de', label: 'lang.deLong' },
    { value: 'gws', label: 'lang.gwsLong' },
    { value: 'en', label: 'lang.enLong' }
  ];
  protected readonly language = signal<TextLanguage>('de');
  protected readonly preview = signal(false);
  protected readonly text = computed(() => this.texts()[this.language()]);

  protected setText(text: string): void {
    const language = this.language();
    this.texts.update((texts) => ({ ...texts, [language]: text }));
  }
}
