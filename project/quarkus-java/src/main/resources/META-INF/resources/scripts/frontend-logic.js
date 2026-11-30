(function exposeSmartSeatLogic(root) {
    function canonicalState(seat) {
        if (["FREE", "OCCUPIED", "UNKNOWN"].includes(seat.state)) return seat.state;
        if (seat.status === true) return "FREE";
        if (seat.status === false) return "OCCUPIED";
        return "UNKNOWN";
    }

    function stateLabel(state) {
        return {FREE: "Frei", OCCUPIED: "Besetzt", UNKNOWN: "Unbekannt"}[state] || "Unbekannt";
    }

    function displayFloor(floor) {
        const match = String(floor ?? "Unbekannt").match(/^(\d+)\.?OG$/i);
        return match ? `${match[1]}.OG` : String(floor ?? "Unbekannt");
    }

    function floorSort(a, b) {
        return displayFloor(a).localeCompare(displayFloor(b), "de", {numeric: true});
    }

    function validCoordinate(value) {
        return Number.isFinite(Number(value)) && Number(value) >= 0 && Number(value) <= 1;
    }

    function formatElapsed(occupiedSince, now = Date.now()) {
        if (!occupiedSince) return "Gerade eben";
        const since = Date.parse(occupiedSince);
        if (!Number.isFinite(since)) return "Zeitpunkt nicht verfügbar";
        const totalSeconds = Math.max(0, Math.floor((now - since) / 1000));
        const hours = Math.floor(totalSeconds / 3600);
        const minutes = Math.floor((totalSeconds % 3600) / 60);
        const seconds = totalSeconds % 60;
        if (hours > 0) return `${hours} h ${minutes} min ${seconds} s`;
        if (minutes > 0) return `${minutes} min ${seconds} s`;
        return `${seconds} s`;
    }

    function shiftIsoDate(isoDate, days) {
        const match = String(isoDate).match(/^(\d{4})-(\d{2})-(\d{2})$/);
        if (!match || !Number.isInteger(days)) return isoDate;
        const [, year, month, day] = match.map(Number);
        const date = new Date(year, month - 1, day, 12);
        if (date.getFullYear() !== year || date.getMonth() !== month - 1 || date.getDate() !== day) {
            return isoDate;
        }
        date.setDate(date.getDate() + days);
        return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
    }

    function groupSeatsByFloor(seats, configuredFloors = []) {
        const grouped = new Map();
        configuredFloors.forEach(floor => grouped.set(floor, []));
        seats.forEach(seat => {
            const floor = seat.floor || "Unbekannt";
            if (!grouped.has(floor)) grouped.set(floor, []);
            grouped.get(floor).push(seat);
        });
        return [...grouped.keys()].sort(floorSort).map(floor => {
            const floorSeats = grouped.get(floor).sort((a, b) => Number(a.id) - Number(b.id));
            const placeable = floorSeats.filter(seat =>
                validCoordinate(seat.mapX) && validCoordinate(seat.mapY));
            return {
                floor,
                seats: floorSeats,
                placeable,
                unplaced: floorSeats.filter(seat => !placeable.includes(seat))
            };
        });
    }

    function buildChartModel(data) {
        const hours = [...new Set(data.map(item => item.hour))].sort();
        const catalog = new Map();
        data.forEach(item => catalog.set(Number(item.seatId), item.seatName));
        return {
            hours,
            seatSeries: [...catalog.entries()]
                .sort(([left], [right]) => left - right)
                .map(([id, name]) => ({
                    id,
                    name,
                    values: hours.map(hour => {
                        const value = data.find(item => Number(item.seatId) === id && item.hour === hour);
                        return Number(value?.occupancy || 0) * 100;
                    })
                }))
        };
    }

    function prepareLiveOccupancy(snapshot, receivedAt) {
        return {
            ...snapshot,
            asOf: Date.parse(snapshot.asOf),
            nextDay: Date.parse(snapshot.nextDay),
            receivedAt,
            hourRanges: snapshot.hourRanges.map(range => ({
                hour: range.hour,
                start: Date.parse(range.start),
                end: Date.parse(range.end)
            })),
            seats: snapshot.seats.map(seat => ({
                ...seat,
                occupiedSince: Date.parse(seat.occupiedSince)
            }))
        };
    }

    function estimateServerTime(snapshot, monotonicNow) {
        return snapshot.asOf + Math.max(0, monotonicNow - snapshot.receivedAt);
    }

    function buildLiveChartModel(snapshot, monotonicNow) {
        const now = estimateServerTime(snapshot, monotonicNow);
        const hours = Array.from({length: 24}, (_, index) => `${String(index).padStart(2, "0")}:00`);
        let hasData = false;
        const seatSeries = snapshot.seats.map(seat => {
            const seconds = [...seat.completedSeconds];
            if (seat.occupiedSince <= now && seat.occupiedSince < snapshot.nextDay) {
                hasData = true;
                snapshot.hourRanges.forEach(range => {
                    const overlap = Math.min(now, range.end) - Math.max(seat.occupiedSince, range.start);
                    seconds[range.hour] += Math.max(0, overlap) / 1000;
                });
            }
            if (seconds.some(value => value > 0)) hasData = true;
            return {
                id: seat.id,
                name: seat.name,
                values: seconds.map(value => Math.round(Math.min(3600, value) * 10000 / 3600) / 100)
            };
        });
        return {hours, seatSeries, hasData};
    }

    function chartSeatFingerprint(seats) {
        return JSON.stringify(seats
            .map(seat => {
                const state = canonicalState(seat);
                return [seat.id, seat.name, state, state === "OCCUPIED" ? seat.occupiedSince : null];
            })
            .sort(([left], [right]) => Number(left) - Number(right)));
    }

    function seatDataFingerprint(seats) {
        return JSON.stringify(seats
            .map(seat => ({
                id: seat.id,
                name: seat.name,
                status: seat.status,
                state: seat.state,
                floor: seat.floor,
                wing: seat.wing,
                mapX: seat.mapX,
                mapY: seat.mapY,
                occupiedSince: seat.occupiedSince
            }))
            .sort((left, right) => Number(left.id) - Number(right.id)));
    }

    function normalizeHealthState(state) {
        return ["UNKNOWN", "ONLINE", "STALE", "OFFLINE"].includes(state) ? state : "UNKNOWN";
    }

    function formatLastSeenAge(lastSeenAt, now = Date.now()) {
        if (!lastSeenAt) return "Noch keine Meldung empfangen";
        const instant = Date.parse(lastSeenAt);
        if (!Number.isFinite(instant)) return "Zeitpunkt nicht verfügbar";
        const seconds = Math.max(0, Math.floor((now - instant) / 1000));
        if (seconds < 60) return `Vor ${seconds} s`;
        const minutes = Math.floor(seconds / 60);
        if (minutes < 60) return `Vor ${minutes} min`;
        const hours = Math.floor(minutes / 60);
        return `Vor ${hours} h ${minutes % 60} min`;
    }

    function healthSummary(sensors) {
        const counts = {UNKNOWN: 0, ONLINE: 0, STALE: 0, OFFLINE: 0};
        sensors.forEach(sensor => counts[normalizeHealthState(sensor.sensorHealthState)] += 1);
        return {total: sensors.length, ...counts};
    }

    function createSensorHealthRow(documentRef, sensor, now = Date.now()) {
        const state = normalizeHealthState(sensor.sensorHealthState);
        const row = documentRef.createElement("article");
        row.className = "sensor-health-row";
        row.dataset.state = state;

        const indicator = documentRef.createElement("span");
        indicator.className = "sensor-health-indicator";
        indicator.setAttribute("aria-hidden", "true");
        const name = documentRef.createElement("strong");
        name.className = "sensor-health-name";
        name.textContent = String(sensor.name ?? `Sensor ${sensor.id}`);
        const stateText = documentRef.createElement("span");
        stateText.className = "sensor-health-state";
        stateText.textContent = state;
        const age = documentRef.createElement("p");
        age.className = "sensor-health-age";
        age.textContent = formatLastSeenAge(sensor.sensorLastSeenAt, now);
        row.append(indicator, name, stateText, age);
        return row;
    }

    const api = {
        canonicalState,
        stateLabel,
        displayFloor,
        floorSort,
        validCoordinate,
        formatElapsed,
        shiftIsoDate,
        groupSeatsByFloor,
        buildChartModel,
        prepareLiveOccupancy,
        estimateServerTime,
        buildLiveChartModel,
        chartSeatFingerprint,
        seatDataFingerprint,
        normalizeHealthState,
        formatLastSeenAge,
        healthSummary,
        createSensorHealthRow
    };
    root.SmartSeatLogic = api;
    if (typeof module !== "undefined" && module.exports) module.exports = api;
})(typeof globalThis !== "undefined" ? globalThis : this);
