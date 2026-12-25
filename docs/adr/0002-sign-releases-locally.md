# 2. Sign releases locally, version them with release-please

- Status: accepted
- Date: 2026-12-25

## Context

Android only installs an update over an existing app when both carry the same signing
certificate. Losing or leaking the release key would strand every installed copy.

## Decision

- release-please opens the release PR from Conventional Commits, raises `appVersion` in
  `app/build.gradle.kts`, writes `CHANGELOG.md` and creates the tag and a **draft** release.
- `versionCode` is derived from the version (`major * 10000 + minor * 100 + patch`), so it
  can never drift from `versionName` and always grows.
- The release key stays on the maintainer's machine, never in GitHub secrets. `release.sh`
  builds and signs the APKs locally from the release tag, checks their certificate, attaches
  them to the draft and publishes it.

## Consequences

- A release needs one manual step after merging the release PR.
- `minor` and `patch` must stay below 100 for `versionCode` to keep growing.
- `release.sh` refuses to run until the release key exists and its fingerprint is in the script.
