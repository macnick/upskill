# UpSkill

UpSkill is a Kotlin/Spring Boot learning-path app that analyzes a developer’s current skills and goals, identifies skill gaps, and generates a personalized study plan. It validates AI-generated plans, tracks progress, replans missed work, and falls back to deterministic scheduling if the language model fails.

**Go beyond your stack** — Kotlin 2.4 on Spring Boot 4.2, Gradle Kotlin DSL, Java 21, Spring Data JDBC, H2.

UpSkill turns a developer's real skill profile into a learning path for a goal they have not reached
yet. It reads a curated skill taxonomy and step catalog, works out what is missing, cleared and
outright required, and asks a language model to order the gap into a path — each step carrying why
it is next for *this* learner. The model is never trusted with the result: every answer is parsed,
checked against eleven rules, repaired where it fell short, and replaced by a deterministic planner
when it cannot be trusted, with the choice visible as a `source` flag on every response. Progress,
re-planning after missed days, and a second agent that argues about step order all run on top of
the same stored path.

## The five capabilities, and where they live

| Capability | Endpoint | What it does |
|---|---|---|
| Skill profile | `POST /api/profiles` · `GET /api/profiles/{id}` · `GET /api/profiles` | Stores self-assessed skills (id, level 1–5, years) plus a goal (type, label, target skill ids, minutes per day). |
| Gap analysis | `GET /api/profiles/{id}/gaps` | Partitions the curriculum into `required`, `known`, `skippable` and `missing`, each step with a reason, walking the skill graph from the profile. |
| Learning path | `POST /api/profiles/{id}/path` · `GET /api/profiles/{id}/path` | Generates (or re-generates, progress and all) and reads back the ordered path: per-step minutes and origin, totals, `estimatedDays`, `source` = `AI` or `FALLBACK`, and a `notice` when the model was not used. |
| Progress check | `POST /api/profiles/{id}/path/steps/{stepId}/complete` · `GET /api/profiles/{id}/progress` · `POST /api/profiles/{id}/replan` | Marks steps DONE (idempotent, 409 while prerequisites are TODO), reports percent / next step / blocked steps, and re-plans pace and order after missed days. |
| Agent feature | `POST /api/profiles/{id}/path/reorder-proposal` | Argues about the order: given `{stepId, newPosition}`, the model returns a verdict and an explanation, and an ACCEPT is applied and persisted. |

Supporting reads: `GET /api/skills` and `GET /api/goals` (taxonomy for the UI). Everything is served
as JSON under `/api/*` plus one static page at `/`; `/actuator/health` answers for liveness.

## How the agent feature works

- **Grounded prompt.** The model is never asked from memory. The user message carries the learner's
  skills *by taxonomy name* ("Java (id 75)", never a bare number), the goal, and a closed list of
  candidate step ids with titles, prerequisites and minutes — the `missing` set only, with cleared
  steps listed separately as the only ids eligible for skipping.
- **A schema stated exactly once.** The system message defines the role, the hard rules, and the
  literal JSON shape (`{"steps":[{stepId, why, estMinutes}],"skipped":[{stepId, reason}]}`), and the
  request also sets `response_format: json_object` at temperature 0.2. The schema is repeated in the
  prompt because `json_object` guarantees parseable JSON, not the right keys.
- **Validation before anything is used.** The reply is found with a brace-balancing scan (so markdown
  fences and surrounding prose are tolerated), parsed into all-nullable DTOs that cannot throw, then
  checked by `AiPlanValidator`: ids must exist in the catalog and come only from `missing`, no
  duplicates, skips only from cleared steps and each with a non-blank reason, no step both scheduled
  and skipped, prerequisites in order, estimates within the catalog's own bounds, non-empty unless
  nothing is missing. Every defect is reported with the step id and a sentence.
- **One retry, then stop.** A defective answer is asked again exactly once with the full problem list
  appended ("Your previous answer had these problems: …"). A provider that never answered is not
  asked again at all — only a bad answer can be improved by being corrected. Two model requests per
  generation, never a third; one INFO log line per run records `source`, `llmCalls` and duration.
- **Omitted steps are repaired, not punished.** A plan that leaves work out is not a violation, so it
  is kept: the omissions are merged in and the whole result goes through a topological sort, so the
  model's ordering survives wherever the prerequisite graph allows it and never breaks it. Merged
  steps are marked `ADDED` and counted in a `notice`. Minutes always come from the catalog, never
  from the model's estimate, so one step never costs two amounts.
