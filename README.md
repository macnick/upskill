# Go beyond your stack  

**Build learning paths in an unfamiliar stack**

This repo contains the info to get you started with this challenge and submit your solution.

Questions go to the [#hackathon-2026](https://proxify.slack.com/archives/C0CM2646JDD) channel in the network Slack.

## Your distance and stacks

Your distance (close, medium, or far) and available stacks are on your dashboard in the Proxify Hackathons app. Pick one stack for your solution and start building with it.

## In this repo

- **`README.md`**: the one you and your agents are reading now.
- **`skills.json`:** the skill graph, a simplified version of Proxify's skill taxonomy.
- **`.worklog/README.md`:** the work log template.
- **`STACK_TIERS.md`:** the stack tiers table, showing the stacks in each distance for every home stack.

Clone this repo, then copy these files into your own new repository and build there. You can't push to this one. Your first commit in your own repository comes after kick-off.

## What you need

You need git and a coding agent signed in with your own account.

**Never keep a secret.** No keys, tokens or `.env` values in your repo, your logs or the data your service stores.

## The five core capabilities of your solution

All five core capabilities must be shown working on screen in your demo.

| Capability | It must |
|---|---|
| Skill profile | Store skills, levels, experience and goal (a role, a project or a new stack) of users. |
| Gap analysis | List the skills missing for the goal, starting from the skill graph. Additional skills can be added or removed. |
| Learning path | Show the path to achieve the missing skills. |
| Progress check | Tell when a step is done, what comes next, and what happens if the path changes. |
| Agent feature | Show how the use of LLM/agent changes the experience. |

Judges score every entry the same way. Your video must show the five core capabilities working. Then we score how idiomatic your code is in the stack you built in, and how well your agent feature works, including when an LLM call fails.

## Extensions

Done with the five core capabilities? Go further with features of your own, and show each one in your video. Extensions don't add points, but if two shortlisted entries are tied, the one with more extensions wins.

## Interface and running it

- Any interface works: API, command line or UI.
- Your README explains how to run it locally.

The service is a single Spring Boot application that serves both the JSON API and a one-page UI:

```bash
./gradlew bootRun
```

Then open <http://localhost:8080/>. Without a database configuration Boot hands out an in-memory H2,
so every launch starts empty. An LLM is used only if `LLM_BASE_URL`, `LLM_API_KEY` (or
`OPENROUTER_API_KEY`) and `LLM_MODEL` are set in the environment; when they are not, or when the
provider does not answer well, the plan is produced by the rule-based planner and the UI says so.

## Running the demo

Two profiles exist so that a recording can start from a working screen instead of a form.

**The seeded persona** — a Python developer with three years of backend work moving to Kotlin and
Spring Boot:

```bash
./gradlew bootRun --args='--spring.profiles.active=demo'
```

Boot finishes by printing the one link worth opening:

```
Demo persona "Kotlin + Spring Boot backend": 4 assessed skill(s), goal at 30 min/day,
  path of 29 steps (2055 minutes, ~69 days), source FALLBACK.
Demo page: http://localhost:8080/?profile=00000000-0000-0000-0000-000000000015
```

That link opens the page with the persona's gaps, path and progress already on screen. The persona is
stored in a **file**, `./upskill.mv.db`, not in memory, so a half-completed path survives a restart and
a second take of the recording starts where the first one stopped. The profile id is fixed for the same
reason: the link above is the link tomorrow. Seeding is idempotent — a second boot logs
`already stored` and leaves the progress alone. To start over, stop the app and delete the file. The
persona itself is configuration (`upskill.demo.*` in `src/main/resources/application-demo.yml`), so
changing who the demo is about is a YAML edit, not a code change.

**The failure switch** — same persona, same page, but every model call fails, so the fallback is on
demand rather than by accident:

```bash
./gradlew bootRun --args='--spring.profiles.active=demo,demo-offline'
```

`demo-offline` only overrides the transport: the endpoint becomes `http://localhost:1/v1` with a
one-second timeout, and the path is regenerated so the badge cannot be left over from an earlier run.
Learning-path responses then come back with `"source": "FALLBACK"` and a `notice` saying the provider
could not be reached, which the UI shows next to a **Fallback plan** badge. Restart without
`demo-offline` to get the model back.

Both runs also seed nothing that the UI cannot reach: `GET /api/profiles` lists saved profiles newest
first, and the page's **Saved profile** dropdown uses it, so saved work is reopenable without knowing a
UUID.

## Submission checklist

| Item | What we need |
|---|---|
| Repository | A link to your code in your own public repository. |
| README | Names the stack you built in and explains how to run the service locally. |
| Stack | The stack you built in, entered in the submission form. |
| Demo video | Up to 3 minutes, screen recording only. All five core capabilities running on screen. Host it anywhere (YouTube, Vimeo, Loom) and send the link. |
| Decision log | Your main decisions and why you made them. Use the template, keep it under 200 lines, and be kind to the humans that will read it. |
| Agent files | Your agent configuration as it lives in your repo (for example AGENTS.md, hooks, plugins, a `.claude` folder), plus any session logs your tool keeps. There's no set format. Remove paths, emails and account IDs from your logs before you submit. |
| Git history | Keep it as it is: don't squash, rebase or force-push. |

If your tool keeps no session logs, you can still submit your solution. The downside is that your agentic engineering practice will not be reviewed.

## Where to submit

Submit using the challenge page in the Proxify Hackathons app, **before Wed 9 Dec, 09:00 CET**. Results come on Mon 14 Dec, 12:00 CET.

## Rules reminder

- Solo.
- No client code or client data in your repo, your video or your examples.
- Your first commit comes after kick-off. Public templates, generators, libraries, plugins, and skills are fine; your own earlier code isn't, unless it's a public plugin or skill you wrote that other people already use.
- Build in one of the stacks that was assigned based on your distance tier. Solutions built in a different stack are discarded.
- Deadline: Wed 9 Dec, 09:00 CET.
