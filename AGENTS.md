# Agent Notes

- This repository does not keep a test suite.
- Prefer production-safe migrations that work on PostgreSQL.
- Avoid `CLOB`/`@Lob` mappings for long text. For shared H2/PostgreSQL schemas, prefer bounded `VARCHAR(32600)` fields and matching Liquibase `VARCHAR(32600)` migrations instead of `TEXT`/`LONGVARCHAR`.
- Use ProtonMail SMTP defaults outside the local profile; keep `application-local.properties` pointed at the fake SMTP server.
- Keep changes aligned with the existing Spring Boot and Angular structure.
- Use generated OpenAPI Angular API services and generated request/response models from `client/src/app/api` for backend calls; do not add custom/raw `HttpClient` calls for application API endpoints. If an endpoint or model is missing, update `server/src/main/resources/openapi.yaml` and regenerate the client instead of bypassing the generated API layer.
- Skip full builds for small, low-risk changes when they are not needed to verify the edit; reserve builds for code paths that actually need compilation or runtime confirmation.
- Every version bump needs release notes. When you change `server/deploy/version.txt`, add an entry for the new version at the top of `RELEASE_NOTES` in `client/src/app/core/release-notes.ts` with the date and time it was created (ISO 8601 with the Zurich offset, e.g. `2026-12-06T16:28:00+01:00`) and a few short, user-friendly sentences in every language (`de`, `en`, `gws` = Swiss German). Describe what people notice in the app, not code. The notes appear on the release notes page behind the version number in the footer, and the production build (`client/scripts/build.mjs`) fails when the current version has no entry; run `npm run release-notes:check` in `client/` to verify.
