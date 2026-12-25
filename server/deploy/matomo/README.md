# Visit statistics (Matomo)

`VisitStatisticsService` in the client counts page views with our own Matomo at `https://stats.einab.ch`.
Counting is **off** until `visitStatistics.siteId` is set in `client/src/environments/`.

## 1. Start

1. Point the DNS entry `stats.einab.ch` at the server.
2. Next to `docker-compose.yml`, create `.env` with `MATOMO_DB_PASSWORD=<long random password>`. Do not commit it.
3. Run `docker compose up -d`.
4. Let the HTTPS reverse proxy forward `stats.einab.ch` to `127.0.0.1:8090` and set `X-Forwarded-For`.
5. Open `https://stats.einab.ch` and go through the installer. Website: `https://einab.ch`, time zone Zurich.
   Skip the tracking code it offers; the app does not use it.

## 2. Reverse proxy

In `config/config.ini.php` (volume `matomo`), under `[General]`:

```ini
assume_secure_protocol = 1
force_ssl = 1
proxy_client_headers[] = HTTP_X_FORWARDED_FOR
```

Without the last line every visitor has the proxy's IP address and different people are counted as one visit.

## 3. Settings the privacy policy promises

Check all of these before counting is turned on:

- Administration > Privacy > Anonymize data: mask **2 bytes** of the IP address.
- On the same page: use the anonymized IP address also when enriching visits (**Yes**).
- On the same page: regularly delete old raw data, older than **90 days**. Keep the reports.
- Geolocation: turn it off. The policy does not mention the visitor's location.
- Do not install session recordings or heatmaps: the pages show names and phone numbers.

Then create custom dimension **1** with scope *Visit*, named "Platform" (website, installed web app, store app).

## 4. Go live

1. Have the opt-out approach checked by a data protection specialist.
2. Submit the changed Google Data safety and Apple App Privacy answers (`docs/store/listing.md`).
3. Set `siteId` in both files in `client/src/environments/`.
4. If the release is not on the date shown, change the version date in the privacy policy (German and English), in
   `privacy-consent-page.component.ts` and in `VALID_PRIVACY_POLICY_VERSIONS` (`AuthService.java`).
5. Bump the version, mention the statistics and the off switch in the release notes, and release.
6. Tell existing users with an info note in the app: they are not asked to accept the policy again.

## 5. What is counted

Every request carries the route pattern, the Bezirk (only for people without a role) and the platform. Events are under
Behaviour > Events. The full list is `VisitEvent` in `client/src/app/core/visit-statistics.service.ts`.

| Category | Actions | Question it answers |
| --- | --- | --- |
| `booking` | `list_empty`, `details_opened`, `login_needed`, `submitted`, `booked` | Do people find and book an EinAb? |
| `login` | `link_requested`, `link_opened`, `signed_in`, `link_rejected`, `link_incomplete` | Where does the sign-in fail? |
| `onboarding` | `step_shown`, `step_done` (name: `consent`, `phone`, `info`), `finished` | Which step loses people? |
| `error` | our error code, `HTTP_<status>`, `APP_ERROR`, `CONNECTION_LOST` (name: page) | What goes wrong, and where? |
| `speed` | `first_page_ready`, `page_ready` (name: page, value: milliseconds) | Which pages are slow? |
| `help` | `video_played`, `cheat_sheet_opened`, `support_sent` | Is the help used? |
| `feedback` | `booking_ease` (value: 1 hard, 2 okay, 3 easy) | Was booking easy? |

Create Matomo goals for `booking / booked` and `login / signed_in` to see their share of all visits.

- Compare sign-in steps as totals: the link often opens in another browser, which is a new visit.
- Do not compare the time of a single booking in Matomo with the database. That could reveal who it was, and the policy
  promises that statistics are not linked to accounts.
- Before counting anything else, change the privacy policy first.
