import { execFileSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const backend = 'project/quarkus-java/';
const firmware = 'project/C_Pi_Movement/';
const simulator = 'project/pico-terminal-simulator/';
const mqttChecks = [
  'Backend', 'Firmware-controller-tests', 'Firmware-SDK-build',
  'Simulator-unit-and-package', 'Simulator-broker-integration',
];
const validationJobs = [...mqttChecks, 'Dashboard', 'OpenSpec', 'Production-container'];

const documentation = new Set([
  'README.MD', 'TechStack.png', 'continuation/README.md', 'deployment/leocloud/README.md',
  `${backend}README.md`, `${firmware}C_PI/README.md`, `${simulator}README.md`,
]);
const backendMqtt = new Set([
  'pom.xml', 'src/main/resources/application.properties',
  'src/main/java/at/htl/model/SensorMessage.java',
  ...['MqttHealth', 'ProductionConfiguration', 'SensorHealthConfig', 'SensorService']
    .map(name => `src/main/java/at/htl/repository/${name}.java`),
].map(path => `${backend}${path}`));
const simulatorMqtt = new Set([
  ...['PublicationRequest', 'PahoMqttSessionFactory', 'SimulatorController']
    .map(name => `${simulator}src/main/java/at/htl/smartseat/simulator/${name}.java`),
  `${simulator}pom.xml`,
]);

export function readChangedPaths(event, before, head, cwd) {
  const git = (...args) => execFileSync('git', args, {
    cwd, maxBuffer: 16 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'],
  });
  const isCommitId = value => /^[a-f0-9]{40}$/.test(value) && !/^0+$/.test(value);
  if (!isCommitId(head)) return null;

  try {
    let base = before;
    if (event === 'pull_request') {
      const [, firstParent, secondParent] = git('rev-list', '--parents', '-n', '1', head)
        .toString().trim().split(' ');
      if (!secondParent) return null;
      base = firstParent;
    } else if (event !== 'push') {
      return null;
    }
    if (!isCommitId(base)) return null;

    // Disabling rename detection includes both the old and new paths as inputs.
    const diff = git('diff', '--name-only', '-z', '--no-renames', '--no-relative',
      '--ignore-submodules=none', base, head, '--');
    const paths = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(diff);
    return paths ? paths.slice(0, -1).split('\0') : [];
  } catch (error) {
    if (error.code === 'ENOENT') throw error;
    return null;
  }
}

export function selectValidation(paths, isMainPush) {
  const reasons = Object.fromEntries([...validationJobs, 'Publish'].map(job => [job, new Set()]));
  const select = (jobs, reason) => {
    for (const job of jobs) reasons[job].add(reason);
  };
  const release = reason => {
    select(['Production-container'], reason);
    if (isMainPush) select(['Publish'], reason);
  };
  const full = reason => {
    select(validationJobs, reason);
    release(reason);
  };

  if (paths === null) full('The changed files could not be determined.');
  for (const path of paths ?? []) {
    if (documentation.has(path) || path.startsWith('documentation/') ||
        path.startsWith(`${simulator}docs/`)) continue;

    if (path.startsWith('.github/') || path === '.gitattributes' || path === 'project/pom.xml') {
      full('Shared CI or build inputs changed.');
    } else if (path.startsWith('openspec/')) {
      select(['OpenSpec'], 'OpenSpec inputs changed.');
    } else if (path.startsWith(backend)) {
      const source = path.slice(backend.length);
      if (source.startsWith('src/main/resources/META-INF/resources/')) {
        select(['Dashboard'], 'Packaged dashboard resources changed.');
      } else if (source.startsWith('src/test/js/')) {
        select(['Dashboard'], 'Dashboard tests changed.');
      } else {
        select(['Backend'], 'Quarkus inputs changed.');
      }
      if (backendMqtt.has(path)) select(mqttChecks, 'Quarkus MQTT contract inputs changed.');
      if (source.startsWith('src/main/java/at/htl/sockets/') ||
          /^src\/main\/java\/at\/htl\/boundary\/(Dashboard|Seat)Resource\.java$/.test(source)) {
        select(['Dashboard'], 'A dashboard API or WebSocket input changed.');
      }
      if (!source.startsWith('src/test/') && !source.startsWith('http-requset/')) {
        release('Quarkus application, database, or release inputs changed.');
      }
    } else if (path.startsWith(firmware)) {
      select(['Firmware-controller-tests', 'Firmware-SDK-build'], 'Pico firmware inputs changed.');
      if (path === `${firmware}C_PI/main.cpp`) {
        select(mqttChecks, 'The Pico controller also defines MQTT publication behavior.');
      }
    } else if (path.startsWith(simulator)) {
      select(['Simulator-unit-and-package', 'Simulator-broker-integration'], 'Simulator inputs changed.');
      if (simulatorMqtt.has(path) || path.startsWith(`${simulator}broker/`)) {
        select(mqttChecks, 'Simulator or broker MQTT contract inputs changed.');
      }
      if (!path.startsWith(`${simulator}src/test/`)) {
        select(['Production-container'], 'Simulator inputs used in production validation changed.');
      }
    } else if (path.startsWith('deployment/')) {
      if (/\.test\.mjs$/.test(path)) {
        select(['Production-container'], 'Deployment tests changed.');
      } else {
        release('Deployment inputs changed.');
      }
    } else {
      full('At least one changed input has no classification rule.');
    }
  }

  const plan = Object.fromEntries(Object.entries(reasons).map(([job, why]) => [job, why.size > 0]));
  const summary = Object.entries(reasons).map(([job, why]) => {
    const skipped = job === 'Publish'
      ? (isMainPush ? 'No release inputs changed.' : 'Publication runs on pushes to main.')
      : 'No inputs or dependencies for this check changed.';
    return `| ${job} | ${why.size ? 'Selected' : 'Skipped'} | ${[...why].join(' ') || skipped} |`;
  });
  return { plan, summary: ['## Validation selection', '', '| Job | Decision | Reason |',
    '| --- | --- | --- |', ...summary, ''].join('\n') };
}

export function evaluateValidation(plan, needs) {
  if (needs?.Select?.result !== 'success') {
    throw new Error('Validation selection did not succeed.');
  }
  const planKeys = [...validationJobs, 'Publish'];
  if (!plan || Object.keys(plan).length !== planKeys.length ||
      !planKeys.every(job => Object.hasOwn(plan, job) && typeof plan[job] === 'boolean') ||
      (plan.Publish && !plan['Production-container'])) {
    throw new Error('The validation plan is invalid.');
  }

  const failures = [];
  const rows = [];
  for (const job of validationJobs) {
    const result = needs[job]?.result ?? 'missing';
    const expected = plan[job] ? 'success' : 'skipped';
    rows.push(`| ${job} | ${expected} | ${result} |`);
    if (result !== expected) failures.push(`${job} reported ${result}, expected ${expected}.`);
  }
  return { failures, summary: ['## Required check results', '', '| Job | Expected | Result |',
    '| --- | --- | --- |', ...rows, ''].join('\n') };
}

function writeSelection() {
  const { GITHUB_EVENT_NAME: event, PUSH_BEFORE: before, GITHUB_SHA: head, GITHUB_REF: ref,
    GITHUB_OUTPUT: output, GITHUB_STEP_SUMMARY: summaryFile } = process.env;
  const paths = readChangedPaths(event, before, head);
  const { plan, summary } = selectValidation(paths, event === 'push' && ref === 'refs/heads/main');
  console.log(summary);
  appendFileSync(summaryFile, summary);
  appendFileSync(output, `plan=${JSON.stringify(plan)}\n`);
}

function checkResults() {
  const { NEEDS_JSON: needsJson, GITHUB_STEP_SUMMARY: summaryFile } = process.env;
  const needs = JSON.parse(needsJson);
  const plan = JSON.parse(needs.Select?.outputs?.plan || 'null');
  const { failures, summary } = evaluateValidation(plan, needs);
  appendFileSync(summaryFile, summary);
  for (const failure of failures) console.error(failure);
  if (failures.length) process.exitCode = 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    switch (process.argv[2]) {
      case 'select': writeSelection(); break;
      case 'gate': checkResults(); break;
      default: throw new Error('Usage: node validation-plan.mjs select|gate');
    }
  } catch (error) {
    console.error(error.message);
    if (process.env.GITHUB_STEP_SUMMARY) {
      appendFileSync(process.env.GITHUB_STEP_SUMMARY, `Validation could not proceed. ${error.message}\n`);
    }
    process.exitCode = 1;
  }
}
