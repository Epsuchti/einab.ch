import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { I18nService } from '../i18n.service';

/**
 * Shown in the middle of the screen when skeletons have been visible for a while (see SkeletonActivityService):
 * a banana drops in, is peeled strip by strip, eaten bite by bite, the peel is tossed away and the next banana drops in.
 * Decorative only; it never blocks clicks and the skeleton regions keep announcing "Loading" to screen readers.
 */
@Component({
  selector: 'app-banana-loader',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './banana-loader.component.html',
  styleUrl: './banana-loader.component.scss'
})
export class BananaLoaderComponent {
  protected readonly i18n = inject(I18nService);
  protected readonly bites = [
    { x: 63, y: 15 },
    { x: 55, y: 27 },
    { x: 67, y: 38 },
    { x: 54, y: 49 },
    { x: 66, y: 60 },
    { x: 58, y: 72 }
  ];
}
