# Work log

Record the decisions that shaped your solution, and why you made them. Pick real choices you had to weigh, not every small step. Judges and reviewers read this alongside your code, demo and agent files.

Keep it short: a few lines per field is enough. Don't put your name or other personal details in this file.

## Linking decisions to your git history

Every decision must be traceable in your commits. Follow these three rules:

1. **Give each decision an ID**: `D1`, `D2`, `D3`, and so on, in the order you make them.
2. **Log it when you make it.** Add the entry to this file in the same commit as the first code that carries the decision out, or in an earlier commit. Don't write the log at the end.
3. **Tag every commit that carries the decision out** with a trailer on the last line of the commit message:

   ```
   Add retry wrapper for outbound HTTP calls

   Decision: D4
   ```

   A commit that carries out more than one decision gets one trailer line per decision.

Don't squash, rebase or force-push your history, because that removes the link between this log and your code.

Check your links before you submit:

```
git log --grep="Decision: D4" --oneline
git log --oneline -- .worklog/README.md
```

The first command should list the commits for that decision. The second should show this file growing over the five days, not appearing in one commit at the end.

## About your build

| | |
|---|---|
| Stack you built in | Kotlin 2.4 on Spring Boot 4.2, Gradle Kotlin DSL, Java 21, H2 |
| Interface (API, CLI, UI, other) | REST API + minimal Mustache web UI |
| Coding agent(s) and model(s) | GitHub Copilot in VS Code |
| LLM used in the agent feature | OpenRouter (`nvidia/nemotron-3.5-lightning:free` by default) behind an `LlmClient` interface, deterministic fallback |
| Extensions built, if any | none yet |

## Decisions

Copy the block below once per decision.

### Title of the decision

- **When:** day 1, 2, 3, 4 or 5
- **Area:** for example architecture, data, testing, tooling, interface, agent setup
- **Context:** what problem or question you faced
- **Options considered:** the alternatives you weighed, at least two
- **Choice:** what you went with
- **Why:** the reasons, including trade-offs you accepted
- **Agent's role:** what you asked your coding agent to do here, and where you steered, corrected or overruled it
- **Commits:** short hashes of the commits tagged `Decision: D1`, filled in as you go
- **Looking back:** would you decide the same way? What would you change with more time?

---


### D1. Spring Data JDBC instead of Spring Data JPA

- **When:** day 1
- **Area:** architecture, data
- **Choice:** Spring Data JDBC.
- **Why:** the domain is a fixed set of aggregates (profile, path, steps) that we always load whole and never lazily traverse, so JPA's dirty tracking, caching and proxying are overhead and a source of surprises in Kotlin (no-arg constructors, open entity classes). JDBC gives explicit SQL and obvious reads.
- **Options considered:** Spring Data JPA; Spring Data JDBC.
- **Agent's role:** the agent compared the two against our access patterns and recommended JDBC; I accepted after checking it did not cost us anything the SPEC needs.
- **Commits:** `22284c3`
- **Looking back:**

---

### D2. Build on Kotlin 2.4.10 so detekt runs at all

- **When:** day 1
- **Area:** tooling
- **Context:** adding detekt to `check` failed outright. detekt 1.23.8 (last stable) is built against Kotlin 2.0.21 and refuses to run on 2.4.x; the detekt 2.x line (plugin id `dev.detekt`) is built against Kotlin 2.4.10 and checks the compiler version exactly, so it also rejected our 2.4.21.
- **Options considered:** drop detekt; force the older compiler onto detekt's detached classpath; move the project to the Kotlin version detekt supports.
- **Choice:** Kotlin 2.4.10 project-wide, with detekt 2.0.0-alpha.7.
- **Why:** forcing the version on detekt's configuration alone did not hold — the Kotlin Gradle plugin re-aligns every Kotlin artifact. Pinning one supported combination keeps `./gradlew check` honest with a single version. Cost: an alpha detekt, and being a patch version behind Kotlin.
- **Agent's role:** the agent read detekt's Gradle docs, tried the documented `resolutionStrategy` fix (it failed), then proposed the downgrade; I chose it over disabling detekt because a linter that does not run is worse than an alpha one.
- **Commits:** `22284c3`
- **Looking back:**

---

### D3. Lowercase base package `com.proxify.upskill`

- **When:** day 1
- **Area:** tooling, architecture
- **Context:** the Initializr scaffold used `com.example.UpSkill`, which ktlint rejects (package names must be lowercase) and which also duplicated the class name.
- **Options considered:** keep it and disable the ktlint rule; rename.
- **Choice:** renamed to `com.proxify.upskill`.
- **Why:** conforming is cheaper than carrying a rule suppression, and the package stops clashing with the class name by case alone.
- **Agent's role:** agent flagged the conflict and asked; I picked the name.
- **Commits:** `22284c3`
- **Looking back:**

---

### D4. Stay on Spring Boot 4.2 instead of the checklist's 3.x

- **When:** day 1
- **Area:** tooling, architecture
- **Context:** the verification checklist asked for Spring Boot 3.x, but the scaffold I was handed is 4.2.0.
- **Options considered:** downgrade to 3.5.x to match the checklist literally; stay on 4.2.0.
- **Choice:** stay on 4.2.0.
- **Why:** the scaffold, HELP.md and the split starter names (`spring-boot-starter-webmvc`, `tools.jackson`) are all Boot 4 idioms; a downgrade means reverting to `com.fasterxml` Jackson and un-splitting starters for no functional gain, and I would rather spend the five days on the features. Trade-off: less familiar APIs, and slightly thinner community examples.
- **Agent's role:** the agent flagged the mismatch instead of silently downgrading and asked; I confirmed staying.
- **Commits:** `22284c3`
- **Looking back:**

---

### D5. Validate the taxonomy once, at construction

- **When:** day 2
- **Area:** architecture, data
- **Context:** the taxonomy is a tree of ~100 nodes that every later feature (gap analysis, path ordering) traverses repeatedly. Bad data — a duplicate id, a dangling `parent_id`, a cycle — must not turn those traversals into infinite loops, and the checklist demands `require` checks for all three.
- **Options considered:** validate inside the loader and hand back a raw list; validate on each query; validate once in a factory that returns an indexed, immutable view.
- **Choice:** private constructor plus `SkillTaxonomy.of(skills)`, so an instance cannot exist unless it is a valid forest, and it carries its own id and child indexes.
- **Why:** one validation path, and queries get map/list lookups instead of re-walking the tree. A raw list would let an unvalidated taxonomy leak into callers, and per-query checks pay the cost thousands of times to protect against a mistake made once. Trade-off: a tiny construction-time memory overhead for the indexes.
- **Agent's role:** the agent proposed the factory and the private constructor; I asked it to drop `!!` and `check` in favour of `require` per the repo conventions, and to name the traversal helper something other than `next` (a Kotlin soft keyword that broke compilation).
- **Commits:** `511a760`
- **Looking back:**

