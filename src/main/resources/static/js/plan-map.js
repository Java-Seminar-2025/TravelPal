// Map on the plan detail page (Leaflet + OpenStreetMap tiles).
// - Colored numbered circles: the plan's stops (one color per day, the number is the order within the day).
// - Colored lines: walking route through each day's stops, along real streets and footpaths
//   (from the free OpenStreetMap walking router at routing.openstreetmap.de, nothing is stored).
// - Orange dots (owner/admin only): attractions found by GET /api/attractions?city=...
// - Clicking an orange dot or any spot on the map fills the "Add a place" form.
// Day colors come from css/plan.css, so the map and the plan list always match.
(function () {
    const mapEl = document.getElementById('map');
    if (!mapEl || !window.L) {
        return;
    }
    const city = mapEl.dataset.city;
    const cityLat = mapEl.dataset.lat ? Number(mapEl.dataset.lat) : null;
    const cityLon = mapEl.dataset.lon ? Number(mapEl.dataset.lon) : null;
    const canModify = mapEl.dataset.canModify === 'true';
    const status = document.getElementById('map-status');

    const rootStyle = getComputedStyle(document.documentElement);
    const colorFor = day => rootStyle.getPropertyValue('--tp-day-' + ((day - 1) % 7)).trim();

    const map = L.map(mapEl).setView([45, 15], 4);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
    }).addTo(map);

    // 1. The plan's own stops, read from the plan list.
    const stops = [...document.querySelectorAll('.plan-item')]
        .filter(row => row.dataset.lat && row.dataset.lon)
        .map(row => ({
            name: row.dataset.name,
            lat: Number(row.dataset.lat),
            lon: Number(row.dataset.lon),
            day: Number(row.dataset.day),
            order: Number(row.dataset.order)
        }))
        .sort((a, b) => a.day - b.day || a.order - b.order);

    stops.forEach(stop => {
        const icon = L.divIcon({
            className: '',
            html: `<div class="tp-stop" style="background:${colorFor(stop.day)}">${stop.order}</div>`,
            iconSize: [26, 26],
            iconAnchor: [13, 13]
        });
        L.marker([stop.lat, stop.lon], {icon, zIndexOffset: 1000})
            .addTo(map)
            .bindTooltip(`Day ${stop.day} · ${stop.order}. ${escapeHtml(stop.name)}`);
    });

    // Where to look: the stops if there are any, otherwise the city chosen for the plan.
    // Done again once the page has fully loaded, in case the map's size changed while styles were loading.
    function frameMap() {
        map.invalidateSize();
        if (stops.length) {
            map.fitBounds(L.latLngBounds(stops.map(s => [s.lat, s.lon])), {padding: [40, 40], maxZoom: 16});
        } else if (cityLat !== null && cityLon !== null) {
            map.setView([cityLat, cityLon], 14);
        }
    }
    frameMap();
    window.addEventListener('load', frameMap, {once: true});
    drawWalkingRoutes();

    // 2. Attractions in the city. Plans made before the city picker existed have no coordinates:
    //    then this request also tells us where the city is.
    const needsCityFromApi = !stops.length && cityLat === null;
    if (canModify || needsCityFromApi) {
        setStatus(canModify ? `Loading attractions in ${city}… (the first time can take a few seconds)` : '');
        fetch('/api/attractions?city=' + encodeURIComponent(city), {headers: {Accept: 'application/json'}})
            .then(response => {
                if (!response.ok) {
                    throw new Error('HTTP ' + response.status);
                }
                return response.json();
            })
            .then(data => {
                if (needsCityFromApi) {
                    map.setView([data.latitude, data.longitude], 14);
                }
                if (!canModify) {
                    return;
                }
                data.attractions.forEach(a => {
                    L.circleMarker([a.latitude, a.longitude], {
                        radius: a.famous ? 7 : 5, color: '#c2410c', weight: 1, fillColor: '#f97316', fillOpacity: 0.85
                    }).addTo(map).bindPopup(popup(a.name, a.type, () => pick(a.name, a.latitude, a.longitude, a.osmId)));
                });
                setStatus(`${data.attractions.length} attractions found in ${data.city}. Click one to add it, or click anywhere on the map to mark your own spot.`);
            })
            .catch(() => setStatus(canModify
                ? 'Could not load attractions right now. You can still click anywhere on the map to add your own spot.'
                : ''));
    }

    // 3. Owners/admins can click anywhere to mark their own spot.
    let pickedMarker = null;
    if (canModify) {
        map.on('click', e => {
            L.popup()
                .setLatLng(e.latlng)
                .setContent(popup('Your own spot', e.latlng.lat.toFixed(5) + ', ' + e.latlng.lng.toFixed(5),
                    () => pick('', e.latlng.lat, e.latlng.lng, '')))
                .openOn(map);
        });
        // After a form error the page reloads with the picked coordinates still filled in: show them again.
        const lat = document.getElementById('latitude').value;
        const lon = document.getElementById('longitude').value;
        if (lat && lon) {
            showPicked(Number(lat), Number(lon));
        }
    }

    // 4. Live location tracking (~7s interval) + nearest stop distance.
    const UPDATE_INTERVAL_MS = 7000;
    let watchId = null;
    let lastLocationUpdate = 0;
    let userMarker = null;
    let accuracyCircle = null;
    let trackingBtn = null;

    if (navigator.geolocation) {
        const TrackingControl = L.Control.extend({
            options: { position: 'topright' },
            onAdd() {
                const btn = L.DomUtil.create('button', 'btn btn-sm btn-light border shadow-sm');
                btn.type = 'button';
                btn.textContent = '📍 My location';
                btn.title = 'Track current location (~7s)';
                trackingBtn = btn;

                L.DomEvent.disableClickPropagation(btn);
                btn.addEventListener('click', () => {
                    if (watchId !== null) {
                        stopTracking();
                    } else {
                        startTracking();
                    }
                });
                return btn;
            }
        });
        map.addControl(new TrackingControl());
    }

    function startTracking() {
        if (trackingBtn) {
            trackingBtn.classList.remove('btn-light');
            trackingBtn.classList.add('btn-primary');
            trackingBtn.textContent = '📍 Tracking…';
        }
        lastLocationUpdate = 0;
        setStatus('Requesting your location…');

        watchId = navigator.geolocation.watchPosition(
            pos => {
                const now = Date.now();
                if (now - lastLocationUpdate < UPDATE_INTERVAL_MS) {
                    return;
                }
                const isFirstFix = lastLocationUpdate === 0;
                lastLocationUpdate = now;

                const lat = pos.coords.latitude;
                const lon = pos.coords.longitude;
                const accuracy = pos.coords.accuracy || 20;

                if (!userMarker) {
                    userMarker = L.circleMarker([lat, lon], {
                        radius: 8,
                        color: '#ffffff',
                        weight: 2,
                        fillColor: '#0d6efd',
                        fillOpacity: 1,
                        zIndexOffset: 1100
                    }).addTo(map);

                    accuracyCircle = L.circle([lat, lon], {
                        radius: accuracy,
                        color: '#0d6efd',
                        weight: 1,
                        fillColor: '#0d6efd',
                        fillOpacity: 0.12
                    }).addTo(map);
                } else {
                    userMarker.setLatLng([lat, lon]);
                    accuracyCircle.setLatLng([lat, lon]).setRadius(accuracy);
                }

                if (isFirstFix) {
                    map.setView([lat, lon], Math.max(map.getZoom(), 15));
                }

                updateNearestStopDistance(lat, lon);
            },
            err => {
                setStatus('Location unavailable (' + err.message + ').');
                stopTracking();
            },
            {
                enableHighAccuracy: true,
                maximumAge: 5000,
                timeout: 10000
            }
        );
    }

    function stopTracking() {
        if (watchId !== null) {
            navigator.geolocation.clearWatch(watchId);
            watchId = null;
        }
        clearNearestStopHighlight();
        if (trackingBtn) {
            trackingBtn.classList.remove('btn-primary');
            trackingBtn.classList.add('btn-light');
            trackingBtn.textContent = '📍 My location';
        }
    }

    function updateNearestStopDistance(userLat, userLon) {
        if (!stops.length) {
            if (userMarker) {
                userMarker.bindTooltip('You are here');
            }
            setStatus('Location updated. This plan has no stops yet.');
            return;
        }

        let nearest = null;
        let minMeters = Infinity;

        for (const stop of stops) {
            const dist = map.distance([userLat, userLon], [stop.lat, stop.lon]);
            if (dist < minMeters) {
                minMeters = dist;
                nearest = stop;
            }
        }

        highlightNearestStop(nearest);
        const formattedDist = formatDistance(minMeters);
        const nearestLabel = `Day ${nearest.day} · ${nearest.order}. ${nearest.name}`;

        if (userMarker) {
            userMarker.bindTooltip(`You are here · ${formattedDist} from ${escapeHtml(nearestLabel)}`);
        }
        setStatus(`Nearest stop: ${nearestLabel} (${formattedDist} away).`);
    }

    function highlightNearestStop(targetStop) {
        clearNearestStopHighlight();
        if (targetStop && targetStop.element) {
            targetStop.element.classList.add('bg-light', 'border-start', 'border-primary', 'border-3');
        }
    }

    function clearNearestStopHighlight() {
        document.querySelectorAll('.plan-item').forEach(row => {
            row.classList.remove('bg-light', 'border-start', 'border-primary', 'border-3');
        });
    }

    function formatDistance(meters) {
        if (meters < 1000) {
            return `${Math.round(meters)} m`;
        }
        return `${(meters / 1000).toFixed(2)} km`;
    }

    // Walking route for each day with 2+ stops, requested one day after another (the router asks for light use).
    // The distance and time go into that day's header in the plan list. A failed day is simply skipped.
    async function drawWalkingRoutes() {
        const days = [...new Set(stops.map(s => s.day))];
        for (const day of days) {
            const dayStops = stops.filter(s => s.day === day);
            if (dayStops.length < 2) {
                continue;
            }
            const label = document.getElementById('route-day-' + day);
            const points = dayStops.map(s => `${s.lon},${s.lat}`).join(';');   // the router wants lon,lat
            try {
                const response = await fetch('https://routing.openstreetmap.de/routed-foot/route/v1/foot/'
                    + points + '?overview=full&geometries=geojson');
                const data = await response.json();
                if (!response.ok || data.code !== 'Ok') {
                    throw new Error(data.code || response.status);
                }
                const route = data.routes[0];
                L.polyline(route.geometry.coordinates.map(([lon, lat]) => [lat, lon]),
                    {color: colorFor(day), weight: 5, opacity: 0.7}).addTo(map)
                    .bindTooltip(`Day ${day}: ${formatRoute(route)}`, {sticky: true});
                if (label) {
                    label.textContent = formatRoute(route);
                }
                document.getElementById('route-credit').hidden = false;
            } catch (e) {
                if (label) {
                    label.textContent = 'walking route not available right now';
                }
            }
        }
    }

    function formatRoute(route) {
        const km = (route.distance / 1000).toFixed(1);
        const minutes = Math.round(route.duration / 60);
        const time = minutes >= 60 ? `${Math.floor(minutes / 60)} h ${minutes % 60} min` : `${minutes} min`;
        return `${km} km · ${time} walk`;
    }

    function pick(name, lat, lon, osmId) {
        document.getElementById('name').value = name;
        document.getElementById('latitude').value = lat;
        document.getElementById('longitude').value = lon;
        document.getElementById('osmId').value = osmId || '';
        map.closePopup();
        showPicked(lat, lon);
        const nameInput = document.getElementById('name');
        nameInput.scrollIntoView({behavior: 'smooth', block: 'center'});
        nameInput.focus();
    }

    function showPicked(lat, lon) {
        if (pickedMarker) {
            pickedMarker.remove();
        }
        pickedMarker = L.marker([lat, lon]).addTo(map).bindTooltip('Selected place');
        document.getElementById('picked-coords').textContent = `📍 ${lat.toFixed(5)}, ${lon.toFixed(5)}`;
    }

    //Synchronizing event order with day changes
    const dayInput = document.getElementById('dayNumber');
    const orderInput = document.getElementById('orderIndex');

    function syncOrderForDay() {
        if (!dayInput || !orderInput) {
            return;
        }
        const day = Number(dayInput.value);
        const dayCard = document.querySelector(`.tp-day[data-day="${day}"]`);
        if (dayCard && dayCard.dataset.nextOrder) {
            orderInput.value = dayCard.dataset.nextOrder;
        } else {
            orderInput.value = 1;
        }
    }

    if (dayInput) {
        dayInput.addEventListener('change', syncOrderForDay);
        dayInput.addEventListener('input', syncOrderForDay);
    }

    if (canModify) {
        let draggedItem = null;
        let dropTargetRow = null;
        let insertAfter = false;

        const csrfToken = document.querySelector('meta[name="_csrf"]')?.content;
        const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';

        function clearDropIndicators() {
            document.querySelectorAll('.plan-item').forEach(el => {
                el.classList.remove('drop-above', 'drop-below');
            });
            document.querySelectorAll('.tp-day.drag-over').forEach(d => {
                d.classList.remove('drag-over');
            });
        }

        function bindDraggableRow(row) {
            row.addEventListener('dragstart', e => {
                draggedItem = row;
                e.dataTransfer.effectAllowed = 'move';
                e.dataTransfer.setData('text/plain', row.dataset.itemId || '');
                requestAnimationFrame(() => row.classList.add('dragging'));
            });

            row.addEventListener('dragend', () => {
                row.classList.remove('dragging');
                clearDropIndicators();
                draggedItem = null;
                dropTargetRow = null;
                insertAfter = false;
            });

            row.addEventListener('dragover', e => {
                if (!draggedItem || draggedItem === row) {
                    return;
                }
                e.preventDefault();
                e.stopPropagation();

                const dayCard = row.closest('.tp-day');
                if (dayCard) {
                    dayCard.classList.add('drag-over');
                }

                const rect = row.getBoundingClientRect();
                const midpoint = rect.top + rect.height / 2;
                insertAfter = e.clientY > midpoint;
                dropTargetRow = row;

                document.querySelectorAll('.plan-item').forEach(el => {
                    el.classList.remove('drop-above', 'drop-below');
                });
                row.classList.toggle('drop-below', insertAfter);
                row.classList.toggle('drop-above', !insertAfter);
            });

            row.addEventListener('drop', async e => {
                e.preventDefault();
                e.stopPropagation();
                if (!draggedItem || draggedItem === row) {
                    return;
                }

                const targetContainer = row.closest('.tp-day-items');
                if (!targetContainer) {
                    return;
                }

                if (insertAfter) {
                    row.after(draggedItem);
                } else {
                    row.before(draggedItem);
                }

                clearDropIndicators();
                await persistOrderForPlan();
            });
        }

        document.querySelectorAll('.plan-item[draggable="true"]').forEach(bindDraggableRow);

        document.querySelectorAll('.tp-day').forEach(dayCard => {
            const itemsContainer = dayCard.querySelector('.tp-day-items');

            dayCard.addEventListener('dragover', e => {
                if (!draggedItem) {
                    return;
                }
                e.preventDefault();
                dayCard.classList.add('drag-over');

                // Ako smo iznad praznog prostora ili dropzone-a, brišemo linije s redova
                if (!e.target.closest('.plan-item')) {
                    document.querySelectorAll('.plan-item').forEach(el => {
                        el.classList.remove('drop-above', 'drop-below');
                    });
                    dropTargetRow = null;
                }
            });

            dayCard.addEventListener('dragleave', e => {
                if (!dayCard.contains(e.relatedTarget)) {
                    dayCard.classList.remove('drag-over');
                    dayCard.querySelectorAll('.plan-item').forEach(el => {
                        el.classList.remove('drop-above', 'drop-below');
                    });
                }
            });

            dayCard.addEventListener('drop', async e => {
                e.preventDefault();
                if (!draggedItem || !itemsContainer) {
                    return;
                }
                if (e.target.closest('.plan-item')) {
                    return;
                }

                itemsContainer.appendChild(draggedItem);
                clearDropIndicators();
                await persistOrderForPlan();
            });
        });

        async function persistOrderForPlan() {
            const updates = [];
            document.querySelectorAll('.tp-day').forEach(dayCard => {
                const dayNumber = Number(dayCard.dataset.day);
                const itemsContainer = dayCard.querySelector('.tp-day-items');
                const rows = itemsContainer ? [...itemsContainer.querySelectorAll('.plan-item')] : [];

                rows.forEach((row, index) => {
                    const newOrder = index + 1;
                    row.dataset.day = String(dayNumber);
                    row.dataset.order = String(newOrder);
                    const badge = row.querySelector('.tp-stop');
                    if (badge) {
                        badge.textContent = String(newOrder);
                    }
                    updates.push({
                        itemId: row.dataset.itemId,
                        dayNumber,
                        orderIndex: newOrder
                    });
                });

                if (itemsContainer) {
                    const existingEmpty = itemsContainer.querySelector('.tp-empty-day');
                    if (rows.length === 0 && !existingEmpty) {
                        const div = document.createElement('div');
                        div.className = 'tp-stop-row small text-muted tp-empty-day';
                        div.textContent = 'No places for this day yet.';
                        itemsContainer.appendChild(div);
                    } else if (rows.length > 0 && existingEmpty) {
                        existingEmpty.remove();
                    }
                }
            });

            const planId = window.location.pathname.split('/plans/')[1]?.split('/')[0];
            if (!planId) {
                return;
            }
            const headers = {'Content-Type': 'application/json'};
            if (csrfToken) {
                headers[csrfHeader] = csrfToken;
            }
            const response = await fetch(`/plans/${planId}/items/reorder`, {
                method: 'POST',
                headers,
                body: JSON.stringify(updates)
            });
            if (response.ok) {
                syncOrderForDay();
                window.location.reload();
            }
        }
    }

    // Popup with a title, a grey subtitle and an "Add to plan" button (built as DOM elements, so names can't inject HTML).
    function popup(title, subtitle, onAdd) {
        const box = document.createElement('div');
        const strong = document.createElement('strong');
        strong.textContent = title;
        box.append(strong);
        if (subtitle) {
            const small = document.createElement('div');
            small.className = 'small text-muted';
            small.textContent = subtitle;
            box.append(small);
        }
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-primary btn-sm mt-2';
        button.textContent = 'Add to plan';
        button.addEventListener('click', onAdd);
        box.append(button);
        return box;
    }

    function setStatus(text) {
        if (status) {
            status.textContent = text;
        }
    }

    function escapeHtml(text) {
        const div = document.createElement('div');
        div.textContent = text;
        return div.innerHTML;
    }
})();
