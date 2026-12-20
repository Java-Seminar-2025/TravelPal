// Map on the plan detail page (Leaflet + OpenStreetMap tiles).
// - Colored numbered circles: the plan's stops (one color per day, the number is the order within the day).
// - Colored lines: walking route through each day's stops, along real streets and footpaths
//   (from the free OpenStreetMap walking router at routing.openstreetmap.de, nothing is stored).
// - Orange dots (only on the "edit places" page, data-editing="true"): attractions from GET /api/attractions?city=...
// - Clicking an orange dot or any spot on the map fills the "Add a place" form.
// Day colors come from css/plan.css, so the map and the plan list always match.
// Your live location, demo mode and check-ins are in plan-location.js (loaded after this file).
(function () {
    const mapEl = document.getElementById('map');
    if (!mapEl || !window.L) {
        return;
    }
    const city = mapEl.dataset.city;
    const cityLat = mapEl.dataset.lat ? Number(mapEl.dataset.lat) : null;
    const cityLon = mapEl.dataset.lon ? Number(mapEl.dataset.lon) : null;
    const editing = mapEl.dataset.editing === 'true';   // true on the "edit places" page: attractions, add, drag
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
            itemId: row.dataset.itemId,
            name: row.dataset.name,
            lat: Number(row.dataset.lat),
            lon: Number(row.dataset.lon),
            day: Number(row.dataset.day),
            order: Number(row.dataset.order),
            visited: row.dataset.visited === 'true',   // I have checked in here (plan-location.js)
            locked: Boolean(row.closest('.tp-day-locked')),   // a later day than the one I'm on
            element: row            // the stop's row in the plan list (used to highlight it)
        }))
        .sort((a, b) => a.day - b.day || a.order - b.order);

    // Numbered circle in the day's color; a visited stop shows a check mark instead (css/plan.css).
    function stopIcon(stop) {
        return L.divIcon({
            className: '',
            html: `<div class="tp-stop${stop.visited ? ' tp-stop-visited' : ''}${stop.locked ? ' tp-stop-locked' : ''}" style="background:${colorFor(stop.day)}">${stop.order}</div>`,
            iconSize: [26, 26],
            iconAnchor: [13, 13]
        });
    }

    // Shows a stop's current state (stop.visited, stop.locked) on the map and in the plan list.
    function refreshStop(stop) {
        stop.marker.setIcon(stopIcon(stop));
        stop.element.classList.toggle('tp-visited', stop.visited);
        stop.element.dataset.visited = String(stop.visited);
    }

    stops.forEach(stop => {
        stop.marker = L.marker([stop.lat, stop.lon], {icon: stopIcon(stop), zIndexOffset: 1000})
            .addTo(map)
            .bindTooltip(`Day ${stop.day} · ${stop.order}. ${escapeHtml(stop.name)}`);
    });

    // Viewing a plan: tap a stop in the list to see it on the map. On phones the map stays at the top of the
    // screen while you scroll the list (css/plan.css), so the stop shows up right away.
    if (!editing) {
        stops.forEach(stop => {
            stop.element.classList.add('tp-stop-focusable');
            stop.element.addEventListener('click', () => {
                map.setView([stop.lat, stop.lon], Math.max(map.getZoom(), 17));
                stop.marker.openTooltip();
            });
        });
    }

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
    if (editing || needsCityFromApi) {
        setStatus(editing ? `Loading attractions in ${city}… (the first time can take a few seconds)` : '');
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
                if (!editing) {
                    return;
                }
                data.attractions.forEach(a => {
                    L.circleMarker([a.latitude, a.longitude], {
                        radius: a.famous ? 7 : 5, color: '#c2410c', weight: 1, fillColor: '#f97316', fillOpacity: 0.85
                    }).addTo(map).bindPopup(popup(a.name, a.type, () => pick(a.name, a.latitude, a.longitude, a.osmId)));
                });
                setStatus(`${data.attractions.length} attractions found in ${data.city}. Click one to add it, or click anywhere on the map to mark your own spot.`);
            })
            .catch(() => setStatus(editing
                ? 'Could not load attractions right now. You can still click anywhere on the map to add your own spot.'
                : ''));
    }

    // 3. While editing places, a click anywhere marks your own spot.
    let pickedMarker = null;
    if (editing) {
        map.on('click', e => {
            if (window.TravelPalMap.demoActive) {
                return;   // in demo mode a click moves "you" instead (plan-location.js)
            }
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

    if (editing) {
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

        // ▲ ▼ buttons: the same reordering without dragging, for phones and tablets (touch screens can't drag).
        // Moving past the start or end of a day moves the place into the day before or after.
        const dayContainers = [...document.querySelectorAll('.tp-day .tp-day-items')];

        function moveRow(row, direction) {
            const container = row.closest('.tp-day-items');
            const dayIndex = dayContainers.indexOf(container);
            const sibling = direction < 0 ? row.previousElementSibling : row.nextElementSibling;
            if (sibling && sibling.classList.contains('plan-item')) {
                direction < 0 ? sibling.before(row) : sibling.after(row);
            } else if (direction < 0 && dayIndex > 0) {
                const previousDay = dayContainers[dayIndex - 1];
                const emptyNote = previousDay.querySelector('.tp-empty-day');
                emptyNote ? emptyNote.before(row) : previousDay.append(row);   // end of the day before
            } else if (direction > 0 && dayIndex < dayContainers.length - 1) {
                dayContainers[dayIndex + 1].prepend(row);                       // start of the next day
            } else {
                return;   // already the very first / very last place of the plan
            }
            document.querySelectorAll('.tp-move button').forEach(b => { b.disabled = true; });   // until the page reloads
            persistOrderForPlan();
        }

        document.querySelectorAll('.plan-item').forEach(row => {
            row.querySelector('.tp-move-up')?.addEventListener('click', () => moveRow(row, -1));
            row.querySelector('.tp-move-down')?.addEventListener('click', () => moveRow(row, 1));
        });

        // Nothing to move to before the plan's first place or after its last one.
        const allRows = [...document.querySelectorAll('.tp-day-items .plan-item')];
        if (allRows.length) {
            allRows[0].querySelector('.tp-move-up')?.setAttribute('disabled', '');
            allRows[allRows.length - 1].querySelector('.tp-move-down')?.setAttribute('disabled', '');
        }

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

    // Shared with plan-location.js (your live location and check-ins), which builds on this map.
    window.TravelPalMap = {map, stops, setStatus, escapeHtml, refreshStop, colorFor};
})();
