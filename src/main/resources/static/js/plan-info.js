// "About this place" on the plan page (loaded after plan-map.js, uses window.TravelPalMap).
// Clicking a stop's ⓘ button in the plan list, its numbered dot in the list, or its dot on the map opens a panel
// that covers the map (tapping the rest of the row shows the stop on the map instead, see plan-map.js), with:
// - a short AI-written description (GET /api/plans/{id}/items/{itemId}/description, Gemini; demo text without a key)
// - a few photos from Wikimedia Commons (GET /api/plans/{id}/items/{itemId}/photos), each linking to its Commons page
// Nothing opens by itself: the traveller decides when to read it. ✕ or Esc closes the panel.
(function () {
    const ctx = window.TravelPalMap;
    const panel = document.getElementById('place-info');
    if (!ctx || !panel) {
        return;
    }
    const planId = panel.dataset.planId;
    const title = document.getElementById('place-info-title');
    const subtitle = document.getElementById('place-info-sub');
    const text = document.getElementById('place-info-text');
    const note = document.getElementById('place-info-note');
    const photos = document.getElementById('place-info-photos');
    const photosNote = document.getElementById('place-info-photos-note');

    const descriptions = new Map();   // itemId -> description JSON, so each one is loaded once per page
    const photoLists = new Map();     // itemId -> photo list
    let openStop = null;              // the stop shown in the panel (answers for another stop are ignored)

    // ---- Opening and closing ----

    // The rest of a stop's row shows the stop on the map (plan-map.js), so that closes the panel; the ⓘ button and
    // the dot don't pass their click on to the row (otherwise the panel would close again right away).
    ctx.stops.forEach(stop => {
        [stop.element.querySelector('.tp-info-btn'), stop.element.querySelector('.tp-stop')].forEach(el =>
            el?.addEventListener('click', e => {
                e.stopPropagation();
                open(stop);
            }));
        stop.element.addEventListener('click', close);
        stop.marker.on('click', () => open(stop));
    });
    document.getElementById('place-info-close').addEventListener('click', close);
    document.addEventListener('keydown', e => {
        if (e.key === 'Escape' && !panel.hidden) {
            close();
        }
    });

    function open(stop) {
        openStop = stop;
        title.textContent = stop.name;
        subtitle.textContent = `Day ${stop.day} · stop ${stop.order}` + (stop.visited ? ' · visited ✓' : '');
        panel.hidden = false;
        panel.querySelector('.tp-info-body').scrollTop = 0;
        // Behind the panel, show the stop on the map: closing the panel then shows where it is.
        // (On phones the map stays at the top of the screen, so the panel is always in view.)
        ctx.map.setView([stop.lat, stop.lon], Math.max(ctx.map.getZoom(), 17));
        loadDescription(stop);
        loadPhotos(stop);
    }

    function close() {
        panel.hidden = true;
        openStop = null;
    }

    // ---- Description ----

    async function loadDescription(stop) {
        const cached = descriptions.get(stop.itemId);
        if (cached) {
            showDescription(cached);
            return;
        }
        text.textContent = 'Loading a short description…';
        text.classList.add('text-muted');
        note.replaceChildren();
        try {
            const description = await getJson(`/api/plans/${planId}/items/${stop.itemId}/description`);
            descriptions.set(stop.itemId, description);
            if (openStop === stop) {
                showDescription(description);
            }
        } catch (e) {
            if (openStop !== stop) {
                return;
            }
            text.textContent = 'The description is not available right now.';
            const retry = document.createElement('button');
            retry.type = 'button';
            retry.className = 'btn btn-link btn-sm p-0';
            retry.textContent = 'Try again';
            retry.addEventListener('click', () => loadDescription(stop));
            note.replaceChildren(retry);
        }
    }

    function showDescription(description) {
        text.classList.remove('text-muted');
        text.textContent = description.description;
        note.textContent = description.demo
            ? 'Demo text (Gemini is not set up)'
            : `Written by AI (${description.model}), may contain mistakes.`;
    }

    // ---- Photos ----

    async function loadPhotos(stop) {
        const cached = photoLists.get(stop.itemId);
        if (cached) {
            showPhotos(cached);
            return;
        }
        photos.replaceChildren();
        photosNote.textContent = 'Looking for photos…';
        try {
            const list = await getJson(`/api/plans/${planId}/items/${stop.itemId}/photos`);
            photoLists.set(stop.itemId, list);
            if (openStop === stop) {
                showPhotos(list);
            }
        } catch (e) {
            if (openStop !== stop) {
                return;
            }
            photosNote.textContent = 'Photos are not available right now (Wikimedia Commons is busy). ';
            const retry = document.createElement('button');
            retry.type = 'button';
            retry.className = 'btn btn-link btn-sm p-0 align-baseline';
            retry.textContent = 'Try again';
            retry.addEventListener('click', () => loadPhotos(stop));
            photosNote.append(retry);
        }
    }

    // Built as page elements (not HTML text), so names and captions from Commons can't break the page.
    function showPhotos(list) {
        photos.replaceChildren(...list.map(photo => {
            const figure = document.createElement('figure');
            figure.className = 'tp-info-photo';
            const link = document.createElement('a');
            link.href = photo.pageUrl;
            link.target = '_blank';
            link.rel = 'noopener';
            link.title = 'Open on Wikimedia Commons (full size, author and license)';
            const img = document.createElement('img');
            img.src = photo.imageUrl;
            img.alt = `Photo of ${openStop.name}`;
            img.loading = 'lazy';
            img.addEventListener('error', () => figure.remove());   // a broken image is simply left out
            link.append(img);
            const caption = document.createElement('figcaption');
            caption.textContent = [photo.author, photo.license].filter(Boolean).join(' · ');
            figure.append(link, caption);
            return figure;
        }));
        photosNote.textContent = list.length
            ? 'Photos: Wikimedia Commons. Click a photo for its author and license.'
            : 'No photos found for this place.';
    }

    async function getJson(url) {
        const response = await fetch(url, {headers: {Accept: 'application/json'}});
        if (!response.ok) {
            throw new Error('HTTP ' + response.status);
        }
        return response.json();
    }
})();
