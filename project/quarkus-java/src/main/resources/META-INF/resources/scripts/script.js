const {
    canonicalState,
    stateLabel,
    displayFloor,
    formatElapsed,
    groupSeatsByFloor,
    buildAverageChartModel,
    filterChartModel,
    hourLabel,
    seatDataFingerprint
} = globalThis.SmartSeatLogic;

const views = new Map(
    [...document.querySelectorAll(".view-button")].map(button => [button.dataset.view, {
        button,
        panel: document.getElementById(button.getAttribute("aria-controls"))
    }])
);

const floorMaps = document.getElementById("floor-maps");
const entries = document.getElementById("entries");
const seatDetails = document.getElementById("seat-details");
const occupiedInfo = document.getElementById("occupied-info");
const chartPeriod = document.getElementById("chart-period");
const chartHours = document.getElementById("chart-hours");
const chartCustomHours = document.getElementById("chart-custom-hours");
const chartHourStart = document.getElementById("chart-hour-start");
const chartHourEnd = document.getElementById("chart-hour-end");
const chartHourError = document.getElementById("chart-hour-error");
const chartAverageRange = document.getElementById("chart-average-range");
const chartMessage = document.getElementById("chart-message");
const chartContent = document.getElementById("chart-content");
const chartValuesAccessible = document.getElementById("chart-values-accessible");
const locationMessage = document.getElementById("location-message");

let seatsData = [];
let configuredFloors = [];
let selectedSeatId = null;
let activeView = "map";
let previousFreeCount = null;
let occupancyChart = null;
let chartRequest = null;
let chartRequestCount = 0;
let chartModel = null;
let chartRefreshAt = 0;
let chartHourPreset = "all";
let customHourWindow = [0, 24];
let listFingerprint = null;
let rolloverTimer;

const chartNumber = new Intl.NumberFormat("de-AT", {maximumFractionDigits: 2});
const chartStorageKey = "smartseat.chartFilters";
const chartDateFormat = new Intl.DateTimeFormat("de-AT", {
    timeZone: "UTC", day: "2-digit", month: "2-digit", year: "numeric"
});

function seatAccessibleText(seat) {
    const state = canonicalState(seat);
    const duration = state === "OCCUPIED" ? `, belegt seit ${formatElapsed(seat.occupiedSince)}` : "";
    return `${seat.name}, ${stateLabel(state)}${duration}`;
}

function showSeatDetails(seatId) {
    const seat = seatsData.find(item => Number(item.id) === Number(seatId));
    if (!seat) return;
    selectedSeatId = seat.id;
    const state = canonicalState(seat);
    seatDetails.replaceChildren();
    const heading = document.createElement("h2");
    heading.textContent = seat.name;
    const location = document.createElement("p");
    location.textContent = `${displayFloor(seat.floor)} · ${seat.wing}`;
    const status = document.createElement("p");
    status.className = `state-text state-${state.toLowerCase()}`;
    status.textContent = `Status: ${stateLabel(state)}`;
    seatDetails.append(heading, location, status);
    if (state === "OCCUPIED") {
        const duration = document.createElement("p");
        duration.dataset.role = "duration";
        duration.textContent = `Aktuelle Belegungsdauer: ${formatElapsed(seat.occupiedSince)}`;
        seatDetails.append(duration);
    }
}

function createMarker(seat) {
    const marker = document.createElement("button");
    const state = canonicalState(seat);
    marker.type = "button";
    marker.className = `seat-marker state-${state.toLowerCase()}`;
    marker.style.setProperty("--map-x", `${Number(seat.mapX) * 100}%`);
    marker.style.setProperty("--map-y", `${Number(seat.mapY) * 100}%`);
    marker.dataset.seatId = seat.id;
    marker.setAttribute("aria-label", seatAccessibleText(seat));
    marker.title = seatAccessibleText(seat);
    marker.addEventListener("focus", () => showSeatDetails(seat.id));
    marker.addEventListener("click", () => showSeatDetails(seat.id));
    marker.addEventListener("pointerenter", () => showSeatDetails(seat.id));
    return marker;
}

