// Stops the build when server/deploy/version.txt has no entry in src/app/core/release-notes.ts,
// so every version bump comes with user-friendly release notes in all languages (see AGENTS.md).
import { readFileSync } from 'node:fs';

export function checkReleaseNotes(release) {
  if (!release || release === 'dev') {
    return;
  }
  const source = readFileSync(new URL('../src/app/core/release-notes.ts', import.meta.url), 'utf8');
  const entry = source.match(new RegExp(`version:\\s*'${release}'[\\s\\S]*?\\n  \\}`));
  if (!entry) {
    throw new Error(`Missing release notes for version ${release}: add an entry at the top of client/src/app/core/release-notes.ts.`);
  }
  for (const language of ['de', 'en', 'gws']) {
    if (!new RegExp(`\\b${language}:\\s*\\[\\s*['"]`).test(entry[0])) {
      throw new Error(`Release notes for version ${release} have no '${language}' text in client/src/app/core/release-notes.ts.`);
    }
  }
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const release = readFileSync(new URL('../../server/deploy/version.txt', import.meta.url), 'utf8').trim();
  checkReleaseNotes(release);
  console.log(`Release notes for version ${release} found.`);
}
