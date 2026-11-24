window.onload = () => {

    const loggedIn = sessionStorage.getItem("loggedIn");

    if (loggedIn === "true") {

        document.getElementById("login-screen").style.display = "none";
        document.getElementById("app").style.display = "block";

        const input = document.getElementById("date");

        const now = new Date();

        const value =
            now.getFullYear() + "-" +
            String(now.getMonth() + 1).padStart(2, "0") + "-" +
            String(now.getDate()).padStart(2, "0") + "T" +
            String(now.getHours()).padStart(2, "0") + ":" +
            String(now.getMinutes()).padStart(2, "0");

        input.value = value;
    } else {
        document.getElementById("login-screen").style.display = "flex";
        document.getElementById("app").style.display = "none";
    }
};

async function getDuration() {
    try {
        const res = await fetch(`/api/dashboard/duration`);
        return await res.json();
    } catch (err) {
        console.error(err);
        return [];
    }
}

let seatsData = [];
let duration;
let changedInfoBox = document.getElementById('changed-info');

getDuration().then(d => {
    duration = Number(d);
    document.getElementById('duration').value = duration;
});

function renderSeats() {
    let html = '';

    for (let seat of seatsData.slice().reverse()) {
        html += `
            <div class="seat" id="box${seat.id}" onclick="editName(${seat.id})">
                <h3>${seat.name}</h3>
                <p>Klicken zum Bearbeiten</p>
            </div>
        `;
    }

    document.getElementById("section1").innerHTML = html;
}

function renderSeatOptions() {
    const select = document.getElementById("seat");
    const selected = select.value;
    select.replaceChildren();
    [...seatsData].sort((a, b) => Number(a.id) - Number(b.id)).forEach(seat => {
        const option = document.createElement("option");
        option.value = seat.id;
        option.textContent = seat.name;
        select.append(option);
    });
    if ([...select.options].some(option => option.value === selected)) select.value = selected;
}


function editName(id) {
    const seat = seatsData.find(s => s.id === id);

    document.getElementById(`box${id}`).innerHTML = `
 <input
    type="text"
    id="name${id}"
    value="${seat.name}"
    onkeydown="handleRename(event, ${id})"
    onclick="event.stopPropagation()"
    autofocus
>

        <div class="edit-buttons">
       <button onclick="event.stopPropagation(); renameSeat(${id})">
    Speichern
</button>

<button onclick="event.stopPropagation(); stopEdit(${id})">
    Abbrechen
</button>
        </div>
    `;
}

function stopEdit(id) {
    const seat = seatsData.find(s => s.id === id);

    document.getElementById(`box${id}`).innerHTML = `
        <h3>${seat.name}</h3>
        <p>Klicken zum Bearbeiten</p>
    `;
}

function handleRename(event, id) {
    if (event.key === "Enter") {
        renameSeat(id);
    }

    if (event.key === "Escape") {
        stopEdit(id);
    }
}

async function renameSeat(id) {
    const name = document.getElementById(`name${id}`)?.value.trim();

    if (!name) return alert("Name darf nicht leer sein");

    try {
        const res = await fetch("/api/dashboard/rename", {
            method: "POST",
            headers: {"Content-Type": "application/json"},
            body: JSON.stringify({id, name})
        });

        if (!res.ok) {
            changedInfoBox.innerHTML = `<h2> Fehler beim Umbenennen! </h2>`;
            changedInfoBox.style.display = 'flex';
            setTimeout(() => {
                changedInfoBox.style.display = 'none';
            }, 2000);
            return;
        }

        changedInfoBox.innerHTML = `<h2>Name erfolgreich gespeichert!</h2>`;
        changedInfoBox.style.display = 'flex';
        setTimeout(() => {
            changedInfoBox.style.display = 'none';
        }, 2000);

        seatsData = await res.json();
        renderSeats();
        renderSeatOptions();

    } catch (err) {
        console.error(err);
        alert("Netzwerkfehler");
    }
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

function refreshLeaderboard() {
    getAverageWaitingTimesBySeat().then(data => {
        data.sort((a, b) => a.average - b.average);

        const leaderboard = document.getElementById("section3");

        leaderboard.innerHTML = `
        <h2 class="panel-title">Leaderboard</h2>
        <ol class="leaderboard-list" tabindex="0" aria-label="Leaderboard-Einträge">
            ${data.map(item => {
            const seconds = Math.round(item.average);

            let formattedTime;

            if (seconds >= 60) {
                const minutes = Math.floor(seconds / 60);
                const remainingSeconds = seconds % 60;

                formattedTime = `${minutes} Min ${remainingSeconds} Sek`;
            } else {
                formattedTime = `${seconds} Sekunden`;
            }

            return `
                    <li>
                        ${item.name} – ${formattedTime}
                    </li>
                `;
        }).join("")}
        </ol>
    `;
    });
}

function applySeatSnapshot(snapshot) {
    const seats = Array.isArray(snapshot) ? snapshot : [snapshot];
    const nextFingerprint = SmartSeatLogic.seatDataFingerprint(seats);
    const seatDataChanged = nextFingerprint !== seatAnalyticsFingerprint;
    seatAnalyticsFingerprint = nextFingerprint;
    seatsData = seats;
    sensorHealthData = seats;
    renderSeats();
    renderSeatOptions();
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
setInterval(() => renderSensorHealth(), 1000);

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
    document.getElementById("login-screen").style.display = "none";
    document.getElementById("app").style.display = "block";
}


async function createHistories() {

    const seat_id = Number(document.getElementById("seat").value);
    const dateTime = document.getElementById("date").value;
    const minMinutes = Number(document.getElementById("minMinutes").value);
    const maxMinutes = Number(document.getElementById("maxMinutes").value);

    if (minMinutes >= maxMinutes) {
        showMessage("Min. Minuten müssen kleiner als Max. Minuten sein");
        return;
    }

    const minSeconds = minMinutes * 60;
    const maxSeconds = maxMinutes * 60;

    const response = await fetch("/api/dashboard/history/add", {
        method: "POST",
        headers: {
            "Content-Type": "application/json"
        },
        body: JSON.stringify({
            seat_id,
            dateTime,
            minSeconds,
            maxSeconds
        })
    });

    if (response.ok) {
        showMessage("Historien erfolgreich erstellt");
    } else {
        showMessage("Fehler beim Erstellen");
    }
}

function showMessage(message) {

    changedInfoBox.innerHTML = `<h2>${message}</h2>`;
    changedInfoBox.style.display = 'flex';

    setTimeout(() => {
        changedInfoBox.style.display = 'none';
    }, 2000);
}