---

### D6. Learning steps as data files, with `equivalentSkillIds` as the skip mechanism

- **When:** day 2
- **Area:** data, architecture
- **Context:** the gap analysis and path planner need a curriculum for Kotlin (124) and Spring Boot (80) on top of the taxonomy. Hardcoding steps in Kotlin would make the content impossible to reorder or extend without touching code, and the SPEC's differentiator ("skip what you already know from another language") needs a machine-readable way to say *why* a step is already satisfied.
- **Options considered:** (a) define steps as Kotlin DSL objects; (b) keep steps in JSON and resolve skip rules by name matching at query time; (c) JSON step and goal files loaded into validated value objects, with each step declaring taxonomy ids whose mastery makes it skippable.
- **Choice:** (c). `catalog/steps.json` (41 steps) and `catalog/goals.json` (5 presets) sit next to `skills.json`; `StepCatalog.of(steps, taxonomy)` indexes them and rejects unknown skill references.
- **Why:** content and code change at different speeds during the five days, and a JSON catalog lets me retune the curriculum without recompiling. Passing the taxonomy into `of` validates step→skill references at construction, so a typo in a JSON id fails a test rather than producing a silently unskippable step. `equivalentSkillIds` reuses existing taxonomy ids instead of inventing a second vocabulary. Trade-off: three files that must stay consistent, mitigated by the load tests.
- **Agent's role:** I asked the agent to produce the catalog; it generated the 41 steps programmatically and validated id uniqueness, prerequisite reachability, cycle-freeness and level ordering in Python before writing Kotlin, so bad data never reached the source tree. Its first cycle check was a BFS with a shared visited set, which reports false cycles on diamonds; the agent caught that itself and rewrote it as Kahn's topological sort, since a prerequisite DAG legitimately contains diamonds. I checked its claims twice and had it re-run `./gradlew check` before accepting that the suite was green.
- **Commits:** `a9848c1`
- **Looking back:**

---

### D7. One row per profile, with the assessments in a JSON column

- **When:** day 3
- **Area:** data, architecture
- **Context:** a profile is a goal plus a handful of self-assessed skills. Following D1 (Spring Data JDBC) I had to pick a table shape, and the obvious relational one is a `skill_profile` row with an `assessment` child table. The aggregate is never queried by skill, never partially updated and always read whole, and it is small (single-digit to tens of assessments).
- **Options considered:** (a) parent table plus a child table per assessment, mapped with `@MappedCollection`; (b) single row with the assessments serialised as JSON and the goal's target ids as CSV; (c) JPA with `@ElementCollection` (rejected with D1).
- **Choice:** (b). `skill_profiles` holds the goal inline, `goal_target_skill_ids` as CSV and `skills_json` as a JSON column, and `ProfileRepository` maps to and from the domain type itself.
- **Why:** every read of an aggregate costs one row and zero joins, so the child table buys nothing and adds a second table plus a position column to maintain. It also keeps the domain the sole owner of the aggregate: the entity is a flat row, and validation lives in the domain types rather than being re-implemented per child row. Trade-off: I cannot index or query individual assessments in SQL. If a later feature needs "which profiles know Kotlin", that becomes a new decision (a projection table then, not a rewrite).
- **Two traps this ran into:** the service assigns the id, so Spring Data treats the entity as already persisted and `save` issues an UPDATE against zero rows — the repository calls `JdbcAggregateTemplate.insert` explicitly instead. And Spring Data JDBC quotes identifiers while H2 folds unquoted names to upper case, so `schema.sql` declares every identifier quoted or nothing matches at runtime.
- **Agent's role:** the agent proposed the single-row shape and the explicit `insert`; I asked it to keep both traps in code comments so the next reader does not "simplify" them back into bugs. It found the H2 quoting failure only by running the integration test, which is why the slice is not considered done until `./gradlew check` is green.
- **Commits:** `35742cd`
- **Looking back:**

---

### D8. `RestClient` for integration tests, not `TestRestTemplate`

- **When:** day 3
- **Area:** testing, tooling
- **Context:** the end-to-end test needs an HTTP client against a random port. In Boot 3 `@SpringBootTest(webEnvironment = RANDOM_PORT)` exposed a `TestRestTemplate` bean for free; in Boot 4 that auto-configuration is gated behind `@AutoConfigureTestRestTemplate`, so autowiring failed with a missing bean.
- **Options considered:** (a) add the annotation and keep `TestRestTemplate`; (b) `WebTestClient`; (c) plain `RestClient` built from `@LocalServerPort`.
- **Choice:** (c), with responses read as JSON trees (`ParameterizedTypeReference<Map<String, Any?>>`) instead of deserialising into the response DTOs.
- **Why:** the repo rule is RestClient and never RestTemplate, so keeping the client on the RestTemplate lineage for tests only would be the one place the codebase contradicts itself, and `WebTestClient` pulls in the reactive stack we deliberately left out of Boot (no WebFlux). Reading the responses as trees means the assertions test the JSON contract the UI actually receives rather than coupling the test to our own DTO classes, which would also require Boot's Jackson converters to be registered in the test client. Trade-off: assertions read `body["goalLabel"]` instead of `body.goalLabel`, which is slightly less type-safe.
- **Agent's role:** the agent hit the missing-bean failure, inspected the Boot 4 `resttestclient` jar rather than guessing at an import, and proposed RestClient; I chose the tree-shaped assertions so the test pins the wire format.
- **Commits:** `35742cd`
- **Looking back:**

---

### D9. Gap analysis: level 3 as the mastery bar, taxonomy ancestors as free coverage

