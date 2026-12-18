import { I18nService } from '../../core/i18n.service';

/**
 * A company portal's last sync error in words. The server stores either one of its error codes or a readable text;
 * a code is translated for the owner, and the store staff, who cannot fix it, get a neutral note instead.
 */
export function storePortalSyncErrorText(error: string, i18n: I18nService, forStore: boolean): string {
  if (!/^[A-Z][A-Z0-9_]+$/.test(error)) {
    return error;
  }
  if (forStore) {
    return i18n.t('storePortal.syncFailedStore');
  }
  const key = `error.${error}`;
  const label = i18n.t(key);
  return `${i18n.t('storePortal.syncFailed')} ${label === key ? i18n.t('error.UNEXPECTED_ERROR') : label}`;
}
