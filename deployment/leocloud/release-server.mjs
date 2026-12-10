import {execFile} from 'node:child_process';
import {createHash, timingSafeEqual} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {createServer} from 'node:http';
import {fileURLToPath} from 'node:url';
import {promisify} from 'node:util';
import {appRollout} from './release-kubernetes.mjs';
import {releaseController, stateFile, validRelease} from './release-state.mjs';

function setting(name) {
    const value = process.env[name];
    if (!value) throw new Error('Missing executor setting ' + name);
    return value;
}

const repository = setting('SMARTSEAT_RELEASE_REPOSITORY');
if (!/^[\w.-]+\/[\w.-]+$/.test(repository)) throw new Error('Invalid repository name');
const imagePrefix = 'ghcr.io/' + repository.toLowerCase() + '@sha256:';
const windowMs = Number(setting('SMARTSEAT_RELEASE_WINDOW_SECONDS')) * 1000;
const smokeArgs = JSON.parse(setting('SMARTSEAT_RELEASE_SMOKE_ARGUMENTS'));
if (!Number.isSafeInteger(windowMs) || windowMs < 1000 || !Array.isArray(smokeArgs)
        || smokeArgs.length !== 6 || smokeArgs.some(value => typeof value !== 'string')) {
    throw new Error('Invalid release window or smoke arguments');
}
const hash = value => createHash('sha256').update(value).digest();
const deliveryToken = setting('SMARTSEAT_DELIVERY_TOKEN');
const operatorToken = setting('SMARTSEAT_OPERATOR_TOKEN');
if (deliveryToken.length < 32 || operatorToken.length < 32 || deliveryToken === operatorToken) {
    throw new Error('Provision distinct executor tokens of at least 32 characters');
}
const deliveryKey = hash('Bearer ' + deliveryToken);
const operatorKey = hash('Bearer ' + operatorToken);
const artifactPath = setting('SMARTSEAT_APPROVED_RELEASES_FILE');
const verification = fileURLToPath(new URL('./verify.mjs', import.meta.url));

async function github(path) {
    const response = await fetch('https://api.github.com/repos/' + repository + path, {
        headers: {
            Accept: 'application/vnd.github+json',
            ...(process.env.SMARTSEAT_APPROVAL_READ_TOKEN && {
                Authorization: 'Bearer ' + process.env.SMARTSEAT_APPROVAL_READ_TOKEN
            })
        },
        signal: AbortSignal.timeout(6000),
        redirect: 'error'
    });
    if (!response.ok) throw new Error('GitHub ancestry check returned HTTP ' + response.status);
    return response.json();
}

async function contains(descendant, ancestor) {
    if (descendant === 'main') {
        const branch = await github('/branches/main');
        if (!branch.protected) throw new Error('Protected main is required');
        descendant = branch.commit.sha;
    }
    if (descendant === ancestor) return true;
    const comparison = await github('/compare/' + ancestor + '...' + descendant + '?per_page=1');
    return comparison.merge_base_commit?.sha === ancestor;
}

function approved() {
    const records = JSON.parse(readFileSync(artifactPath, 'utf8'));
    if (!Array.isArray(records) || records.some(record => !validRelease(record) || !record.image.startsWith(imagePrefix))) {
        throw new Error('Invalid operator-managed release catalog');
    }
    return records;
}

async function smoke() {
    const execute = promisify(execFile);
    let result;
    try {
        result = await execute(process.execPath, [verification, ...smokeArgs], {timeout: windowMs + 30_000});
    } catch (error) {
        if (![1, 3].includes(error.code)) throw new Error('Smoke verifier could not supply a result');
        result = error;
    }
    const evidence = JSON.parse(result.stdout);
    if (!['verified', 'verification pending', 'failed'].includes(evidence.status)) {
        throw new Error('Smoke verifier returned an invalid status');
    }
    return evidence;
}

const controller = releaseController({
    store: stateFile('/state/release.json'),
    approved,
    contains,
    rollout: appRollout(setting('SMARTSEAT_RELEASE_NAMESPACE')),
    smoke,
    windowMs,
    escalate: record => console.error(JSON.stringify({event: 'operator-action-required', ...record}))
});

function reply(response, code, body) {
    response.writeHead(code, {'Content-Type': 'application/json', 'Cache-Control': 'no-store'});
    response.end(JSON.stringify(body));
}

const server = createServer(async (request, response) => {
    const presented = hash(request.headers.authorization ?? '');
    const operator = timingSafeEqual(presented, operatorKey);
    const delivery = timingSafeEqual(presented, deliveryKey);
    if (!operator && !delivery) return reply(response, 401, {outcome: 'unauthorized'});
    const cutover = request.url === '/cutover';
    if (cutover && !operator) return reply(response, 403, {outcome: 'operator authorization required'});
    if (!cutover && request.url !== '/release') return reply(response, 404, {outcome: 'unavailable'});
    try {
        if (request.method === 'GET') {
            const state = controller.status();
            if (!state) return reply(response, 200, {outcome: 'deployment pending'});
            const {deployed, active, last, supervisedAccepted, unattendedEnabled} = state;
            return reply(response, 200, {deployed, active, last, supervisedAccepted, unattendedEnabled,
                cutover: operator ? state.cutover : state.cutover?.phase});
        }
        if (request.method !== 'POST') return reply(response, 405, {outcome: 'method not allowed'});
        let input = '';
        for await (const chunk of request) {
            input += chunk.toString();
            if (input.length > (cutover ? 8192 : 1024)) return reply(response, 413, {outcome: 'payload too large'});
        }
        let body;
        try { body = JSON.parse(input); }
        catch { return reply(response, 400, {outcome: 'invalid JSON'}); }
        if (cutover) {
            if (body?.action === 'reserve') return reply(response, 200, await controller.reserveCutover(body.plan));
            if (body?.action === 'finish') return reply(response, 200, await controller.finishCutover(body.image, body.schema));
            if (body?.action === 'enable-unattended') return reply(response, 200, await controller.enableUnattended());
            return reply(response, 400, {outcome: 'expected reserve, finish or enable-unattended'});
        }
        if (!body || Object.keys(body).length !== 1 || typeof body.image !== 'string'
                || !body.image.startsWith(imagePrefix) || !/^[a-f0-9]{64}$/.test(body.image.slice(imagePrefix.length))) {
            return reply(response, 400, {outcome: 'expected an immutable SmartSeat image'});
        }
        const result = await controller.promote(body.image, operator);
        return reply(response, result.outcome === 'not approved' ? 403 : 200, result);
    } catch (error) {
        console.error(error.message);
        return reply(response, 503, {outcome: 'release state held for retry'});
    }
});
server.listen(8080);
setInterval(() => controller.tick().catch(error => console.error(error.message)), 5000).unref();