- **When:** day 3
- **Area:** gap analysis, domain
- **Context:** capability 2 has to say, without calling an LLM, which curriculum steps a profile still needs. The profile stores self-assessed levels 1-5 and the taxonomy stores "narrower than" edges, so two levers decide the answer: how good you have to be to count as knowing something, and whether knowing a narrow skill counts as knowing the broader one above it.
- **Options considered:** for the mastery bar, (a) level 3 of 5, (b) level 4 ("professional"), (c) no bar - any rating counts. For coverage, (d) only the exact skill the step targets, (e) reuse `SkillTaxonomy.covered`, so Spring Boot also implies Java, (f) treat any rating of a related skill as coverage.
- **Choice:** (a) plus (e), with `equivalentSkillIds` (D6) as the separate mechanism that lets a *different* skill cover a step. A step is `known` when its own target skill is covered, `skippable` when only an equivalent is covered, and `missing` otherwise.
- **Why:** level 3 reads as "I can work in it unsupervised", which is the honest point at which sitting through a beginner step is a waste of an evening; a lower bar skips too much and a higher one makes the tool look useless to experienced developers who are only switching language. Ancestor widening is not a choice so much as the meaning of the taxonomy: rating Spring Boot 4 and being told to learn Java is the single most embarrassing output this feature could produce. Keeping equivalents separate from ancestors matters because they are a *catalog* judgement (`Python` covers a Kotlin collection step) rather than a *taxonomy* fact, and it produces a different, more useful reason string. Trade-off: the level-3 bar is a constant, not a setting; if playtesters disagree it should become a per-profile knob, which is a new decision.
- **Reasons are domain output.** `GapStep(stepId, reason)` rejects a blank reason in its `init`, so "every item has a human-readable reason" is structural rather than a test that could be forgotten. Reasons are written by a dedicated `GapReasons` helper that quotes the *specific* assessment that fired a rule (`You rate Spring Boot (implies Java) 4/5`) instead of listing every skill that could have. `required` is phrased from the goal ("Your goal targets Kotlin") rather than from the learner, so a step can appear in `required` and `known` at once without the two sentences contradicting each other.
- **Purity:** `GapAnalysisService` holds no mutable state and touches nothing but the taxonomy, the catalog and the profile it is given, so all ten tests are plain constructor calls - no storage, no clock, no mocks. `GET /api/profiles/{id}/gaps` recomputes on every call and persists nothing, which keeps the result honest when the catalog files change.
- **One spec case could not be written literally:** "empty-skills profile returns everything missing" is impossible because `SkillProfile` requires at least one assessed skill (a profile with no skills carries no information). Rather than weaken that invariant, the test uses the weakest profile the type allows - a single rating below the bar - which produces the same outcome: `known` and `skippable` empty, `missing` equal to `required`.
- **Reality check on the data:** neither Kotlin (124) nor Spring Boot (80) has any children in the current taxonomy, so expanding a goal into descendants is a no-op for the flagship goal and the 35 required steps are exactly the steps that target 124 or 80. The descendant rule is still correct and tested (JavaScript does expand to TypeScript); it is this taxonomy that is shallow.
- **Agent's role:** the agent wrote the rules, the reason wording and the tests, and insisted on running the analysis against the real 41-step catalog rather than a fixture - which is how the "no descendants under Kotlin" surprise surfaced before it could look like a bug in the endpoint. I asked for the reasons to name skills, because "already covered" is only convincing when it says which skill covered it.
- **Commits:** `d57ec4e`
- **Looking back:**

---

### D10. Fallback path order: pruned prerequisite graph, catalog position as the tie-break

- **When:** day 3
- **Area:** path planning, algorithms
- **Context:** gap analysis says *what* is missing but not *in what order*. A path has to obey `prerequisites`, and the 41-step catalog is ordered beginner-to-advanced rather than topologically, so the two orders genuinely conflict. The planner also has to state a duration, which only the learner's `minutesPerDay` can turn into days.
- **Options considered:** for ordering, (a) trust catalog order and hope it respects prerequisites, (b) topological sort with an arbitrary ready set, (c) topological sort with ties broken by catalog position. For prerequisites the learner already has, (d) treat them as unsatisfied placeholder steps, (e) treat them as satisfied and drop the edge. For the output, (f) full step objects or (g) step ids plus totals.
- **Choice:** (c) + (e) + (g). Kahn's algorithm with the ready set as a priority queue keyed on catalog index; edges kept only where both ends are `missing`; the path is step ids, with skipped steps carried as the gap analysis' own `GapStep` values so the reasons survive.
- **Why (c) and not (b):** a deterministic tool must give the same answer twice without a cache, and "ties broken by catalog order" only means something if the ready set is kept in a defined order - `HashSet` iteration would let the output drift between runs while every assertion still passed. Catalog index is unique per step, so there is never a genuine tie and no second tie-break is needed. Why (e): a step the learner knows, one the catalog lets them skip, and one the goal never asked for are all done as far as ordering is concerned; emitting known steps as placeholders would put content in the path the learner must not do. Pruning to missing-to-missing edges is also what makes the sort safe - removing nodes from a DAG cannot create a cycle, so there is no stall to handle (the `check` on the result size is a tripwire, not a branch). Why (g): the catalog is the single source of step content; duplicating titles and URLs into the path invites the two to disagree.
- **What running it revealed:** plain catalog order is *not* a valid path. 14 of 41 steps have a prerequisite that appears later in the catalog (e.g. `kotlin-collections-basics` at position 5 needs `kotlin-functions-and-lambdas` at position 8), and the topological sort moves 25 of the 41 positions. Had I eyeballed the fixture instead of running the real catalog, option (a) would have looked fine and shipped a path that tells people to learn collections before lambdas. The independent reimplementation in the worklog session was what confirmed the 25 moves were the sort working rather than a bug.
- **Day math:** `ceil(totalMinutes / minutesPerDay)` in integer arithmetic, computed as `(total + perDay - 1) / perDay`. Rounded *up* because telling someone a 2.1-day path takes 2 days under-sets the commitment; `minutesPerDay` is bounded to 5..480 by `LearningGoal`, so the divisor can never be zero and no guard is needed.
- **No endpoint in this slice:** the brief caps this feature at a pure function plus `@Component`. The path will be exposed once the model-planned planner exists, so both planners can share one controller and one `source` decision instead of inventing a route now that the next step has to bend.
- **Agent's role:** the agent proposed Kahn with a priority queue over the naive DFS ordering, and insisted on testing against the shipped catalog rather than only a synthetic fixture - which is what surfaced the 14 out-of-order prerequisites. It also caught that `GapResult` carries lists a caller could hand over in any order and made the output independent of input order, then proved it with a test that reverses every input list and asserts the same path.
- **Commits:** `fec709e`
- **Looking back:**

### D11. Path storage: one row per profile, storing only what is specific to the learner

