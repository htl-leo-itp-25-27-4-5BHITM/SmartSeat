import {setTimeout as delay} from 'node:timers/promises';

const [origin, knownDate, knownSeatArg, expectedCountArg, testSeatArg, waitSecondsArg] = process.argv.slice(2);
const knownSeat = Number(knownSeatArg);
const expectedCount = Number(expectedCountArg);
const testSeat = Number(testSeatArg);
const waitSeconds = Number(waitSecondsArg);
const positiveInteger = value => Number.isSafeInteger(value) && value > 0;
const validDate = /^\d{4}-\d{2}-\d{2}$/.test(knownDate ?? '');
let base;
try {
    base = new URL(origin);
    if (!['https:', 'http:'].includes(base.protocol) || base.username || base.password ||
        base.pathname !== '/' || base.search || base.hash) {
        base = null;
    }
} catch {
    base = null;
}
if (!base || !validDate || !positiveInteger(knownSeat) || !positiveInteger(expectedCount) ||
    !positiveInteger(testSeat) || !positiveInteger(waitSeconds) || waitSeconds > 3600) {
    console.error('Usage: node verify.mjs ORIGIN HISTORY_DATE KNOWN_SEAT_ID EXPECTED_COUNT TEST_SEAT_ID WAIT_SECONDS');
    process.exit(2);
}

async function request(path) {
    const response = await fetch(new URL(path, base), {signal: AbortSignal.timeout(6000), redirect: 'error'});
    if (!response.ok) throw new Error(path + ' returned HTTP ' + response.status);
    return response;
}

async function historyCount(date, id) {
    const history = await (await request('/api/dashboard/history/count/' + date)).json();
    return history.find(seat => seat.seat_id === id)?.count ?? 0;
}

function occupancy(seat) {
    return JSON.stringify([seat.state, seat.status, seat.occupiedSince]);
}

function outcome(status, reason, exitCode) {
    console.log(JSON.stringify({status, reason, testSeat}));
    process.exitCode = exitCode;
}

let socket;
try {
    await request('/q/health/ready');
    const page = await (await request('/dashboard.html')).text();
    if (!/<html/i.test(page)) throw new Error('Dashboard is missing');
    if (await historyCount(knownDate, knownSeat) !== expectedCount) {
        throw new Error('Known closed-date history did not match');
    }
    const live = await (await request('/api/dashboard/history/occupancy/live')).json();
    const initialCount = await historyCount(live.date, testSeat);
    const websocket = new URL('/ws/seats', base);
    websocket.protocol = base.protocol === 'https:' ? 'wss:' : 'ws:';
    socket = new WebSocket(websocket);
    let firstSeat;
    let recentSeat;
    let unexpectedChange = false;
    let disconnected = false;
    const initialSnapshot = new Promise((resolve, reject) => {
        socket.addEventListener('message', event => {
            try {
                const snapshot = JSON.parse(event.data);
                const seat = snapshot.find(entry => entry.id === testSeat);
                if (!seat) throw new Error('Dedicated test seat is missing from the snapshot');
                firstSeat ??= seat;
                recentSeat = seat;
                unexpectedChange ||= occupancy(seat) !== occupancy(firstSeat);
                resolve();
            } catch (error) {
                reject(error);
                disconnected = true;
            }
        });
        socket.addEventListener('error', () => reject(new Error('WebSocket connection failed')));
        socket.addEventListener('close', () => { disconnected = true; });
    });
    await Promise.race([initialSnapshot, delay(6000, 'timeout', {ref: false}).then(() => {
        throw new Error('Initial WebSocket snapshot timed out');
    })]);

    const started = Date.now();
    const previousSeenAt = Date.parse(firstSeat.sensorLastSeenAt) || 0;
    const deadline = started + waitSeconds * 1000;
    function fresh() {
        return Date.parse(recentSeat.sensorLastSeenAt) > Math.max(started, previousSeenAt);
    }
    while (!fresh() && !unexpectedChange && !disconnected && Date.now() < deadline) {
        await delay(250);
    }
    await request('/q/health/ready');
    if (await historyCount(knownDate, knownSeat) !== expectedCount) {
        throw new Error('Known closed-date history did not match after verification');
    }
    if (disconnected) {
        throw new Error('WebSocket disconnected before verification completed');
    }
    const newCount = await historyCount(live.date, testSeat);
    const finalLive = await (await request('/api/dashboard/history/occupancy/live')).json();
    if (live.date !== finalLive.date) {
        outcome('verification pending', 'The test crossed the service date boundary. Retry with a fresh baseline.', 3);
    } else if (unexpectedChange || initialCount !== newCount) {
        outcome('verification pending', 'Test seat occupancy or history changed during the observation window.', 3);
    } else if (!fresh()) {
        const brokerReady = await request('/q/health/group/mqtt').then(() => true, () => false);
        outcome('verification pending', brokerReady ? 'No fresh test-device heartbeat.' : 'MQTT subscription is down.', 3);
    } else {
        outcome('verified', 'A fresh test-seat observation reached the WebSocket and matched the occupancy and history baseline.', 0);
    }
} catch (error) {
    outcome('failed', error.message, 1);
} finally {
    socket?.close();
}
