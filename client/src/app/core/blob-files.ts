import { Observable } from 'rxjs';

/** Long enough for the new tab or the download to read the file. */
const REVOKE_AFTER_MS = 60_000;

/**
 * Shows a file that needs the sign-in in a new tab. The tab opens during the click and gets the file once it is
 * loaded; opened later, browsers would block it as a pop-up.
 */
export function openBlobInNewTab(file: Observable<Blob>, onError: (error: unknown) => void): void {
  const tab = window.open('', '_blank');
  file.subscribe({
    next: (blob) => {
      const url = URL.createObjectURL(blob);
      if (tab) {
        tab.location.href = url;
      } else {
        window.location.href = url;
      }
      setTimeout(() => URL.revokeObjectURL(url), REVOKE_AFTER_MS);
    },
    error: (error) => {
      tab?.close();
      onError(error);
    }
  });
}

export function downloadBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), REVOKE_AFTER_MS);
}