- **When:** day 3
- **Area:** path persistence, API
- **Context:** a generated path has to survive a restart, and the API has to answer "what is my path" without the client tracking an id. A path is an ordered list of steps that will grow a per-step `status` next (progress checks), and each step already has title, minutes, prerequisites and links sitting in the step catalog. What to persist, and where the path's identity comes from, both had to be decided before the progress feature could be built.
- **Options considered:** for identity, (a) a path id the client must remember, (b) the profile id *is* the path key, one current path per profile. For shape, (c) one row per step, (d) one row per profile with the step list as JSON (extending D7). For content, (e) snapshot the full step (title, minutes, resources) into the row, or (f) store only per-learner state (`why`, `status`) and join the rest from the catalog on read.
- **Choice:** (b) + (d) + (f). `skill_paths` is keyed by `profile_id`, so `POST/GET /api/profiles/{id}/path` needs no path id; steps and skips are JSON columns; each step persists just its id, its gap-analysis reason and its status.
- **Why (b):** for a five-day product a profile has one current path, and making the client carry a second identifier to answer "what should I be doing" is self-inflicted. Re-planning overwrites, which is exactly right for a "path" and wrong only if history is wanted - that becomes its own table and its own decision. Why (d): same reasoning as D7 (a path is always read whole, never queried step-by-step) and it keeps the two tables one pattern apart rather than two. Why (f): title, minutes, prerequisites and links belong to the catalog and are already injectable; storing them duplicates them and lets them rot out of sync when a catalog edit lands. Only `why` is stored even though it is computed, because it is the surviving record of *this learner's* gap analysis - the profile can change underneath, and "why is this in my path" needs an answer.
- **POST semantics:** POST recomputes from the profile and returns it, and every step starts TODO. A stored path is never patched in place, so it cannot drift from the profile that produced it; the cost is that re-planning after partial progress is currently lossy. That is acceptable now, and progress-preserving re-planning is the obvious next decision (match old statuses onto retained step ids, drop statuses for steps that fell out).
- **Two traps the D7 row already taught:** the aggregate id is assigned by the caller, so `template.save` cannot tell new from existing - the repository deletes then inserts. And `schema.sql` must quote every identifier or H2's case folding means the generated SQL never matches.
- **Test that would otherwise be missing:** `PathRepositoryTest` round-trips a `DONE` status through H2 and asserts equality. Every other test in the feature would still pass against a repository that reset statuses to TODO on read, and progress is the one thing a path stores that cannot be recomputed - so this is the test that pins persistence, not the endpoint tests.
- **Agent's role:** the agent proposed storing only per-learner fields after noticing the catalog is a bean already available at read time; I agreed because a path that snapshots catalog fields would need a migration every time the catalog changes. It insisted on the `DONE` round-trip test before the feature was called done, which is what makes me confident the next step starts on solid ground.
- **Commits:** `e6e5402`
- **Looking back:**

### D12. Progress gates on prerequisites inside the path, not on the whole catalog

- **When:** day 3
- **Area:** progress, API semantics
- **Context:** marking a step DONE is trivial on its own; deciding *when* it may be marked is not. Every step has catalog `prerequisites`, but the planner deliberately drops steps the learner was cleared of or never needed (D10), so a path is a *subset* of the graph. A completion rule that ignored prerequisites would let a learner finish the capstone first and make the progress numbers meaningless; a rule that demanded every catalog prerequisite be DONE would demand statuses for steps the learner was never given.
- **Options considered:** for gating, (a) check no prerequisites, (b) check all catalog prerequisites are DONE, (c) check only prerequisites that are scheduled in this path. For the report, (d) percent rounded half-up, (e) percent floored, (f) percent floored plus an explicit `complete` flag. And for a step that is already DONE, (g) answer 409 or (h) answer 200 with unchanged state.
- **Choice:** (c) + (f) + (h). A step is completable when every *in-path* prerequisite is DONE; `percent` is `floor`, and `complete` is the only finished signal; repeating a completion is a no-op that writes nothing.
- **Why (c):** the 7/29 measurement. For a Python developer at level 4 targeting Kotlin plus Spring Boot, the path is 29 steps and **7 of them have a prerequisite that is not in the path** - five behind steps the learner was cleared of by `equivalentSkillIds` (`spring-json-serialization` behind `spring-web-controllers`, `kotlin-spring-capstone` behind `spring-restclient-outbound-calls`, and three more) and two behind steps the goal never required (`sql-foundations`, `docker-for-local-development`). Under option (b) those 7 can never be completed, so **no learner could ever reach 100%** - the capstone being permanently locked is the worst version of this bug. Option (c) is consistent with D10, which already treats off-path prerequisites as satisfied when ordering; progress and planning must use one rule or they disagree about what "ready" means.
- **Why (f) and not (d):** floor is the only rounding that keeps `percent < 100` true whenever a step is left (`done * 100 / total` cannot reach 100 while `done < total`), and 28 of 29 done therefore reads 96%, not a rounded 97%. Rounding would cross 100 before the last step on a larger path (at 199 of 200), and a report that shows 100% while it still lists TODO steps forces the client to distrust its own numbers. So `percent` is floored and `complete` carries the truth. `nextStep` is null in two different situations and `complete` is what tells them apart: `true` means finished, `false` means steps remain but none is reachable. That second case cannot occur for a planner-produced path - the graph is acyclic - but the report says so explicitly rather than leaving a bare null to be guessed at.
- **Why (h):** a POST with no body that states "this happened" is not undone by a lost response, so a retry should succeed. Returning 200 plus the unchanged path is idempotent in the HTTP sense, and skipping the write means re-completing cannot churn `updatedAt` or the row.
- **A DONE step is never reported blocked**, even if a prerequisite is somehow TODO. Status is checked before blockers. The alternative lists a step as both done and blocked, which a UI renders as a contradiction.
- **One handler for the whole family:** detekt caps a class at 11 functions and the shared `ApiExceptionHandler` was already at 10. Rather than raise the limit or split the advice (step 3 committed to *one* advice returning `ProblemDetail`), the two progress failures are `@ExceptionHandler(ProgressException::class)` with an exhaustive `when`. Both ids every response names live on the sealed base, so a third failure is a compile error until it is handled - the limit stays, and the constraint does the work.
- **Agent's role:** I wrote the strict version first and it passed all its own tests. The agent went and computed the real path for the real catalog, found the 7 locked steps, and reframed the decision as "which prerequisites are *in scope*" instead of "how do we check prerequisites". It also caught that the completion response should be the path rather than the report, because the caller's question after a POST is "did my step change".
- **Commits:** `ce6857a`
- **Looking back:**

### D13. Re-planning stores its own pace and counts only the work that is left

