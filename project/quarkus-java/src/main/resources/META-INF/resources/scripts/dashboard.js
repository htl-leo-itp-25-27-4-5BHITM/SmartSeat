function showDashboard() {
    document.getElementById("login-screen").style.display = "none";
    document.getElementById("app").style.display = "block";
}

if (sessionStorage.getItem("loggedIn") === "true") showDashboard();

async function getDuration() {
    try {
        const res = await fetch(`/api/dashboard/duration`);
        return await res.json();
    } catch (err) {
        console.error(err);
        return [];
    }
}

let duration;
const changedInfoBox = document.getElementById("changed-info");
const seatList = document.getElementById("seat-list");
const seatRows = new Map();

getDuration().then(d => {
    duration = Number(d);
    document.getElementById('duration').value = duration;
});

function renderSeats(seats) {
    const ids = new Set(seats.map(seat => String(seat.id)));
    for (const [id, {row}] of seatRows) {
        if (ids.has(id)) continue;
        row.remove();
        seatRows.delete(id);
    }

    // Keep catalog order stable so existing rows stay mounted as seats arrive or leave.
    let nextRow = seatList.firstElementChild;
    for (const seat of [...seats].sort((a, b) => Number(a.id) - Number(b.id))) {
        const id = String(seat.id);
        if (!seatRows.has(id)) {
            const row = document.createElement("div");
            row.dataset.seatId = id;
            const button = document.createElement("button");
            button.type = "button";
            button.className = "seat";
            const nameLabel = document.createElement("strong");
            const actionLabel = document.createElement("span");
            actionLabel.textContent = "Umbenennen";
            button.append(nameLabel, actionLabel);
            const seatRow = {row, button, nameLabel};
            button.addEventListener("click", () => editName(seat.id, seatRow));
            row.append(button);
            seatRows.set(id, seatRow);
        }
        const seatRow = seatRows.get(id);
        const {row, nameLabel} = seatRow;
        if (nameLabel.textContent !== seat.name) setSeatButtonName(seatRow, seat.name);
        if (row !== nextRow) seatList.insertBefore(row, nextRow);
        nextRow = row.nextElementSibling;
    }
}

function setSeatButtonName({button, nameLabel}, name) {
    nameLabel.textContent = name;
    button.setAttribute("aria-label", `${name} umbenennen`);
}

function editName(id, seatRow) {
    const {row, button, nameLabel} = seatRow;
    const editor = document.createElement("form");
    editor.className = "seat-editor";
    const input = document.createElement("input");
    input.type = "text";
    input.required = true;
    input.value = nameLabel.textContent;
    input.setAttribute("aria-label", "Name des Sitzplatzes");
    const actions = document.createElement("div");
    actions.className = "edit-buttons";
    const save = document.createElement("button");
    save.type = "submit";
    save.textContent = "Speichern";
    const cancel = document.createElement("button");
    cancel.type = "button";
    cancel.textContent = "Abbrechen";
    actions.append(save, cancel);
    editor.append(input, actions);

    function closeEditor() {
        const hadFocus = editor.contains(document.activeElement);
        editor.remove();
        button.inert = false;
        if (hadFocus) button.focus();
    }

    cancel.addEventListener("click", closeEditor);
    editor.addEventListener("keydown", event => {
        if (event.key !== "Escape") return;
        event.preventDefault();
        closeEditor();
    });

    let saving = false;
    editor.addEventListener("submit", async event => {
        event.preventDefault();
        if (saving) return;
        const name = input.value.trim();
        if (!name) {
            showMessage("Name darf nicht leer sein");
            return;
        }

        const previousName = nameLabel.textContent;
        saving = true;
        try {
            const res = await fetch("/api/dashboard/rename", {
                method: "POST",
                headers: {"Content-Type": "application/json"},
                body: JSON.stringify({id, name})
            });
            if (!res.ok) {
                showMessage("Fehler beim Umbenennen!");
                return;
            }

            const seats = await res.json();
            const renamedSeat = seats.find(seat => String(seat.id) === String(id));
            if (renamedSeat && nameLabel.textContent === previousName) setSeatButtonName(seatRow, renamedSeat.name);
            if (editor.isConnected) closeEditor();
            showMessage("Name erfolgreich gespeichert!");
        } catch (err) {
            console.error(err);
            showMessage("Netzwerkfehler");
        } finally {
            saving = false;
        }
    });

    button.inert = true;
    row.append(editor);
    input.focus();
}

function activateButton() {
    let d = document.getElementById('duration').value;
    let button = document.getElementById('duration-button');

    button.disabled = Number(d) === Number(duration);
}

