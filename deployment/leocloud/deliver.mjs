import {appendFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';

const pendingOutcomes = new Set([
    'deployment pending', 'another release is pending', 'compatible recovery checkpoint required',
    'verification pending', 'verification escalated', 'recovery pending', 'recovered',
    'release state held for retry', 'not approved', 'superseded'
]);

export async function deliver({origin, token, repository, commit, image}, request = fetch, wait = delay) {
    const repositoryPath = repository?.toLowerCase();
    const prefix = `ghcr.io/${repositoryPath}@sha256:`;
    if (!/^[\w.-]+\/[\w.-]+$/.test(repositoryPath ?? '') || !/^[a-f0-9]{40}$/.test(commit ?? '')
            || !image?.startsWith(prefix) || !/^[a-f0-9]{64}$/.test(image.slice(prefix.length))) {
        return 'invalid published release identity';
    }
    const base = URL.parse(origin ?? '');
    if (base?.protocol !== 'https:' || base.username || base.password || base.pathname !== '/'
            || base.search || base.hash || !token || !/^[!-~]+$/.test(token)) {
        return 'invalid LeoCloud release route or delivery credential';
    }

    const url = new URL('/release', base);
    const headers = {Authorization: `Bearer ${token}`, 'Content-Type': 'application/json'};
    const isCandidate = release => release?.image === image && release.commit === commit;
    const call = (method, timeout, body) => request(url, {
        method, headers, body, redirect: 'error', signal: AbortSignal.timeout(timeout)
    });

    try {
        const response = await call('POST', 9 * 60_000, JSON.stringify({image}));
        if (response.status < 500 && !response.ok && response.status !== 403) {
            return `release request rejected (HTTP ${response.status})`;
        }
        const result = await response.json();
        if (response.ok && ['verified', 'already deployed'].includes(result.outcome)) {
            return isCandidate(result.deployed) ? result.outcome : 'executor reported a different release';
        }
        if (pendingOutcomes.has(result.outcome)) return result.outcome;
        if (response.status < 500) return 'unexpected release executor response';
    } catch {
        // The executor may have accepted the request before the connection dropped.
    }

    // Reconcile through the read-only status endpoint. The executor owns the rollout lock.
    const deadline = Date.now() + 9 * 60_000;
    while (Date.now() < deadline) {
        try {
            const response = await call('GET', 8_000);
            if (response.ok) {
                const status = await response.json();
                if (isCandidate(status.deployed)) return 'verified';
                if (isCandidate(status.active?.release)) {
                    if (status.active.phase === 'pending') return 'verification pending';
                    if (status.active.phase === 'escalated') return 'verification escalated';
                } else if (isCandidate(status.last?.release) && status.last.outcome === 'recovered') {
                    return 'recovered';
                }
            } else if (response.status < 500) {
                return `release status unavailable (HTTP ${response.status})`;
            }
        } catch {
            // A temporary routing failure can also affect the status request.
        }
        await wait(5_000);
    }
    return 'deployment pending, executor state could not be confirmed';
}

if (import.meta.main) {
    const {SMARTSEAT_RELEASE_ORIGIN, SMARTSEAT_DELIVERY_TOKEN, SMARTSEAT_RELEASE_IMAGE,
        GITHUB_REPOSITORY, GITHUB_SHA, GITHUB_STEP_SUMMARY} = process.env;
    const outcome = await deliver({origin: SMARTSEAT_RELEASE_ORIGIN, token: SMARTSEAT_DELIVERY_TOKEN,
        image: SMARTSEAT_RELEASE_IMAGE, repository: GITHUB_REPOSITORY, commit: GITHUB_SHA});
    const message = `LeoCloud release: ${outcome}.`;
    console.log(message);
    if (GITHUB_STEP_SUMMARY) appendFileSync(GITHUB_STEP_SUMMARY, message + '\n');
    if (!['verified', 'already deployed', 'superseded'].includes(outcome)) process.exitCode = 1;
}
