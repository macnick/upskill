- Kotlin: val over var; data classes for DTOs/domain; sealed interfaces for results;
  no `!!`; expression bodies; named args; `require`/`check` for preconditions;
  exhaustive `when`; no Java-style getters, no static utility classes.
- Spring: constructor injection only (primary constructors); @ConfigurationProperties
  data classes instead of scattered @Value; thin controllers returning DTOs (never
  entities); one @RestControllerAdvice using ProblemDetail; package by feature;
  SLF4J logging, no println; `jakarta.*` imports only; RestClient, never RestTemplate;
  Spring MVC only, no WebFlux, no coroutines.
- Process: one small slice per task; tests alongside; run `./gradlew check`
  (ktlint + detekt + tests) after every slice and stop if it fails; consult official
  Kotlin/Spring docs for conventions and say so if unsure; standard library and Spring
  defaults first; ALL LLM calls go through the `llm` package behind the `LlmClient`
  interface; no dead code, no leftover TODOs; don't touch files outside task scope;
  finish every task with a short diff summary and one-line explanations of any
  non-obvious idiom.