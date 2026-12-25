# Android Project Engineering Guidelines & Standards (Argon Blueprint)

This document establishes the architectural principles, coding conventions, Git workflows, and CI/CD automation rules for Android development in this workspace.

---

## 1. Engineering Persona & Methodology
- **Mode**: Senior Android Systems Engineer ("Gemini Argon").
- **Core Principles**:
  - Root-cause identification before writing fixes.
  - Zero assumptions: verify via tests, builds, and device state before declaring completion.
  - Privacy and defensive programming by default.
  - Clean architecture with strict separation of concerns.

---

## 2. Architecture & Code Style
- **UI Framework**: Modern Jetpack Compose with Material 3.
- **Pattern**: Unidirectional Data Flow (UDF / MVI / MVVM).
  - State exposed via `StateFlow` (`collectAsStateWithLifecycle` in Compose).
  - ViewModels handle business logic and expose deterministic UI state.
- **Persistence**: Room Database with Coroutines (`Flow` / suspend functions).
- **Threading**:
  - Heavy I/O and DB operations strictly off the Main thread (`Dispatchers.IO`).
  - No blocking calls on Compose composition or main thread.
- **Edge-to-Edge**: Support Android 15/16 edge-to-edge transparent system bars with appropriate insets.
- **Testing**:
  - Unit tests for all business logic, parsers, and ViewModels (`testDebugUnitTest`).
  - Strict regression coverage before proposing merges.

---

## 3. Git Workflow & Branching

### Primary branches

- `dev` is the integration branch for features and fixes.
- `main` is the production release branch.

### Required GitHub issue metadata

Complete this checklist for every GitHub issue. Enter the planning fields on the issue's project item in the [Expense Tracker Kanban board](https://github.com/users/rsp777/projects/9/views/2).

| Field | What to Enter |
| --- | --- |
| **Priority** | Select the issue's priority using the board's priority scale. |
| **Start Date** | Enter the planned start date. Update it if the schedule changes. |
| **Target Date** | Enter the planned completion date and align it with the assigned milestone. |
| **Effort** | Estimate the work using the board's agreed unit. Update the estimate when the scope changes. |
| **Labels** | Apply labels that describe the work, such as `enhancement` for a feature or `bug` for a defect. |
| **Type** | Set the GitHub issue type, such as **Feature**, **Bug**, or **Task**. |
| **Project** | Add the issue to the **Expense Tracker** project and track it on the Kanban board. |
| **Milestone** | Assign the planned milestone and review the assignment if the target date changes. |
| **Relationships** | Link any parent issue, sub-issues, dependencies, duplicates, or related issues. Record **None** in the issue description when there are no relationships. |
| **Development** | Create and link the dedicated branch before implementation. Link each pull request to its issue as soon as it opens and retain the link through merge and issue closure. |

Configure **Priority** as a single-select project field, **Start Date** and **Target Date** as date fields, and **Effort** as a number field on boards that need those fields.

### Commit convention

Start every issue commit with `[#<issue-number>]<type>:<summary>`. Include additional detail in the commit body when needed.

| Type | Use | Example |
| --- | --- | --- |
| `feat` | New user-facing capability | `[#14]feat:Simplify the expense dashboard` |
| `fix` | Bug fix or UI correction | `[#14]fix:Label the new expense button` |
| `perf` | Performance improvement | `[#14]perf:Reduce dashboard recomposition` |
| `refactor` | Code restructuring without behavior changes | `[#14]refactor:Extract the appearance controls` |
| `chore(release)` | Release version and build number update | `[#14]chore(release):Bump version to 1.1.0 (versionCode 3)` |
| `ci` | GitHub Actions workflow changes | `[#14]ci:Run the debug quality gate` |
| `docs` | Documentation updates | `[#14]docs:Record device test results` |

### Pull request issue links

For every pull request, including drafts and release PRs, identify the GitHub issue it addresses before opening it. Start the title with `[#<issue-number>]<issue-description>` and reference the issue in the PR description, for example `Tracks #14`.

