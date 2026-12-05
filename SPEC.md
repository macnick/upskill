"UpSkill": takes a developer's skills + goal and
returns a step-by-step learning path. Five capabilities:
- Skill profile: skills [{name, level 1-5, years}], goal {type: ROLE|PROJECT|STACK,
  target, minutesPerDay}.
- Gap analysis: required / known / missing / skippable, each with a reason.
- Learning path: ordered steps {id, title, why, estMinutes, prerequisites[], resources[],
  status}, with total time and estimated days at minutesPerDay.
- Progress check: mark steps done, percent complete, next step, re-plan after missed days.
- Agent feature: an LLM orders the steps, estimates time and marks skippable items,
  grounded in a fixed catalog; on any failure a deterministic fallback planner is used
  and the response says so (source = AI | FALLBACK).
Differentiator: "skip what you already know from another language".