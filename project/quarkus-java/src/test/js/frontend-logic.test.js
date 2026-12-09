const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const {
    buildChartModel,
    prepareLiveOccupancy,
    buildLiveChartModel,
    chartSeatFingerprint,
    formatElapsed,
    formatLastSeenAge,
    groupSeatsByFloor,
    healthSummary,
    createSensorHealthRow,
    seatDataFingerprint,
    shiftIsoDate
} = require("../../main/resources/META-INF/resources/scripts/frontend-logic.js");

test("groups extra and non-contiguous catalog seats without placeholders", () => {
    const groups = groupSeatsByFloor([
        {id: 42, name: "Ruhezone", floor: "2OG", mapX: 0.4, mapY: 0.5},
        {id: 2, name: "Fenster", floor: "1OG", mapX: 0.2, mapY: 0.3},
        {id: 99, name: "Flexplatz", floor: "2OG", mapX: null, mapY: 2}
    ], ["1OG", "2OG", "3OG"]);

    assert.deepEqual(groups.map(group => group.floor), ["1OG", "2OG", "3OG"]);
    assert.deepEqual(groups.flatMap(group => group.seats.map(seat => seat.id)), [2, 42, 99]);
    assert.deepEqual(groups[1].placeable.map(seat => seat.id), [42]);
    assert.deepEqual(groups[1].unplaced.map(seat => seat.id), [99]);
    assert.deepEqual(groups[2].seats, []);
});

test("builds named percent series from explicit keys", () => {
    const model = buildChartModel([
        {seatId: 42, seatName: "Ruhezone", hour: "10:00", occupancy: 0.125},
        {seatId: 2, seatName: "Fenster", hour: "10:00", occupancy: 1},
        {seatId: 42, seatName: "Ruhezone", hour: "11:00", occupancy: 0.5},
        {seatId: 2, seatName: "Fenster", hour: "11:00", occupancy: 0}
    ]);

    assert.deepEqual(model.hours, ["10:00", "11:00"]);
    assert.deepEqual(model.seatSeries.map(series => [series.id, series.name]), [
        [2, "Fenster"],
        [42, "Ruhezone"]
    ]);
    assert.deepEqual(model.seatSeries[1].values, [12.5, 50]);
});

test("updates active utilization from the server anchor and caps combined intervals", () => {
    const snapshot = prepareLiveOccupancy({
        asOf: "2026-11-30T13:10:00Z", nextDay: "2026-11-30T23:00:00Z",
        hourRanges: [{hour: 14, start: "2026-11-30T13:00:00Z", end: "2026-11-30T14:00:00Z"}],
        seats: [
            {id: 1, name: "Koje 1", occupiedSince: "2026-11-30T13:10:00Z", completedSeconds: Array(24).fill(0)},
            {id: 2, name: "Koje 2", occupiedSince: "2026-11-30T13:10:00Z", completedSeconds: Array(24).fill(3000)}
        ]
    }, 123);
    const initial = buildLiveChartModel(snapshot, 123);
    const elapsed = buildLiveChartModel(snapshot, 123 + 15 * 60 * 1000);
    assert.equal(initial.hasData, true);
    assert.equal(initial.seatSeries[0].values[14], 0);
    assert.equal(elapsed.seatSeries[0].values[14], 25);
    assert.equal(elapsed.seatSeries[1].values[14], 100);
});

