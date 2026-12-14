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

test("formats nullable and absolute sensor last-seen instants", () => {
    assert.equal(formatLastSeenAge(null), "Noch keine Meldung empfangen");
    assert.equal(formatLastSeenAge("invalid"), "Zeitpunkt nicht verfügbar");
    assert.equal(formatLastSeenAge("2026-11-23T10:00:00Z", Date.parse("2026-11-23T10:00:42Z")), "Vor 42 s");
    assert.equal(formatLastSeenAge("2026-11-23T10:00:00Z", Date.parse("2026-11-23T11:02:00Z")), "Vor 1 h 2 min");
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
    assert.doesNotMatch(html, /id="sensor-health(?:-list|-summary)?"|Sensorstatus/);
    assert.equal(html.match(/id="history-rows"/g).length, 1);
    assert.match(html, /id="section3"[^]*id="sensor-health-connection"/);
    assert.match(dashboard, /Dashboard-Verbindung aktiv.*Dashboard-Verbindung unterbrochen/);
    assert.match(css, /@media \(max-width: 680px\)/);
    assert.doesNotMatch(css, /\boverflow(?:-[xy])?\s*:\s*(?:auto|scroll|hidden|clip)\b/);
});

function availabilityPanel() {
    const elements = {};
    class Element {
        children = [];
        dataset = {};
        style = {};
        append(...nodes) { this.children.push(...nodes); }
        replaceChildren(...nodes) { this.children = nodes; }
        setAttribute(key, value) { this[key] = value; }
        contains() { return false; }
        querySelectorAll() { return []; }
        focus() { this.onfocus(); }
        classList = {toggle() {}};
        getBoundingClientRect() { return {top: 100}; }
    }
    const requests = [];
    const timers = [];
    const source = fs.readFileSync(path.resolve(__dirname,
        "../../main/resources/META-INF/resources/scripts/availability.js"), "utf8");
    const panel = require("node:vm").runInNewContext(source + "\navailability", {
        SmartSeatLogic: require("../../main/resources/META-INF/resources/scripts/frontend-logic.js"),
        document: {createElement: () => new Element(), getElementById: id => elements[id] ??= new Element()},
        setInterval() {}, setTimeout(fn) { timers.push(fn); }, clearTimeout() {}, AbortSignal,
        fetch: url => new Promise(resolve => requests.push((seats, ok = true) => resolve({
            ok, json: () => ({date: url.split("=")[1], zone: "UTC", asOf: new Date().toISOString(),
                start: 0, nextMidnight: 86400000, seats})
        })))
    });
    const rows = () => elements["history-rows"].children.filter(row => row.className === "history-row");
    panel.start();
    return {panel, rows, elements, requests, timers};
}

const settle = () => new Promise(resolve => setImmediate(resolve));
const records = [1, 2].map(id => ({id, name: "Seat " + id,
    intervals: [{start: 0, end: 10000, state: id === 1 ? "ONLINE" : "OFFLINE"}]}));
const snapshot = [{id: 2, name: "B", sensorHealthState: "STALE"},
    {id: 1, name: "<img>", sensorHealthState: "ONLINE"}];

for (const liveFirst of [true, false]) {
    test("joins availability by ID, live first = " + liveFirst, async () => {
        const {panel, requests, rows, elements} = availabilityPanel();
        if (liveFirst) panel.snapshot(snapshot);
        requests[0](records);
        await settle();
        if (!liveFirst) panel.snapshot(snapshot);
        assert.equal(rows().length, 2);
        assert.equal(rows()[0].children[0].children[0].textContent, "<img>");
        assert.match(rows()[0].children[1].textContent, /^100 %/);
        assert.match(rows()[1].children[1].textContent, /^0 %/);
        panel.snapshot([{...snapshot[0], name: "Renamed"}]);
        assert.equal(rows().length, 1);
        assert.equal(rows()[0].children[0].children[0].textContent, "Renamed");
        panel.snapshot([]);
        assert.equal(elements["history-rows"].children[0].textContent, "Keine Sensoren eingerichtet.");
    });
}

test("live states and ages update in place without heartbeat requests", async () => {
    const {panel, requests, timers, rows} = availabilityPanel();
    requests[0](records);
    await settle();
    const sensors = ["ONLINE", "STALE", "OFFLINE", "UNKNOWN"].map((sensorHealthState, i) =>
        ({id: i + 1, name: "Seat " + i, sensorHealthState}));
    panel.snapshot(sensors);
    const track = rows()[0].children[2];
    assert.equal(track.role, "slider");
    assert.equal(rows()[0].children.length, 3);
    for (const [i, sensor] of sensors.entries()) {
        assert.equal(rows()[i].children[0].children[1].textContent,
            "Jetzt · " + sensor.sensorHealthState + " · Noch keine Meldung empfangen");
    }
    panel.snapshot(sensors.map(s => ({...s, sensorLastSeenAt: new Date().toISOString()})));
    assert.match(rows()[0].children[0].children[1].textContent, /Vor 0 s/);
    assert.equal(rows()[0].children[2], track);
    assert.equal(timers.length, 0);
    assert.equal(requests.length, 1);
});

test("past days survive recovery, late replies and failed history reads", async () => {
    const {panel, elements, rows, requests} = availabilityPanel();
    panel.snapshot(snapshot);
    const days = elements["history-days"].children;
    assert.equal(days.length, 7);
    days[1].onclick();
    requests[1](records);
    await settle();
    requests[0]([]);
    await settle();
    panel.connection(false);
    assert.match(rows()[1].children[0].children[1].textContent, /Veraltet/);
    panel.connection(true);
    panel.snapshot([{...snapshot[0], sensorHealthState:"ONLINE"}, snapshot[1]]);
    assert.match(rows()[1].children[0].children[1].textContent, /Jetzt · ONLINE/);
    assert.match(rows()[1].children[1].textContent, /^0 %/);
    assert.equal(days[1]["aria-pressed"], "true");
    requests[2]([], false);
    await settle();
    assert.equal(elements["history-retry"].hidden, false);
    assert.equal(rows()[1].children.length, 1);
    elements["history-retry"].onclick();
    requests[3](records);
    await settle();
    assert.match(rows()[1].children[1].textContent, /^0 %/);
});

test("timeline exposes short intervals by pointer, keyboard and touch without a dropdown", async () => {
    const {requests, rows, elements} = availabilityPanel();
    requests[0]([{id: 1, name: "Koje 1", intervals: [
        {start: 0, end: 1000, state: "STALE"}, {start: 1000, end: 50000, state: "ONLINE"}
    ]}]);
    await settle();
    const track = rows()[0].children[2];
    const [first, last, tip] = track.children;
    assert.equal(tip.hidden, true);
    track.focus();
    track.onkeydown({key: "ArrowLeft", preventDefault() {}});
    assert.match(track["aria-valuetext"], /Verzögert.*00:00:01/);
    assert.match(tip.textContent, /Koje 1/);
    track.onkeydown({key:"Escape"});
    assert.equal(tip.hidden, true);
    last.onpointerenter();
    assert.match(tip.textContent, /Online/);
    first.onclick();
    assert.equal(track["aria-valuenow"], 1);
    track.onclick({target: track});
    assert.equal(tip.hidden, true);
    elements["history-days"].children[1].onclick();
    assert.equal(elements["history-rows"].children.length, 0);
});
