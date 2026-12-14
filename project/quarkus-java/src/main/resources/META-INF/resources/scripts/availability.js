const availability = (() => {
    const labels = {ONLINE:"Online", STALE:"Verzögert", OFFLINE:"Offline", UNKNOWN:"Unbekannt"};
    const days = document.getElementById("history-days");
    const rows = document.getElementById("history-rows");
    const status = document.getElementById("history-status");
    const retry = document.getElementById("history-retry");
    let zone = "Europe/Vienna", today, selected, active = false, connected = false;
    let ticks = [];
    let request = 0, pending, fingerprint, current, received, serverOffset = 0;
    const dateKey = time => new Intl.DateTimeFormat("sv-SE", {timeZone:zone}).format(time);
    const element = (tag, cls, text) => {
        const node = document.createElement(tag);
        node.className = cls;
        node.textContent = text ?? "";
        return node;
    };
    function duration(ms) {
        const seconds = Math.floor(ms / 1000);
        return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
            .map(n => String(n).padStart(2, "0")).join(":");
    }

    function calendar() {
        days.replaceChildren();
        for (let i = 6; i >= 0; i--) {
            const day = new Date(today + "T12:00Z");
            day.setUTCDate(day.getUTCDate() - i);
            const key = day.toISOString().slice(0,10);
            const button = element("button", "", i ? day.toLocaleDateString("de-AT",
                {weekday:"short", timeZone:"UTC"}) : "Heute");
            button.append(element("span", "", key.slice(8) + "." + key.slice(5,7)));
            button.dataset.date = key;
            button.type = "button";
            button.onclick = () => load(key);
            days.append(button);
        }
    }

    let live, fresh = false;
    const readings = new Map();

    function updateReadings() {
        for (const [id, label] of readings) {
            const sensor = live?.get(id);
            if (!sensor) continue;
            const state = SmartSeatLogic.normalizeHealthState(sensor.sensorHealthState);
            label.dataset.state = state;
            const age = SmartSeatLogic.formatLastSeenAge(sensor.sensorLastSeenAt);
            const text = (fresh ? "Jetzt" : "Veraltet") + " · " + state + " · " + age;
            if (label.textContent !== text) label.textContent = text;
        }
    }

    function bindTimeline(track, name, segments, previous, restoreFocus) {
        if (!segments.length) return;
        const tip = element("span", "interval-tip");
        tip.setAttribute("aria-hidden", "true");
        tip.hidden = true;
        track.append(tip);
        track.tabIndex = 0;
        track.setAttribute("role", "slider");
        track.setAttribute("aria-label", name + " · Zeitabschnitt");
        track.setAttribute("aria-valuemin", "1");
        track.setAttribute("aria-valuemax", segments.length);
        const saved = segments.findIndex(item => item.start === previous?.start);
        let index = saved < 0 ? segments.length - 1 : saved;

        function hide() {
            tip.hidden = true;
            track.dataset.open = "false";
        }
        function select(next, show = true) {
            index = next;
            const item = segments[index];
            track.dataset.start = item.start;
            track.setAttribute("aria-valuenow", index + 1);
            track.setAttribute("aria-valuetext", item.text);
            tip.textContent = name + " · " + item.text;
            if (!show) return hide();
            tip.hidden = false;
            track.dataset.open = "true";
            const center = item.bar.offsetLeft + item.bar.offsetWidth / 2;
            tip.style.left = Math.max(0, Math.min(center - tip.offsetWidth / 2,
                track.clientWidth - tip.offsetWidth)) + "px";
            tip.classList.toggle("below", track.getBoundingClientRect().top < tip.offsetHeight + 10);
        }

        if (restoreFocus) track.focus({preventScroll:true});
        select(index, saved >= 0 && previous.open === "true");
        track.onfocus = () => select(index);
        track.onblur = hide;
        track.onpointerleave = event => {
            if (event.pointerType === "mouse") hide();
        };
        track.onpointermove = event => {
            if (event.target === track) hide();
        };
        track.onclick = event => {
            if (event.target === track) hide();
        };
        track.onkeydown = event => {
            if (event.key === "Escape") return hide();
            const positions = {
                ArrowLeft: index - 1, ArrowDown: index - 1,
                ArrowRight: index + 1, ArrowUp: index + 1,
                Home: 0, End: segments.length - 1, Enter: index, " ": index
            };
            if (!Object.hasOwn(positions, event.key)) return;
            event.preventDefault();
            select(Math.max(0, Math.min(segments.length - 1, positions[event.key])));
        };
        segments.forEach(({bar}, i) => {
            bar.onpointerenter = () => select(i);
            bar.onclick = () => {
                track.focus({preventScroll:true});
                select(i);
            };
        });
    }

    function render(data) {
        readings.clear();
        const history = new Map(data?.seats.map(seat => [seat.id, seat]));
        const catalog = live ?? history;
        ticks = [];
        const length = data && new Date(data.nextMidnight) - new Date(data.start);
        const format = data && new Intl.DateTimeFormat("de-AT", {timeZone:data.zone, hour:"2-digit",
            minute:"2-digit", second:"2-digit", hourCycle:"h23", timeZoneName:"shortOffset"});
        const previous = new Map([...rows.querySelectorAll(".history-track")].map(s => [s.id, s.dataset]));
        const focused = rows.contains(document.activeElement) && document.activeElement.id;
        rows.replaceChildren();
        if (catalog.size && data) {
            const axis = element("div", "history-axis");
            for (let h = 0; h <= 24; h += 6) {
                const offset = h ? length - (24 - h) * 3600000 : 0;
                const tick = element("span", "", String(h).padStart(2,"0") + ":00");
                tick.style.left = 100 * offset / length + "%";
                axis.append(tick);
            }
            rows.append(axis);
        }
        if (!catalog.size && (live || data)) rows.append(element("p", "", "Keine Sensoren eingerichtet."));
        for (const {id, name} of catalog.values()) {
            const row = element("div", "history-row");
            const heading = element("div", "history-heading");
            const reading = element("span", "history-live", "Warte auf Live-Daten …");
            readings.set(id, reading);
            heading.append(element("strong", "", name), reading);
            row.append(heading);
            rows.append(row);
            const seat = history.get(id);
            if (!seat) continue;
            const totals = element("div", "history-totals");
            const track = element("div", "history-track");
            track.id = "interval-" + seat.id;
            const segments = [];
            let known = 0, online = 0, offline = 0, unknown = 0;
            for (const interval of seat.intervals) {
                const from = +new Date(interval.start), to = +new Date(interval.end);
                const elapsed = to - from;
                if (interval.state === "UNKNOWN") unknown += elapsed;
                else known += elapsed;
                if (interval.state === "ONLINE") online += elapsed;
                if (interval.state === "OFFLINE") offline += elapsed;
                const bar = element("span", "");
                bar.dataset.state = interval.state;
                bar.style.width = 100 * elapsed / length + "%";
                const prefix = labels[interval.state] + " · " + format.format(from) + " – ";
                const describe = end => prefix + format.format(end) + " · " + duration(end - from);
                const segment = {bar, start: String(from), text: describe(to)};
                segments.push(segment);
                track.append(bar);
                if (interval === seat.intervals.at(-1)) {
                    ticks.push(now => {
                        const extra = Math.max(0, now - to);
                        bar.style.width = 100 * (elapsed + extra) / length + "%";
                        segment.text = describe(to + extra);
                        if (track.dataset.start === segment.start) {
                            track.setAttribute("aria-valuetext", segment.text);
                            track.lastElementChild.textContent = name + " · " + segment.text;
                        }
                        updateTotals(extra, interval.state);
                    });
                }
            }
            function updateTotals(extra, state) {
                const observed = known + (state === "UNKNOWN" ? 0 : extra);
                const up = online + (state === "ONLINE" ? extra : 0);
                const percentage = observed ? (100 * up / observed).toLocaleString("de-AT",
                    {maximumFractionDigits:1}) + " %" : "–";
                totals.textContent = percentage + " online · " +
                    duration(offline + (state === "OFFLINE" ? extra : 0)) + " offline · " +
                    duration(unknown + (state === "UNKNOWN" ? extra : 0)) + " unbekannt";
            }
            updateTotals(0);
            row.append(totals, track);
            bindTimeline(track, name, segments, previous.get(track.id), focused === track.id);
        }
        updateReadings();
    }

    async function load(date) {
        if (!active) return;
        clearTimeout(pending);
        pending = null;
        const id = ++request;
        if (date !== selected || !current) {
            render(null);
            status.textContent = "Verlauf wird geladen …";
            current = null;
        }
        selected = date;
        retry.hidden = true;
        for (const b of days.children) b.setAttribute("aria-pressed", String(b.dataset.date === date));
        try {
            const response = await fetch("/api/dashboard/sensor-history?date=" + date,
                {signal:AbortSignal.timeout(15000)});
            if (id !== request) return;
            if (response.status === 401 || response.status === 403) {
                active = false;
                current = null;
                rows.replaceChildren();
                sessionStorage.removeItem("loggedIn");
                document.getElementById("app").style.display = "none";
                document.getElementById("login-screen").style.display = "flex";
                document.getElementById("password").value = "";
                document.getElementById("login-error").textContent = response.status === 401 ?
                    "Bitte erneut anmelden." : "Keine Berechtigung für den Verlauf.";
                return;
            }
            if (!response.ok) throw new Error();
            const data = await response.json();
            if (id !== request) return;
            zone = data.zone;
            if (data.date !== date) throw new Error("Unexpected history date");
            received = Date.now();
            serverOffset = Date.parse(data.asOf) - received;
            current = data;
            status.textContent = "";
            render(data);
        } catch {
            if (id !== request) return;
            current = null;
            render(null);
            status.textContent = "Verlauf konnte nicht geladen werden.";
            retry.hidden = false;
        }
    }

    function refresh() {
        if (!active || pending || selected !== today) return;
        pending = setTimeout(() => {
            pending = null;
            if (connected && selected === today) load(today);
        }, 300);
    }

    retry.onclick = () => load(selected);
    setInterval(() => {
        if (!active) return;
        updateReadings();
        const now = Date.now() + serverOffset;
        const next = dateKey(now);
        if (next !== today) {
            const follow = selected === today;
            today = next;
            calendar();
            load(follow || selected < days.firstChild.dataset.date ? today : selected);
        } else if (connected && current && selected === today) {
            if (Date.now() - received >= 30000) {
                received = Date.now();
                load(today);
            } else {
                for (const tick of ticks) tick(Math.min(now, Date.parse(current.nextMidnight)));
            }
        }
    }, 1000);

    return {
        render,
        start() {
            active = true;
            today = dateKey(Date.now() + serverOffset);
            calendar();
            load(today);
        },
        connection(value) {
            connected = value;
            if (!connected) {
                fresh = false;
                updateReadings();
            } else if (active) load(selected);
        },
        snapshot(seats) {
            const ordered = [...seats].sort((a, b) => a.id - b.id);
            const catalogChanged = !live || live.size !== ordered.length ||
                ordered.some(s => live.get(s.id)?.name !== s.name);
            live = new Map(ordered.map(s => [s.id, s]));
            fresh = true;
            if (catalogChanged) render(current);
            else updateReadings();

            const next = JSON.stringify(ordered.map(s => [s.id, s.sensorHealthState]));
            if (fingerprint !== undefined && next !== fingerprint) refresh();
            fingerprint = next;
        }
    };
})();
