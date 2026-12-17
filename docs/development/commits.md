# Commit guidelines

Rules for writing commit messages in this project. They follow [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/) and the usual Git conventions, so history stays readable, searchable and usable for changelogs and versioning.

Commit messages are written in English. The scopes and the ADR path are derived from the project architecture. Adjust them as the project evolves.

Related documents: [Local setup](setup.md), [Testing](testing.md).

## Format

```text
<type>(<scope>)[!]: <description>

<body>

<footers>
```

- The header is required. The body and footers are optional, but add a body whenever the reason for the change is not obvious from the diff.
- Separate the header, body and footers with one blank line.
- `!` after the type or scope marks a breaking change.

## Types

- `feat`: new behavior visible to users or API clients. Triggers a minor version bump.
- `fix`: bug fix. Triggers a patch version bump.
- `perf`: change that improves performance without changing behavior.
- `refactor`: restructuring without changing behavior and without fixing a bug.
- `test`: add or change tests only.
- `docs`: documentation only, including ADRs.
- `build`: build system, Maven configuration and dependencies.
- `ci`: continuous integration configuration.
- `chore`: maintenance that fits none of the above and changes no production code.
- `revert`: reverts a previous commit.

A breaking change of any type triggers a major version bump.

## Scopes

The scope names the part of the system the commit changes. Use one scope per commit. If a change spans several scopes, it is probably more than one commit. Omit the scope only for changes that are truly global.

- `fingerprinter`: prompt canonicalization and chained block hashing.
- `prefix-index`: radix tree, eviction and invalidation.
- `load-tracker`: load reservation and release.
- `admission`: slots, queue, deadlines and load shedding.
- `routing`: routing policies and the cost function.
- `health`: health prober, backend lifecycle and circuit breaker.
- `use-case`: request orchestration (`RouteRequestUseCase`).
- `api`: inbound HTTP and SSE adapter.
- `backend-client`: `llama-server` client and stream relay.
- `observability`: metrics, traces and logs.
- `config`: configuration properties and Spring profiles.
- `bench`: benchmark harness and workloads.
- `adr`: architecture decision records.
- `deps`: dependency changes, used with the `build` type.

## Header rules

- Use the imperative mood, as if completing "This commit will...": `add`, `fix`, `remove`, not `added`, `fixes` or `fixing`.
- Start the description in lowercase and do not end it with a period.
- Keep the whole header under 72 characters, ideally under 50.
- Say what the commit achieves, not which file it touches.
- Never use vague words alone (`update`, `changes`, `stuff`, `improvements`).

## Body rules

- Explain why the change is needed and what behavior it has, not how the code works. The diff shows how.
- Wrap lines at 72 characters.
- Mention relevant trade-offs, constraints and alternatives that were rejected.
- For a bug fix, describe the symptom and the cause.
- For a performance change, say what was measured and how, referring to the benchmark or profile, and do not claim numbers that were not measured.
- Bullet points are fine for listing distinct effects.

## Footers

Footers use Git trailer syntax, `Token: value`, one per line, after a blank line.

- Issue or ticket: `Closes #42` closes the issue when merged. `Refs #42` links without closing.
- ADR: `ADR: docs/adr/0003-cost-function-units.md` links the decision record that justifies the change. Use it whenever the commit implements or depends on an ADR, and create the ADR in the same pull request if the change introduces a new architectural decision.
- References: `Refs: <url>` for papers, upstream issues or documentation that informed the change, for example the technical specification references. Use one line per reference.
- Breaking change: `BREAKING CHANGE: <what breaks and how to migrate>`. Also add `!` to the header.
- Revert: `Refs: <sha>` or the "This reverts commit" line that Git generates.

## Commit practices

- One logical change per commit. A reader should be able to describe it in one header.
- Keep each commit buildable, with its tests. Do not commit code that breaks `./mvnw test`. See [Testing](testing.md).
- Include the tests and documentation for a change in the same commit as the change.
- Do not mix refactoring, formatting or dependency upgrades into a feature or fix. Make separate commits.
- Clean the history before opening a pull request. Use `git commit --amend` for the last commit and `git rebase -i` for older ones, and squash fixup and WIP commits.
- Never rewrite commits that are already pushed to a shared branch.
- Never put secrets, credentials, tokens, real prompts or customer data in a commit message, test fixture or diff. This follows the project's privacy rule that prompt content must never appear in logs or in the index.
- Write the message in the editor by running `git commit` without `-m`, so the body is easy to write. Use `-m` only for one-line messages.

