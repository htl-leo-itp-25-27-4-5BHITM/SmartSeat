import assert from 'node:assert/strict';
import {mkdtempSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import test from 'node:test';
import {releaseController, stateFile} from './release-state.mjs';

function release(id, schema = 3) {
    return {image: 'ghcr.io/example/smartseat@sha256:' + id.repeat(64), commit: id.repeat(40), schema, rehearsed: true};
}

function cutoverPlan(candidate, preFallback, postFallback) {
    return {
        candidate, preFallback, postFallback,
        migrator: release('e').image, backupSha256: 'f'.repeat(64), restoreVerified: true,
        recoveryOperator: 'fixture operator', approvedStart: new Date(0).toISOString(),
        approvedEnd: new Date(10000).toISOString(), windowSeconds: 5
    };
}

function fixture(t) {
    const root = mkdtempSync(join(tmpdir(), 'smartseat-release-state-'));
    t.after(() => rmSync(root, {recursive: true, force: true}));
    const store = stateFile(join(root, 'release.json'));
    const [current, early, later] = ['a', 'b', 'c'].map(id => release(id));
    const calls = [];
    const escalations = [];
    let time = 0;
    let catalog = [early];
    store.write({supervisedAccepted: true, unattendedEnabled: true, deployed: current});
    const contains = async (after, before) => after === 'main'
        || after.charAt(0) >= before.charAt(0);
    const options = {
        store, approved: () => catalog, contains, now: () => time, windowMs: 2000,
        rollout: async image => { calls.push(image); },
        smoke: async () => ({status: 'verified'}),
        escalate: record => escalations.push(record)
    };
    return {
        current, early, later, calls, escalations, store,
        setTime: value => { time = value; },
        setCatalog: value => { catalog = value; },
        controller: overrides => releaseController({...options, ...overrides})
    };
}

test('skips an older build before mutating and rejects unapproved images', async t => {
    const f = fixture(t);
    f.setCatalog([f.later, f.early]);
    const release = f.controller();
    assert.equal((await release.promote(f.early.image)).outcome, 'superseded');
    assert.equal((await release.promote('ghcr.io/example/smartseat@sha256:' + '0'.repeat(64))).outcome, 'not approved');
    assert.deepEqual(f.calls, []);
    assert.equal((await release.promote(f.later.image)).outcome, 'verified');
    assert.equal((await release.promote(f.early.image)).outcome, 'superseded');
    assert.deepEqual(f.calls, [f.later.image]);
});

test('serializes supervised and unattended triggers around the same rollout', async t => {
    const f = fixture(t);
    let allowRollout;
    let started;
    const firstStarted = new Promise(resolve => { started = resolve; });
    const release = f.controller({
        rollout: async image => {
            f.calls.push(image);
            started();
            await new Promise(resolve => { allowRollout = resolve; });
        }
    });
    const supervised = release.promote(f.early.image, true);
    await firstStarted;
    f.setCatalog([f.early, f.later]);
    const unattended = release.promote(f.early.image);
    allowRollout();
    assert.equal((await supervised).outcome, 'verified');
    assert.deepEqual(await unattended, {outcome: 'already deployed', deployed: f.early});
    assert.deepEqual(f.calls, [f.early.image]);
});

test('loads an interrupted release from disk before accepting another', async t => {
    const f = fixture(t);
    const first = f.controller({rollout: async () => { throw new Error('connection interrupted'); }});
    await assert.rejects(first.promote(f.early.image), /interrupted/);
    assert.equal(f.store.read().active.phase, 'rollout');
    f.setCatalog([f.early, f.later]);
    const resumed = f.controller();
    assert.equal((await resumed.promote(f.later.image)).outcome, 'another release is pending');
    assert.equal((await resumed.promote(f.early.image)).outcome, 'verified');
    assert.deepEqual(f.calls, [f.early.image]);
});

test('holds promotion and escalates without reverting on missing heartbeat evidence', async t => {
    const f = fixture(t);
    const release = f.controller({smoke: async () => ({status: 'verification pending', reason: 'heartbeat unavailable'})});
    assert.equal((await release.promote(f.early.image)).outcome, 'verification pending');
    f.setCatalog([f.early, f.later]);
    assert.equal((await release.promote(f.later.image)).outcome, 'another release is pending');
    f.setTime(3000);
    await release.tick();
    await release.tick();
    assert.equal((await release.promote(f.early.image)).outcome, 'verification escalated');
    assert.equal(f.escalations.length, 1);
    assert.deepEqual(f.calls, [f.early.image]);
    const operator = f.controller();
    assert.equal((await operator.promote(f.early.image, true)).outcome, 'verified');
});

test('restores a rehearsed compatible app after a confirmed regression', async t => {
    const f = fixture(t);
    const unverified = {...f.store.read(), deployed: {...f.current, rehearsed: false}};
    f.store.write(unverified);
    assert.equal((await f.controller().promote(f.early.image)).outcome, 'compatible recovery checkpoint required');
    assert.deepEqual(f.calls, []);
    f.store.write({...unverified, deployed: f.current});
    let check = 0;
    const release = f.controller({smoke: async () => ++check === 1
        ? {status: 'failed', reason: 'known history mismatch'} : {status: 'verified'}});
    assert.equal((await release.promote(f.early.image)).outcome, 'recovered');
    assert.deepEqual(f.calls, [f.early.image, f.current.image]);
    assert.equal(f.store.read().deployed.image, f.current.image);
});

test('stays pending before first cutover or while unattended mode is disabled', async t => {
    const f = fixture(t);
    const state = f.store.read();
    f.store.write({...state, supervisedAccepted: false});
    assert.equal((await f.controller().promote(f.early.image, true)).outcome, 'deployment pending');
    f.store.write({...state, unattendedEnabled: false});
    assert.equal((await f.controller().promote(f.early.image)).outcome, 'deployment pending');
    assert.deepEqual(f.calls, []);
});

test('requires a verified, idle recovery checkpoint to enable unattended delivery', async t => {
    const f = fixture(t);
    const state = {...f.store.read(), unattendedEnabled: false};
    const controller = f.controller();
    f.store.write({...state, supervisedAccepted: false});
    assert.equal((await controller.enableUnattended()).outcome, 'verified cutover and rehearsed recovery required');
    f.store.write({...state, deployed: {...f.current, rehearsed: false}});
    assert.equal((await controller.enableUnattended()).outcome, 'verified cutover and rehearsed recovery required');
    f.store.write({...state, active: {release: f.early, phase: 'verifying'}});
    assert.equal((await controller.enableUnattended()).outcome, 'another release is pending');
    assert.equal((await controller.promote(f.early.image)).outcome, 'deployment pending');
    assert.deepEqual(f.calls, []);
    f.store.write(state);
    assert.equal((await controller.enableUnattended()).outcome, 'unattended release enabled');
    const restarted = f.controller();
    assert.equal(restarted.status().unattendedEnabled, true);
    assert.equal((await restarted.promote(f.early.image)).outcome, 'verified');
});

test('requires both checkpoint fallbacks before reserving first cutover', async t => {
    const f = fixture(t);
    const preFallback = release('a', 1);
    const postFallback = release('d');
    f.store.write({deployed: preFallback, supervisedAccepted: false});
    const controller = f.controller();
    const plan = cutoverPlan(f.early, preFallback, postFallback);
    assert.equal((await controller.reserveCutover({...plan, postFallback: null})).outcome, 'cutover prerequisites missing');
    assert.equal((await controller.reserveCutover(plan)).outcome, 'cutover reserved');
    assert.equal((await f.controller().reserveCutover(plan)).outcome, 'cutover already reserved');
    assert.equal((await controller.promote(f.early.image)).outcome, 'deployment pending');
    assert.equal((await controller.finishCutover(preFallback.image, 3)).outcome,
        'schema checkpoint or image does not match the reservation');
    assert.deepEqual(f.calls, []);
    assert.equal((await f.controller().finishCutover(postFallback.image, 3)).outcome, 'recovered');
    assert.equal((await controller.reserveCutover(plan)).outcome, 'schema checkpoint already advanced');
    assert.deepEqual(f.calls, [postFallback.image]);
});

test('holds all promotions during a later schema upgrade and records the verified checkpoint', async t => {
    const f = fixture(t);
    const candidate = release('b', 4);
    const postFallback = {...f.current, schema: 4};
    const plan = cutoverPlan(candidate, f.current, postFallback);
    f.setCatalog([candidate]);
    const controller = f.controller();
    assert.equal((await controller.promote(candidate.image, true)).outcome, 'compatible recovery checkpoint required');
    assert.equal((await controller.reserveCutover({...plan, preFallback: release('d')})).outcome,
        'pre-migration fallback does not match the deployed checkpoint');
    assert.equal((await controller.reserveCutover(plan)).outcome, 'cutover reserved');
    const resumed = f.controller();
    assert.equal((await resumed.reserveCutover(plan)).outcome, 'cutover already reserved');
    assert.equal((await resumed.promote(candidate.image, true)).outcome, 'deployment pending');
    assert.equal((await resumed.finishCutover(candidate.image, 3)).outcome,
        'schema checkpoint or image does not match the reservation');
    assert.equal((await resumed.finishCutover(candidate.image, 4)).outcome, 'verified');
    assert.deepEqual(f.calls, [candidate.image]);
    assert.deepEqual(f.store.read().deployed, candidate);
});

test('preserves the operator release path when the already verified app recovers on either checkpoint', async t => {
    for (const schema of [3, 4]) {
        const f = fixture(t);
        const candidate = release('b', 4);
        const postFallback = {...f.current, schema: 4};
        f.setCatalog([candidate]);
        f.store.write({...f.store.read(), unattendedEnabled: false});
        assert.equal((await f.controller().reserveCutover(cutoverPlan(candidate, f.current, postFallback))).outcome,
            'cutover reserved');
        const resumed = f.controller();
        assert.equal((await resumed.finishCutover(f.current.image, schema)).outcome, 'recovered');
        assert.equal(f.store.read().deployed.schema, schema);
        assert.equal(f.store.read().supervisedAccepted, true);
        assert.equal(f.store.read().unattendedEnabled, false);
        assert.equal(f.store.read().cutover, null);
    }
});
