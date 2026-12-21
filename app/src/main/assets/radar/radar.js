/* Leaflet map with OpenStreetMap tiles and KNMI radar nowcast frames (CC BY 4.0). */
(function () {
    'use strict';

    var NL_CENTER = [52.1326, 5.2913];
    var map = L.map('map', {
        zoomControl: true,
        attributionControl: false,
        minZoom: 5,
        maxZoom: 11
    }).setView(NL_CENTER, 7);
    L.control.attribution({ prefix: false }).addTo(map);

    var osmAttribution = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors';

    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution: osmAttribution
    }).addTo(map);

    map.attributionControl.addAttribution('Radar: KNMI (CC BY 4.0)');

    var controls = document.getElementById('controls');
    var playBtn = document.getElementById('playBtn');
    var slider = document.getElementById('slider');
    var frameLabel = document.getElementById('frameLabel');
    var messageBox = document.getElementById('message');

    var frames = [];
    var overlay = null;
    var marker = null;
    var current = 0;
    var playing = true;
    var preloaded = {};

    function preloadFrom(start, count) {
        if (frames.length < 2) return;
        for (var k = 0; k < count; k++) {
            var i = ((start + k) % frames.length + frames.length) % frames.length;
            var url = frames[i].url;
            if (!preloaded[url]) {
                preloaded[url] = true;
                var img = new Image();
                img.src = url;
            }
        }
    }

    function showMessage(text) {
        if (text) {
            messageBox.textContent = text;
            messageBox.classList.remove('hidden');
        } else {
            messageBox.classList.add('hidden');
        }
    }

    function updatePlayButton() {
        playBtn.innerHTML = playing ? '<span class="pauseIcon"></span>' : '<span class="playIcon"></span>';
    }

    function showFrame(index) {
        if (!frames.length || !overlay) return;
        current = ((index % frames.length) + frames.length) % frames.length;
        overlay.setUrl(frames[current].url);
        slider.value = String(current);
        frameLabel.textContent = frames[current].label;
        // Warm the next few frames only, so we do not fire 25 requests at once.
        if (playing) preloadFrom(current + 1, 2);
    }

    // One global animation timer; it simply does nothing while there are no frames.
    window.setInterval(function () {
        if (playing && frames.length > 1) {
            showFrame(current + 1);
        }
    }, 650);

    playBtn.addEventListener('click', function () {
        playing = !playing;
        updatePlayButton();
    });

    slider.addEventListener('input', function () {
        playing = false;
        updatePlayButton();
        showFrame(parseInt(slider.value, 10) || 0);
    });

    /**
     * Called from Kotlin:
     * payload = { frames: [{label, url}], bounds: [[south, west], [north, east]],
     *             marker: {lat, lon, label} | undefined, message: string }
     */
    window.renderRadar = function (payload) {
        if (!payload) return;

        if (payload.labels) {
            if (payload.labels.play) playBtn.setAttribute('aria-label', payload.labels.play);
            if (payload.labels.time) slider.setAttribute('aria-label', payload.labels.time);
            if (payload.labels.osm && payload.labels.osm !== osmAttribution) {
                map.attributionControl.removeAttribution(osmAttribution);
                osmAttribution = payload.labels.osm;
                map.attributionControl.addAttribution(osmAttribution);
            }
        }

        // Location marker (only when the selected place is inside the radar domain).
        if (marker) {
            map.removeLayer(marker);
            marker = null;
        }
        if (payload.marker) {
            marker = L.circleMarker([payload.marker.lat, payload.marker.lon], {
                radius: 7, color: '#ffffff', weight: 3, fillColor: '#0B4DA2', fillOpacity: 1
            }).addTo(map);
            marker.bindTooltip(payload.marker.label, {
                permanent: true, direction: 'top', offset: [0, -6], className: 'place-tip'
            });
        }

        frames = Array.isArray(payload.frames) ? payload.frames : [];
        if (overlay) {
            map.removeLayer(overlay);
            overlay = null;
        }
        preloaded = {};

        if (!frames.length) {
            controls.classList.add('hidden');
            showMessage(payload.message || 'Radar temporarily unavailable.');
            return;
        }

        // Center on the selected place when it lies inside the radar bounds, otherwise show NL.
        if (payload.marker) {
            map.setView([payload.marker.lat, payload.marker.lon], 8, { animate: false });
        } else {
            map.setView(NL_CENTER, 7, { animate: false });
        }

        showMessage('');
        controls.classList.remove('hidden');
        slider.max = String(frames.length - 1);
        current = 0;
        playing = true;
        updatePlayButton();

        var bounds = payload.bounds; // [[south, west], [north, east]]
        overlay = L.imageOverlay(frames[0].url, bounds, {
            opacity: 0.9,
            interactive: false,
            zIndex: 5
        }).addTo(map);
        showFrame(0);
    };
})();
