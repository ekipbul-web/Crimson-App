# Crimson 2.0 — Development Roadmap

**Product direction:** Full rebuild of the experience while preserving the existing Android app's working capabilities.
**Visual identity:** Premium crimson red + near-black.
**Priority order:** Voice → intelligence and memory → safe automation → interface → privacy hardening.

## Repository findings (2026-12-24)

- The default branch is `main`.
- The repository currently contains the README, privacy policy, license, icon, and one GitHub Actions workflow.
- The Android project is generated during CI by a compressed shell script embedded in `.github/workflows/build.yml`; it is not checked in as ordinary source files.
- The workflow uploads the generated Gradle/Android source as the `jarvis-src` artifact for tagged release builds, and uploads a debug APK as `jarvis-apk`.
- The README describes on-device chat/settings, Android Keystore-backed API keys, optional offline wake-word detection, provider-based AI, accessibility automation, and Home Assistant integration. These are documented claims, not yet independently verified against the generated app source.

## Non-negotiable engineering rules

1. Preserve the current app ID, signing identity, user data format, and existing features unless a migration is explicitly planned.
2. Never put provider API keys, keystore material, passwords, or tokens in source control or logs.
3. Keep wake-word detection on-device where possible; do not upload microphone audio for wake-word detection.
4. Automation must be opt-in, visible, permission-scoped, and require confirmation for sensitive or irreversible actions.
5. Do not claim an action succeeded until Android reports success.
6. Every feature change must build in GitHub Actions; test on a real Android device before calling it complete.
7. Keep the app useful without paid services; provider integrations remain user-configured.

## Phased implementation

### Phase 0 — Source recovery and baseline (current)
- Retrieve the generated source artifact from a successful GitHub Actions run.
- Inspect Gradle configuration, Android manifest, permissions, services, wake-word pipeline, AI provider adapters, local storage, automation and UI.
- Record current package/application ID, version, min/target SDK, dependency versions, signing setup, and supported Android versions.
- Run a clean debug build and capture a baseline APK before feature work.

### Phase 1 — Crimson 2.0 foundation
- Establish a readable, versioned Android source tree in the repository (or a dedicated source branch) rather than relying solely on a large opaque embedded generator.
- Add a crimson design system: colors, typography, spacing, reusable components, accessible contrast, dark surfaces and motion guidelines.
- Add regression checks for build, manifest permissions, and secret leakage.
- Keep the current app screens and data behavior intact while the design system is introduced.

### Phase 2 — Voice experience
- Audit wake-word reliability, foreground-service lifecycle, microphone permission handling, battery behavior and Android background restrictions.
- Improve push-to-talk, hands-free mode, interruption/barge-in, speech recognition and text-to-speech states.
- Provide clear listening/processing/speaking indicators and a persistent stop control.
- Keep offline wake-word processing local; make cloud speech features explicit opt-ins.

### Phase 3 — Intelligence and memory
- Audit provider adapters and model selection/fallback behavior.
- Improve conversation context, user-controlled memory, per-chat instructions, summaries and export/import.
- Add transparent memory review, edit and delete controls.
- Add safe tool routing with explicit permissions and confirmations.

### Phase 4 — Automation
- Audit AccessibilityService, notification access, contacts/calendar and Home Assistant integrations.
- Introduce an action preview, allowlist, confirmation step, cancellation and an action history.
- Block credential entry, payment actions, security changes and other high-risk actions from unattended execution.
- Keep all sensitive permissions optional and explain their purpose in-app.

### Phase 5 — Privacy and reliability
- Verify Android Keystore use, backup exclusions, local database encryption assumptions, export behavior and data deletion.
- Review network destinations and third-party data flows against the privacy policy.
- Add redacted diagnostics, crash-safe recovery, offline/error states and dependency review.
- Update the privacy policy only after implementation is verified.

### Phase 6 — Release and validation
- Run debug and signed release builds, verify APK signature and SHA-256.
- Test install/update behavior, existing user data migration, microphone, wake word, notifications, accessibility and low-memory devices.
- Publish release notes and a tested APK through GitHub Releases.

## Immediate blocker

The next implementation step depends on recovering the `jarvis-src` artifact from a successful workflow run. Do not edit the compressed generator or replace app code until that source is inspected and a baseline build is reproducible.
