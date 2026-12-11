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
        if (typeof value !== "number" && (typeof value !== "string" || value.trim() === "")) return false;
        const coordinate = Number(value);
        return Number.isFinite(coordinate) && coordinate >= 0 && coordinate <= 1;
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

    function hourLabel(hour) {
        return `${String(hour).padStart(2, "0")}:00`;
    }

    function buildChartModel(seats, secondsForSeat) {
        const seatSeries = seats.map(seat => {
            const seconds = secondsForSeat(seat);
            return {
                id: seat.id,
                name: seat.name,
                values: seconds.map(value => value === null ? null : value / 36),
                averageMinutes: seconds.map(value => value === null ? null : value / 60)
            };
        });
        return {
            hours: Array.from({length: 24}, (_, hour) => hourLabel(hour)),
            seatSeries,
            hasData: seatSeries.some(series => series.values.some(value => value > 0))
        };
    }

    function buildAverageChartModel(data) {
        return buildChartModel(data.seats, seat => seat.averageSeconds);
    }

    function buildLiveChartModel(data) {
        const asOf = Date.parse(data.asOf);
        const elapsedRanges = data.hourRanges.map(({hour, start, end}) => ({
            hour, start: Date.parse(start), end: Math.min(asOf, Date.parse(end))
        })).filter(range => range.start < range.end);
        const elapsedHours = new Set(elapsedRanges.map(range => range.hour));
        const model = buildChartModel(data.seats, seat => {
            const seconds = [...seat.completedSeconds];
            const occupiedSince = Date.parse(seat.occupiedSince);
            if (Number.isFinite(occupiedSince)) {
                for (const {hour, start, end} of elapsedRanges) {
                    const overlap = Math.max(0, end - Math.max(occupiedSince, start)) / 1000;
                    seconds[hour] = Math.min(3600, seconds[hour] + overlap);
                }
            }
            return seconds.map((value, hour) => elapsedHours.has(hour) ? value : null);
        });
        const weekday = new Date(`${data.date}T00:00:00Z`).getUTCDay();
        return {...model, isWeekend: weekday === 0 || weekday === 6};
    }

    function filterChartModel(model, start, end) {
        if (start === 0 && end === 24) return model;
        const indices = model.hours.flatMap((label, index) => {
            const hour = Number(label.slice(0, 2));
            return hour >= start && hour < end ? [index] : [];
        });
        const seatSeries = model.seatSeries.map(series => ({
            ...series,
            values: indices.map(index => series.values[index]),
            averageMinutes: indices.map(index => series.averageMinutes[index])
        }));
        return {
            hours: indices.map(index => model.hours[index]),
            seatSeries,
            hasData: seatSeries.some(series => series.values.some(value => value > 0))
        };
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
        groupSeatsByFloor,
        buildAverageChartModel,
        buildLiveChartModel,
        filterChartModel,
        hourLabel,
        seatDataFingerprint,
        normalizeHealthState,
        formatLastSeenAge,
        healthSummary,
        createSensorHealthRow
    };
    root.SmartSeatLogic = api;
    if (typeof module !== "undefined" && module.exports) module.exports = api;
})(typeof globalThis !== "undefined" ? globalThis : this);
