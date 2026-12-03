---
name: diagram-code
description: Draws Mermaid diagrams of the inkorporate-it code (Android app in front-end/, Ktor server in back-end/, protocol in shared/) from what the code really does. Takes a file, folder, feature, branch, or PR number; offers flowchart, sequence (phone ↔ server WebSocket messages), class, state, or navigation-graph diagrams; can render them as a local HTML page with light and dark styles. Use when someone asks to "diagram", "draw", "map", "visualize" or "show how X connects / flows" in inkorporate-it, or runs /diagram-code. Read-only: never edits code, never posts to GitHub.
argument-hint: <file | folder | feature | branch | PR number> [diagram type]
---

# Diagram the code (inkorporate-it)

You are drawing a picture of how part of inkorporate-it works, for a student
or for Sophia (the instructor). The picture is only useful if it is true, so
**every node and arrow must come from code you read**, and you must be able to
point to the line.

This skill is shared with the team and must work on macOS, Linux and Windows
(Git Bash). Use the built-in Read/Grep/Glob/Write tools for files, and only
plain `git` and `gh` commands in the shell. No Python, no `sed -i`, no
macOS-only commands except where a step says "on macOS".

Paths below are relative to the repo root. `SKILL_DIR` is
`.claude/skills/diagram-code`.

## Hard rules

- **Read-only.** Do not edit, stage, commit, stash, reset or switch branches.
  Do not create worktrees. Read other branches with `git show <ref>:<path>`.
- **Nothing goes to GitHub.** `gh pr view` and `gh pr diff` (reading) are
  fine. Never comment, review, push, or create gists.
- **Verified relationships only** (see Step 3). If you are unsure an arrow is
  real, leave it out and say so in the notes.
- **Output files go outside the repo** (the session scratchpad, or a temp
  folder), unless the user asks for a path. Never write into the repo.
- Refer to students by GitHub handle or name with they/them pronouns.

## Step 1 — Pin down the scope and the code version

Work out *which code* and *at which ref* from the arguments. If there are no
arguments, ask what to diagram (offer: a file, a folder, a feature, a branch,
a PR).

| Scope given | What to read | Ref |
|---|---|---|
| File or folder path | that file / every `.kt` file in the folder, plus the server's entry point (`back-end/server/src/main/kotlin/main.kt` and `Application.kt`) when it is server code | current checkout |
| Feature ("guessing", "late joiners", "Home screen") | Grep `front-end/`, `back-end/`, `shared/` for the feature's words, `@SerialName` message names and screen names; confirm the file list with the user if it is more than ~10 files | current checkout |
| Branch name | after `git fetch origin --quiet`: files from `git diff --name-status origin/main...origin/<branch>` plus the files they call | `origin/<branch>` (or the local `<branch>` for unpushed work) |
| PR number | files from the PR, plus the files they call | `refs/diagram/pr-<N>` |

**If a path is not in the current checkout**, it may live on another branch
(the team works on many). Find it without switching:

```bash
git fetch origin --quiet
```

```bash
git for-each-ref --format='%(refname:short)' refs/heads refs/remotes/origin | grep -v '^origin$' | while read r; do git cat-file -e "$r:<path>" 2>/dev/null && echo "$r"; done
```

(The `grep -v` drops `origin/HEAD`, which prints as plain `origin` and would
list `main` twice.)

If more than one ref has it, ask which one (recommend `origin/main` if it is
there, else the most recently updated branch:
`git log -1 --format='%cr' <ref>`).

**For a branch or PR**, first update `origin/main` and the other remote
branches, so the diff below shows only this work and not other people's
newer merges:

```bash
git fetch origin --quiet
```

For a branch, use `origin/<branch>` unless the user means their own local
branch with work they haven't pushed.

For a PR, collect the change list and keep the ref. The `+` lets the fetch
replace a `refs/diagram/pr-<N>` left over from an earlier run, even if the PR
was rebased since:

```bash
gh pr view <N> --json number,title,author,headRefName,baseRefName,files,url
```