test("allocates active overlap across midnight, a repeated local hour and the next hour", () => {
    const snapshot = prepareLiveOccupancy({
        asOf: "2026-10-25T02:15:00Z", nextDay: "2026-10-25T23:00:00Z",
        hourRanges: [
            {hour: 0, start: "2026-10-24T22:00:00Z", end: "2026-10-24T23:00:00Z"},
            {hour: 1, start: "2026-10-24T23:00:00Z", end: "2026-10-25T00:00:00Z"},
            {hour: 2, start: "2026-10-25T00:00:00Z", end: "2026-10-25T01:00:00Z"},
            {hour: 2, start: "2026-10-25T01:00:00Z", end: "2026-10-25T02:00:00Z"},
            {hour: 3, start: "2026-10-25T02:00:00Z", end: "2026-10-25T03:00:00Z"}
        ],
        seats: [
            {id: 1, name: "Koje 1", occupiedSince: "2026-10-24T21:45:00Z", completedSeconds: Array(24).fill(0)},
            {id: 2, name: "Koje 2", occupiedSince: "2026-10-25T00:45:00Z", completedSeconds: Array(24).fill(0)}
        ]
    }, 0);
    const {seatSeries} = buildLiveChartModel(snapshot, 0);
    assert.deepEqual(seatSeries[0].values.slice(0, 4), [100, 100, 100, 25]);
    assert.deepEqual(seatSeries[1].values.slice(0, 4), [0, 0, 100, 25]);
});

test("skips the missing spring hour and handles empty or future intervals", () => {
    const response = {
        asOf: "2026-03-29T01:30:00Z", nextDay: "2026-03-29T22:00:00Z",
        hourRanges: [
            {hour: 1, start: "2026-03-29T00:00:00Z", end: "2026-03-29T01:00:00Z"},
            {hour: 3, start: "2026-03-29T01:00:00Z", end: "2026-03-29T02:00:00Z"}
        ],
        seats: [{id: 1, name: "Koje 1", occupiedSince: "2026-03-29T00:30:00Z",
            completedSeconds: Array(24).fill(0)}]
    };
    const model = buildLiveChartModel(prepareLiveOccupancy(response, 0), 0);
    assert.deepEqual(model.seatSeries[0].values.slice(1, 4), [50, 0, 50]);
    for (const start of [null, "2026-03-29T01:31:00Z"]) {
        response.seats[0].occupiedSince = start;
        assert.equal(buildLiveChartModel(prepareLiveOccupancy(response, 0), 0).hasData, false);
    }
});

test("chart invalidation tracks only identity, name, occupancy and active start", () => {
    const seat = {id: 1, name: "Koje 1", state: "OCCUPIED", occupiedSince: "2026-11-30T13:00:00Z"};
    const fingerprint = chartSeatFingerprint([seat]);
    assert.equal(fingerprint, chartSeatFingerprint([{...seat, sensorHealthState: "ONLINE", mapX: 0.9}]));
    assert.notEqual(fingerprint, chartSeatFingerprint([{...seat, name: "Fenster"}]));
    assert.notEqual(fingerprint, chartSeatFingerprint([{...seat, state: "FREE", occupiedSince: null}]));
    assert.notEqual(fingerprint, chartSeatFingerprint([{...seat, occupiedSince: "2026-11-30T13:01:00Z"}]));
});

test("calculates elapsed time from the absolute instant without a timezone offset", () => {
    const start = "2026-10-02T10:00:00Z";
    assert.equal(formatElapsed(start, Date.parse("2026-10-02T10:00:05Z")), "5 s");
    assert.equal(formatElapsed(start, Date.parse("2026-10-02T09:59:59Z")), "0 s");
});

test("moves the selected chart date by exactly one local calendar day", () => {
    assert.equal(shiftIsoDate("2026-10-02", -1), "2026-10-01");
    assert.equal(shiftIsoDate("2026-10-31", 1), "2026-11-01");
    assert.equal(shiftIsoDate("2026-12-31", 1), "2027-01-01");
    assert.equal(shiftIsoDate("2028-02-28", 1), "2028-02-29");
});

test("summarizes all sensor states and reflects recovery", () => {
    const sensors = [
        {sensorHealthState: "UNKNOWN"}, {sensorHealthState: "ONLINE"},
        {sensorHealthState: "STALE"}, {sensorHealthState: "OFFLINE"}
    ];
    assert.deepEqual(healthSummary(sensors), {
        total: 4, UNKNOWN: 1, ONLINE: 1, STALE: 1, OFFLINE: 1
    });
    sensors[3].sensorHealthState = "ONLINE";
    assert.deepEqual(healthSummary(sensors), {
        total: 4, UNKNOWN: 1, ONLINE: 2, STALE: 1, OFFLINE: 0
    });
});

