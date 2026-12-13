import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { evaluateValidation, readChangedPaths, selectValidation } from './validation-plan.mjs';

const backend = 'project/quarkus-java/';
const firmware = 'project/C_Pi_Movement/C_PI/';
const simulator = 'project/pico-terminal-simulator/';
const picoJobs = ['Firmware-controller-tests', 'Firmware-SDK-build'];
const simulatorJobs = ['Simulator-unit-and-package', 'Simulator-broker-integration'];
const mqttJobs = ['Backend', ...picoJobs, ...simulatorJobs];
const releaseJobs = ['Production-container', 'Publish'];
const allJobs = [...mqttJobs, ...releaseJobs, 'Dashboard', 'OpenSpec'];

const cases = [
  ['documentation', ['documentation/CD.pptx', `${firmware}README.md`], []],
  ['OpenSpec', ['openspec/changes/example/tasks.md', 'documentation/notes.md'], ['OpenSpec']],
  ['backend', [`${backend}src/main/java/at/htl/repository/HistoryRepository.java`], ['Backend', ...releaseJobs]],
  ['backend tests', [`${backend}src/test/java/at/htl/repository/HistoryRepositoryTest.java`], ['Backend']],
  ['dashboard', [`${backend}src/main/resources/META-INF/resources/dashboard.html`], ['Dashboard', ...releaseJobs]],
  ['dashboard tests', [`${backend}src/test/js/frontend-logic.test.js`], ['Dashboard']],
  ['dashboard API', [`${backend}src/main/java/at/htl/boundary/DashboardResource.java`], ['Backend', 'Dashboard', ...releaseJobs]],
  ['independent firmware', [`${firmware}tests/controller_test.cpp`], picoJobs],
  ['firmware MQTT', [`${firmware}main.cpp`], mqttJobs],
  ['backend MQTT', [`${backend}src/main/java/at/htl/model/SensorMessage.java`], [...mqttJobs, ...releaseJobs]],
  ['simulator', [`${simulator}src/main/resources/scenarios/idle-heartbeat.scenario`], [...simulatorJobs, 'Production-container']],
  ['simulator MQTT', [`${simulator}broker/mosquitto.conf`], [...mqttJobs, 'Production-container']],
  ['database', [`${backend}db/verify.sh`], ['Backend', ...releaseJobs]],
  ['deployment', ['deployment/leocloud/app.yaml'], releaseJobs],
  ['deployment tests', ['deployment/leocloud/deliver.test.mjs'], ['Production-container']],
  ['mixed inputs', [`${firmware}MotionConfig.h`, 'openspec/config.yaml'], [...picoJobs, 'OpenSpec']],
  ['shared CI', ['.github/workflows/build.yaml'], allJobs],
  ['unknown input', ['new-tool.sh'], allJobs],
  ['unavailable diff', null, allJobs],
  ['empty diff', [], []],
];

for (const [label, paths, expected] of cases) {
  test(`selects the affected jobs for ${label}`, () => {
    for (const mainPush of [true, false]) {
      const { plan, summary } = selectValidation(paths, mainPush);
      const selected = Object.keys(plan).filter(job => plan[job]);
      assert.deepEqual(selected.sort(), expected.filter(job => mainPush || job !== 'Publish').sort());
      for (const [job, enabled] of Object.entries(plan)) {
        assert.ok(summary.includes(`| ${job} | ${enabled ? 'Selected' : 'Skipped'} | `));
      }
    }
  });
}

test('compares a PR merge tree with its first parent and a push with its previous tree', t => {
  const cwd = mkdtempSync(join(tmpdir(), 'smartseat-validation-'));
  t.after(() => rmSync(cwd, { recursive: true, force: true }));
  const git = (...args) => execFileSync('git', args, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
  git('init', '-b', 'main');
  git('config', 'user.name', 'SmartSeat Tests');
  git('config', 'user.email', 'tests@example.invalid');
  git('config', 'commit.gpgsign', 'false');
  writeFileSync(join(cwd, 'old firmware.cpp'), 'example\n');
  git('add', '.');
  git('commit', '-m', 'Initial tree');
  const initial = git('rev-parse', 'HEAD');

  git('checkout', '-b', 'change');
  renameSync(join(cwd, 'old firmware.cpp'), join(cwd, 'new résumé.md'));
  git('add', '-A');
  git('commit', '-m', 'Rename input');
  const feature = git('rev-parse', 'HEAD');

  git('checkout', 'main');
  writeFileSync(join(cwd, 'base-only.md'), 'main\n');
  git('add', '.');
  git('commit', '-m', 'Advance main');
  const before = git('rev-parse', 'HEAD');
  git('merge', '--no-ff', 'change');
  const merge = git('rev-parse', 'HEAD');

  const renamed = ['new résumé.md', 'old firmware.cpp'].sort();
  assert.deepEqual(readChangedPaths('pull_request', undefined, merge, cwd).sort(), renamed);
  assert.deepEqual(readChangedPaths('push', before, merge, cwd).sort(), renamed);
  assert.deepEqual(readChangedPaths('push', initial, merge, cwd).sort(), ['base-only.md', ...renamed]);
  assert.deepEqual(readChangedPaths('push', merge, merge, cwd), []);
  assert.equal(readChangedPaths('pull_request', undefined, feature, cwd), null);
  assert.equal(readChangedPaths('push', '0'.repeat(40), merge, cwd), null);
  assert.equal(readChangedPaths('push', 'f'.repeat(40), merge, cwd), null);
});

const { plan } = selectValidation([`${backend}src/main/java/at/htl/model/SensorMessage.java`], true);
const needs = Object.fromEntries(allJobs.filter(job => job !== 'Publish')
  .map(job => [job, { result: plan[job] ? 'success' : 'skipped' }]));
needs.Select = { result: 'success' };

test('allows successful selected jobs and intentional skips', () => {
  const { failures, summary } = evaluateValidation(plan, needs);
  assert.deepEqual(failures, []);
  assert.match(summary, /\| Dashboard \| skipped \| skipped \|/);
  assert.match(summary, /\| Firmware-SDK-build \| success \| success \|/);
});

test('rejects selected failures, cancellations, unexpected skips, and missing results', () => {
  for (const job of [...mqttJobs, 'Production-container']) {
    for (const result of ['failure', 'cancelled', 'skipped', undefined]) {
      assert.deepEqual(evaluateValidation(plan, { ...needs, [job]: { result } }).failures,
        [`${job} reported ${result ?? 'missing'}, expected success.`]);
    }
  }
  assert.deepEqual(evaluateValidation(plan, { ...needs, Dashboard: { result: 'failure' } }).failures,
    ['Dashboard reported failure, expected skipped.']);
});

test('rejects an unsuccessful selector or a malformed release plan', () => {
  for (const result of ['failure', 'cancelled', 'skipped', undefined]) {
    assert.throws(() => evaluateValidation(plan, { ...needs, Select: { result } }), /selection did not succeed/);
  }
  for (const invalid of [null, {}, { ...plan, Dashboard: 'false' }, { ...plan, 'Production-container': false }]) {
    assert.throws(() => evaluateValidation(invalid, needs), /plan is invalid/);
  }
});