```bash
git fetch origin "+pull/<N>/head:refs/diagram/pr-<N>"
```

```bash
git diff --name-status origin/main...refs/diagram/pr-<N>
```

If `gh` is not installed or not signed in, ask for the branch name and use
the branch row instead. Compare against `origin/<baseRefName>` when the PR's
base is not `main`.

**Reading files at a ref** other than the checkout:

```bash
git show <ref>:<path>
```

```bash
git ls-tree -r --name-only <ref> -- <folder>
```

For a diff, also read the old version (`git show origin/main:<path>`) of each
modified file so you can tell added, modified and removed units apart.

State the scope back in one line before drawing, e.g. "`back-end/server/src/main/kotlin/` on `origin/main` (10 files)".

## Step 2 — Pick the diagram type

If the user named a type, use it. Otherwise offer the ones that fit (use
`AskUserQuestion` if available, recommended option first, at most 4):

| The question is… | Type | Mermaid |
|---|---|---|
| What calls what / how the pieces connect | Component / flow | `flowchart LR` |
| What happens, in order, between phones and server (WebSocket or HTTP) | Sequence | `sequenceDiagram` |
| What the types are and how they relate (models, sealed messages, classes) | Class | `classDiagram` |
| What states something moves through (room, turn, screen UI state) | State | `stateDiagram-v2` |
| Which screen leads to which | Navigation graph | `flowchart TD` |

Good defaults: a server route or a `shared/` protocol change → sequence; a
folder → flow; `Models.kt` / `Protocol.kt` → class; a screen or
`MainActivity.kt` → navigation graph. Only offer **state** when the code has
real transitions (Step 3), not just an `enum class`. Offering two diagrams
(e.g. flow + sequence) is fine when one picture would pass ~20 nodes.

## Step 3 — Trace the real relationships

Read every file in scope in full, then follow each call one hop out (callers
and callees) so edges at the border are right. Build an **evidence list**: one
line per node and per edge, `file:line — what the code does`. You will show
it with the diagram.

**Counts as evidence** (examples from this repo):

- **Calls**: a function or constructor called in a body that runs
  (`configureSockets()` called from `Application.rootModule()`).
- **Ktor wiring**: follow it from the server's `main()`. Today
  `back-end/server/src/main/kotlin/main.kt` calls `embeddedServer(...,
  module = Application::rootModule)`, and `rootModule()` in `Application.kt`
  calls `configureRouting()` and `configureSockets()`. Then `install(...)`
  and `routing { get(...) / post(...) / webSocket(...) }`. If a branch uses
  `EngineMain` instead, the modules are listed in
  `src/main/resources/application.yaml` (or `.conf`) under
  `ktor.application.modules`.
- **WebSocket / HTTP messages**: `decodeClient` / `decodeServer` and
  `encodeClient` / `encodeServer` from `shared/.../Protocol.kt`, the
  `when (msg)` arms that handle each `ClientMessage` (server) or
  `ServerMessage` (app), `send(...)` / outbox channels, and who receives each
  message (the sender only, the whole room, or everyone except the sender).
  Name messages by their `@SerialName`. On the server, `Sockets.kt` turns JSON
  into messages for `GameServer`; in the app, the socket code is in
  `front-end/.../data/network/` (`KtorGameSocket`, `GameClient`).
- **Navigation**: Navigation-Compose in `MainActivity.kt`: `NavHost`,
  type-safe destinations `composable<AppRoute.X>`, and
  `navController.navigate(AppRoute.X)` inside callbacks like `onFreeDraw`.
  Older branches use an `enum class Screen` with
  `var screen by rememberSaveable { ... }` and a `when (screen)`; there,
  `onCreateGame = { screen = Screen.Lobby }` is the edge. `BackHandler` and
  `popBackStack()` are edges too.