function renderFloorMaps() {
    floorMaps.replaceChildren();
    groupSeatsByFloor(seatsData, configuredFloors)
        .forEach(({floor, seats: floorSeats, placeable, unplaced}) => {
        const freeCount = floorSeats.filter(seat => canonicalState(seat) === "FREE").length;
        const panel = document.createElement("article");
        panel.className = "floor-panel";
        panel.dataset.floor = floor;
        const header = document.createElement("header");
        const title = document.createElement("h3");
        title.textContent = displayFloor(floor);
        const count = document.createElement("p");
        count.className = "floor-count";
        count.textContent = `${freeCount} ${freeCount === 1 ? "Koje" : "Kojen"} frei`;
        header.append(title, count);
        const map = document.createElement("div");
        map.className = "floor-map";
        map.setAttribute("aria-label", `Karte ${displayFloor(floor)}`);
        placeable.forEach(seat => map.append(createMarker(seat)));
        if (floorSeats.length === 0) {
            const empty = document.createElement("p");
            empty.className = "map-empty";
            empty.textContent = "Keine Kojen auf diesem Stockwerk.";
            map.append(empty);
        }
        panel.append(header, map);
        if (unplaced.length > 0) {
            const fallback = document.createElement("p");
            fallback.className = "unplaced-seats";
            fallback.textContent = `Ohne Kartenposition: ${unplaced.map(seat => seat.name).join(", ")}`;
            panel.append(fallback);
        }
        floorMaps.append(panel);
        });
    focusRequestedFloor();
}

function renderList() {
    const focusedSeatId = entries.contains(document.activeElement) ? document.activeElement.dataset.seatId : null;
    entries.replaceChildren();
    [...seatsData].sort((a, b) => Number(a.id) - Number(b.id)).forEach(seat => {
        const state = canonicalState(seat);
        const entry = document.createElement("button");
        entry.type = "button";
        entry.className = "seat-entry";
        entry.dataset.seatId = seat.id;
        entry.addEventListener("click", () => showSeatDetails(seat.id));
        const text = document.createElement("span");
        const name = document.createElement("strong");
        name.textContent = seat.name;
        const location = document.createElement("small");
        location.textContent = `${displayFloor(seat.floor)} · ${seat.wing}`;
        text.append(name, location);
        if (state === "OCCUPIED" && Number.isFinite(Date.parse(seat.occupiedSince))) {
            const duration = document.createElement("small");
            duration.dataset.occupiedSince = seat.occupiedSince;
            duration.textContent = `Belegt seit ${formatElapsed(seat.occupiedSince)}`;
            text.append(duration);
        }
        const status = document.createElement("span");
        status.className = `state-badge state-${state.toLowerCase()}`;
        status.textContent = stateLabel(state);
        entry.append(text, status);
        entries.append(entry);
        if (entry.dataset.seatId === focusedSeatId) entry.focus({preventScroll: true});
    });
}

function focusRequestedFloor() {
    const requested = new URLSearchParams(window.location.search).get("floor");
    if (!requested) return;
    const normalized = requested.replace(".", "").toUpperCase();
    const panel = [...document.querySelectorAll(".floor-panel")]
        .find(item => String(item.dataset.floor).replace(".", "").toUpperCase() === normalized);
    locationMessage.hidden = false;
    if (panel) {
        panel.classList.add("floor-panel-focused");
        locationMessage.textContent = `${displayFloor(panel.dataset.floor)} wurde hervorgehoben. Alle Stockwerke bleiben sichtbar.`;
    } else {
        locationMessage.textContent = "Das angeforderte Stockwerk wurde nicht gefunden. Alle Stockwerke werden angezeigt.";
    }
}