- **When:** day 4
- **Area:** path persistence, progress, API semantics
- **Context:** a learner who misses three days and drops from 45 minutes a day to 20 is looking at a path whose `estimatedDays` was computed for a schedule they no longer have. Re-planning has to recompute that number, and to do so it needs a pace - but the only pace on record was `profile.goal.minutesPerDay`, which is what the learner *claimed* they could commit when they created the profile. Two further questions had no answer yet: whether a re-plan edits the profile, and what the missed days themselves do to the schedule.
- **Options considered:** for the pace, (a) overwrite `profile.goal.minutesPerDay`, (b) store `minutesPerDay` on the path row and let a re-plan change only that, (c) pass the pace per request and store nothing. For the day estimate, (d) keep it as whole-path-at-profile-pace, (e) redefine it as remaining TODO minutes at the effective pace. For `missedDays`, (f) accumulate it as backlog that inflates the schedule, (g) use it only as the trigger for a "get back in rhythm" reorder plus a line in the note. For the reorder, (h) re-sort the whole remaining run by duration, (i) move the single shortest *startable* step to the front and leave the rest of the order alone. And where the result lives, (j) a new `/replans` resource, or (k) the path itself plus a `replanNote`.
- **Choice:** (b) + (e) + (g) + (i) + (k). `skill_paths` gained `minutes_per_day` and `replan_note`; `estimatedDays` now means days of *remaining* work at the path's pace; `missedDays` neither adds debt nor edits the profile; the reorder pulls one step forward; the note is persisted so `GET /api/profiles/{id}/path` shows it.
- **Why (b):** a re-plan is a change to *how* someone studies, not a correction of what they said their goal was. Overwriting the profile (a) would destroy the original commitment that produced the gap analysis, and would be a PATCH on a different resource smuggled into a POST on the path. (c) is cheaper but dishonest: `estimatedDays` is a stored column, so storing a number whose divisor was ephemeral makes the row unexplainable on the next read. Storing the pace is what makes the day count reproducible, and it is why the planner and the re-planner now share one `daysNeeded` function - two implementations of ceil division that a reader has to trust are the same is a bug waiting to be found by a client comparing two endpoints.
- **Why (e) and what it costs:** after a re-plan, "how long will this take" can only mean "how long is what is left". Keeping (d) would show 46 days of work to someone who has already done 90 minutes of it and just cut their week to 20 minutes. The accepted cost is that the field's meaning is now contextual: on a freshly generated path the TODO set *is* the whole path, so both readings agree; only after progress plus a re-plan does it describe the remainder. Documented on `PathResponse` because a client that sums `estMinutes` and divides will otherwise conclude the API contradicts itself.
- **Why (g):** the spec asks for a reorder and a note, and inventing backlog would silently invent a second scheduler. Concretely, a re-plan changes exactly three things - the order, `minutesPerDay`, `estimatedDays` - and says all three in `replanNote`, so nothing a learner sees is unexplained. This is the assumption in this step I am least sure of: a missed week arguably *should* push a deadline, and if the product wants that it should be its own decision with its own number, not a side effect of a re-order.
- **Why (i) and the D12 dependency:** a full re-sort by duration would put a 15-minute advanced step before a 60-minute foundation step and produce a path the catalog's own progression would be embarrassed by. Pulling one step forward gets the win - the next sitting ends with something finished - without touching the curriculum's ordering. "Startable" reuses D12's rule verbatim (a prerequisite is satisfied if it is DONE *or* not in the path), because the two features must agree about what "ready" means or `nextStep` and the re-planned front step disagree in the same screen. Verified live on the Python-developer path: after one step was DONE the startable TODO steps were 75/60/45/45/75 minutes, two of them tied at 45, and the tie broke on catalog position - `kotlin-sequences-and-laziness` over `spring-json-serialization` - with zero in-path ordering violations across all 29 steps.
- **DONE steps keep their index, not merely their status.** The re-ordered TODO steps are written back into exactly the slots TODO steps occupied, so the completed prefix stays readable where it was earned and `update` is a single `UPDATE` rather than D11's delete-then-insert - there is no moment in which a learner's finished steps are absent from the table. `ReplanApiIntegrationTest` pins the two facts a unit test cannot: the pace and note survive a re-read, and a refused request (out-of-range pace) leaves the stored path byte-identical.
- **No new error handling.** `ApiExceptionHandler` is at detekt's 11-function cap (D12), so a re-plan with no path reuses `PathNotFoundException` and a bad `missedDays`/pace reuses Bean Validation. Confirmed live: unknown profile → 404 `Path not found`, pace 0/481 and `missedDays` -1/400 → 400 `Validation failed`, omitted `missedDays` → 400 `Malformed request body` because the field is required and non-null.
- **Agent's role:** I accepted the agent's insistence on storing the pace rather than re-reading the profile, which is the part of this decision I would not have reached for first - my instinct was (a), and the agent's objection that it destroys the input to the gap analysis was right. It flagged `missedDays` semantics as under-specified and asked rather than inventing backlog, and it wrote the note as data derived from the same values it reports, which is what keeps the prose honest. It also measured the live reorder instead of asserting its own correctness.
- **Commits:** `448ecc9`
- **Looking back:** the stored pace is right and I would keep it. The thing I would change with more time is the semantics of `estimatedDays` itself: one field that means "whole path" until the first re-plan and "what is left" afterwards is a wart a client has to be warned about in prose. `GET /api/profiles/{id}/progress` already answers the remaining-work question in minutes (`minutesRemaining`), and a path response carrying the matching `daysRemaining` would let both questions have a field of their own, with `estimatedDays` left meaning the schedule as planned. I did not do that here because a second field that only ever differs from the first after a re-plan looked like over-engineering for a five-day API - a call I would make differently once the UI exists and displays both numbers side by side.
- **Open question for the product:** whether missed days should push a deadline at all. This step deliberately says no.

### D14. The LLM is a function that returns a value, not a call that throws

