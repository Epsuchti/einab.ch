import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, inject, viewChild } from '@angular/core';

import { I18nService } from '../i18n.service';
import { buildPeelAnimation } from './banana-peel';

// Same for every instance, so compute the peel shapes once.
const PEEL = buildPeelAnimation();

/**
 * Shown in the middle of the screen when skeletons have been visible for a while (see SkeletonActivityService):
 * a banana drops in, is peeled strip by strip, eaten bite by bite, the peel is tossed away and the next banana drops in.
 * The peel strips morph with SVG <animate> (smooth bending), everything else is CSS; both run on the same 7s loop.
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
  protected readonly peel = PEEL;

  private readonly svg = viewChild.required<ElementRef<SVGSVGElement>>('svg');

  constructor() {
    afterNextRender(() => {
      const svg = this.svg().nativeElement;
      if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
        // Keep the banana closed; CSS only lets it sway.
        svg.pauseAnimations();
        svg.setCurrentTime(0);
        return;
      }
      // The SVG clock starts with the page, the CSS animations when the loader is inserted: line them up.
      const cssAnimation = svg.querySelector('.banana__hand')?.getAnimations()[0];
      const elapsed = typeof cssAnimation?.currentTime === 'number' ? cssAnimation.currentTime / 1000 : 0;
      svg.setCurrentTime(elapsed);
    });
  }
}
