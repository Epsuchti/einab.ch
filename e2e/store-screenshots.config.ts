import { defineConfig } from '@playwright/test';
import base from './playwright.config';

/**
 * Store screenshots (not part of `npm test`): `npx playwright test -c store-screenshots.config.ts`.
 * Phone viewports rendered at 3x, so the PNGs have exactly the pixel sizes the stores accept:
 * - play:     432×768 at 2.5x → 1080×1920 (Google Play phone, 9:16; a large Android phone like the Pixel 9 Pro XL)
 * - appstore: 402×874 → 1206×2622 (App Store "iPhone with Dynamic Island, medium display" 6.1"/6.3", the slot App Store Connect asks for)
 */
const german = { locale: 'de-CH', timezoneId: 'Europe/Zurich' };
const phone = { isMobile: true, hasTouch: true, deviceScaleFactor: 3, ...german };

export default defineConfig({
  ...base,
  testDir: './store',
  reporter: [['list']],
  projects: [
    { name: 'play', use: { ...phone, deviceScaleFactor: 2.5, viewport: { width: 432, height: 768 } } },
    { name: 'appstore', use: { ...phone, viewport: { width: 402, height: 874 } } },
  ],
});
