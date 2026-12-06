// Your live location on the plan map (loaded after plan-map.js, uses window.TravelPalMap).
// - "📍 My location" button: follows the phone's/laptop's GPS position (blue dot).
// - The dashed circle around you is the check-in zone: a stop inside it counts as "you are there".
// - The nearest stop is named under the map and highlighted in the plan list.
(function () {
    const ctx = window.TravelPalMap;
    if (!ctx) {
        return;
    }
    const {map, stops, setStatus} = ctx;

    const CHECK_IN_RADIUS_M = 40;      // how close you must be to a stop
    const MAX_GPS_ACCURACY_M = 100;    // worse GPS than this: we show you, but don't trust "you are at a stop"

    let userMarker = null;
    let zoneCircle = null;
    let centeredOnUser = false;

    // ---- GPS tracking ----
    let watchId = null;
    let gpsButton = null;

    if (navigator.geolocation) {
        map.addControl(new (L.Control.extend({
            options: {position: 'topright'},
            onAdd() {
                gpsButton = L.DomUtil.create('button', 'btn btn-sm btn-light border shadow-sm');
                gpsButton.type = 'button';
                gpsButton.textContent = '📍 My location';
                gpsButton.title = 'Follow my real location';
                L.DomEvent.disableClickPropagation(gpsButton);
                gpsButton.addEventListener('click', () => (watchId === null ? startGps() : stopGps()));
                return gpsButton;
            }
        }))());
    }

    function startGps() {
        setButtonActive(gpsButton, true, '📍 Tracking…');
        setStatus('Requesting your location…');
        centeredOnUser = false;
        // watchPosition only calls us when the position changes, so every update is shown (none are skipped).
        watchId = navigator.geolocation.watchPosition(
            pos => showPosition(pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy || 20),
            err => {
                setStatus('Location unavailable (' + err.message + ').');
                stopGps();
            },
            {enableHighAccuracy: true, maximumAge: 5000, timeout: 15000}
        );
    }

    function stopGps() {
        if (watchId !== null) {
            navigator.geolocation.clearWatch(watchId);
            watchId = null;
        }
        setButtonActive(gpsButton, false, '📍 My location');
    }

    // ---- Showing the position (used by GPS) ----

    function showPosition(lat, lon, accuracy) {
        if (!userMarker) {
            zoneCircle = L.circle([lat, lon], {
                radius: CHECK_IN_RADIUS_M, color: '#0d6efd', weight: 1, dashArray: '4 4',
                fillColor: '#0d6efd', fillOpacity: 0.1, interactive: false
            }).addTo(map);
            userMarker = L.circleMarker([lat, lon], {
                radius: 8, color: '#ffffff', weight: 2, fillColor: '#0d6efd', fillOpacity: 1
            }).addTo(map).bindTooltip('You are here');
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
        const gpsNote = accuracy > MAX_GPS_ACCURACY_M ? ` · GPS is imprecise (±${Math.round(accuracy)} m)` : '';
        if (!stops.length) {
            userMarker.setTooltipContent('You are here');
            setStatus('Location updated. This plan has no stops yet.' + gpsNote);
            return;
        }
        const nearest = nearestStop(lat, lon);
        const label = `Day ${nearest.stop.day} · ${nearest.stop.order}. ${nearest.stop.name}`;
        nearest.stop.element.classList.add('tp-nearest');
        userMarker.setTooltipContent(`You are here · ${formatDistance(nearest.meters)} from ${ctx.escapeHtml(label)}`);
        setStatus(`Nearest stop: ${label} (${formatDistance(nearest.meters)} away)${gpsNote}.`);
    }

    function nearestStop(lat, lon) {
        return stops
            .map(stop => ({stop, meters: map.distance([lat, lon], [stop.lat, stop.lon])}))
            .reduce((best, next) => (next.meters < best.meters ? next : best));
    }

    function clearHighlight() {
        document.querySelectorAll('.plan-item.tp-nearest').forEach(row => row.classList.remove('tp-nearest'));
    }

    function setButtonActive(button, active, text) {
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
