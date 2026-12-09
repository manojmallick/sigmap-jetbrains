<div align="center">

# SigMap — JetBrains Plugin

### AI context engine for IntelliJ IDEA, WebStorm, PyCharm, GoLand and all JetBrains IDEs

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/31109-sigmap--ai-context-engine?label=JetBrains%20Marketplace&color=7c6af7&logo=jetbrains)](https://plugins.jetbrains.com/plugin/31109-sigmap--ai-context-engine)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/31109-sigmap--ai-context-engine?color=blue&logo=jetbrains)](https://plugins.jetbrains.com/plugin/31109-sigmap--ai-context-engine)
[![Rating](https://img.shields.io/jetbrains/plugin/r/rating/31109-sigmap--ai-context-engine?color=brightgreen)](https://plugins.jetbrains.com/plugin/31109-sigmap--ai-context-engine)
[![Release](https://img.shields.io/github/v/release/manojmallick/sigmap-jetbrains?color=7c6af7&label=release)](https://github.com/manojmallick/sigmap-jetbrains/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)
[![Node ≥18](https://img.shields.io/badge/node-%E2%89%A518-brightgreen?logo=node.js)](https://nodejs.org)

**80.4% retrieval hit@5 · 95.3% average token reduction · 38 languages · Zero npm deps**

</div>

---

## What is SigMap?

SigMap extracts a compact **signature map** of your entire codebase — function names, class hierarchies, exported types, interfaces — and writes it to `.github/copilot-instructions.md` automatically. Every AI coding assistant reads that file as its first-message context.

This plugin brings SigMap directly into JetBrains IDEs with a live health grade in the status bar, one-click regeneration, and auto-refresh.

```
Before SigMap: "I don't know your codebase — can you share some files?"
After SigMap:  "I can see your AuthService, UserRepository, 47 API routes…"
```

---

## What's new in v5.0

- **SigMap Workbench** — Ask, Changes, Explore, Health, and Verify sections in the SigMap tool window
- **Diff review** — review the working tree, staged files only, or a branch against a chosen base
- **Architecture explorer** — browse module summaries and key files
- **Workspace health** — review doctor checks, the health score, CLI version, and MCP setup
- **Editor actions** — ask about selected code, explain a file, inspect impact, and verify Markdown plans or AI answers
- Requires SigMap CLI v8.90.0 or later for the complete Workbench
- IDE compatibility extended through 2026.3

---

## Features

| Feature | Description |
|---|---|
| **Health Status Bar** | Live grade A–F, tokens, reduction + age (`SigMap: B · 945 tok · 91% ↓`); click for the action menu |
| **SigMap Ask tool window** | Search by code symbol or path → ranked files with query-matched signature previews → double-click to open |
| **Regenerate Context** | Tools → SigMap → Regenerate Context or `Ctrl+Alt+G` — cancellable, instant status refresh |
| **Open Context File** | Opens the first available generated context file for Copilot, Claude, AGENTS, Cursor, Windsurf, or Gemini (offers to generate when missing) |
| **Settings** | CLI path, health-probe cadence, and optional Changes review base ref |
| **View Roadmap** | Opens the SigMap docs in your browser |
| **Auto-refresh** | Age updates every 60 s; the CLI health probe runs only on context change (or per your configured cadence) |

### Health grades

| Grade | Age | Meaning |
|:---:|---|---|
| **A** | < 1 hour | Fresh — AI has full context |
| **B** | 1–6 hours | Good |
| **C** | 6–12 hours | Aging — regenerate soon |
| **D** | 12–24 hours | Stale |
| **F** | > 24 hours | Expired — regenerate now |

---

## Installation

### JetBrains Marketplace (recommended)

1. **Settings** → **Plugins** → **Marketplace**
2. Search **SigMap**
3. Click **Install** → restart IDE

Or open the marketplace page directly:
[plugins.jetbrains.com/plugin/31109-sigmap--ai-context-engine](https://plugins.jetbrains.com/plugin/31109-sigmap--ai-context-engine)

### Manual (.zip)

1. Download `sigmap-X.Y.Z.zip` from [Releases](https://github.com/manojmallick/sigmap-jetbrains/releases)
2. **Settings** → **Plugins** → ⚙️ → **Install Plugin from Disk…**
3. Select the ZIP → restart IDE

---

## Requirements

| Requirement | Details |
|---|---|
| **JetBrains IDE** | 2024.1 – 2026.3 (IDEA, WebStorm, PyCharm, GoLand, RubyMine, …) |
| **Node.js** | 18 or higher |
| **SigMap CLI** | v8.90.0 or later for the full v5 Workbench; install with npm install -g sigmap or npx sigmap |

---

## Usage

### Regenerate context

**Status bar** — click the `SigMap: X` widget → **Regenerate Context**  
**Keyboard** — `Ctrl+Alt+G` (Windows/Linux) / `Cmd+Alt+G` (macOS)  
**Menu** — Tools → SigMap → Regenerate Context

### SigMap Workbench

Open the SigMap tool window for five workflows:

- **Ask** ranks files and prioritizes signatures that match the query; code symbols and paths produce the strongest matches.
- **Changes** reviews the working tree (staged, unstaged, and non-ignored untracked files), staged files only, or a branch against a chosen base; double-click a finding to open its file.
- **Explore** browses architecture modules and their key files.
- **Health** displays CLI version, health score, doctor checks, and MCP status, with actions to regenerate or open context and copy the MCP command.
- **Verify** checks a selected plan or AI answer against the indexed project and lists findings with double-click navigation to their source lines.

Right-click in the editor for Ask About Selection, Explain Current File, Show File Impact, Verify Plan, or Verify AI Answer. The Health tab can copy the generic MCP server command. Configure the optional branch review base in **Settings → Tools → SigMap**.

### CLI commands (terminal)

```bash
sigmap                   # generate once
sigmap ask "auth flow"   # query-focused context
sigmap validate          # check coverage
sigmap judge             # score answer groundedness
sigmap --watch           # auto-regenerate on save
```

---

## Configuration

Place `gen-context.config.json` in your project root:

```json
{
  "srcDirs": ["src", "lib"],
  "exclude": ["node_modules", "dist"],
  "maxTokens": 6000,
  "secretScan": true
}
```

Full reference: [manojmallick.github.io/sigmap/guide/config](https://manojmallick.github.io/sigmap/guide/config)

---

## Benchmark

| Metric | Value |
|---|---:|
| Retrieval hit@5 | **80.4%** (105 tasks / 18 repos) |
| Honest grep-agent baseline | 45.6% → **92.8%** (2.04× lift) |
| Overall token reduction | **95.3%** (average across 21 repos) |
| Prompt reduction | **44.4%** (2.84 → 1.58 prompts/task) |
| Task success proxy | **61.9%** |
| Languages supported | **38** |

Benchmark ID: `sigmap-v8.90-main` · Date: 2026-12-09

---

## Troubleshooting

**"gen-context.js not found"**  
→ `npm install -g sigmap` or `npm install sigmap` in your project root

**Status bar not appearing**  
→ Restart the IDE after installation

**Context file not detected**  
→ The plugin looks for `.github/copilot-instructions.md`, `CLAUDE.md`, `.cursorrules`, `.windsurfrules` — ensure at least one exists

---

## Development

Requires JDK 17. The project uses Kotlin and the IntelliJ Platform Gradle plugin.

```bash
./gradlew runIde           # start a sandbox IDE with the plugin loaded
./gradlew test             # run the unit tests
./gradlew buildPlugin      # build the installable zip into build/distributions/
./gradlew verifyPlugin     # check compatibility against the supported IDE range
```

Source layout (`src/main/kotlin/com/sigmap/plugin/`):

| File | Role |
|---|---|
| `HealthStatusBar.kt`, `HealthStatusBarFactory.kt` | Status-bar widget showing the grade, tokens and age |
| `SigMapProcess.kt`, `GenContextLocator.kt` | Locate and spawn the SigMap CLI with the IDE's shell environment |
| `RegenerateAction.kt`, `OpenContextFileAction.kt`, `ViewRoadmapAction.kt` | Menu and status-bar actions |
| SigMapQuery.kt, SigMapCli.kt, SigMapToolWindowFactory.kt, SigMapWorkbenchPanel.kt | Ranked retrieval and the five-tab Workbench |
| `SigMapSettings.kt`, `SigMapConfigurable.kt` | Settings page (Tools, SigMap) |
| `SigMapContextListener.kt` | Watches the context file and refreshes the status bar |

Plugin metadata is in `src/main/resources/META-INF/plugin.xml`; the version and compatibility range are in `build.gradle.kts` and `gradle.properties`. Add user-visible changes to [CHANGELOG.md](CHANGELOG.md).

### Releasing

Pushing a tag that starts with `jetbrains-v` (for example `jetbrains-v5.0.0`) runs `.github/workflows/release.yml`, which sets the plugin version from the tag, checks it, then builds, verifies and publishes the plugin to the JetBrains Marketplace. The build reads these environment variables, which must exist as repository secrets: `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD`, `PUBLISH_TOKEN`.

---

## Links

| | |
|---|---|
| 📖 Docs | [manojmallick.github.io/sigmap](https://manojmallick.github.io/sigmap/) |
| 🔌 VS Code extension | [github.com/manojmallick/sigmap-vscode](https://github.com/manojmallick/sigmap-vscode) |
| 🖥 CLI / core | [github.com/manojmallick/sigmap](https://github.com/manojmallick/sigmap) |
| 🐛 Issues | [github.com/manojmallick/sigmap-jetbrains/issues](https://github.com/manojmallick/sigmap-jetbrains/issues) |
| 📦 npm | [npmjs.com/package/sigmap](https://www.npmjs.com/package/sigmap) |

---

<div align="center">

MIT © 2026 [Manoj Mallick](https://github.com/manojmallick) · Made in Amsterdam 🇳🇱

</div>
