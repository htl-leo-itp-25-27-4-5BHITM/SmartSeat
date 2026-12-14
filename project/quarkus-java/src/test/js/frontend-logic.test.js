const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const {
    buildAverageChartModel,
    buildLiveChartModel,
    filterChartModel,
    formatElapsed,
    formatLastSeenAge,
    groupSeatsByFloor,
    healthSummary,
    createSensorHealthRow,
    seatDataFingerprint
} = require("../../main/resources/META-INF/resources/scripts/frontend-logic.js");

test("groups extra and non-contiguous catalog seats without placeholders", () => {
    const groups = groupSeatsByFloor([
        {id: 42, name: "Ruhezone", floor: "2OG", mapX: 0.4, mapY: 0.5},
        {id: 2, name: "Fenster", floor: "1OG", mapX: 0.2, mapY: 0.3},
        {id: 99, name: "Flexplatz", floor: "2OG", mapX: null, mapY: 0.3},
        {id: 100, floor: "2OG", mapX: "  ", mapY: 0.3},
        {id: 101, floor: "2OG", mapX: 0.3, mapY: 1.01},
        {id: 102, floor: "2OG", mapX: 0, mapY: "0"},
        {id: 103, floor: "2OG", mapX: 0.3, mapY: false}
    ], ["1OG", "2OG", "3OG"]);

    assert.deepEqual(groups.map(group => group.floor), ["1OG", "2OG", "3OG"]);
    assert.deepEqual(groups.flatMap(group => group.seats.map(seat => seat.id)), [2, 42, 99, 100, 101, 102, 103]);
    assert.deepEqual(groups[1].placeable.map(seat => seat.id), [42, 102]);
    assert.deepEqual(groups[1].unplaced.map(seat => seat.id), [99, 100, 101, 103]);
    assert.deepEqual(groups[2].seats, []);
});

test("keeps average percent and minutes aligned after filtering to school hours", () => {
    const weekdaySeconds = Array(24).fill(0);
    weekdaySeconds[9] = 900;
    weekdaySeconds[22] = 3600;
    const model = buildAverageChartModel({
        seats: [{id: 42, name: "Ruhezone", averageSeconds: weekdaySeconds}]
    });
    const school = filterChartModel(model, 7, 22);

    assert.equal(school.hours.length, 15);
    assert.equal(school.hours[0], "07:00");
    assert.equal(school.hours.at(-1), "21:00");
    assert.equal(school.seatSeries[0].values[2], 25);
    assert.equal(school.seatSeries[0].averageMinutes[2], 15);
    assert.equal(filterChartModel(model, 23, 24).hours[0], "23:00");
    assert.equal(filterChartModel(model, 23, 24).hasData, false);
});

test("keeps missing samples distinct from zero and leaves an empty average without data", () => {
    const seconds = Array(24).fill(0);
    seconds[2] = null;
    const model = buildAverageChartModel({seats: [{id: 7, name: "Koje", averageSeconds: seconds}]});
    const filtered = filterChartModel(model, 1, 4);
    assert.deepEqual(filtered.seatSeries[0].values, [0, null, 0]);
    assert.deepEqual(filtered.seatSeries[0].averageMinutes, [0, null, 0]);
    assert.equal(filtered.hasData, false);
    assert.equal(buildAverageChartModel({seats: []}).hasData, false);
});

test("adds today's active occupancy to history up to the snapshot time", () => {
    const completedSeconds = Array(24).fill(0);
    completedSeconds[8] = 300;
    const atUtcHour = hour => `2026-12-10T${String(hour).padStart(2, "0")}:00:00Z`;
    const model = buildLiveChartModel({
        date: "2026-12-10",
        asOf: "2026-12-10T08:15:00Z",
        hourRanges: [7, 8, 9, 10].map(hour => ({
            hour,
            start: atUtcHour(hour - 1),
            end: atUtcHour(hour)
        })),
        seats: [{id: 1, name: "Koje", completedSeconds, occupiedSince: "2026-12-10T07:50:00Z"}]
    });
    const filtered = filterChartModel(model, 7, 11);
    assert.deepEqual(filtered.seatSeries[0].values, [0, 25, 25, null]);
    assert.deepEqual(filtered.seatSeries[0].averageMinutes, [0, 15, 15, null]);
    assert.equal(completedSeconds[8], 300);
    assert.equal(model.isWeekend, false);
});

test("caps today's repeated clock hour and takes the weekday from the application date", () => {
    const model = buildLiveChartModel({
        date: "2026-10-25",
        asOf: "2026-10-25T02:05:00Z",
        hourRanges: [
            {hour: 2, start: "2026-10-25T00:00:00Z", end: "2026-10-25T01:00:00Z"},
            {hour: 2, start: "2026-10-25T01:00:00Z", end: "2026-10-25T02:00:00Z"}
        ],
        seats: [{id: 1, name: "Koje", completedSeconds: Array(24).fill(0), occupiedSince: "2026-10-24T23:59:00Z"}]
    });
    assert.equal(model.seatSeries[0].values[2], 100);
    assert.equal(model.seatSeries[0].averageMinutes[2], 60);
    assert.equal(model.isWeekend, true);
});

test("calculates elapsed time from the absolute instant without a timezone offset", () => {
    const start = "2026-10-02T10:00:00Z";
    assert.equal(formatElapsed(start, Date.parse("2026-10-02T10:00:05Z")), "5 s");
    assert.equal(formatElapsed(start, Date.parse("2026-10-02T09:59:59Z")), "0 s");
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
    assert.match(dashboard, /availability\.snapshot\(seats\)/);
    assert.doesNotMatch(dashboard, /leaderboard|dashboard\/histories/i);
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
    assert.doesNotMatch(css, /\boverflow(?:-[xy])?\s*:\s*(?:auto|scroll|hidden|clip)\b/);
});
