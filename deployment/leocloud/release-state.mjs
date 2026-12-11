import {closeSync, existsSync, fsyncSync, openSync, readFileSync, renameSync, writeFileSync} from 'node:fs';
import {dirname} from 'node:path';

const commitPattern = /^[a-f0-9]{40}$/;
const digestPattern = /^ghcr\.io\/[a-z0-9]+(?:[._/-][a-z0-9]+)*@sha256:[a-f0-9]{64}$/;

export function validRelease(release) {
    return release && commitPattern.test(release.commit) && digestPattern.test(release.image)
        && Number.isSafeInteger(release.schema) && release.schema > 0;
}

function validCutover(plan, upgrading) {
    return plan && validRelease(plan.candidate) && validRelease(plan.preFallback) && validRelease(plan.postFallback)
        && plan.preFallback.rehearsed === true && plan.postFallback.rehearsed === true
        && plan.preFallback.schema < plan.candidate.schema && plan.postFallback.schema === plan.candidate.schema
        && plan.candidate.image !== plan.preFallback.image && plan.candidate.image !== plan.postFallback.image
        && (plan.preFallback.image !== plan.postFallback.image
            || (upgrading && plan.preFallback.commit === plan.postFallback.commit))
        && digestPattern.test(plan.migrator) && /^[a-f0-9]{64}$/.test(plan.backupSha256)
        && plan.restoreVerified === true && typeof plan.recoveryOperator === 'string'
        && plan.recoveryOperator.trim().length > 0 && plan.recoveryOperator.length <= 160
        && Number.isSafeInteger(plan.windowSeconds) && plan.windowSeconds > 0
        && Number.isFinite(Date.parse(plan.approvedStart)) && Number.isFinite(Date.parse(plan.approvedEnd))
        && Date.parse(plan.approvedEnd) - Date.parse(plan.approvedStart) >= plan.windowSeconds * 1000;
}

export function stateFile(path) {
    return {
        read() {
            if (!existsSync(path)) return null;
            const state = JSON.parse(readFileSync(path, 'utf8'));
            if (!validRelease(state.deployed)) throw new Error('Invalid deployed release in durable state');
            return state;
        },
        write(state) {
            const temporary = path + '.next';
            const fd = openSync(temporary, 'w', 0o600);
            try {
                writeFileSync(fd, JSON.stringify(state, null, 2) + '\n');
                fsyncSync(fd);
            } finally {
                closeSync(fd);
            }
            renameSync(temporary, path);
            const directory = openSync(dirname(path), 'r');
            try {
                fsyncSync(directory);
            } finally {
                closeSync(directory);
            }
        }
    };
}

