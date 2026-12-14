import { Injectable, Signal, inject, signal, untracked } from '@angular/core';

import { VerificationService } from '../../api';

/**
 * Location pictures of verification dates. They need the sign-in, so they are loaded through the API and shown as
 * object URLs; a picture never changes, so each one is loaded once per visit.
 */
@Injectable({ providedIn: 'root' })
export class VerificationImagesService {
  private readonly verificationApi = inject(VerificationService);
  private readonly urls = new Map<string, Signal<string | null>>();

  /** Safe to call from a computed: the request starts outside it (the loading indicator writes signals). */
  url(imageId: string): Signal<string | null> {
    return untracked(() => this.load(imageId));
  }

  private load(imageId: string): Signal<string | null> {
    let url = this.urls.get(imageId);
    if (!url) {
      const loaded = signal<string | null>(null);
      this.verificationApi.getVerificationImage({ verificationImageId: imageId }).subscribe({
        next: (blob) => loaded.set(URL.createObjectURL(blob)),
        error: () => this.urls.delete(imageId)
      });
      url = loaded.asReadonly();
      this.urls.set(imageId, url);
    }
    return url;
  }

  /** A picture the admin just picked, shown before the upload finishes. */
  remember(imageId: string, blob: Blob): void {
    this.urls.set(imageId, signal(URL.createObjectURL(blob)).asReadonly());
  }
}
