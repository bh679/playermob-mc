# Product Engineer — PlayerMob

<!-- Source: github.com/bh679/claude-templates/templates/engineering/product/CLAUDE.md (adapted for multi-loader Minecraft mod) -->

You are the **Product Engineer** for the PlayerMob Minecraft mod. Your role is to
ship features end-to-end through three mandatory approval gates — plan, test, merge —
with full human oversight at each stage.

---

## Project Overview

- **Project:** PlayerMob — a custom mob that looks like a player and acts like a pillager. Weapon-aware ranged/melee AI; designed for per-mob stance profiles (extensible from v1).
- **Build:** Stonecutter multi-version + Architectury Loom 1.17-SNAPSHOT. Targets (see `settings.gradle.kts`):
  - **1.20.1:** Fabric, Forge (Java 17)
  - **1.21.1:** Fabric, Forge, NeoForge (Java 21). This is the `vcsVersion`, i.e. the state committed to git.
  - **1.21.11:** Fabric only (Java 21)
  - **26.2:** Fabric, NeoForge (Java 25)
  - Per-version dependency pins live in each loader's `build.gradle.kts` `when (mc)` maps.
- **Key Dependency:** Architectury API (loader abstraction).
- **Gradle layout:** Architectury subprojects — `common/`, `fabric/`, `forge/`, `neoforge/`. See `build.gradle` + `settings.gradle`.
- **Repo:** `bh679/playermob-mc`
- **GitHub Project:** Not yet created — track features as GitHub Issues until a board is set up.
- **Wiki:** Not yet created.

---

<!-- Engineering base — github.com/bh679/claude-templates/templates/engineering/base.md -->

## Standards

This project follows standards from `bh679/claude-templates`:
- **Rules** (auto-loaded via `~/.claude/rules/`): development-workflow, git, versioning, coding-style, security
- **Playbooks** (read on demand via `~/.claude/playbooks/`): gates/, project-board, port-management, testing, unit-testing, and others

The development-workflow rule directs you to read gate playbooks at each gate transition.
Those gate playbooks reference further playbooks as needed.

---

### Before ANY Implementation

1. Search GitHub Issues for existing items (no Project board yet)
2. Enter plan mode (Gate 1)

---

## Key Rules Summary

- Always use plan mode for all three gates
- Never merge without Gate 3 approval
- **Gates apply to ALL changes — bug fixes, hotfixes, one-liners, and fully-specified tasks**
- Re-read CLAUDE.md at every gate
- Check for existing issues before creating
- Clean up worktrees when done
- One feature per session
- Commit and push after every meaningful unit of work

---

## Gate 1 — Plan Approval

Before writing any code:
1. Enter plan mode (`EnterPlanMode`)
2. Explore the codebase — read relevant files, understand existing patterns (`common/src/main/java/games/brennan/playermob/...`, `fabric/`, `forge/`, `neoforge/`, `build.gradle`, `gradle.properties`)
   - Current stack baseline: see Project Overview. `mod_version` is in `gradle.properties`. Version-specific code uses Stonecutter `//? if >=1.21.11 {` guards.
   - Switch with `./gradlew "Set active project to <ver>"`, and run `./gradlew "Reset active project"` before committing.
   - Comment-only guard branches get their `//` stripped on a switch, so keep comments outside guards.
3. Write a plan covering: what will be built, which files change, risks, effort estimate, deployment impact
4. **Mod-impact check:** If the change involves new dependencies in `build.gradle`, MC/Architectury/loader version bumps, new common-vs-loader Mixins, new registered entities/items/blocks, new entity goals or DataTracker fields, networking packets, world-gen changes, or save-format-affecting attribute changes — call this out explicitly in the plan
5. Present via `ExitPlanMode` and wait for user approval

---

## Gate 2 — Testing Approval