export function releaseController({store, approved, contains, rollout, smoke, now = Date.now, escalate, windowMs}) {
    let tail = Promise.resolve();

    function serial(operation) {
        const request = tail.then(operation);
        tail = request.catch(() => {});
        return request;
    }

    function expire(state) {
        const cutover = state?.cutover;
        if (cutover && cutover.phase !== 'escalated' && now() >= cutover.deadline) {
            cutover.phase = 'escalated';
            store.write(state);
            escalate({commit: cutover.plan.candidate.commit, image: cutover.plan.candidate.image,
                reason: 'Approved cutover window elapsed before verification'});
        }
        const active = state?.active;
        if (active?.phase !== 'pending' || now() < active.deadline) return;
        active.phase = 'escalated';
        store.write(state);
        escalate({commit: active.release.commit, image: active.release.image, reason: active.reason});
    }

    function finish(state, outcome) {
        state.last = {release: state.active.release, outcome, finishedAt: now()};
        state.active = null;
        store.write(state);
        return {outcome, deployed: state.deployed};
    }

    async function recover(state) {
        await rollout(state.deployed.image, state.active.release.image);
        const verification = await smoke();
        if (verification.status === 'failed') {
            state.active.reason = 'Fallback verification failed';
            store.write(state);
            return {outcome: 'recovery pending'};
        }
        if (verification.status !== 'verified') {
            state.active.reason = 'Fallback is serving reads and awaiting a fresh heartbeat';
            store.write(state);
            return {outcome: 'recovery pending'};
        }
        return finish(state, 'recovered');
    }

    async function resume(state, operator) {
        const active = state.active;
        if (active.phase === 'recovering') return recover(state);
        expire(state);
        if (active.phase === 'escalated' && !operator) return {outcome: 'verification escalated'};
        if (active.phase === 'rollout') {
            try {
                await rollout(active.release.image, state.deployed.image);
            } catch (error) {
                if (!error.rolloutFailed) throw error;
                active.phase = 'recovering';
                active.reason = 'Candidate failed rollout readiness';
                store.write(state);
                return recover(state);
            }
            active.phase = 'verifying';
            store.write(state);
        }
        const verification = await smoke();
        if (verification.status === 'failed') {
            active.phase = 'recovering';
            active.reason = verification.reason;
            store.write(state);
            return recover(state);
        }
        if (verification.status === 'verified') {
            state.deployed = active.release;
            return finish(state, 'verified');
        }
        active.phase = 'pending';
        active.reason = verification.reason;
        store.write(state);
        expire(state);
        return {outcome: active.phase === 'escalated' ? 'verification escalated' : 'verification pending'};
    }

    async function request(image, operator) {
        const state = store.read();
        if (!state?.supervisedAccepted || (!operator && !state.unattendedEnabled)) {
            return {outcome: 'deployment pending'};
        }
        if (state.active) {
            expire(state);
            if (operator && image === state.deployed.image && ['pending', 'escalated'].includes(state.active.phase)) {
                state.active.phase = 'recovering';
                state.active.reason = 'Operator selected the rehearsed previous release';
                store.write(state);
                return recover(state);
            }
            if (state.active.release.image !== image) return {outcome: 'another release is pending'};
            return resume(state, operator);
        }
        const releases = approved();
        const release = releases.find(record => record.image === image);
        if (!validRelease(release) || !(await contains('main', release.commit))) return {outcome: 'not approved'};
        if (release.image === state.deployed.image) return {outcome: 'already deployed', deployed: state.deployed};
        if (release.schema !== state.deployed.schema || !state.deployed.rehearsed) {
            return {outcome: 'compatible recovery checkpoint required'};
        }
        if (release.commit === state.deployed.commit || !(await contains(release.commit, state.deployed.commit))) {
            return {outcome: 'superseded'};
        }
        for (const other of releases) {
            if (other.commit !== release.commit && await contains(other.commit, release.commit)
                    && await contains('main', other.commit)) return {outcome: 'superseded'};
        }
        state.active = {release, phase: 'rollout', deadline: now() + windowMs};
        store.write(state);
        return resume(state, operator);
    }

    async function reserveCutover(plan) {
        const existing = store.read();
        const upgrading = existing?.supervisedAccepted === true;
        if (existing?.active) return {outcome: 'another release is pending'};
        if (!validCutover(plan, upgrading || existing?.cutover?.upgrading === true)) {
            return {outcome: 'cutover prerequisites missing'};
        }
        if (existing?.cutover) {
            return {outcome: existing.cutover.plan.candidate.image === plan.candidate.image
                ? 'cutover already reserved' : 'another release is pending'};
        }
        if (existing?.deployed.schema > plan.preFallback.schema) return {outcome: 'schema checkpoint already advanced'};
        if (upgrading && (existing.deployed.image !== plan.preFallback.image
                || existing.deployed.commit !== plan.preFallback.commit
                || existing.deployed.schema !== plan.preFallback.schema || !existing.deployed.rehearsed)) {
            return {outcome: 'pre-migration fallback does not match the deployed checkpoint'};
        }
        if (now() < Date.parse(plan.approvedStart) || now() + plan.windowSeconds * 1000 > Date.parse(plan.approvedEnd)) {
            return {outcome: 'outside approved cutover window'};
        }
        const releases = approved();
        const candidate = releases.find(record => record.image === plan.candidate.image);
        if (!candidate || candidate.commit !== plan.candidate.commit || candidate.schema !== plan.candidate.schema
                || !(await contains('main', candidate.commit))) return {outcome: 'not approved'};
        if (upgrading && (candidate.commit === existing.deployed.commit
                || !(await contains(candidate.commit, existing.deployed.commit)))) return {outcome: 'superseded'};
        for (const other of releases) {
            if (other.commit !== candidate.commit && await contains(other.commit, candidate.commit)
                    && await contains('main', other.commit)) return {outcome: 'superseded'};
        }
        store.write({
            supervisedAccepted: false,
            unattendedEnabled: false,
            deployed: plan.preFallback,
            cutover: {phase: 'reserved', plan, deadline: now() + plan.windowSeconds * 1000,
                upgrading, previouslyUnattended: existing?.unattendedEnabled === true}
        });
        return {outcome: 'cutover reserved'};
    }

    async function finishCutover(image, confirmedSchema) {
        const state = store.read();
        const cutover = state?.cutover;
        if (!cutover) return {outcome: 'no cutover reserved'};
        const {candidate, preFallback, postFallback} = cutover.plan;
        const compatible = [candidate, preFallback, postFallback].find(record =>
            record.image === image && record.schema === confirmedSchema);
        if (!compatible) return {outcome: 'schema checkpoint or image does not match the reservation'};
        // Using the same desired and expected image makes this a pure readiness check.
        await rollout(image, image);
        const verification = await smoke();
        if (verification.status !== 'verified') {
            cutover.phase = verification.status;
            cutover.reason = verification.reason;
            store.write(state);
            return {outcome: verification.status};
        }
        const completed = compatible.image === candidate.image;
        state.last = {release: compatible, outcome: completed ? 'verified' : 'recovered', finishedAt: now()};
        state.deployed = compatible;
        state.supervisedAccepted = completed || cutover.upgrading === true;
        state.unattendedEnabled = cutover.previouslyUnattended === true;
        state.cutover = null;
        store.write(state);
        return {outcome: completed ? 'verified' : 'recovered'};
    }

    function enableUnattended() {
        const state = store.read();
        if (!state?.supervisedAccepted || state.deployed.rehearsed !== true) {
            return {outcome: 'verified cutover and rehearsed recovery required'};
        }
        if (state.cutover || state.active) return {outcome: 'another release is pending'};
        if (!state.unattendedEnabled) {
            state.unattendedEnabled = true;
            store.write(state);
        }
        return {outcome: 'unattended release enabled'};
    }

    return {
        promote: (image, operator = false) => serial(() => request(image, operator)),
        reserveCutover: plan => serial(() => reserveCutover(plan)),
        finishCutover: (image, schema) => serial(() => finishCutover(image, schema)),
        enableUnattended: () => serial(enableUnattended),
        status: () => store.read(),
        tick: () => serial(() => expire(store.read()))
    };
}
