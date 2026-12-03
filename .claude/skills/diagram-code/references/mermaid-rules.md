# Mermaid rules for diagram-code

Every rule here was checked against **Mermaid 10.9.1**, the version the page
template loads. Newer Mermaid syntax (for example `classDef` inside a
`classDiagram`) does not work in 10.9.1, and neither does it on older GitHub
renderers, so stick to what is below.

## Shared conventions (same as the code-review-by-sophia diagrams)

- **One `subgraph` per area**: `front-end`, `back-end`, `shared`. Give the
  subgraph an id without a dash and a quoted title:
  `subgraph backend["back-end"]`. Leave out an area with no nodes.
- **Node label = the unit, then the file name on a second line**:
  `A["LobbyScreen()<br/>LobbyScreen.kt"]`. Functions and composables get
  `()`; classes, objects and enums do not. Use the file name only, not the path.
- **Quote every label** that has punctuation: `( ) [ ] { } : ; , / . < >`.
- **Inside quoted labels**: `"` becomes `#quot;`, `#` becomes `#35;`.
  Example: `G["webSocket(#quot;/ws#quot;)<br/>Sockets.kt"]`.
- **Node ids**: short, letters/digits/underscores, never the bare word `end`,
  `graph`, `subgraph`, `class` or `style`.
- **Edge labels**: a few words, plain text. Wire message names in
  `snake_case` exactly as they appear in `@SerialName` (`turn_start`, not
  `TurnStart`), function calls with `()`.
- **At most ~20 nodes** per diagram. More than that: split by area, by flow,
  or by layer, and say how the diagrams fit together in the notes.
- **Direction**: `flowchart LR` for component/flow, `flowchart TD` for
  navigation graphs and anything with a clear top-down order.

## Change classes (only when the scope is a diff)

Use exactly these colors. They match `code-review-by-sophia`.

```
classDef added fill:#d9f2e3,stroke:#1f7a45,color:#0b2e1a
classDef modified fill:#fdf0d5,stroke:#a86b00,color:#3a2600
classDef removed fill:#fbe0e0,stroke:#b42318,color:#3d0a0a,stroke-dasharray:4 3
classDef context fill:#eef0f3,stroke:#8a919c,color:#2a2f36
```

How each diagram type takes them:

| Type | How to mark a node | Notes |
|---|---|---|
| `flowchart` | `class A,B added` or `A:::added` | Put the `classDef` lines at the end. |
| `stateDiagram-v2` | `class LOBBY added` or `LOBBY:::added` | `classDef` lines go first. Do not mark `[*]`. |
| `classDiagram` | `style Guessing fill:#d9f2e3,stroke:#1f7a45,color:#0b2e1a` | One `style` line per class. **`classDef` and `:::` are parse errors in 10.9.1.** For removed, add `,stroke-dasharray:4 3`. |
| `sequenceDiagram` | wrap the messages in `rect rgb(...)` ... `end` | Participants cannot be colored. Use `rect rgb(217, 242, 227)` added, `rect rgb(253, 240, 213)` modified, `rect rgb(251, 224, 224)` removed. Say in the notes that shaded bands are the change. |

Unchanged neighbors get `context` only when they explain the flow. In a
diagram that is not a diff, use no change classes at all.

## Per-type cheat sheet

### Component / flow

```mermaid
flowchart LR
  subgraph backend["back-end"]
    RT["configureSockets()<br/>Sockets.kt"]
    G["webSocket(#quot;/ws#quot;)<br/>Sockets.kt"]
    GS["GameServer<br/>GameServer.kt"]
  end
  subgraph shared["shared"]
    P["decodeClient() / encodeServer()<br/>Protocol.kt"]
  end
  RT -->|routing| G
  G -->|decodeClient| P
  G -->|handle message| GS
```

### Sequence (phone ↔ server messages)

```mermaid
sequenceDiagram
  participant A as Phone A
  participant R as /ws route<br/>Sockets.kt
  participant B as Phone B
  A->>R: stroke
  R-->>B: stroke (server strokeId)
  Note over R: one outbox per phone keeps order
```

- `->>` for a call or message sent, `-->>` for a reply or relay.
- Participants: `participant X as Label`. Unquoted; avoid `;` and `:` in the
  label (put `<br/>File.kt` for the file).
- `loop`, `alt` / `else`, `opt` blocks for repetition and branches that are
  in the code (`for (frame in incoming)` is a `loop`; `when (msg)` arms are
  `alt` / `else`).
- `autonumber` helps when the notes refer to steps.

### Class

```mermaid
classDiagram
  class GameRoom
  class Guessing {
    +room: GameRoom
    +startTurn() Unit
    +onChat(player, text) Unit
  }
  Guessing --> GameRoom : room
```

- Generics use tildes: `List~Stroke~`.
- `<|--` inheritance (a `sealed class` and its subclasses), `-->`
  association (a property of that type), `..>` dependency (a parameter or
  local of that type), `*--` composition when one owns the other's lifetime.
- Sealed hierarchies with many subclasses blow the node limit: show the
  parent plus the subclasses the question is about, and list the rest in the
  notes.
- Annotations: `<<sealed>>`, `<<data>>`, `<<enum>>`, `<<object>>` on their own
  line inside the class body.

### State

```mermaid
stateDiagram-v2
  state "In progress" as IN_PROGRESS
  [*] --> LOBBY
  LOBBY --> IN_PROGRESS : start_game
  IN_PROGRESS --> FINISHED : game_end
```

- State names with spaces need `state "Label" as ID`.
- Every transition needs a line of code that changes the state (an
  assignment, a `copy(state = ...)`, a `_state.value = ...`). An `enum class`
  alone is a list of states, not a state machine.

### Navigation graph

Use `flowchart TD`. One node per screen, label `HomeScreen()<br/>HomeScreen.kt`.
Edge label = the callback or action that navigates (`onCreateGame`,
`navigate("lobby")`, system back). Put the host (`MainActivity` / `NavHost`) in
the notes, not as a node, unless the question is about the host.

## Before showing a diagram

- Every node and edge is in the evidence list (file:line).
- No more than ~20 nodes.
- Labels with punctuation are quoted; no raw `"` or `#` inside labels.
- When rendering the page, the page must show the diagram, not a red
  "Mermaid could not draw this diagram" message. If you cannot open the page
  yourself, ask the user to look and tell you the error text if there is one.