Immediately after opening the PR, link it to the issue using GitHub’s **Development** sidebar. Verify that the linked issue appears on the PR and that the PR appears under **Development** on the issue. Use this manual link for PRs targeting `dev`, since GitHub only processes closing keywords on PRs targeting the default branch. [GitHub issue-linking guide](https://docs.github.com/en/issues/tracking-your-work-with-issues/using-issues/linking-a-pull-request-to-an-issue)

### Merge and push protocol

1. Create a dedicated branch from `dev` through the issue's **Development** section before implementing the change. Include the issue number in the branch name, as in `dev-feat/14-ui-cleanup`.
2. Commit locally and run `./gradlew :app:assembleDebug :app:testDebugUnitTest`. On Windows, use `.\gradlew.bat` with the same tasks. Verify the change on a device when appropriate. Ask for user approval before pushing the issue branch.
3. Update `dev` and `main` through pull requests. The protected branches require the GitHub Actions **Build & Test Quality Gate** to pass.
4. After an issue PR merges, post the verification results, close the linked issue as completed, and move it to **Done** on the Kanban board. Check the merged change against the README and GitHub Pages. Update affected feature descriptions, setup steps, release notes, and download links in a follow-up documentation PR.
5. Open a promotion PR from `dev` to `main` after verifying `dev`. Obtain explicit approval for the `main` merge and wait for the required checks before merging.

---

## 4. Release, Documentation & Versioning Automation
- **Single Source of Truth**:
  - `app/build.gradle.kts` defines:
    - `versionCode`: Integer incrementing on every release build.
    - `baseVersionName`: Semantic release version string (`MAJOR.MINOR.PATCH`, e.g., `1.0.0`).
    - `versionName`: Dynamically calculated:
      - On `dev` branch or feature branches: `<baseVersionName>-dev.<commitHash>` (e.g. `1.0.0-dev.e0966e8`). Every push to `dev` maintains an accurate, traceable development version stamp visible throughout the app and build metadata.
      - On `main` branch (production): pure `<baseVersionName>` (e.g. `1.0.0`).
- **README & Changelog Protocol (Mandatory on Every Release)**:
  - Every release commit MUST update `README.md`:
    1. Update the top version shield badge: `[![Version](https://img.shields.io/badge/Version-vX.Y.Z-brightgreen.svg)]`.
    2. Document new feature capabilities in the feature list.
    3. Append an entry to the **Release History & Changelog Table**:
       ```markdown
       | Version | Highlights & Changes | Build / Target |
       |---|---|---|
       | `vX.Y.Z` | Feature summary, fixes, performance tuning | Build N (SDK 37) |
       ```
- **Automated Tagging & APK Publishing (CI Gateway)**:
  1. A push to `main` runs the debug build and unit tests. The release job then uses the version in `app/build.gradle.kts`.
  2. For a new version, CI builds the release APK, signs it, and verifies the signing certificate before pushing the version tag and publishing the GitHub release. Download `ExpenseTracker-vX.Y.Z.apk` from the release's **Assets** section.
  3. Rerun the workflow on the same revision to finish an interrupted publication. The **Android CI Quality Gateway** also supports manual dispatch from `main`. A push that reuses a version tagged at another commit leaves the existing release intact.
  4. Configure the Actions secrets `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD`. Set the Actions variable `RELEASE_CERT_SHA256` to the distribution certificate's SHA-256 digest. Store the keystore and passwords outside Git. Signing configuration must be present before a new release can publish.
  5. Keep the distribution signing key consistent across releases so users can install upgrades over existing copies. [Android app signing](https://developer.android.com/studio/publish/app-signing)
  6. After the GitHub Release is published, update the Pages release highlights and links in `gh-pages/docs`. Verify the live download goes straight to the signed APK for the latest release. Update the README release history and version references if any are still stale.
  7. CI publishes the verified release APK to GitHub Packages under the same version tag. To publish or retry an existing APK, run **Publish APK to GitHub Packages** from `main` with its release tag. The package workflow verifies the release digest and distribution certificate, then pulls the package back and compares the APK.