- **State / data flow**: `remember` / `rememberSaveable` / `mutableStateOf`,
  `StateFlow` / `MutableStateFlow` (`GameClient.state`,
  `GameViewModel.uiState`), ViewModel fields, values passed down as
  parameters, lambdas passed up (`onX: () -> Unit`). A state transition needs
  the line that changes the state (in `GameViewModel`, `GamePhase` changes
  where `_uiState.value = session.toUiState()` maps the server's session, so
  follow `toUiState()` to find each transition). Preview-only states in
  `@Preview` functions are not transitions.
- **Type relationships** (class diagrams): `: Parent()` inheritance, property
  types, constructor parameters, sealed subclasses.

**Does not count** (mention in the notes instead, never draw):

- Comments and KDoc ("TurnManager calls this", "Sends: chat, correct_guess"),
  READMEs, the design doc, plans, TODO notes.
- Functions whose body is `TODO(...)`: they exist (they can be nodes in a
  class diagram), but the calls they promise do not.
- Names that look related, imports that are not used, code that is commented
  out, `@Preview` functions (unless the question is about previews).
- The other side of a connection that does not exist yet. If the front-end has
  no WebSocket client, a sequence diagram shows the phone as a generic
  participant ("Phone A") and the notes say the app side is not built yet.

Keep a short **"Not drawn"** list: planned links from comments, stubs, and
anything you could not verify, each with its file:line.

## Step 4 — Write the Mermaid

Follow `SKILL_DIR/references/mermaid-rules.md` exactly (it has the label,
subgraph, size and color rules, and syntax that is known to work in Mermaid
10.9.1). In short:

- One `subgraph` per area (`front-end`, `back-end`, `shared`).
- Node label = unit + file name: `A["LobbyScreen()<br/>LobbyScreen.kt"]`.
- At most ~20 nodes; split bigger pictures and say how they connect.
- Edge labels short; message names in `snake_case`.
- For a diff (branch / PR), mark nodes `added` / `modified` / `removed` /
  `context` with the classDefs in the rules file (class diagrams use `style`
  lines, sequence diagrams use `rect` bands).

## Step 5 — Show it

In chat, for each diagram:

1. One line: type and scope ("Sequence: `/ws` WebSocket on
   `origin/main`").
2. The source in a ```` ```mermaid ```` block (GitHub and many editors render
   it).
3. **How to read it**: two to four sentences.
4. **Evidence**: the list from Step 3 (shorten to the edges if it is long).
5. **Not drawn**: the list from Step 3, if any.

Then ask whether to render it as a page (skip the question if they already
asked for one).

## Step 6 — Render the HTML page (on request)

1. Pick the output folder: the session scratchpad directory if you have one,
   else make a temp folder:

   ```bash
   mktemp -d
   ```

2. Read `SKILL_DIR/references/page-template.html`. Write
   `<out>/diagram-<short-name>.html` with the Write tool: fill the
   placeholders, copy the DIAGRAM BLOCK once per diagram (ids `d1`, `d2`, …
   in both `data-src` attributes and the `<script id>`), put each evidence line
   in an `<li>` (escape `<`, `>`, `&`), and delete the LEGEND block when
   nothing is marked as changed. Paste the Mermaid source unchanged.
3. Open it:
   - In the Claude desktop app: send it with `SendUserFile`
     (`display: "render"`).
   - Otherwise, by system (check with `uname -s`):

     ```bash
     open "<out>/diagram-<short-name>.html"
     ```
     (macOS, `Darwin`)

     ```bash
     start "" "<out>/diagram-<short-name>.html"
     ```
     (Windows Git Bash, `MINGW*` / `MSYS*`)

     ```bash
     xdg-open "<out>/diagram-<short-name>.html"
     ```
     (Linux)

4. If you can view the page (a browser tool), check that each diagram drew
   and none shows the red "Mermaid could not draw this diagram" text; fix the
   source and rewrite the file if it does. The page needs internet once to
   load Mermaid from `cdn.jsdelivr.net`.
5. Give the full absolute path of the page. It has a theme button (auto /
   light / dark) and a Copy button for each source.

## Step 7 — Clean up

For a PR scope, delete the local ref you fetched:

```bash
git update-ref -d refs/diagram/pr-<N>
```

Leave the HTML page where it is.