async function updateDuration() {
    let d = document.getElementById('duration').value;

    if (!d) return;

    try {
        const res = await fetch(`/api/dashboard/duration/${d}`, {
            method: "PUT"
        });

        if (res.ok) {
            duration = Number(d);
            activateButton();
            showMessage(`Inaktivitätsdauer auf ${duration} Sekunden gesetzt.`)

        } else if (res.status === 400) {
            showMessage("Ungültiger Wert (muss > 10 sein)")
        } else if (res.status === 404) {
            showMessage("Wert zu klein")
        } else {
            showMessage("Fehler beim Speichern")
        }
    } catch (err) {
        console.error(err);
        showMessage("Netzwerkfehler")
    }
}

async function getAverageWaitingTimesBySeat() {
    try {
        const res = await fetch('/api/dashboard/histories');

        if (!res.ok) {
            throw new Error(`HTTP ${res.status}`);
        }

        return await res.json();

    } catch (err) {
        console.error('Failed to load histories:', err);
        return [];
    }
}


const protocol = window.location.protocol === "https:" ? "wss" : "ws";
let sensorHealthData = [];
let seatSocket;
let seatReconnectTimer;
let seatAnalyticsFingerprint = null;
let leaderboardRequest = 0;

function refreshLeaderboard() {
    const request = ++leaderboardRequest;
    getAverageWaitingTimesBySeat().then(data => {
        if (request !== leaderboardRequest) return;
        data.sort((a, b) => a.average - b.average);
        const leaderboard = document.getElementById("leaderboard-list");
        leaderboard.replaceChildren(...data.map(item => {
            const seconds = Math.round(item.average);
            const time = seconds >= 60 ? `${Math.floor(seconds / 60)} Min ${seconds % 60} Sek` : `${seconds} Sekunden`;
            const entry = document.createElement("li");
            entry.textContent = `${item.name} – ${time}`;
            return entry;
        }));
    });
}

function applySeatSnapshot(snapshot) {
    const seats = Array.isArray(snapshot) ? snapshot : [snapshot];
    const nextFingerprint = SmartSeatLogic.seatDataFingerprint(seats);
    const seatDataChanged = nextFingerprint !== seatAnalyticsFingerprint;
    seatAnalyticsFingerprint = nextFingerprint;
    sensorHealthData = seats;
    renderSeats(seats);
    renderSensorHealth();
    if (seatDataChanged) refreshLeaderboard();
}

function renderSensorHealth(now = Date.now()) {
    const list = document.getElementById("sensor-health-list");
    const summaryElement = document.getElementById("sensor-health-summary");
    if (!list || !summaryElement) return;
    list.replaceChildren(...sensorHealthData.map(sensor =>
        SmartSeatLogic.createSensorHealthRow(document, sensor, now)));
    const summary = SmartSeatLogic.healthSummary(sensorHealthData);
    summaryElement.textContent = `${summary.ONLINE} online, ${summary.STALE} verzögert, ` +
        `${summary.OFFLINE} nicht erreichbar, ${summary.UNKNOWN} unbekannt (${summary.total} gesamt)`;
}

function setHealthConnection(connected) {
    const status = document.getElementById("sensor-health-connection");
    if (!status) return;
    status.dataset.connected = String(connected);
    status.textContent = connected ? "Dashboard-Verbindung aktiv" : "Dashboard-Verbindung unterbrochen";
}

function connectSeats() {
    seatSocket = new WebSocket(`${protocol}://${window.location.host}/ws/seats`);
    seatSocket.onopen = () => setHealthConnection(true);
    seatSocket.onmessage = event => applySeatSnapshot(JSON.parse(event.data));
    seatSocket.onerror = error => {
        console.error("Fehler:", error);
        seatSocket.close();
    };
    seatSocket.onclose = () => {
        setHealthConnection(false);
        clearTimeout(seatReconnectTimer);
        seatReconnectTimer = setTimeout(connectSeats, 2000);
    };
}

setHealthConnection(false);
connectSeats();
setInterval(() => {
    const now = Date.now();
    document.querySelectorAll("#sensor-health-list .sensor-health-age").forEach((age, index) => {
        age.textContent = SmartSeatLogic.formatLastSeenAge(sensorHealthData[index].sensorLastSeenAt, now);
    });
}, 1000);

async function login() {
    const username = document.getElementById("username").value.trim();
    const password = document.getElementById("password").value;

    const res = await fetch("/api/user/login", {
        method: "POST",
        headers: {
            "Content-Type": "application/json"
        },
        body: JSON.stringify({
            username,
            password
        })
    });

    if (!res.ok) {
        document.getElementById("login-error").innerText =
            "Falscher Benutzername oder Passwort";
        return;
    }

    sessionStorage.setItem("loggedIn", "true");
    showDashboard();
}

function showMessage(message) {

    changedInfoBox.innerHTML = `<h2>${message}</h2>`;
    changedInfoBox.style.display = 'flex';

    setTimeout(() => {
        changedInfoBox.style.display = 'none';
    }, 2000);
}
