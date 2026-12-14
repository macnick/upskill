-- One row per skill profile aggregate. The goal's target ids are a CSV column and the assessed
-- skills are a JSON column: a profile is always read whole, so child tables would only add joins
-- we could never avoid (see Decision D7).
--
-- Identifiers are quoted because Spring Data JDBC quotes them in the SQL it generates while H2
-- folds unquoted names to upper case, so an unquoted skill_profiles would never be matched.
CREATE TABLE IF NOT EXISTS "skill_profiles" (
    "id" VARCHAR(36) NOT NULL PRIMARY KEY,
    "created_at" TIMESTAMP WITH TIME ZONE NOT NULL,
    "goal_type" VARCHAR(16) NOT NULL,
    "goal_label" VARCHAR(200) NOT NULL,
    "goal_target_skill_ids" VARCHAR(200) NOT NULL,
    "goal_minutes_per_day" INTEGER NOT NULL,
    "skills_json" CLOB NOT NULL
);

-- One row per profile's generated learning path, keyed by profile so a profile has at most one.
-- The ordered step list and the skipped list are JSON columns for the same reason as the profile
-- row's skills_json (Decision D7); re-planning overwrites the row. Quoted identifiers for the
-- same H2 folding reason.
-- minutes_per_day is stored rather than re-read from the profile because a re-plan can change the
-- pace without changing the profile (Decision D13); estimated_days is derived from it and from the
-- steps still to do. replan_note is null for a path that has never been re-planned.
-- notice is set when the model was not used, or was used but did not cover everything; it is null
-- when the path is exactly what the model returned (Decision D16).
CREATE TABLE IF NOT EXISTS "skill_paths" (
    "profile_id" VARCHAR(36) NOT NULL PRIMARY KEY,
    "created_at" TIMESTAMP WITH TIME ZONE NOT NULL,
    "source" VARCHAR(16) NOT NULL,
    "total_minutes" INTEGER NOT NULL,
    "estimated_days" INTEGER NOT NULL,
    "minutes_per_day" INTEGER NOT NULL,
    "replan_note" VARCHAR(1000),
    "notice" VARCHAR(500),
    "steps_json" CLOB NOT NULL,
    "skipped_json" CLOB NOT NULL,
    -- Concurrency token for the row (Decision D22): Spring Data JDBC reads it on SELECT and checks
    -- it on UPDATE, so two requests that read the same path cannot silently overwrite each other.
    -- The default keeps rows written before the column existed - and the raw INSERTs in the tests -
    -- valid: a stored row at version 0 is simply a row nobody has updated yet.
    "version" BIGINT NOT NULL DEFAULT 0
);

-- Databases created by an earlier run have no version column and are worth keeping (the demo file
-- database holds a half-finished path). ADD COLUMN IF NOT EXISTS makes them current on startup.
ALTER TABLE "skill_paths" ADD COLUMN IF NOT EXISTS "version" BIGINT NOT NULL DEFAULT 0;