- **Fallback is a first-class answer.** A transport failure, an unusable second answer, or no API key
  at startup all land on `FallbackPathPlanner` — same shape, topologically ordered, `source =
  FALLBACK` and a `notice` like "AI planner unavailable, used rule-based plan: …". `LlmClient` never
  throws: every outcome is `Success(text)` or `Failure(reason, kind ∈ TIMEOUT | HTTP_ERROR | EMPTY |
  UNREACHABLE)`, and the UI shows a "Fallback plan" badge instead of an error. Timeouts are real and
  configured (5s connect / 60s read; transport retries zero, because the planner — which can act on
  a failure — owns the only retry).

## Installing it

You need **a JDK 21** and nothing else: the Gradle wrapper downloads Gradle 9.9.3 itself, there is
no database to install (H2 runs in-process), and there is no frontend build step — the page is one
static HTML file.

```bash
git clone <this repo> && cd UpSkill
java -version              # 21.x; the build pins a 21 toolchain
./gradlew check            # first run also downloads Gradle and the dependencies
```

If your default JDK is not 21, point Gradle at one: `export JAVA_HOME=…/openjdk@21/…` for a shell,
or `org.gradle.java.home=…` in `gradle.properties` for good. On Windows, use `gradlew.bat`.

## Running it

The only configuration is which model to call. All three are optional:

```bash
export LLM_BASE_URL=…      # OpenAI-compatible root; default https://openrouter.ai/api/v1
export LLM_API_KEY=…       # bearer token; blank (or absent) means fallback-only mode
export LLM_MODEL=…         # default meta/muse-ember-1.1:free
./gradlew bootRun          # API + page at http://localhost:8080/
```

or if you have a local .env file:

```bash
set -a
source .env
set +a
./gradlew bootRun
```

Use `--args='--server.port=8081'` if 8080 is taken. These are read from the **environment** — the
service does not load a `.env` file — so export them in the shell you launch from, or set them in
your IDE's run configuration. `OPENROUTER_API_KEY` is accepted in place of `LLM_API_KEY`.

No key is a supported state, not a broken one: the app starts, logs one WARN, and every path comes
back `FALLBACK`. Without a datasource URL you get in-memory H2, so a normal run starts empty and
leaves nothing behind.

Without the Gradle wrapper, an executable jar works the same way:

```bash
./gradlew bootJar && java -jar build/libs/UpSkill-0.0.1-SNAPSHOT.jar
```

```bash
./gradlew check            # ktlint + detekt + tests
```

**Demo profiles.** `./gradlew bootRun --args='--spring.profiles.active=demo'` seeds one persona —
a Python developer with three years of backend work targeting Kotlin + Spring Boot at 30 min/day —
into a *file* database (`./upskill.mv.db`, gitignored) so a half-completed path survives a restart,
and prints a deep link `http://localhost:8080/?profile=00000000-0000-0000-0000-000000000015` to open
directly; seeding is idempotent. Adding `demo-offline` points the transport at a port nothing
listens on with a one-second timeout, so the fallback can be shown on cue.

## Four decisions worth knowing

- **`RestClient`, not Spring AI.** One dependency, `spring-boot-starter-webmvc`, speaks the
  OpenAI-compatible endpoint I already target; Spring AI would add a provider abstraction, its own
  model classes and its failure vocabulary between me and a single `POST /chat/completions`. The
  abstraction this project needed was not "which LLM library" but "what happens when the LLM
  misbehaves", and that lives in `LlmClient`/`LlmResult` — a small seam I own and can exhaustively
  test — rather than in a framework's retry layer.
- **Package by feature.** `skills/profile`, `gap`, `path`, `progress`, plus `llm` and `catalog`. Each
  feature holds its service, DTOs and errors together, with an `api` sub-package for controllers and
  `persistence` for entities and repositories where it stores anything; `skills/config` (advice,
  bean wiring, demo seeder) is the only shared code. A reviewer can read `gap/` without opening
  `path/`, and deleting a feature is a directory, not an archaeology dig through `controller/`,
  `service/` and `dto/` layers.
- **MockK + springmockk over Mockito.** Kotlin is the language under test: `mockk` stubs `final`
  classes and functions without a mocking-agent workaround, and `@MockkBean` lets a `@WebMvcTest`
  slice replace exactly one bean. `PathServiceFailureTest` goes further and stays honest by keeping
  the planner, parser, validator, both catalogs, the gap analysis and H2 real and substituting only
  the model — with a hand-written fake, because seven scripted scenarios are a queue and a counter,
  not a mock.
- **Sealed `LlmResult`.** `complete()` returns `Success(text)` or `Failure(reason, kind)` and never
  throws, so every caller `when`s over a closed set the compiler checks, instead of guessing which
  exception type a flaky provider might raise. The kinds are deliberately coarse — a caller
  decides *fall back* or *tell the user*, never a transport class — and `reason` is safe to show,
  which keeps the fallback notice and the logs honest.

Decisions are logged with full reasoning in [.worklog/README.md](.worklog/README.md), one entry per
`Dn`, each linked from a commit trailer.
