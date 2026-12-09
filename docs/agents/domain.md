# Domain Docs

How the engineering skills should consume this repo's domain documentation when exploring the codebase.

This repo diverges from the skill defaults in one place: **ADRs live in `docs/decisions/`, not `docs/adr/`.** Everywhere a skill says `docs/adr/`, read and write `docs/decisions/`.

## Before exploring, read these

- **`AGENTS.md`** at the repo root — the single root agent guide covering the four core principles, semantic coding rules not mechanically enforced by build tools, verification commands, and ADR governance.
- **`GLOSSARY.md`** at the repo root (does not exist yet — see below).
- **`docs/decisions/`** — read ADRs that touch the area you're about to work in. Start from `docs/decisions/index.md`, which lists every ADR with its current status (including `Superseded by NNNN`) and date.
- **JEP 467 `///` Markdown Javadoc in code** — layer `package-info.java` files, core production types (Aggregate Roots, ports, adapters, configuration assembly), and `ArchitectureTest` are the sole detailed Single Source of Truth for architectural contracts, invariants, and naming conventions. Treat a documented contract violation the same way you'd treat a contradicted ADR.

If `GLOSSARY.md` doesn't exist, **proceed silently**. Don't flag its absence; don't suggest creating it upfront. The `/domain-modeling` skill (reached via `/grill-with-docs` and `/improve-codebase-architecture`) creates it lazily when terms actually get resolved.

## File structure

Single-context repo. One root `AGENTS.md`, one `GLOSSARY.md` at the root, one ADR directory, and code-level `///` Markdown Javadoc across the hexagonal modules:

```
/
├── AGENTS.md                             ← single root agent guide (principles, semantic rules, workflow)
├── GLOSSARY.md                           ← not created yet; /domain-modeling adds it when needed
├── docs/decisions/
│   ├── index.md                          ← the ADR index (authoritative status table)
│   └── NNNN-kebab-case-title.md          ← accepted ADRs (strictly immutable once merged)
└── korConverter/                         ← 6 Gradle modules (hexagonal); package-info.java & type /// Javadoc
```

The 6 Gradle modules (`domain`, `application`, `adapter-bot`, `adapter-persistence`, `configuration`, `boot`) are architectural layers of a **single** bounded context — a Discord 영타→한글 converter bot — not separate contexts. Don't split them into per-context `GLOSSARY.md` files.

## ADR immutability & superseding

- **Merged ADRs are strictly immutable.** Once an ADR (`docs/decisions/NNNN-*.md`) has been accepted and merged to the default branch, **never modify that file** — neither its body nor its `## Status` header (historical paths and context must remain intact).
- **Superseding a decision:** When an existing architectural decision must change, write a new sequentially numbered ADR (`docs/decisions/NNNN-kebab-case-title.md`) that explicitly declares the replaced record (`Supersedes: <previous-number>`), and update **only** the status column of the replaced row in `docs/decisions/index.md` to `Superseded by NNNN`.

## Writing a new ADR

- Number sequentially from the highest existing file in `docs/decisions/`.
- Filename: `NNNN-kebab-case-title.md`.
- **Always update `docs/decisions/index.md`** in the same change — the index is the entry point and authoritative status table; a stale index makes an ADR invisible or its status misleading.
- When superseding an earlier ADR, include `Supersedes: <previous-number>` in the new ADR (`NNNN-kebab-case-title.md`) and update the superseded ADR's status column in `docs/decisions/index.md` to `Superseded by NNNN` without editing the merged ADR file.
- This repo has `/docs:adr` (Nygard format) and `/docs:madr` (MADR 4.0) skills; prefer them over hand-rolling the structure.

## Use the glossary's vocabulary

When your output names a domain concept (in an issue title, a refactor proposal, a hypothesis, a test name), use the term as defined in `GLOSSARY.md`. Don't drift to synonyms the glossary explicitly avoids.

If the concept you need isn't in the glossary yet, that's a signal — either you're inventing language the project doesn't use (reconsider) or there's a real gap (note it for `/domain-modeling`).

Until `GLOSSARY.md` exists, `AGENTS.md` and the layer `package-info.java` `///` Markdown Javadocs are the binding vocabulary and naming contract.

## Flag ADR conflicts

If your output contradicts an existing ADR, surface it explicitly rather than silently overriding (and follow the Supersede protocol above — never edit the merged ADR file):

> _Contradicts ADR-0002 (jOOQ generated code location) — but worth reopening because…_
