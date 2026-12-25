# Contributing

Thanks for your interest in improving **Rasto**! This document describes how to build the app and how changes flow from an idea to a release. [docs/architecture.md](docs/architecture.md) explains how the code is organised.

## Building

Install JDK 17 or later and the Android SDK with platform 37.2. Set `ANDROID_HOME` to the SDK or create `local.properties` with `sdk.dir=/path/to/the/sdk`. The first build downloads Gradle and the build dependencies.

```sh
./gradlew spotlessCheck :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

On Windows, use `gradlew.bat`, or open the project in Android Studio and choose **Run**. The APKs end up in `app/build/outputs/apk/debug/`, one per processor: `app-arm64-v8a-debug.apk` for phones and `app-x86_64-debug.apk` for the emulator. To install over USB with debugging on, use `adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.

Released APKs are signed with the project's release key, which is not in the repository. Your own builds use your debug key, so Android asks you to uninstall the released app before installing one of them. Uninstalling deletes the saved flights and keys.

To sign with your own key, put a `keystore.properties` at the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`; `./gradlew :app:assembleRelease` then writes signed APKs, and debug builds use the same key. Git ignores both files.

## Testing

- `./gradlew :app:testDebugUnitTest` runs the unit tests in `app/src/test` on the JVM, with Robolectric where Android is needed. Add or update tests with every behaviour change.
- `ScreensTest` draws the main screens with sample data and saves them in `app/build/screens`. Look at them after changing the interface.
- `RASTO_LIVE=1 ./gradlew :app:testDebugUnitTest --tests '*LiveServicesTest'` checks the real services. It is skipped by default because it depends on the network. Services with a key are tested against sample answers.
- `./gradlew :app:lintDebug` runs Android Lint. Warnings are errors: fix them, or explain the exception next to the code.
- The map, live positions and notifications need a device or an emulator. Say in the pull request where you tried them.

## Translations

English strings are in `app/src/main/res/values/strings.xml` and Portuguese ones in `values-pt`. Every new string goes into both; `TranslationsTest` checks that each language has every string with the same format arguments. City names that differ between languages are in `app/src/main/assets/cities.tsv`.

To add a language, declare its BCP 47 tag in `app/src/main/res/xml/locales_config.xml`, add its `values-*` directory and set `language_tag` in it: dates and numbers follow that tag. Debug builds also include `en-XA` for text expansion and `ar-XB` for right-to-left layout testing.

## Bundled data

`tools/build_data.py` writes the airports, airlines and routes in `app/src/main/assets` from open data. Its first lines say which files to download. `cities.tsv` is edited by hand.

`tools/build_liveries.py` draws the aircraft in `app/src/main/assets/liveries` from FlightGear's models. [docs/aircraft-images.md](docs/aircraft-images.md) explains how to add an airline or a model.

## Workflow (GitHub Flow)

1. Open (or pick) an issue describing the change.
2. Create a branch from an up-to-date `main`:

   ```sh
   git switch main && git pull
   git switch -c <type>/<short-description>   # e.g. feat/seat-alerts, fix/42-late-arrival
   ```

3. Commit using [Conventional Commits](https://www.conventionalcommits.org/).
4. Push the branch and open a pull request into `main`, filling in the PR template.
5. Wait for CI to pass, then **squash-merge**. The branch is deleted automatically.

Direct pushes to `main` are not allowed. Pull requests run the format check, unit tests, lint, the build, a secret scan, a repository policy check and a check of the PR title on GitHub Actions.

## Branch names

`<type>/<short-kebab-description>` where `type` is one of
`feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`.
An issue number may follow the type: `fix/42-late-arrival`.

## Commit messages and PR titles

```text
<type>(<optional scope>): <imperative summary>

<optional body: what and why>

<optional footer: BREAKING CHANGE: ..., Closes #123>
```

Examples:

- `feat(map): show airport delays on the map`
- `fix(trips): keep the gate after an update without one`
- `feat(share)!: rename the fields of the share link`

The PR title becomes the squash commit on `main`, so it must follow the same format.

## Versioning and releases

This project follows [Semantic Versioning](https://semver.org/) and releases are automated
with [release-please](https://github.com/googleapis/release-please):

| Commit type                         | Version bump while in 0.x | From 1.0.0 |
| ----------------------------------- | ------------------------- | ---------- |
| `fix`, `perf`                       | PATCH                     | PATCH      |
| `feat`                              | MINOR                     | MINOR      |
| `!` or `BREAKING CHANGE:` footer    | MINOR                     | MAJOR      |
| `docs`, `chore`, `ci`, `test`, ...  | none                      | none       |

release-please keeps a **release PR** open with the next version and the generated
`CHANGELOG.md`. Merging that PR raises the version in `app/build.gradle.kts` (`versionCode`
follows it), creates the `vX.Y.Z` tag and a draft GitHub Release. The maintainer then runs
`./release.sh` (or `./release.sh notes.md` to replace the generated notes) from any branch.
The script checks out the release tag in a temporary worktree under `build/`, runs the checks,
builds the release APKs, verifies that they carry the release certificate, uploads them to the
draft and publishes it; the signing key never leaves the maintainer's machine
([ADR 0002](docs/adr/0002-sign-releases-locally.md)).
`RELEASE_DRY_RUN=1 ./release.sh` builds and checks the APKs without publishing anything.
Never edit versions or the changelog by hand.

### The release key

The maintainer creates the key once, before the first release, and keeps a backup of it:

```sh
keytool -genkeypair -v -keystore rasto.jks -alias rasto -keyalg RSA -keysize 4096 -validity 10000
```

Then write `keystore.properties` as described in [Building](#building), and copy the SHA-256 fingerprint that `keytool -list -v -keystore rasto.jks` shows into `EXPECTED_CERT` in `release.sh`, in lower case and without colons. An app signed with another key cannot update the installed one, so losing the key strands every installed copy.

## Code style

- Code, comments, documentation and the default strings in `values/` are written in English.
- Kotlin is formatted by ktfmt; `./gradlew spotlessApply` fixes what `spotlessCheck` reports.
- Comments explain *why*; public APIs are documented.
- Significant decisions get an [ADR](docs/adr/) in the same pull request.
- Update the [user guide](docs/user-guide.md) when a feature or a screen changes.

## Privacy and secrets

Never commit secrets, API keys, keystores, `keystore.properties`, `local.properties`, personal data or AI
assistant files. Tests use sample answers with no real key or booking. Secret scanning runs on every push and PR.