function announceFreeCount() {
    const count = seatsData.filter(seat => canonicalState(seat) === "FREE").length;
    if (previousFreeCount !== null && previousFreeCount !== count) {
        occupiedInfo.textContent = count === 0
            ? "Alle Kojen sind belegt."
            : `${count} ${count === 1 ? "Koje ist" : "Kojen sind"} frei.`;
        occupiedInfo.classList.add("visible");
        window.setTimeout(() => occupiedInfo.classList.remove("visible"), 1800);
    }
    previousFreeCount = count;
}

function renderSnapshot(seats) {
    seatsData = Array.isArray(seats) ? seats : [seats];
    renderFloorMaps();
    const nextListFingerprint = seatDataFingerprint(seatsData);
    if (nextListFingerprint !== listFingerprint) {
        listFingerprint = nextListFingerprint;
        renderList();
    }
    announceFreeCount();
    if (selectedSeatId !== null) showSeatDetails(selectedSeatId);
}

function activateView(viewName) {
    if (!views.has(viewName)) return;
    const changed = activeView !== viewName;
    activeView = viewName;
    views.forEach(({button, panel}, name) => {
        const active = name === viewName;
        button.classList.toggle("active", active);
        button.setAttribute("aria-pressed", String(active));
        panel.hidden = !active;
    });
    if (viewName === "chart") {
        if (changed || !chartModel) loadChart();
    } else if (changed) {
        cancelChartRequest();
        window.clearTimeout(rolloverTimer);
    }
}

views.forEach(({button}, name) => button.addEventListener("click", () => activateView(name)));

function chartHourRange(hour) {
    return `${hour}–${hourLabel(Number(hour.slice(0, 2)) + 1)}`;
}

function formatChartValue(value, minutes) {
    if (value === null) return "Keine Stichprobe";
    return `${chartNumber.format(value)} % (${chartNumber.format(minutes)} min pro Stunde)`;
}

function renderAccessibleChartValues(hours, seatSeries) {
    chartValuesAccessible.replaceChildren();
    const list = document.createElement("ul");
    hours.forEach((hour, index) => {
        const item = document.createElement("li");
        const values = seatSeries.map(series =>
            `${series.name}: ${formatChartValue(series.values[index], series.averageMinutes[index])}`);
        item.textContent = `${chartHourRange(hour)}: ${values.join(", ")}`;
        list.append(item);
    });
    chartValuesAccessible.append(list);
}

function showChartMessage(message) {
    chartMessage.textContent = message;
    chartMessage.hidden = false;
    chartContent.hidden = true;
    chartValuesAccessible.replaceChildren();
}

function renderChart() {
    if (!chartModel) return;
    const hoursToShow = chartHourPreset === "custom" ? customHourWindow : chartHourPreset === "school" ? [7, 22] : [0, 24];
    const model = filterChartModel(chartModel, ...hoursToShow);
    if (!model.hasData) {
        showChartMessage("Für den gewählten Zeitraum sind keine Belegungsdaten vorhanden.");
        return;
    }

    const {hours, seatSeries} = model;
    renderAccessibleChartValues(hours, seatSeries);
    chartMessage.hidden = true;
    chartContent.hidden = false;
    if (typeof Chart === "undefined") return;

    const colors = ["#ff7675", "#74b9ff", "#55efc4", "#ffeaa7", "#a29bfe", "#fd79a8", "#81ecec"];
    const previousDatasets = new Map(occupancyChart?.data.datasets.map(dataset => [dataset.seatId, dataset]));
    const datasets = seatSeries.map((series, index) => {
        const dataset = previousDatasets.get(series.id) ?? {
            seatId: series.id,
            borderColor: colors[index % colors.length],
            backgroundColor: colors[index % colors.length],
            tension: 0.25,
            pointRadius: 3,
            pointHoverRadius: 6,
            pointHitRadius: 12
        };
        dataset.label = series.name;
        dataset.data = series.values;
        dataset.averageMinutes = series.averageMinutes;
        return dataset;
    });
    if (occupancyChart) {
        occupancyChart.data.labels = hours;
        occupancyChart.data.datasets = datasets;
        occupancyChart.update("none");
        return;
    }

    occupancyChart = new Chart(document.getElementById("myChart"), {
        type: "line",
        data: {
            labels: hours,
            datasets
        },
        options: {
            responsive: true,
            maintainAspectRatio: false,
            interaction: {mode: "index", intersect: false},
            plugins: {
                title: {display: true, text: "Durchschnittliche Belegung je Stunde", color: "#ffffff"},
                legend: {labels: {color: "#ffffff"}},
                tooltip: {mode: "index", intersect: false, callbacks: {
                    title: items => items.length ? chartHourRange(items[0].label) : "",
                    label: item => `${item.dataset.label}: ${formatChartValue(
                        item.raw, item.dataset.averageMinutes[item.dataIndex])}`
                }}
            },
            scales: {
                x: {
                    title: {display: true, text: "Uhrzeit", color: "#ffffff"},
                    ticks: {color: "#ffffff"},
                    grid: {color: "rgba(255,255,255,0.12)"}
                },
                y: {
                    beginAtZero: true,
                    min: 0,
                    max: 100,
                    title: {display: true, text: "Auslastung – belegte Zeit (%)", color: "#ffffff"},
                    ticks: {color: "#ffffff", callback: value => `${value} %`},
                    grid: {color: "rgba(255,255,255,0.12)"}
                }
            }
        }
    });
}

