import assert from 'node:assert/strict';
import test from 'node:test';
import {deliver} from './deliver.mjs';

const config = {
    origin: 'https://executor.example', token: 'delivery-token', repository: 'Example/SmartSeat',
    commit: 'a'.repeat(40), image: `ghcr.io/example/smartseat@sha256:${'b'.repeat(64)}`
};
const release = {commit: config.commit, image: config.image};

test('submits only the published digest to the approved HTTPS route', async () => {
    let sent;
    const outcome = await deliver(config, async (url, options) => {
        sent = {url, options};
        return Response.json({outcome: 'verified', deployed: release});
    });
    assert.equal(outcome, 'verified');
    assert.equal(sent.url.href, 'https://executor.example/release');
    assert.equal(sent.options.method, 'POST');
    assert.equal(sent.options.redirect, 'error');
    assert.equal(sent.options.headers.Authorization, 'Bearer delivery-token');
    assert.deepEqual(JSON.parse(sent.options.body), {image: config.image});
});

test('rejects invalid routing and mutable or foreign images before sending the token', async () => {
    const unexpected = () => Promise.resolve(Response.json({outcome: 'unexpected request'}));
    assert.equal(await deliver({...config, origin: 'http://executor.example'}, unexpected),
        'invalid LeoCloud release route or delivery credential');
    assert.equal(await deliver({...config, image: 'ghcr.io/example/smartseat:latest'}, unexpected),
        'invalid published release identity');
    assert.equal(await deliver({...config, repository: 'another/repository'}, unexpected),
        'invalid published release identity');
});

test('requires the expected release and preserves operator and verification outcomes', async () => {
    assert.equal(await deliver(config, async () => Response.json({outcome: 'verified',
        deployed: {...release, commit: 'c'.repeat(40)}})), 'executor reported a different release');
    assert.equal(await deliver(config, async () => Response.json({outcome: 'not approved'}, {status: 403})),
        'not approved');
    for (const outcome of ['deployment pending', 'verification pending', 'recovered', 'superseded']) {
        assert.equal(await deliver(config, async () => Response.json({outcome})), outcome);
    }
});

test('reconciles an interrupted POST through status reads without resubmitting', async () => {
    const calls = [];
    const outcome = await deliver(config, async (_url, {method}) => {
        calls.push(method);
        if (calls.length === 1) return new Response('Gateway timeout', {status: 504});
        if (calls.length === 2) return Response.json({active: {release, phase: 'verifying'}});
        return Response.json({deployed: release});
    }, async () => {});
    assert.equal(outcome, 'verified');
    assert.deepEqual(calls, ['POST', 'GET', 'GET']);
});
