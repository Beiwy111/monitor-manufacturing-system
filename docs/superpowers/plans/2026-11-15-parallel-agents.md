# Dependency-aware Agent latency optimization

> Implementation uses superpowers:executing-plans and test-driven-development, inline in the existing workspace to retain the running project's uncommitted work.

Goal: reduce native answer first-token latency by replacing redundant supervisor function-calling turns with Dify dependency-aware workflow tool dispatch. Preserve server authorization, evidence validation, order intake, actual events and frontend animation.

- [x] Capture real inventory, multi-domain and delivery latency baseline; save portable SUP rollback DSL.
- [x] Test trusted dependency scheduling, bounded parallelism, invalid/cyclic dependencies, fixed tool/run bindings and intake isolation.
- [x] Build three dependency waves in Dify (parallel iteration, maximum three workers, terminate on error), keeping six real expert Agent workflows and planner as coordinator. Never parallelize statements on one JDBC session.
- [x] Validate installed Dify schemas, deploy only existing mapped supervisor workflow, run real read-only queries and compare facts/events/timings.
- [x] Run regression tests/build and browser streaming/animation checks; document exact results and limitations.

Files: agents/scripts/stage5_nodes.py (pure scheduling); agents/scripts/build_stage5.py (Dify graph); agents/tests (guards/dependencies); workflows/stage5/SUP.yml (generated); NaturalLanguageRuntime.java (synchronized evidence reference snapshot); frontend/tests/workbench-latency.browser.py and compare-workbench-latency.py (read-only measurements); motion-stop.browser.py (real concurrent cancellation regression). No business tables, UI layout, model keys or original MES restart.

Ruling: keep parallel graph construction as one helper in the existing builder, instead of a separate module; shared node/edge helpers and existing importlib-based tests make this smaller and avoid path setup changes.
Ruling: legacy explicit scenario dispatch stays unchanged; only server-validated NATURAL plans use native parallel dispatch. Intake branch remains isolated. At most three topological waves are supported; invalid/deeper plans fail before any dispatch.
Evidence: 49 Python tests, 145 runtime Java tests, 171 frontend tests and production build passed. Installed Dify ToolNodeData/IterationNodeData validated all 21 added tool/iteration nodes. Live graph matched source. Fresh read-only review reported no actionable findings. See docs/assistant/parallel-agent-latency.md and docs/ui-verification/parallel-agents for measurements.