test("formats nullable and absolute sensor last-seen instants", () => {
    assert.equal(formatLastSeenAge(null), "Noch keine Meldung empfangen");
    assert.equal(formatLastSeenAge("invalid"), "Zeitpunkt nicht verfügbar");
    assert.equal(formatLastSeenAge("2026-11-23T10:00:00Z", Date.parse("2026-11-23T10:00:42Z")), "Vor 42 s");
    assert.equal(formatLastSeenAge("2026-11-23T10:00:00Z", Date.parse("2026-11-23T11:02:00Z")), "Vor 1 h 2 min");
});

test("renders names through textContent and keeps a textual non-color state", () => {
    class Element {
        constructor(tag) { this.tag = tag; this.children = []; this.dataset = {}; this.attributes = {}; this.textContent = ""; }
        setAttribute(name, value) { this.attributes[name] = value; }
        append(...children) { this.children.push(...children); }
    }
    const documentRef = {createElement: tag => new Element(tag)};
    const row = createSensorHealthRow(documentRef, {
        id: 1, name: "<img src=x onerror=alert(1)>",
        sensorHealthState: "OFFLINE", sensorLastSeenAt: null
    });
    assert.equal(row.dataset.state, "OFFLINE");
    assert.equal(row.children[1].textContent, "<img src=x onerror=alert(1)>");
    assert.equal(row.children[2].textContent, "OFFLINE");
    assert.equal(row.children[3].textContent, "Noch keine Meldung empfangen");
});

test("health-only snapshots keep the seat analytics fingerprint stable", () => {
    const baseline = [{
        id: 1, name: "Koje 1", status: true, state: "FREE", floor: "1OG", wing: "Left",
        mapX: 0.2, mapY: 0.3, occupiedSince: null,
        sensorHealthState: "ONLINE", sensorLastSeenAt: "2026-11-23T10:00:00Z"
    }];
    const heartbeat = [{...baseline[0], sensorLastSeenAt: "2026-11-23T10:00:10Z"}];
    const transition = [{...heartbeat[0], sensorHealthState: "STALE"}];
    const occupied = [{...transition[0], status: false, state: "OCCUPIED", occupiedSince: "2026-11-23T10:00:12Z"}];
    assert.equal(seatDataFingerprint(heartbeat), seatDataFingerprint(baseline));
    assert.equal(seatDataFingerprint(transition), seatDataFingerprint(baseline));
    assert.notEqual(seatDataFingerprint(occupied), seatDataFingerprint(baseline));
});

test("dashboard uses one socket, gates analytics, and exposes a narrow viewport panel", () => {
    const resources = path.resolve(__dirname, "../../main/resources/META-INF/resources");
    const dashboard = fs.readFileSync(path.join(resources, "scripts/dashboard.js"), "utf8");
    assert.equal((dashboard.match(/new WebSocket\(/g) || []).length, 1);
    assert.match(dashboard, /\/ws\/seats/);
    assert.doesNotMatch(dashboard, /\/ws\/sensor-health/);
    assert.match(dashboard, /if \(seatDataChanged\) refreshLeaderboard\(\)/);
    const closeHandler = dashboard.slice(
        dashboard.indexOf("seatSocket.onclose"),
        dashboard.indexOf("};", dashboard.indexOf("seatSocket.onclose")) + 2
    );
    assert.match(closeHandler, /setHealthConnection\(false\)/);
    assert.doesNotMatch(closeHandler, /sensorHealthData\s*=/);

    const html = fs.readFileSync(path.join(resources, "dashboard.html"), "utf8");
    const css = fs.readFileSync(path.join(resources, "styles/dashboard.css"), "utf8");
    assert.match(html, /id="sensor-health"/);
    assert.match(html, /id="sensor-health-list"/);
    assert.match(css, /@media \(max-width: 680px\)/);
    assert.match(css, /\.sensor-health-list \{ overflow: visible; \}/);
});

test("temporary required-check failure", () => {
    throw new Error("Intentional failure for the branch protection rehearsal");
});
