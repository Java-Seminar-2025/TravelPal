// Your live location on the plan map (loaded after plan-map.js, uses window.TravelPalMap).
// - "📍 My location": follows the phone's/laptop's real GPS position (blue dot).
// - "🧪 Demo location" (for testing and presentations): a blue dot you move yourself, by dragging it,
//   clicking on the map, or "▶ Next stop". Shown when travelpal.demo-location.enabled=true.
// - The dashed circle around you is the check-in zone: an unvisited stop inside it is checked in automatically
//   (POST /api/plans/{id}/items/{itemId}/check-in) and gets a check mark on the map and in the plan list.
// - The nearest stop you haven't visited yet is named under the map and highlighted in the plan list.
// - Arriving at a stop opens a popup with a short AI-written description of what you are looking at
//   (GET /api/plans/{id}/items/{itemId}/description, Gemini). Visited stops show it again when clicked.
// - Days: you are on one day of the plan ("Day 1 of 3"). Only stops of that day (or earlier ones) can be checked in.
//   "Continue with day N today" unlocks the next day early; at your own midnight the next day starts by itself.
(function () {
    const ctx = window.TravelPalMap;
    if (!ctx) {
        return;
    }
    const {map, stops, setStatus} = ctx;
    const demoAllowed = map.getContainer().dataset.demoLocation === 'true';
    const progressBox = document.getElementById('visit-progress');   // only there when the plan has stops
    const planId = progressBox ? progressBox.dataset.planId : null;
    const csrfToken = document.querySelector('meta[name="_csrf"]')?.content;
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';
    let currentDay = Number(document.getElementById('visit-day')?.textContent || 1);
    const unlocked = stop => stop.day <= currentDay;   // the server applies the same rule

    const CHECK_IN_RADIUS_M = 40;      // how close you must be to a stop
    const MAX_GPS_ACCURACY_M = 100;    // worse GPS than this: we show you, but don't trust "you are at a stop"

    // "You": one marker + its check-in zone, moved by GPS or by the demo controls.
    const youIcon = L.divIcon({className: '', html: '<div class="tp-me"></div>', iconSize: [20, 20], iconAnchor: [10, 10]});
    let userMarker = null;
    let zoneCircle = null;
    let centeredOnUser = false;

    // ---- Buttons on the map (top right) ----
    let gpsButton = null;
    let demoButton = null;
    let nextStopButton = null;

    map.addControl(new (L.Control.extend({
        options: {position: 'topright'},
        onAdd() {
            const box = L.DomUtil.create('div', 'd-flex flex-column align-items-end gap-1');
            L.DomEvent.disableClickPropagation(box);
            if (navigator.geolocation) {
                gpsButton = mapButton(box, '📍 My location', 'Follow my real location',
                    () => (mode === 'gps' ? stop() : startGps()));
            }
            if (demoAllowed) {
                demoButton = mapButton(box, '🧪 Demo location', 'Move your location by hand (testing / presentations)',
                    () => (mode === 'demo' ? stop() : startDemo()));
                nextStopButton = mapButton(box, '▶ Next stop', 'Jump to the next stop of the plan', jumpToNextStop);
                nextStopButton.hidden = true;
            }
            return box;
        }
    }))());

    let mode = null;          // null, 'gps' or 'demo'
    let watchId = null;

    // ---- Real GPS ----

    function startGps() {
        stop();
        mode = 'gps';
        setActive(gpsButton, true, '📍 Tracking…');
        setStatus('Requesting your location…');
        centeredOnUser = false;
        // watchPosition only calls us when the position changes, so every update is shown (none are skipped).
        watchId = navigator.geolocation.watchPosition(
            pos => showPosition(pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy || 20),
            err => {
                setStatus('Location unavailable (' + err.message + ').');
                stop();
            },
            {enableHighAccuracy: true, maximumAge: 5000, timeout: 15000}
        );
    }

    // ---- Demo location ----

    let demoStopIndex = -1;   // which stop "▶ Next stop" jumped to last

    function startDemo() {
        stop();
        mode = 'demo';
        ctx.demoActive = true;           // plan-map.js then lets map clicks move you instead of adding a place
        setActive(demoButton, true, '🧪 Demo on');
        nextStopButton.hidden = !stops.length;
        map.getContainer().style.cursor = 'crosshair';

        // Start where you were, or a bit away from the first stop, or in the middle of the map.
        const start = userMarker ? userMarker.getLatLng()
            : stops.length ? L.latLng(stops[0].lat - 0.0015, stops[0].lon - 0.0015)
            : map.getCenter();
        centeredOnUser = true;           // don't jump the map around in demo mode
        showPosition(start.lat, start.lng, 5);
        userMarker.dragging.enable();
        map.on('click', moveDemoTo);
        setStatus('Demo location: drag the blue dot, click on the map, or use ▶ Next stop.');
    }

    function moveDemoTo(e) {
        showPosition(e.latlng.lat, e.latlng.lng, 5);
    }

    function jumpToNextStop() {
        if (!stops.length) {
            return;
        }
        // The next stop in plan order that is unlocked and not visited yet (or simply the next one when all are visited).
        const order = stops.map((stop, i) => (demoStopIndex + 1 + i) % stops.length);
        const next = order.find(i => unlocked(stops[i]) && !stops[i].visited);
        if (next === undefined && stops.some(s => !s.visited)) {
            setStatus(dayDoneMessage());   // today's stops are done; later days are still locked
            return;
        }
        demoStopIndex = next ?? order[0];
        const target = stops[demoStopIndex];
        // Land about 10 m before the stop: inside the check-in zone, but you can still see both markers.
        showPosition(target.lat - 0.00009, target.lon, 5);
        map.setView([target.lat, target.lon], Math.max(map.getZoom(), 17));
    }

    // ---- Stop GPS / demo ----

    function stop() {
        if (watchId !== null) {
            navigator.geolocation.clearWatch(watchId);
            watchId = null;
        }
        if (mode === 'demo') {
            ctx.demoActive = false;
            map.off('click', moveDemoTo);
            map.getContainer().style.cursor = '';
            userMarker.dragging.disable();
            nextStopButton.hidden = true;
        }
        mode = null;
        setActive(gpsButton, false, '📍 My location');
        setActive(demoButton, false, '🧪 Demo location');
    }

    // ---- Showing the position (same for GPS and demo) ----

    function showPosition(lat, lon, accuracy) {
        if (!userMarker) {
            zoneCircle = L.circle([lat, lon], {
                radius: CHECK_IN_RADIUS_M, color: '#0d6efd', weight: 1, dashArray: '4 4',
                fillColor: '#0d6efd', fillOpacity: 0.1, interactive: false
            }).addTo(map);
            userMarker = L.marker([lat, lon], {icon: youIcon, zIndexOffset: 2000, draggable: false})
                .addTo(map).bindTooltip('You are here');
            userMarker.on('drag', e => zoneCircle.setLatLng(e.target.getLatLng()));
            userMarker.on('dragend', e => showPosition(e.target.getLatLng().lat, e.target.getLatLng().lng, 5));
        } else {
            userMarker.setLatLng([lat, lon]);
            zoneCircle.setLatLng([lat, lon]);
        }
        if (!centeredOnUser) {
            map.setView([lat, lon], Math.max(map.getZoom(), 16));
            centeredOnUser = true;
        }
        describeNearestStop(lat, lon, accuracy);
    }

    function describeNearestStop(lat, lon, accuracy) {
        clearHighlight();
        checkInNearbyStops(lat, lon, accuracy);
        const prefix = mode === 'demo' ? '🧪 ' : '';
        const gpsNote = accuracy > MAX_GPS_ACCURACY_M ? ` · GPS is imprecise (±${Math.round(accuracy)} m)` : '';
        if (!stops.length) {
            userMarker.setTooltipContent('You are here');
            setStatus(prefix + 'Location updated. This plan has no stops yet.' + gpsNote);
            return;
        }
        const nearest = nearestStop(lat, lon);
        if (!nearest) {
            userMarker.setTooltipContent('You are here');
            setStatus(prefix + (stops.some(s => !s.visited) ? dayDoneMessage()
                : '🎉 You have visited every stop of this plan.') + gpsNote);
            return;
        }
        const label = `Day ${nearest.stop.day} · ${nearest.stop.order}. ${nearest.stop.name}`;
        nearest.stop.element.classList.add('tp-nearest');
        userMarker.setTooltipContent(`You are here · ${formatDistance(nearest.meters)} from ${ctx.escapeHtml(label)}`);
        setStatus(`${prefix}Nearest stop: ${label} (${formatDistance(nearest.meters)} away)${gpsNote}.`);
    }

    /** The closest unlocked stop not visited yet, or null when there is none. */
    function nearestStop(lat, lon) {
        return stops
            .filter(stop => unlocked(stop) && !stop.visited)
            .map(stop => ({stop, meters: map.distance([lat, lon], [stop.lat, stop.lon])}))
            .reduce((best, next) => (!best || next.meters < best.meters ? next : best), null);
    }

    // ---- Check-ins ----

    const pendingCheckIns = new Set();   // stops we are already sending, so a stop isn't sent twice
    // Check-ins are sent one after another, never at the same time: two at once (two stops close together)
    // would both start a new adventure on the server, and half of the check marks would end up in the wrong one.
    let checkInQueue = Promise.resolve();

    /** Checks you in at every unvisited stop inside your check-in zone. The server checks the distance again. */
    function checkInNearbyStops(lat, lon, accuracy) {
        if (!planId || accuracy > MAX_GPS_ACCURACY_M) {
            return;
        }
        stops.filter(stop => unlocked(stop) && !stop.visited && !pendingCheckIns.has(stop.itemId))
            .filter(stop => map.distance([lat, lon], [stop.lat, stop.lon]) <= CHECK_IN_RADIUS_M)
            .forEach(stop => {
                pendingCheckIns.add(stop.itemId);
                checkInQueue = checkInQueue.then(() => checkIn(stop, lat, lon));
            });
    }

    async function checkIn(stop, lat, lon) {
        try {
            const response = await fetch(`/api/plans/${planId}/items/${stop.itemId}/check-in`, {
                method: 'POST',
                headers: jsonHeaders(),
                body: JSON.stringify({latitude: lat, longitude: lon, today: localDate()})
            });
            if (response.status === 409) {
                await refreshProgress();   // the stop belongs to a later day: our idea of "today" was out of date
                return;
            }
            if (!response.ok) {
                return;   // e.g. 422: the server thinks you are too far; we try again on your next move
            }
            const progress = await response.json();
            showProgress(progress);
            showDescription(stop, true);   // "You've reached ...": what you are looking at
            setStatus(progress.completed
                ? `✓ Checked in at ${stop.name}. 🎉 You have visited every stop of this plan!`
                : `✓ Checked in at ${stop.name} (${progress.visitedCount} / ${progress.totalCount} stops visited).`);
        } catch (e) {
            setStatus('Could not check in right now (no connection?). We try again when you move.');
        } finally {
            pendingCheckIns.delete(stop.itemId);
        }
    }

    /** Shows the server's progress: check marks, locked days, "Day x of y", "x / y stops visited". */
    function showProgress(progress) {
        currentDay = progress.currentDay;
        stops.forEach(stop => {
            const visited = progress.visitedItemIds.includes(stop.itemId);
            const locked = !unlocked(stop);
            if (visited !== stop.visited || locked !== stop.locked) {
                stop.visited = visited;
                stop.locked = locked;
                ctx.refreshStop(stop);
            }
        });
        document.querySelectorAll('.tp-day').forEach(block => {
            const day = Number(block.dataset.day);
            block.classList.toggle('tp-day-locked', day > currentDay);
            const state = block.querySelector('.tp-day-state');
            if (state) {
                state.textContent = day === currentDay ? 'today' : day > currentDay ? '🔒 later' : 'done';
            }
        });
        document.getElementById('visit-day').textContent = currentDay;
        document.getElementById('visit-count').textContent = `${progress.visitedCount} / ${progress.totalCount}`;
        document.getElementById('visit-done').hidden = !progress.completed;
        document.getElementById('visit-reset').hidden = progress.visitedCount === 0 && currentDay === 1;
        const nextDayButton = document.getElementById('visit-next-day');
        nextDayButton.hidden = currentDay >= progress.totalDays;
        nextDayButton.textContent = `Continue with day ${currentDay + 1} today`;

        // A stop just got visited (or unlocked): move the "nearest stop" highlight to the right one.
        if (userMarker) {
            clearHighlight();
            const nearest = nearestStop(userMarker.getLatLng().lat, userMarker.getLatLng().lng);
            nearest?.stop.element.classList.add('tp-nearest');
        }
    }

    async function refreshProgress() {
        if (!planId) {
            return;
        }
        const response = await fetch(`/api/plans/${planId}/progress?today=${localDate()}`, {headers: jsonHeaders()});
        if (response.ok) {
            showProgress(await response.json());
        }
    }

    function dayDoneMessage() {
        return `✓ Day ${currentDay} is done! Press "Continue with day ${currentDay + 1} today" to keep exploring, `
            + 'or day ' + (currentDay + 1) + ' starts by itself at midnight.';
    }

    // "Continue with day N today": done early, so unlock the next day's stops now.
    document.getElementById('visit-next-day')?.addEventListener('click', async () => {
        const response = await fetch(`/api/plans/${planId}/next-day?today=${localDate()}`, {method: 'POST', headers: jsonHeaders()});
        if (response.ok) {
            showProgress(await response.json());
            setStatus(`Day ${currentDay} unlocked: you can visit its stops today. Tomorrow will be day ${currentDay + 1}.`);
            if (userMarker) {
                describeNearestStop(userMarker.getLatLng().lat, userMarker.getLatLng().lng, 5);
            }
        }
    });

    // The page's day comes from the server's clock; ask again with this device's own date, then switch days
    // at this device's midnight, also when the page just stays open.
    refreshProgress();
    scheduleMidnight();

    function scheduleMidnight() {
        const now = new Date();
        const nextMidnight = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1, 0, 0, 2);
        setTimeout(async () => {
            const before = currentDay;
            await refreshProgress();
            if (currentDay !== before) {
                setStatus(`🌙 Midnight: day ${currentDay} has started. Its stops are unlocked now.`);
            }
            scheduleMidnight();
        }, nextMidnight - now);
    }

    /** This device's date as yyyy-MM-dd (not toISOString(), which would give the UTC date). */
    function localDate() {
        const d = new Date();
        return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    }

    // "Start over": forget my visits on this plan.
    document.getElementById('visit-reset')?.addEventListener('click', async () => {
        if (!confirm('Remove all your check marks on this plan and start over from day 1?')) {
            return;
        }
        const response = await fetch(`/api/plans/${planId}/progress`, {method: 'DELETE', headers: jsonHeaders()});
        if (response.ok) {
            showProgress(await response.json());
            demoStopIndex = -1;
            setStatus('Progress cleared. Your check marks are gone; visit the stops again to collect them.');
        }
    });

    function jsonHeaders() {
        const headers = {'Content-Type': 'application/json', Accept: 'application/json'};
        if (csrfToken) {
            headers[csrfHeader] = csrfToken;
        }
        return headers;
    }

    // ---- AI descriptions of the stops ("what you are looking at") ----

    const descriptions = new Map();   // itemId -> description JSON, so each one is fetched once per page

    /** Opens a popup on the stop with its description; arrived=true right after checking in there. */
    async function showDescription(stop, arrived) {
        const box = document.createElement('div');
        box.className = 'tp-desc';
        const title = document.createElement('strong');
        title.textContent = (arrived ? "📍 You've reached " : '') + stop.name;
        const body = document.createElement('p');
        body.className = 'tp-desc-text';
        const note = document.createElement('div');
        note.className = 'tp-desc-note';
        box.append(title, body, note);
        L.popup({maxWidth: 300, autoPanPadding: [30, 30]}).setLatLng([stop.lat, stop.lon]).setContent(box).openOn(map);

        const cached = descriptions.get(stop.itemId);
        if (cached) {
            fill(cached);
            return;
        }
        body.textContent = 'Loading a short description…';
        body.classList.add('text-muted');
        try {
            const response = await fetch(`/api/plans/${planId}/items/${stop.itemId}/description`, {headers: jsonHeaders()});
            if (!response.ok) {
                throw new Error('HTTP ' + response.status);
            }
            const description = await response.json();
            descriptions.set(stop.itemId, description);
            fill(description);
        } catch (e) {
            body.textContent = 'The description is not available right now.';
            const retry = document.createElement('button');
            retry.type = 'button';
            retry.className = 'btn btn-link btn-sm p-0';
            retry.textContent = 'Try again';
            retry.addEventListener('click', () => showDescription(stop, arrived));
            note.replaceChildren(retry);
        }

        function fill(description) {
            body.classList.remove('text-muted');
            body.textContent = description.description;
            note.textContent = description.demo
                ? 'Demo text (Gemini is not set up)'
                : `Written by AI (${description.model}), may contain mistakes.`;
        }
    }

    // Visited stops: clicking their marker or their row in the plan list shows the description again.
    if (planId) {
        stops.forEach(stop => {
            stop.marker.on('click', () => {
                if (stop.visited) {
                    showDescription(stop, false);
                }
            });
            stop.element.addEventListener('click', e => {
                if (stop.visited && !e.target.closest('button, a, form')) {
                    showDescription(stop, false);
                    map.panTo([stop.lat, stop.lon]);
                }
            });
        });
    }

    // ---- Small helpers ----

    function clearHighlight() {
        document.querySelectorAll('.plan-item.tp-nearest').forEach(row => row.classList.remove('tp-nearest'));
    }

    function mapButton(parent, text, title, onClick) {
        const button = L.DomUtil.create('button', 'btn btn-sm btn-light border shadow-sm', parent);
        button.type = 'button';
        button.textContent = text;
        button.title = title;
        button.addEventListener('click', onClick);
        return button;
    }

    function setActive(button, active, text) {
        if (!button) {
            return;
        }
        button.classList.toggle('btn-primary', active);
        button.classList.toggle('btn-light', !active);
        button.textContent = text;
    }

    function formatDistance(meters) {
        return meters < 1000 ? `${Math.round(meters)} m` : `${(meters / 1000).toFixed(2)} km`;
    }
})();