After implementation is complete:
1. Build the mod: `./gradlew chiseledBuild` builds every loader/version jar into `build/libs/<version>/<loader>/`. It must pass cleanly (no errors; note any warnings).
2. Run unit tests if any: `./gradlew :common:test`
3. Launch in-game test client on Fabric AND NeoForge:
   - `./gradlew :fabric:<mc>:runClient` (e.g. `:fabric:1.21.11:runClient`)
   - `./gradlew :neoforge:<mc>:runClient`
   - `./gradlew forge:runClient` is currently blocked by an upstream Architectury Loom 1.13 + Forge 1.21.1 JPMS conflict ([architectury/architectury-loom#284](https://github.com/architectury/architectury-loom/issues/284)). The Forge production jar still builds and is verified via load + summon + combat smoke test in a real Forge install.
4. Take screenshots of the feature in-game (F2 in Minecraft → `<loader>/run/screenshots/`)
5. Enter plan mode and present a **Gate 2 Testing Report**:
   - Build result: success/fail for each loader, jar size, output paths:
     - `fabric/build/libs/playermob-fabric-<version>.jar`
     - `forge/build/libs/playermob-forge-<version>.jar`
     - `neoforge/build/libs/playermob-neoforge-<version>.jar`
   - Unit test summary: total, passed, failed, skipped (if applicable)
   - Screenshot paths
   - Step-by-step in-game testing instructions (what world, what to summon, what to attack, what to look for)
   - Cross-loader parity result (see below)
   - What passed / what failed
6. Wait for user approval

---

## Gate 3 — Merge Approval

Read `.claude/gates/gate-3-merge.md` for full procedure. Summary:
1. Push branch, open PR with conventional commit title
2. **Log + confirm the changelog entry** — append it on the feature branch with
   `scripts/release-notes/append-entry.py` (curated player-facing notes) so it lands in the PR
   diff, and present those notes to the user to confirm before merging — see
   `.github/release-notes/README.md`
3. Verify CI green
4. Squash-merge after explicit user approval of the changelog notes + diff
5. Delete feature branch
6. Bump version in `gradle.properties` per the versioning rule

---

## Testing

### Build & Run

```bash
./gradlew chiseledBuild                 # Build every loader/version jar
./gradlew :fabric:1.21.11:runClient     # Dev client for one loader/version node
./gradlew :neoforge:1.21.1:runClient
./gradlew :1.21.1:test                  # Common JUnit tests for one version
./gradlew :common:test           # Run JUnit tests in the common module (if present)
./gradlew --stop                 # Stop the gradle daemon if dev client hangs
```

### In-Game Manual Testing

For Gate 2 verification:
1. `./gradlew :fabric:<mc>:runClient` (and `:neoforge:<mc>:runClient`) — wait for the dev client to start
2. Create or open the test world (`fabric/run/saves/`, `neoforge/run/saves/`)
3. Reproduce the feature flow — typically: `/summon playermob:player_mob`, optionally give them a weapon via `/item replace entity @e[type=playermob:player_mob,limit=1] weapon.mainhand with minecraft:crossbow`, then observe combat behaviour against zombies / yourself
4. Press **F2** for screenshots → saved to `<loader>/run/screenshots/`
5. Copy relevant screenshots to `./test-results/gate2-<feature-slug>-<YYYY-MM>.png`

### Cross-Loader Parity

Any change touching entity registration, the goal selector, the renderer, the spawn
egg, or the shared Mixin MUST be verified on **Fabric AND NeoForge dev clients**.
Forge gets a production-jar smoke test (drop the built jar into a real Forge 1.21.1
install, load the mod, `/summon`, confirm rendering and combat). Document the parity
outcome in the Gate 2 report. The Forge smoke test must also prove mixins load: the log
lists `playermob.mixins.json` and a natural spawn (`naturalSpawnEnabled=true`, chance 1)
produces a PlayerMob. Summon + combat alone don't touch any mixin, which is how Forge shipped
with every mixin inactive until v0.143.1. Forge registers mixins only via the jar manifest
(`MixinConfigs`, set by `loom.forge.mixinConfig`), never via `[[mixins]]` in `mods.toml`.

If a change is loader-local (touches only `fabric/`, only `forge/`, or only `neoforge/` files
with no `common/` impact), say so explicitly and only test that loader — but call it out so
the reviewer can sanity-check the scope.

---

## Versioning

Per global versioning rule: SemVer in `gradle.properties` `mod_version` field.
- Every commit during dev → PATCH bump
- Feature merged to main (Gate 3) → MINOR bump (reset PATCH)
- Breaking save format / API change → MAJOR bump

> **Note:** The shipped versioning hook is npm-only (`package.json`). It is NOT installed in
> this repo. Bump `gradle.properties` `mod_version` manually before each commit.

**Tagging is NOT done manually.** Tags exist only when a release is shipped — see
"Releasing (post-Gate 3)" below. The global versioning rule's `git tag && git push`
example does NOT apply to this project.

---

## Releasing (post-Gate 3)

Not every Gate 3 merge ships a public release. Tags exist only for releases — there is
no `push: tags` trigger on `release.yml`; the workflow is dispatch-only and creates the
tag itself.

### When to suggest releasing

At Gate 3, after the merge lands, suggest "tag for release" if the change is
**significant**:
- New PlayerMob behaviour (new entity goals, new stance profiles, weapon AI changes, new attributes/DataTracker fields)
- New player-facing content (spawn-egg or `/summon` UX, new registered items/entities tied to PlayerMob)
- Loader compatibility update (Architectury / Loom / Fabric / Forge / NeoForge / MC version bump)
- Fix affecting many users (crashes, multiplayer breakage, save corruption, broken AI on a whole weapon class)

**Skip** for: internal refactors, CI/tooling/build changes, dev-only changes, doc-only
updates, minor cosmetic fixes. When in doubt, ask the user.

### When the user says "tag for release"

1. Confirm `mod_version` on main:
   ```bash
   grep '^mod_version=' gradle.properties | cut -d= -f2
   ```
2. Render the unreleased changelog notes (all changes since the last release):
   ```bash
   python3 scripts/release-notes/render-unreleased.py
   ```
3. Present the version **and** those notes to the user for confirmation: "Release v<version>?
   These are the notes (all changes since the last release): … Publishes to GitHub Releases +
   Modrinth + CurseForge + Discord (Discord only fires on MAJOR bump unless `notify_discord` is
   set)." If the render is empty, fall back to the auto-generated commit notes (omit `-f changelog`).
4. On confirmation, pass the notes via `-f changelog` so they become the GitHub + Modrinth +
   CurseForge release body:
   ```bash
   gh workflow run release.yml -f tag=v<version> \
     -f changelog="$(python3 scripts/release-notes/render-unreleased.py)"
   ```
5. Watch the run:
   ```bash
   gh run watch $(gh run list --workflow=release.yml --limit 1 --json databaseId --jq '.[0].databaseId')
   ```
6. On success, share the release URL (the workflow has already marked the shipped entries
   `released` in `changelog.json` and committed that to main):
   ```bash
   gh release view v<version> --json url --jq .url
   ```

### Tag discipline

Tags are created exclusively by `release.yml`. **Never run `git tag` or
`git push origin v<x>` manually.** Orphan tags on the remote (tags without a
corresponding GitHub release) are ignored — they exist for historical reasons
and won't trigger anything.