- **When:** day 4
- **Area:** llm, configuration, error handling
- **Context:** every feature after this step (path narrative, step explanations, adaptive hints) calls a remote model, and a remote model is slow, rate limited and occasionally unreachable. If the first such feature calls `RestClient` directly, so on does the second, and the retry policy, the log hygiene and the "what happens when the provider is down" answer all drift. So the client gets built now, before it has a caller, and its contract has to be right because changing it later means touching every caller. The hard question was not how to POST JSON - it is what the caller is forced to handle.
- **Options considered:** for the contract, (a) throw typed exceptions, (b) return a sealed `LlmResult` with a failure kind, (c) return nullable `String`. For the failure vocabulary, (d) one `FAILURE` kind, (e) `TIMEOUT`/`HTTP_ERROR`/`EMPTY`/`UNREACHABLE`. For retries, (f) none, (g) retry everything, (h) retry only transient kinds. For timeouts, (i) Boot's `ClientHttpRequestFactorySettings` builder, (j) `SimpleClientHttpRequestFactory` directly. For config, (k) keep `application.properties` and add keys to it, (l) move everything to `application.yml`, and for the key, (m) `LLM_API_KEY` only, (n) `LLM_API_KEY` falling back to `OPENROUTER_API_KEY`.
- **Choice:** (b) + (e) + (h) + (j) + (l) + (n).
- **Why (b) and not (a) or (c):** the deterministic planner is the product's safety net (the spec's own fallback requirement), so "the model did not answer" is a normal branch with a defined next move, not an exceptional one. Exceptions make normal branches expensive and, worse, easy to forget - an uncaught `ResourceAccessException` three layers up would surface as a 500 to a learner whose only crime was asking during an outage. `LlmResult` makes the failure visible in the caller's own type signature: `when` on it is not exhaustive until both arms are written. (c) throws away the one thing a caller needs to decide *what to do next* - a timeout is worth retrying by hand, a 400 model-name error never is. `HttpLlmClient.complete` is documented as never throwing and the last `catch` is broad *because* of that promise; the alternative was a narrower catch list that could only be kept honest by testing every SDK exception type, which is exactly the game a contract like this should not play.
- **Why (e) and not (d):** four kinds, chosen by what a caller does differently, not by what the wire looked like. `TIMEOUT` and `UNREACHABLE` are "try again", `HTTP_ERROR` is "the request or the model name is wrong or the provider is refusing us", `EMPTY` is "the provider answered and it was useless". That maps straight onto the retry rule and later onto the UI copy (a spinner that gave up vs. a configuration problem). Collapsing them into `FAILURE` would force every caller to pattern-match on prose.
- **Why (h):** retrying `HTTP_ERROR` multiplies a rate-limit or a bad-request against a provider that is already telling us no, and retrying `EMPTY` turns a malformed response into two. Only `TIMEOUT` and `UNREACHABLE` retry. `maxRetries` counts *extra* attempts (1 default = at most two calls), capped at 3 by a `require` in `LlmProperties` so a typo in an environment variable cannot make one HTTP request quietly become twenty.
- **Why (j):** verified rather than assumed - `ClientHttpRequestFactoryBuilder` and `ClientHttpRequestFactorySettings` are **not** on this classpath (Boot 4 moved/removed the Boot 3 recipe), so the documented approach does not compile here. `SimpleClientHttpRequestFactory.setConnectTimeout/setReadTimeout` is what exists. A timeout is not optional: the default is infinite, so a hung provider would hold a Tomcat worker forever. `LlmConfig` installs the factory on a `RestClient.Builder` bean rather than inside the client, which is also what lets the tests bind a `MockRestServiceServer` to that same builder.
- **Config, and why `application.yml`:** (l) - the nested placeholder `${LLM_API_KEY:${OPENROUTER_API_KEY:}}` reads legibly in YAML and the `.properties` equivalent is unreadable; there was exactly one file to convert, so consolidating now avoids two config files with overlapping ownership. `upskill.llm.*` binds to a `@ConfigurationProperties` data class with its invariants in `init`, so a bad setting fails at startup rather than on the first learner request. (n) because the project's local `.env` already carries `OPENROUTER_API_KEY` and the spec's name is `LLM_API_KEY`; supporting both costs one placeholder and spares every future contributor an undocumented rename. **Nothing secret is in the repo**: no key, no prompt text, and the defaults are non-secret base URL plus a no-cost model id.
- **Default model chosen from the live API, not from a blog post:** I listed OpenRouter's `:free` models and probed candidates with the local key. `google/gemma-4-31b-it:free` came back upstream 429; `nvidia/nemotron-3.5-lightning:free`, `meta/muse-ember-1.1:free` and `liquid/lfm-3-1.7b:free` all honoured `response_format: {"type":"json_object"}` and returned `choices[0].message.content`, so the default is the first of those. It is a default, overridable with `LLM_MODEL` - and a free tier can 429 at any time, which is precisely the case the failure kinds exist for.
- **What is deliberately never logged:** the API key, the prompts, and the provider's raw error body. Prompts will contain a learner's self-described skill gaps, and provider error bodies routinely echo back fragments of the rejected request - logging them "to help debug" would put that content in log files, and echoing a 401 body risks the auth material. So a WARN carries kind, attempt number, model and a hand-written reason ("The provider answered HTTP 429."), never the payload. Parsing is equally defensive: `choices[0].message.content` is read leniently and *any* unrecognisable shape becomes `EMPTY`, because guessing at a provider's quirks produces confidently wrong text.
- **Two bugs the tests caught, both worth recording.** (1) An off-by-one in the retry loop: a 0-based attempt counter was compared against `maxAttempts`, so `maxRetries = 1` performed *one* call and `maxRetries = 0` performed *none* - a client that silently never calls the provider passes every happy-path test. The counter now increments before the call. (2) The binding test asserted the failure message contained `max-retries`, which passed against nothing: Spring wraps `init` failures, so the property name is only in the *root cause*. `assertThat(context.startupFailure).rootCause().hasMessageContaining("max-retries")` is the assertion that actually proves the guard fires.
- **Agent's role:** I asked for the client and the agent came back having checked which timeout API this Boot version actually ships instead of writing the Boot 3 recipe from memory - that is the difference between a decision and a guess, and it is recorded here as a fact about this classpath rather than about Spring Boot generally. It also raised the yml-vs-properties question and the `OPENROUTER_API_KEY` fallback rather than picking silently, and insisted on probing the live endpoint for the default model instead of naming one it had seen in training data.
- **Commits:** `264ad81`
- **Looking back:** the sealed result is the right call and cheap - every later feature gets retry, timeout and log hygiene for free, and the two bugs the tests caught (a client that could issue zero requests, and an assertion that proved nothing) are exactly the kind this shape exposes. What I would do differently is stop `LlmProperties` from owning defaults *and* validation *and* the `configured` predicate: with a second provider in the picture that becomes a provider-registry conversation, and it would be cleaner to hand the client a `LlmTarget(baseUrl, apiKey, model)` value object with policy (timeouts, retries) in a separate `LlmPolicy`. For one provider that is speculation, so it waits.
- **Open question for the product:** whether a failed LLM call should be recorded per profile - so the app can say "your explanation is missing because the model timed out" - or left in the logs alone.

### D15. A model's plan is untrusted input, so it is parsed into nullable claims and checked before use

