# Design

## Context

`build.yaml` owns validation, publication, and delivery. The production container job builds the release artifacts and exercises them with the same simulator that also has standalone checks. See the [proposal](proposal.md) and [validation requirements](specs/runtime-and-deployment/spec.md).

## Goals

Keep one stable merge status and make each skipped job traceable to an explicit selection. Keep the existing tested-image handoff to publishing and the LeoCloud operator approval process.

## Decisions

- Use one Node selector with the Git tree diff from the PR merge commit's first parent, or from the push event's previous commit. Workflow trigger filters would suppress the required check. The local diff includes deleted files and both sides of renames, and avoids the changed-file limits of event payloads and APIs.
- Match known documentation, OpenSpec, and component paths. Union the selected jobs for mixed changes. Paths that can carry the MQTT contract select backend, firmware, and simulator checks together. The firmware controller source contains both the wire format and scheduling, so classify any edit to it conservatively. Unrecognized paths and shared CI inputs select the full suite.
- Select production validation for runnable release inputs and simulator inputs used in the production smoke test. Request publication on `main` for runnable release inputs or a full fallback. Use the same decision to save the tested artifact and start publication.
- Pass one JSON plan to the jobs and compare it with their actual results at the required gate. Reject a missing or invalid plan, a failed selector, and every selected result except success. Accept a skipped job only when the plan explicitly permits it.

## Risks and rollout

- A missing comparison commit or unreadable diff selects the full suite. A selector execution failure fails the required status.
- The path rules and gate have local regression tests. The required status keeps its current name, so the workflow can roll out under existing branch protection.