function cancelChartRequest() {
    chartRequest?.abort();
    chartRequest = null;
}

function scheduleDayRollover(asOf, nextDay) {
    window.clearTimeout(rolloverTimer);
    const remaining = Math.max(0, Date.parse(nextDay) - Date.parse(asOf));
    chartRefreshAt = performance.now() + remaining;
    rolloverTimer = window.setTimeout(() => {
        if (!document.hidden) loadChart();
    }, remaining);
}

async function loadChart() {
    if (activeView !== "chart" || chartRequest) return;

    const controller = new AbortController();
    chartRequest = controller;
    try {
        chartRequestCount += 1;
        views.get("chart").panel.dataset.requestCount = String(chartRequestCount);
        const days = chartPeriod.querySelector("input:checked").value;
        const daySet = chartHourPreset === "school" ? "weekdays" : "all";
        const response = await fetch(`/api/dashboard/history/occupancy/average?days=${days}&daySet=${daySet}`, {
            signal: controller.signal,
            cache: "no-store"
        });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        const data = await response.json();
        if (chartRequest !== controller) return;

        const start = chartDateFormat.format(new Date(`${data.firstDate}T00:00:00Z`));
        const end = chartDateFormat.format(new Date(`${data.lastDate}T00:00:00Z`));
        chartAverageRange.textContent = `${start} – ${end}`;
        chartAverageRange.hidden = false;
        chartModel = buildAverageChartModel(data);
        renderChart();
        scheduleDayRollover(data.asOf, data.nextDay);
    } catch (error) {
        if (chartRequest !== controller) return;
        console.error("Auslastung konnte nicht geladen werden", error);
        if (!chartModel) showChartMessage("Die Auslastungsdaten konnten nicht geladen werden.");
    } finally {
        if (chartRequest === controller) chartRequest = null;
    }
}

function reloadChartSelection() {
    cancelChartRequest();
    window.clearTimeout(rolloverTimer);
    chartModel = null;
    chartAverageRange.hidden = true;
    showChartMessage("Auslastungsdaten werden geladen …");
    loadChart();
}

function saveChartFilters() {
    try {
        window.localStorage.setItem(chartStorageKey, JSON.stringify({
            days: chartPeriod.querySelector("input:checked").value,
            hourPreset: chartHourPreset,
            customHours: customHourWindow
        }));
    } catch {
        // The filters still work if the browser blocks storage.
    }
}