- **When:** day 5
- **Area:** llm, path, validation, API contracts
- **Context:** the model-planned path needs something to check its answer against. A model can name a step that does not exist, put a capstone before its prerequisite, or invent a reason to skip something the learner plainly still needs - and if the first feature that consumes model output re-derives those checks, they will be inconsistent across features and the plan that reaches a learner depends on which caller asked. So the contract and the rules are built here, before the planner that uses them exists.
- **Options considered:** for the parsed shape, (a) non-null fields with `init` guards, (b) every field nullable and no validation in the constructor. For finding the JSON, (c) a regex over fenced code blocks, (d) a brace-balancing scan that respects string literals. For rule output, (e) `List<String>`, (f) a sealed Valid/Invalid mirroring the parser, (g) a typed `AiPlanError(kind, stepId, message)`. For steps the plan drops that the learner still needs, (h) treat as an error, (i) accept silently, (j) accept and return the omitted ids separately. For blank `why`, (k) reject it like a blank skip reason, (l) allow it since only skips were specified as requiring one. For prerequisites, (m) demand every catalog prerequisite appear first, (n) only ones the plan itself schedules. For an out-of-shape reply, (o) throw, (p) return the errors with a copy of the reply attached for debugging.
- **Choice:** (b) + (d) + (g) + (j) + (l) + (n) + (p).
- **Why (b):** an untrusted document must never be able to make parsing throw. I wrote `AiSkip` with a `require(reason.isNotBlank())` first and it was wrong - the spec's *own* rule ("each with a non-blank reason") becomes an exception that escapes the validator instead of the readable error the caller needs. The same argument kills defaults: `estMinutes = 0` and "the model omitted `est_minutes`" collapse into the same value, and they are different facts - one is a formatting mistake worth reporting, the other is the model reasonably declining to guess a duration the catalog already states. Nullable fields keep the distinction, and the validator decides what is acceptable.
- **Why (d):** a fence regex handles the one case you tested. A brace-balancing scan that tracks string literals and backslash escapes handles a fence, leading prose ("Here is your plan:"), a trailing explanation, and a `}` that appears inside a `why` string, with no special cases - because all four are simply characters outside the span we want. It also refuses the trap case deliberately: for a reply of `[{...}, {...}]` the scan does *not* return the first element as if it were the plan. Doing so yields "your plan schedules no steps", which describes our misreading rather than the model's mistake, and a re-prompt built on a wrong diagnosis teaches the model nothing.
- **Why (g) and not (e) or (f):** the caller needs to branch, not read. Every `ESTIMATE_OUT_OF_RANGE` can be clamped to the catalog's own estimate while a hallucinated id needs a different prompt; with `List<String>` that branch is a string match on our own prose. `stepId` is part of the error for the same reason - a UI wants to highlight a step, not a sentence. `message` is authored at the point of detection rather than rendered from the kind, because only the checker knows which prerequisite caused the clash, and "Step 'c' comes before its prerequisite 'b'" is what makes a re-prompt actionable. (f) was rejected as a second sealed type structurally identical to the parser's, for no gain - the two functions return what they found, and only one of them has a typed vocabulary worth branching on.
- **Why (j):** a model that drops two 240-minute steps to keep a path realistic has made a judgement call, not a formatting mistake. Making it an error would mean the validator decides a shorter plan is unacceptable, which is the *caller's* policy - and the caller is the one who can compare the model's plan against the deterministic planner and pick the fairer answer. So `Valid` carries `omittedStepIds` and nobody has to guess whether an empty list means "covered everything" or "coverage is not checked".
- **Why (l):** the specification requires non-blank reasons for skips and says nothing about `why`, and I followed it literally rather than tidying the two into symmetry. It is defensible on its own terms - a skip is unjustified silence about work a learner expected, while an unscheduled step without a `why` is still a correctly ordered step - but it is the weaker call in this entry: if a path UI renders a per-step reason, a plan of nine silent steps looks broken, and I would make `why` required the moment it is displayed rather than argue the distinction again.
- **Why (n):** this is D12's rule and it has to stay one rule. The planner drops steps the learner was cleared of or never needed, so a third of the prerequisite edges in a real plan point at steps nobody was given. Demanding they appear would make those steps permanently unreachable - and would mean the AI validator and `FallbackPathPlanner` disagree about what "ready" means, which is how you get a screen where `nextStep` and the plan contradict each other.
- **One mistake, one message.** A step the catalog has never heard of reports `UNKNOWN_STEP` and nothing else; layering "not required" and "out of order" on the same hallucination turns one defect into four, and a reply that lists four ways to be wrong about one step wastes the re-prompt. Duplicates report on the second copy only, and a step that is both scheduled and skipped is reported as a contradiction rather than as "you did not clear it", because the contradiction is the more useful of the two true statements.
- **The estimate bound is the catalog's, not the validator's:** the check reads `StepCatalog.MIN_EST_MINUTES..MAX_EST_MINUTES`. A model asked for 5..240 is quoting numbers the catalog already publishes, and a second copy of those literals could drift into a validator that rejects the catalog's own steps - so one test asserts that every shipped estimate passes the bound.
- **Errors never quote the reply,** continuing D14. Jackson's message (column pointer plus a fragment of the document) is logged and not returned; a plan's text will contain a learner's self-described skill gaps, and a `doesNotContain(secret)` test pins it. The distinction the returned message *does* draw is "not well formed" versus "did not match the expected shape", because those need different fixes from the model.
- **Two things I had to get back from.** My first `AiPlanValidator` threaded `steps`, `scheduled`, `gap`, `catalog` and `position` through eight signatures; the fix was two private rule objects holding the three collaborators, which is also what brought it under detekt's 11-functions-per-class cap without raising the cap. And detekt's `MaxLineLength` and ktlint's `function-signature` can demand opposite things of the same one-line expression body; rather than suppress either, the bodies that did not fit became block bodies.
- **Agent's role:** I chose the three genuinely open questions (blank `why`, coverage, return type) rather than letting them be decided silently, and the agent argued for typed errors and for returning omissions instead of erroring on them, which is what made (g) and (j) clearly better than the literal reading. It caught its own constructor-guard mistake on `AiSkip` and explained why it broke the spec's own rule. Two things it should have caught earlier and did not: the plan-vs-catalog ordering test was first written against catalog order, which is level-then-id and *not* topological, so two tests failed for a reason unrelated to the code; and it took a third pass to notice the whole test suite built its own `JsonMapper` while production uses Boot's bean, which is why `AiPlanWiringTest` now asserts against the container - green unit tests about a mapper nobody runs would have been a bad trade.
- **Commits:** `04f8d31`
- **Looking back:** The nullable DTOs were right and cheap: no test needed a try/catch, and the validator got to own every complaint. Two things I'd change once a UI exists. `why` is allowed to be blank because the spec only asked for reasons on skips, but the moment the app renders a step, a blank `why` is an empty box on screen - making it required is then a one-line change to `SkippedStepRules`-style checking for scheduled steps, and every existing test keeps passing because the fixtures all supply it. And the three-class split (`AiPlanRules` + two private rule classes) exists only to satisfy detekt's function cap; if that loosens, re-merge them, the separation carries no domain meaning.

### D16. A model's plan keeps its own ordering, and the graph - not the model - decides where the gaps go

