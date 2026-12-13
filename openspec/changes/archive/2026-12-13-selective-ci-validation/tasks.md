# Tasks

## 1. Select affected checks

- [x] 1.1 Resolve the PR or push comparison and classify affected checks and release inputs. Test documentation, OpenSpec, backend, dashboard, firmware, simulator, MQTT, deployment, mixed diffs, renames, and full fallback.

## 2. Run selected jobs and preserve delivery

- [x] 2.1 Wire the plan into the validation jobs and `SmartSeat required checks`. Verify that only explicitly planned skips pass and all selected jobs must succeed, including both Pico jobs and both simulator jobs for MQTT contract inputs.
- [x] 2.2 Gate artifact saving and publication on the same release decision and successful production validation. Validate the workflow wiring and update the delivery guide with the selection and release behavior.

## 3. Verify integration

- [x] 3.1 Run the selector and gate regressions, workflow validation, and strict OpenSpec validation.