## Good examples

Feature with an ADR link and references:

```text
feat(fingerprinter): compute chained xxh3 hashes over 256-byte blocks

Split the canonical prompt bytes into 256-byte blocks and hash each one
with the previous hash, h[i] = xxh3(h[i-1] || block[i]). Two prompts now
share block hashes only while their beginnings are identical, which is
what the prefix index needs to find reusable cache.

Hashing bytes instead of tokens avoids a tokenization round trip on the
hot path. Blocks only approximate token prefixes, so a wrong match costs
latency and never correctness.

Closes #12
ADR: docs/adr/0002-byte-blocks-for-prefix-hashing.md
Refs: https://arxiv.org/abs/2312.07104
```

Bug fix describing symptom and cause:

```text
fix(load-tracker): release each reservation at most once

A client cancellation racing with a normal completion released the same
reservation twice, driving the backend's active decode count negative
and making it look idle to the routing policy.

Move each reservation through reserved, decoding and released states
with atomic transitions, so a second release is a no-op.

Closes #31
```

Performance change that points to its evidence:

```text
perf(prefix-index): avoid allocation on the lookup path

Reuse a per-thread cursor instead of creating an iterator for every
node visited. JMH allocation profile of the lookup benchmark no longer
shows per-node garbage.

Refs #44
```

Test that states what it validates:

```text
test(prefix-index): compare the radix tree with a naive model

Add a jqwik property that applies random record, lookup, evict and
invalidate operations to the radix tree and to a naive implementation
with the same budget, LRU and TTL rules, and asserts identical lookup
results.

Refs #18
```

Documentation recording a decision:

```text
docs(adr): record decision on routing cost units

Define remainingPrefill, pendingPrefill and activeDecodes in a common
unit so the alpha, beta and gamma weights are comparable, and set the
default values.

Refs #9
```

Breaking change:

```text
feat(health)!: fail startup when no backends are configured

The router previously started with an empty backend list and answered
every request with 503. Fail fast instead, so a misconfiguration is
caught at deploy time.

BREAKING CHANGE: the application no longer starts without at least one
configured backend. Add a backend to the configuration before upgrading.
```

Dependency and CI changes:

```text
build(deps): add resilience4j for per-backend circuit breakers

Refs #21
```

```text
ci: run jcstress tests on a nightly schedule
```

Refactor and revert:

```text
refactor(admission): extract queue deadline calculation

Move the wait estimation into its own method so the early rejection
and the Retry-After header use the same value.
```

```text
revert: feat(routing): add cache-only policy

This reverts commit <sha>.

The policy selected a single backend for every request on the shared
system prompt workload and saturated it. Reintroduce it together with
the load guard described in the ADR.

Refs #52
```

## Bad examples

- `fix stuff`: no type, no scope, no information. Say what was fixed and where.
- `update`: says nothing about what changed or why.
- `WIP` or `wip: more changes`: unfinished work does not belong in shared history. Squash it before the pull request.
- `Fixed the bug.`: past tense, capital letter and period, and it does not say which bug. Use `fix(load-tracker): release each reservation at most once`.
- `feat(index): add index`: the description repeats the scope and explains nothing.
- `feat: Added routing policies, fixed the health prober and updated the docs`: three changes in one commit and in the past tense. Split it into one commit per change.
- `feat(prefix-index): add the radix tree with LRU eviction, TTL expiry, epoch invalidation and the per-backend block budget and also lock handling for concurrent writes`: the header is far too long. Keep it under 72 characters and move the detail to the body.
- `fix(api): handle null`: no hint of what was null, why, or what happens now.
- `chore: refactor load tracker`: wrong type. A refactor is `refactor(load-tracker): ...`.
- `fix(api): reject request with body "summarize the contract for client X..."`: puts prompt content in the message. Never include prompts or customer data.
- `Merge branch 'main' into feature`: noise. Rebase the branch on main instead of merging main into it.
- A `feat` commit that also reformats unrelated files and bumps dependencies: the real change is lost in the noise and cannot be reverted cleanly.