- **When:** day 5
- **Area:** path, llm, persistence, API contracts
- **Context:** the planner now has a model in the loop, and four things the spec left open collide in one request. What happens when a *valid* plan leaves steps out; who owns the minute figures after a second planner can disagree with the catalog; what "never more than 2 LLM calls" counts when the client already retries internally; and how a reader is told any of this happened. Each has a defensible answer and they interact: the insertion policy decides what `source` means, which decides what the notice has to say.
- **Options considered:** for omissions, (a) reject the plan and fall back, (b) append leftovers at the end, (c) splice each after its last prerequisite, (d) re-sort model steps *and* leftovers through one topological pass. For provenance, (e) nothing, (f) a single `aiAdded` boolean, (g) a three-valued `StepOrigin` (AI/ADDED/RULES) that is never null. For estimates, (h) trust the model's, (i) validate the model's and display it, (j) validate the model's and use the catalog's everywhere. For the call bound, (k) two `complete()` calls and let the client's retries multiply them, (l) two *provider requests*, by turning internal retries off in config. For which failure retries, (m) every failure, (n) only a bad answer - a provider that never replied is asked once. For the disclosure, (o) reuse `replanNote`, (p) a separate `notice` that re-planning never rewrites. And for the no-work case, (q) always ask the model, (r) skip the call when `missing` is empty.
- **Choice:** (d) + (g) + (j) + (l) + (n) + (p) + (r).
- **Why (d):** (b) is a bug wearing a shortcut - append a step that a scheduled step depends on and the path tells the learner to do `kotlin-scope-functions` before `kotlin-functions-and-lambdas`. (c) is the intuitive fix and still wrong twice over: "last prerequisite" is ambiguous once a step has two, and a chain of two omitted steps must itself be ordered, which splicing cannot express without recursion. So the model's order is expressed as a *preference* (its own indices, then the leftovers in gap order) and handed to the same Kahn sort the deterministic planner uses; the graph emits what it can and postpones the rest. That is fewer lines than the splice, cannot produce an illegal order by construction, and preserves the model's chosen sequence wherever the graph permits. Against the shipped catalog, a model answer of the first two steps yields the full 29-step path in the same order the deterministic planner would choose, with the 27 restorations tagged `ADDED`.
- **Why (g) and not (e) or (f):** "the planner chose this" and "a model was asked and something else produced this" are different claims, and `source` alone cannot say both. A boolean cannot express the rule-based path, which would have to lie about one of its steps. `RULES` is not decoration: it is what lets the UI say "this path was built from your skills and the curriculum" instead of implying a model was involved, and it is why the default on `ScheduledStep.origin` is `RULES` - a step record with no origin is a row written before this feature existed, and every one of those was produced by the deterministic planner. Reading legacy rows as `RULES` means no migration; `PathRepositoryTest` inserts one as raw JSON to prove it.
- **Why (j):** a re-plan already recomputes days from catalog minutes, and progress reports `minutesRemaining` from them. If a model's estimate were stored, the same step would cost 30 minutes on the plan screen and 45 in the progress bar after a re-plan, and no reader could tell which was stale. The model's number is still validated (5..240, the catalog's own published bound) because an absurd estimate is a signal the answer is unreliable - it just is not a number anyone is allowed to *use*. `AiPathPlannerTest` pins this: a model that claims 240 minutes for three 30/20/45-minute steps still yields a 95-minute, three-day path.
- **Why (l):** this is where two retry policies stacked into four HTTP requests. `HttpLlmClient` retries transient failures (D14), so two `complete()` calls against a timing-out provider were up to four calls - still under a loose reading of the spec, but the bound exists to cap learner latency, and a doubled timeout is the difference between a 60-second page and a two-minute one. So `upskill.llm.max-retries: 0` ships in `application.yml` and the planner owns the single retry decision. The Kotlin default in `LlmProperties` stays 1 - it is the right default for *any other* caller, and a caller that wants it can have it. `LlmPropertiesBindingTest` now asserts the shipped value is zero, so the two cannot drift silently.
- **Why (n):** a provider that returned nothing does not improve in the next second; a plan that named a step that does not exist does, once told. Retrying the first wastes the request and the learner's time, so `LlmResult.Failure` goes straight to the deterministic planner and only `Rejected` spends the retry. It also gives the notice something true to say: "AI planner unavailable, used rule-based plan: Connect timed out" rather than a generic apology.
- **Why (p):** `replanNote` and `notice` answer different questions - "what changed since this path was made" versus "how was this path made". Merging them means a re-plan erases the fact that the model never ran, or the notice misdescribes a re-plan that never happened. The split is asserted end-to-end: an AI path with insertions gets a re-plan, and the response carries both the original notice and a new note.
- **Why (r):** with nothing missing there is no order to choose, so the call buys nothing and costs a timeout. This was my call and it is the one place the flow is not "ask, then check" - the test is that zero provider calls happen, not that the plan looks right.
- **The prompt only offers what the validator accepts.** The candidate list is exactly `gap.missing`, covered steps are exactly `known + skippable`, and skills are resolved to taxonomy *names* before anything is sent - `75` tells a model nothing, "Java (id 75)" is the difference between a plausible plan and a guess. Making the id set closed turns every out-of-set id into a fact rather than a judgement, which is what D15's `UNKNOWN_STEP` rule assumes. `PromptTemplatesTest` asserts section by section that no id outside the accepted sets reaches the model. It also caught a real bug: an `if/else` inside a string concatenation silently dropped `estMinutes` and the reason from every candidate line with no prerequisites - which is precisely the shape of mistake a prompt test is good at finding and a behaviour test is not.
- **A step the model teaches anyway is taught.** The validator lets a plan schedule a step the gap called `known` (review can be worthwhile), so the adapter keeps it in the schedule and *removes it from skipped* - a response that both schedules and skips one step contradicts itself on screen. A step the model leaves out never inherits the `why` the model wrote for the step it replaced; it gets the gap analysis's own reason, which names the skill and the missing level.
- **What the live run added:** a hand-scripted stub can only prove the planner honours its own rules; it cannot show that a real provider's answer survives them. Running the shipped profile through the configured provider returned `source: AI` with all 29 steps the model's own (`origin: AI`, so nothing was inserted and no notice was shown), 6 covered steps skipped, progress reporting 2055 minutes against that plan, and the stored path reading back byte-identical - and it found nothing the automated suite had missed, which is the useful outcome of a smoke test.
- **Agent's role:** I decided the four open questions (omissions, provenance, estimates, call bound) explicitly rather than letting them be written into code, and the agent surfaced the retry-stacking conflict that made (l) necessary - I had asked for "2 calls" without noticing the client already doubled them. It argued for the union re-sort over the splice I first described, which was the better call, and it caught its own convoluted first draft of the ordering helper and rewrote it as a shared generic sort rather than defending it. Two things it got wrong first: the planner's `plan` function needed splitting to stay inside detekt's return budget, and a test helper was written as a private function *named after* the data class it built, which resolves but reads terribly.
- **Commits:** `0293487`
- **Looking back:** The union re-sort paid for itself immediately - it replaced a splice helper I had already written badly once, and it made the "omitted chain comes out base-first" case a two-line test instead of a recursion. `StepOrigin` defaulting to `RULES` was the smallest decision with the largest consequence: it turned "adds a column to stored data" into "adds a column", with no migration and no null-handling in the API. What I am least sure of is the notice-on-no-key behaviour. A learner who never configured a model sees "AI planner unavailable: No LLM API key configured", which is honest but reads like a fault when it is the default state; the alternative is a separate "AI is not configured here" notice kind, which is one more state the UI must render. Two things I would change with more time. `AiPathPlanner` and `AiPlanAdapter` are one decision split in two to keep each file's function count legal, and the split is not obvious from either name - if the planner grows a third concern, they should re-merge and detekt's cap argued about instead. And the two-call budget is a property of one request with no way to raise it per call site, so a batch endpoint that regenerates a thousand paths would want a per-request budget passed in rather than a constant.


---

## Anything else

Optional: known limitations, shortcuts you took because of the five-day window, or what you'd build next.
