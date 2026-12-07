import { Component, computed, inject } from '@angular/core';
import { CardModule } from 'primeng/card';
import { TagModule } from 'primeng/tag';

import { CLIENT_RELEASE } from '../../core/client-info';
import { I18nService } from '../../core/i18n.service';
import { RELEASE_NOTES, ReleaseNoteLanguage } from '../../core/release-notes';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';

/** What changed in each version, newest first. Reached from the version number in the footer. */
@Component({
  selector: 'app-release-notes-page',
  standalone: true,
  imports: [CardModule, TagModule, ZurichDateTimePipe],
  templateUrl: './release-notes-page.component.html',
  styleUrl: './release-notes-page.component.scss'
})
export class ReleaseNotesPageComponent {
  readonly i18n = inject(I18nService);
  readonly release = CLIENT_RELEASE;
  readonly notes = RELEASE_NOTES;
  readonly language = computed<ReleaseNoteLanguage>(() => this.i18n.language());
}
