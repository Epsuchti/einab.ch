import { Component, computed, inject, input, signal } from '@angular/core';
import { DialogModule } from 'primeng/dialog';

import { I18nService } from '../../core/i18n.service';
import { VerificationImagesService } from './verification-images.service';

/** Where a verification takes place: the place, a map link, how to find it and a picture to enlarge. */
@Component({
  selector: 'app-verification-location',
  standalone: true,
  imports: [DialogModule],
  templateUrl: './verification-location.component.html',
  styleUrl: './verification-location.component.scss'
})
export class VerificationLocationComponent {
  readonly i18n = inject(I18nService);
  private readonly images = inject(VerificationImagesService);

  readonly location = input<string | undefined>(undefined);
  readonly locationUrl = input<string | undefined>(undefined);
  readonly locationDescription = input<string | undefined>(undefined);
  readonly locationImageId = input<string | undefined>(undefined);

  protected readonly imageUrl = computed(() => {
    const id = this.locationImageId();
    return id ? this.images.url(id)() : null;
  });
  protected readonly enlarged = signal(false);
}