function restoreChartFilters() {
    let saved;
    try {
        saved = JSON.parse(window.localStorage.getItem(chartStorageKey));
    } catch {
        // Use the default filters if the saved value cannot be read.
    }

    const days = saved?.days === "30" ? "30" : "14";
    chartPeriod.querySelector(`input[value="${days}"]`).checked = true;
    if (["all", "school", "custom"].includes(saved?.hourPreset)) chartHourPreset = saved.hourPreset;
    const [start, end] = Array.isArray(saved?.customHours) ? saved.customHours : [];
    if (Number.isInteger(start) && Number.isInteger(end) && start >= 0 && end <= 24 && end > start) {
        customHourWindow = [start, end];
    }
    chartHours.value = chartHourPreset;
    [chartHourStart.value, chartHourEnd.value] = customHourWindow.map(String);
    chartCustomHours.hidden = chartHourPreset !== "custom";
}

for (let hour = 0; hour <= 24; hour++) {
    if (hour < 24) chartHourStart.add(new Option(hourLabel(hour), hour));
    if (hour > 0) chartHourEnd.add(new Option(hourLabel(hour), hour));
}
restoreChartFilters();

chartPeriod.addEventListener("change", () => {
    saveChartFilters();
    reloadChartSelection();
});

function updateChartHours() {
    const custom = chartHours.value === "custom";
    chartCustomHours.hidden = !custom;
    const start = Number(chartHourStart.value);
    const end = Number(chartHourEnd.value);
    const invalid = custom && end <= start;
    chartHourError.hidden = !invalid;
    chartHourEnd.setAttribute("aria-invalid", String(invalid));
    if (invalid) {
        chartHourError.textContent = "Die Endzeit muss nach der Startzeit liegen.";
        return;
    }
    const changedDaySet = (chartHourPreset === "school") !== (chartHours.value === "school");
    chartHourPreset = chartHours.value;
    if (custom) {
        customHourWindow = [start, end];
    } else {
        [chartHourStart.value, chartHourEnd.value] = customHourWindow.map(String);
    }
    saveChartFilters();
    if (changedDaySet) {
        reloadChartSelection();
    } else {
        renderChart();
    }
}

chartHours.addEventListener("change", updateChartHours);
chartHourStart.addEventListener("change", updateChartHours);
chartHourEnd.addEventListener("change", updateChartHours);

document.addEventListener("visibilitychange", () => {
    if (!document.hidden && activeView === "chart" && (!chartModel || performance.now() >= chartRefreshAt)) {
        loadChart();
    }
});

window.setInterval(() => {
    if (selectedSeatId !== null) showSeatDetails(selectedSeatId);
    if (activeView === "list" && !document.hidden) {
        entries.querySelectorAll("[data-occupied-since]").forEach(duration => {
            duration.textContent = `Belegt seit ${formatElapsed(duration.dataset.occupiedSince)}`;
        });
    }
    document.querySelectorAll(".seat-marker").forEach(marker => {
        const seat = seatsData.find(item => Number(item.id) === Number(marker.dataset.seatId));
        if (seat) {
            marker.setAttribute("aria-label", seatAccessibleText(seat));
            marker.title = seatAccessibleText(seat);
        }
    });
}, 1000);

const protocol = window.location.protocol === "https:" ? "wss" : "ws";
function connectSeatSocket() {
    const socket = new WebSocket(`${protocol}://${window.location.host}/ws/seats`);
    socket.onmessage = event => {
        const seats = JSON.parse(event.data);
        if (!Array.isArray(seats)) return;
        renderSnapshot(seats);
    };
    socket.onclose = () => {
        window.setTimeout(connectSeatSocket, 2000);
    };
    socket.onerror = error => console.error("WebSocket-Fehler", error);
}

connectSeatSocket();

fetch("/api/seat/getFloors")
    .then(response => response.ok ? response.json() : [])
    .then(floors => {
        configuredFloors = Array.isArray(floors) ? floors : [];
        if (seatsData.length > 0) renderFloorMaps();
    })
    .catch(error => console.error("Stockwerke konnten nicht geladen werden", error));

activateView("map");
window.SmartSeat = {
    renderSnapshot,
    activateView,
    formatElapsed,
    loadChart,
    getChartRequestCount: () => chartRequestCount
};
