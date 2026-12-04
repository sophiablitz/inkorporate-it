# Team review rubric

What a reviewer looks for on inkorporate-it, in order of importance. Use it to
decide what to flag and how serious it is.

## 1. Correctness (usually Must fix)

- The feature does what the PR says, including edge cases: empty lists, no
  network, a player leaving, rotating the phone, pressing Back.
- No crashes: unsafe `!!`, unchecked casts, index out of range, `lateinit` used
  before it's set, parsing that can throw.
- State updates reach the screen. In Compose, a value the UI depends on lives in
  `State` (`mutableStateOf`, `StateFlow` collected with `collectAsState`), not a
  plain `var`.
- User input survives what it should: use `rememberSaveable` or a ViewModel when
  it has to survive rotation.
- Coroutines and network: no blocking calls on the main thread; work is launched in
  a scope that matches its lifetime (`viewModelScope`, `LaunchedEffect`), not
  `GlobalScope`; errors are caught and shown to the user.
- Server (Ktor): every route handles bad or missing input; shared state touched by
  several connections at once is protected; WebSocket sessions are cleaned up when a
  phone disconnects.

## 2. Project rules (Must fix)

- Branch name starts with `front-end/`, `back-end/`, or `shared/`.
- Every commit that changes the Android app has `[emulator-tested]`.
- `scripts/test.sh` passes: unit tests and lint.
- No secrets, local config, or build output in the PR.
- Business logic and data models used by both the app and the server go in `shared/`,
  not copied into both.
- The branch merges into `main` without conflicts. Being behind `main` with no
  conflicts is fine, because GitHub still allows the merge: make that a Suggestion at most.
- Code comments describe the code, not the conversation or the process around it
  (see "Code comments" below).

### Code comments

A comment should still make sense to a teammate reading the file a year from now,
with no PR, chat, or branch in front of them. Flag these in comments the branch
adds or changes (leave older comments alone):

- **Conversational comments**: talking to a reviewer, a teammate, or an AI assistant,
  or commenting on the comments or on the change itself.
  - `// As discussed, moved this here`
  - `// Fixed per Sophia's review` · `// Changed this like you asked`
  - `// Updated comment` · `// This comment explains the code above`
  - `// Old way was slower` · `// Changed from List to Set` (history belongs in the commit message)
  - `// Hope this works` · `// Not sure why but this fixes it` · `// lol`
  - `// Added by Claude` · `// Reviewer: please check this`
- **References to PRs, issues, or branches**:
  - `// Fixes #42` · `// See PR 17` · `// From issue #9`
  - `// Added in front-end/lobby-screen` · `// Remove after the back-end/ws branch merges`
  - Links to this repo's `/pull/` or `/issues/` pages

Where those belong instead: PR, issue, and branch references go in the **commit
message** or the **PR description**. Discussion goes in the PR conversation. The
history of a change goes in the commit message.

How to fix a flagged comment:

1. If the comment carries a real *why*, rewrite it to state that reason directly.
   `// Fixed per review: avoid crash` becomes `// Players can be empty before the server responds`.
2. Otherwise delete it.
3. Move any PR, issue, or branch reference into the commit message or PR description.

Not a problem: color values like `#FF6200EE`, KDoc links like `[CanvasState]`,
file paths in comments (`see shared/.../Protocol.kt`), and Markdown files.

## 3. Kotlin, Compose, and Ktor practice (Must fix or Suggestion)

- **State hoisting:** composables take state and callbacks as parameters; the
  screen or ViewModel owns the state.
- **Side effects:** no network calls, logging, or state changes directly in a
  composable body; use `LaunchedEffect`, `DisposableEffect`, or event callbacks.
- **Resources and theme:** user-facing text in `strings.xml`; colors, fonts, and
  shapes from the theme (`MaterialTheme.colorScheme`, `Theme.kt`), not hard-coded
  values.
- **Previews:** new composables have a `@Preview` when practical.
- **Kotlin idioms:** `val` over `var`, data classes for plain data, `when` over long
  `if` chains, null-safety (`?.`, `?:`) over `!!`.
- **Routes:** route handlers stay short and call into classes that do the work.

## 4. Readability (usually Suggestion)

- Names say what something is or does (`submitGuess()`, not `doIt()`).
- Functions do one thing; long ones are split.
- No dead code, commented-out blocks, leftover `println`/`Log.d` debugging, or
  `TODO`s without a note on who and when.
- Comments explain *why*, not what.
- Formatting matches the rest of the file (Android Studio: Code ▸ Reformat Code).

## 5. Tests (Suggestion, or Must fix when logic is untested and risky)

- New logic outside the UI (game rules, scoring, parsing, server state) has a unit
  test.
- Suggest a specific first test: its name, the setup, and the expected result.

## How serious is it?

| Label | Use when |
| --- | --- |
| Must fix | It breaks, crashes, fails a check, breaks a project rule (including the code-comment rule), or leaks a secret. |
| Decision | Two or more reasonable designs exist and the choice affects other code or teammates. |
| Suggestion | The code works and follows the rules, but could be clearer, simpler, or safer. |
| Nice work | Something done well that others should copy. |
