import assert from 'node:assert/strict';
import {execFileSync, spawnSync} from 'node:child_process';
import {randomBytes} from 'node:crypto';
import {mkdtempSync, readFileSync, rmSync, writeFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

const [appImage, migratorImage, simulatorJar] = process.argv.slice(2);
assert(appImage && migratorImage && simulatorJar, 'Usage: node verify-release.mjs APP_IMAGE MIGRATOR_IMAGE SIMULATOR_JAR');

const network = 'smartseat-release-' + randomBytes(5).toString('hex');
const db = network + '-db';
const broker = network + '-mqtt';
const app = network + '-app';
const secret = randomBytes(24).toString('hex');
const directory = mkdtempSync(join(tmpdir(), 'smartseat-release-'));
const migrationUrl = 'jdbc:postgresql://' + db + ':5432/';

function docker(args, {vars = {}, input} = {}) {
    const result = spawnSync('docker', args, {
        env: {...process.env, ...vars}, input, encoding: 'utf8', timeout: 60_000
    });
    if (result.status !== 0) {
        const detail = (result.stderr || result.error?.message || '').replaceAll(secret, '[fixture credential]');
        throw new Error('docker ' + args[0] + ' failed. ' + detail.trim());
    }
    return result.stdout.trim();
}

function sql(database, command, user = 'postgres') {
    return docker(['exec', '-i', db, 'psql', '-X', '-qAt', '-v', 'ON_ERROR_STOP=1', '-U', user, database],
        {input: command + '\n'});
}

function withEnv(args, vars) {
    return args.concat(Object.keys(vars).flatMap(name => ['--env', name]));
}

function migrate(database, command) {
    const vars = {
        SMARTSEAT_DB_URL: migrationUrl + database,
        SMARTSEAT_MIGRATION_USER: 'smartseat_migration',
        SMARTSEAT_MIGRATION_PASSWORD: secret
    };
    docker(withEnv(['run', '--rm', '--network', network], vars).concat(migratorImage, command), {vars});
}

async function waitFor(description, check, timeout = 30_000) {
    const deadline = Date.now() + timeout;
    let problem;
    while (Date.now() < deadline) {
        try {
            const result = await check();
            if (result) return result;
        } catch (error) {
            problem = error;
        }
        await delay(250);
    }
    throw new Error('Timed out waiting for ' + description, {cause: problem});
}

function port(container, internalPort) {
    return docker(['port', container, internalPort + '/tcp']).split(':').at(-1);
}

function appVars(database) {
    return {
        SMARTSEAT_DB_URL: migrationUrl + database,
        SMARTSEAT_DB_USER: 'smartseat_runtime',
        SMARTSEAT_DB_PASSWORD: secret,
        SMARTSEAT_MQTT_HOST: broker,
        SMARTSEAT_MQTT_PORT: '1883',
        SMARTSEAT_MQTT_USER: 'release-fixture',
        SMARTSEAT_MQTT_PASSWORD: secret,
        SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION: 'true'
    };
}

function startBroker() {
    docker(['run', '-d', '--name', broker, '--network', network, '-p', '127.0.0.1::1883',
        '--entrypoint', 'sh', '-e', 'FIXTURE_PASSWORD', 'eclipse-mosquitto:2.0.20', '-ec',
        'mosquitto_passwd -b -c /tmp/passwd release-fixture "$FIXTURE_PASSWORD"; ' +
        'chown mosquitto:mosquitto /tmp/passwd; ' +
        'printf "listener 1883\\nallow_anonymous false\\npassword_file /tmp/passwd\\n" >/tmp/broker.conf; ' +
        'exec mosquitto -c /tmp/broker.conf'], {vars: {FIXTURE_PASSWORD: secret}});
}

const heartbeat = seat => JSON.stringify({messageType: 'heartbeat', data: {id: seat}});
const motion = seat => JSON.stringify({messageType: 'motion', data: {id: seat, motion: true}});

// Publishes in order over one connection, using the credential the fixture broker already has.
function publish(...messages) {
    docker(['exec', '-i', broker, 'sh', '-ec',
        'exec mosquitto_pub -h 127.0.0.1 -u release-fixture -P "$FIXTURE_PASSWORD" -q 1 -t pico-data -l'],
    {input: messages.join('\n') + '\n'});
}

// Real sensors keep reporting, so one report may fall into the discard pause after an outage.
async function reportsAgain(description, ws, seat) {
    const after = Date.now();
    await waitFor(description, async () => {
        publish(heartbeat(seat));
        await delay(1000);
        return ws.frames.flat().some(entry => entry.id === seat && Date.parse(entry.sensorLastSeenAt) >= after);
    });
}

function logged(text) {
    const logs = spawnSync('docker', ['logs', app], {encoding: 'utf8', maxBuffer: 64 * 1024 * 1024});
    assert.equal(logs.status, 0);
    return (logs.stdout + logs.stderr).split(text).length - 1;
}

async function staysAlive(base, milliseconds) {
    const end = Date.now() + milliseconds;
    while (Date.now() < end) {
        assert(await healthy(base, '/q/health/live'), 'Liveness failed during a dependency outage');
        await delay(500);
    }
}

async function healthy(base, path) {
    return (await fetch(base + path, {signal: AbortSignal.timeout(5000)})).ok;
}

async function startApp(database) {
    const vars = appVars(database);
    docker(withEnv(['run', '-d', '--name', app, '--network', network, '-p', '127.0.0.1::8080'], vars)
        .concat(appImage), {vars});
    const base = 'http://127.0.0.1:' + port(app, 8080);
    await waitFor('database readiness on startup', () => healthy(base, '/q/health/ready'));
    return base;
}

function restartDatabase() {
    docker(['restart', db]);
    return waitFor('PostgreSQL restart', () => docker(['exec', db, 'pg_isready', '-h', '127.0.0.1']));
}

function subscribe(base) {
    const socket = new WebSocket(base.replace('http:', 'ws:') + '/ws/seats');
    const frames = [];
    socket.addEventListener('message', event => frames.push(JSON.parse(event.data)));
    return {socket, frames};
}

async function json(base, path) {
    const response = await fetch(base + path, {signal: AbortSignal.timeout(5000)});
    assert.equal(response.status, 200);
    return response.json();
}

function simulate(seat, motion) {
    const scenario = join(directory, 'release.scenario');
    writeFileSync(scenario, motion
        ? 'await connected PT10S\nmotion on\nawait publications>=2 PT10S\nmotion off\nquit\n'
        : 'await connected PT10S\nawait publications>=1 PT10S\nquit\n');
    execFileSync('java', ['-jar', simulatorJar, '--seat-id', String(seat), '--scenario', scenario], {
        env: {...process.env, SMARTSEAT_SIM_BROKER_HOST: '127.0.0.1', SMARTSEAT_SIM_BROKER_PORT: port(broker, 1883),
            SMARTSEAT_SIM_USERNAME: 'release-fixture', SMARTSEAT_SIM_PASSWORD: secret},
        stdio: ['ignore', 'pipe', 'pipe'],
        timeout: 25_000
    });
}

const snapshot = `
SELECT row_to_json(location) FROM seatlocation location ORDER BY id;
SELECT id, username, password FROM users ORDER BY id;
SELECT row_to_json(setting) FROM duration setting ORDER BY id;
SELECT row_to_json(archived) FROM history archived WHERE id = 1 ORDER BY id;
SELECT id, location_id, name, unoccupied, occupiedsince, mapx, mapy FROM seat WHERE id IN (1, 2) ORDER BY id;
`;

let ws;
try {
    docker(['network', 'create', network]);
    docker(['run', '--rm', '-d', '--name', db, '--network', network, '-e', 'POSTGRES_PASSWORD', 'postgres:16'],
        {vars: {POSTGRES_PASSWORD: secret}});
    await waitFor('PostgreSQL', () => docker(['exec', db, 'pg_isready', '-h', '127.0.0.1']));
    startBroker();

    sql('postgres', `
        CREATE ROLE legacy_owner LOGIN;
        CREATE ROLE smartseat_migration LOGIN PASSWORD '${secret}';
        CREATE ROLE smartseat_runtime LOGIN PASSWORD '${secret}';
        CREATE DATABASE bootstrap;
        CREATE DATABASE legacy OWNER legacy_owner;
    `);
    sql('legacy', readFileSync(new URL('../db/fixtures/legacy.sql', import.meta.url), 'utf8'), 'legacy_owner');
    const original = sql('legacy', snapshot);
    const roles = '\\set migration_role smartseat_migration\n\\set runtime_role smartseat_runtime\n' +
        readFileSync(new URL('../db/roles.sql', import.meta.url), 'utf8');
    for (const database of ['bootstrap', 'legacy']) sql(database, roles);

    migrate('bootstrap', 'migrate');
    let base = await startApp('bootstrap');
    assert.equal(await json(base, '/api/dashboard/duration'), 35);
    assert.equal((await fetch(base + '/api/dashboard/history/add', {
        method: 'POST', headers: {'Content-Type': 'application/json'}, body: '{}'
    })).status, 403);
    sql('bootstrap', 'UPDATE duration SET seconds = 51 WHERE id = 1;');
    docker(['rm', '-f', app]);
    await restartDatabase();
    base = await startApp('bootstrap');
    assert.equal(await json(base, '/api/dashboard/duration'), 51);
    assert.equal(sql('bootstrap', 'SELECT (SELECT count(*) FROM seat), (SELECT count(*) FROM users), (SELECT count(*) FROM history);'), '0|0|0');
    docker(['rm', '-f', app]);

    const requiredPasswords = {
        SMARTSEAT_DB_PASSWORD: /SMARTSEAT_DB_PASSWORD|no password was provided/,
        SMARTSEAT_MQTT_PASSWORD: /SMARTSEAT_MQTT_PASSWORD/
    };
    for (const [key, diagnostic] of Object.entries(requiredPasswords)) {
        const missingCredential = appVars('bootstrap');
        delete missingCredential[key];
        const isolatedEnv = {...process.env, ...missingCredential};
        delete isolatedEnv[key];
        const rejected = spawnSync('docker', withEnv(['run', '--rm', '--network', network], missingCredential).concat(appImage),
            {env: isolatedEnv, encoding: 'utf8', timeout: 25_000});
        assert(rejected.status !== null && rejected.status !== 0, 'Startup should fail promptly without ' + key);
        const startupLogs = rejected.stdout + rejected.stderr;
        assert(!startupLogs.includes(secret), 'Startup logs exposed a credential');
        assert(diagnostic.test(startupLogs), 'Startup did not identify the missing password for ' + key);
    }

    migrate('legacy', 'baseline-legacy');
    migrate('legacy', 'migrate');
    sql('legacy', `
        INSERT INTO seat (name, unoccupied, location_id, occupiedsince, lastacceptedoccupancy)
        VALUES ('Trusted recovery seat', false, 1, '2026-01-03T22:59:50Z', '2026-01-03T22:59:55Z');
    `, 'smartseat_runtime');

    base = await startApp('legacy');
    const dashboard = await fetch(base + '/dashboard.html');
    assert.equal(dashboard.status, 200);
    assert.match(await dashboard.text(), /<html/i);
    ws = subscribe(base);
    const first = await waitFor('initial seat snapshot', () => ws.frames[0]);
    assert.equal(first.find(seat => seat.id === 1).state, 'UNKNOWN');
    assert.equal(first.find(seat => seat.id === 2).state, 'UNKNOWN');
    assert.equal(first.find(seat => seat.id === 3).state, 'FREE');
    assert.equal(await json(base, '/api/seat/getUnoccupiedCount'), 1);
    assert.equal(sql('legacy', snapshot), original);
    assert.equal(sql('legacy', 'SELECT seat_id, endedat, timepassed FROM history WHERE id = 2;'), '3|2026-01-04 00:00:42|52');
    ws.socket.close();
    docker(['rm', '-f', app, broker]);
    await restartDatabase();
    base = await startApp('legacy');
    await staysAlive(base, 3000);
    assert(!(await healthy(base, '/q/health/group/mqtt')));
    startBroker();
    assert.equal(sql('legacy', snapshot), original);
    assert.equal(sql('legacy', 'SELECT count(*) FROM history WHERE seat_id = 3;'), '1');
    assert.equal((await json(base, '/api/dashboard/history/count/2026-01-02')).find(seat => seat.seat_id === 1)?.count, 1);
    await waitFor('MQTT subscription', () => healthy(base, '/q/health/group/mqtt'));

    ws = subscribe(base);
    await waitFor('WebSocket after restart', () => ws.frames[0]);
    const heartbeatAfter = Date.now();
    simulate(1, false);
    const observed = await waitFor('fresh heartbeat', () => ws.frames.flat()
        .find(seat => seat.id === 1 && Date.parse(seat.sensorLastSeenAt) >= heartbeatAfter));
    assert.equal(observed.state, 'UNKNOWN');
    assert.equal(sql('legacy', 'SELECT count(*) FROM history WHERE seat_id = 1;'), '1');

    const firstReportFrame = ws.frames.length;
    simulate(2, false);
    await waitFor('first heartbeat confirms the unreported seat', () => ws.frames.slice(firstReportFrame).flat()
        .some(seat => seat.id === 2 && seat.state === 'FREE'));
    assert.equal(await json(base, '/api/seat/getUnoccupiedCount'), 2);
    assert.equal(sql('legacy', 'SELECT count(*) FROM history WHERE seat_id = 2;'), '0');

    sql('legacy', 'UPDATE duration SET seconds = 4 WHERE id = 1;');
    const startFrame = ws.frames.length;
    simulate(1, true);
    await waitFor('occupied then free WebSocket states', () => {
        const states = ws.frames.slice(startFrame).map(frame => frame.find(seat => seat.id === 1).state);
        const occupied = states.indexOf('OCCUPIED');
        return occupied >= 0 && states.slice(occupied + 1).includes('FREE');
    });
    assert.equal(sql('legacy', 'SELECT count(*) FROM history WHERE seat_id = 1 AND id > 2 AND timepassed >= 4;'), '1');
    assert.equal(sql('legacy', 'SELECT seat_id, occupied_since, last_accepted_occupancy IS NULL FROM incomplete_occupancy;'),
        '1|2026-01-03 22:59:50+00|t');
    const completionDate = sql('legacy', 'SELECT endedat::date FROM history WHERE seat_id = 1 AND id > 2;');
    assert.equal((await json(base, '/api/dashboard/history/count/' + completionDate)).find(seat => seat.seat_id === 1)?.count, 1);

    // The database rejects the application while the broker keeps delivering.
    sql('postgres', `
        ALTER ROLE smartseat_runtime NOLOGIN;
        SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'smartseat_runtime';
    `);
    await waitFor('database rejection', async () => !(await healthy(base, '/q/health/ready')));
    publish(heartbeat(1));
    await staysAlive(base, 5000);
    sql('postgres', 'ALTER ROLE smartseat_runtime LOGIN;');
    await waitFor('database access', () => healthy(base, '/q/health/ready'));
    await reportsAgain('heartbeat after rejected database access', ws, 1);

    // The database stops answering. Each round has one report in progress and 80 waiting behind it.
    const seatTwo = 'SELECT unoccupied, lastacceptedoccupancy IS NULL, (SELECT count(*) FROM history WHERE seat_id = 2) FROM seat WHERE id = 2;';
    const seatTwoBefore = sql('legacy', seatTwo);
    const failure = 'Processing failed for HEARTBEAT message of seat 1';
    const failures = logged(failure);
    const socketTimeouts = logged('SocketTimeoutException');
    const pausedAt = Date.now();
    const round = [heartbeat(1), ...Array(80).fill(motion(2))];
    docker(['pause', db]);
    try {
        publish(...round);
        await staysAlive(base, 24_000); // Socket timeout plus discard pause.
        assert(logged(failure) > failures, 'The report in progress did not fail while the database was unresponsive');
        assert(logged('SocketTimeoutException') > socketTimeouts, 'No database operation reached the socket timeout');
        publish(...round);
        await staysAlive(base, 2000);
    } finally {
        docker(['unpause', db]);
    }
    await waitFor('database response', () => healthy(base, '/q/health/ready'));
    await reportsAgain('heartbeat after unresponsive database', ws, 1);
    assert.equal(sql('legacy', seatTwo), seatTwoBefore, 'Waiting motion changed occupancy after recovery');
    assert(Date.parse(ws.frames.at(-1).find(seat => seat.id === 2).sensorLastSeenAt) < pausedAt);
    assert(await healthy(base, '/q/health/group/mqtt'));

    docker(['stop', broker]);
    await waitFor('broker status degradation', async () => !(await healthy(base, '/q/health/group/mqtt')));
    assert(await healthy(base, '/q/health/live'));
    assert(await healthy(base, '/q/health/ready'));
    assert.equal((await json(base, '/api/dashboard/history/count/2026-01-02')).find(seat => seat.seat_id === 1)?.count, 1);
    docker(['rm', broker]);
    startBroker();
    await waitFor('MQTT recovery before database outage', () => healthy(base, '/q/health/group/mqtt'), 45_000);
    docker(['stop', db]);
    await waitFor('database readiness failure', async () => !(await healthy(base, '/q/health/ready')));
    assert(await healthy(base, '/q/health/live'));
    console.log('Production bootstrap, restarts, MQTT, WebSocket, history and outage checks passed.');
} catch (error) {
    const logs = spawnSync('docker', ['logs', '--tail', '30', app], {encoding: 'utf8'});
    console.error((logs.stdout + logs.stderr).replaceAll(secret, '[fixture credential]'));
    console.error(String(error.stack ?? error).replaceAll(secret, '[fixture credential]'));
    process.exitCode = 1;
} finally {
    ws?.socket.close();
    spawnSync('docker', ['rm', '-f', app, broker, db]);
    spawnSync('docker', ['network', 'rm', network]);
    rmSync(directory, {recursive: true, force: true});
}
