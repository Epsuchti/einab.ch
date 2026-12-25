import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { CardModule } from 'primeng/card';
import { ToggleSwitchModule } from 'primeng/toggleswitch';

import { I18nService } from '../../core/i18n.service';
import { VisitStatisticsService } from '../../core/visit-statistics.service';

/** Public Einab.ch privacy policy. The legal text lives in the template (German, English); Swiss German shows German. */
@Component({
  selector: 'app-privacy-policy-page',
  standalone: true,
  imports: [CardModule, FormsModule, ToggleSwitchModule],
  templateUrl: './privacy-policy-page.component.html',
  styleUrl: './privacy-policy-page.component.scss'
})
export class PrivacyPolicyPageComponent {
  readonly i18n = inject(I18nService);
  protected readonly statistics = inject(VisitStatisticsService);
}
