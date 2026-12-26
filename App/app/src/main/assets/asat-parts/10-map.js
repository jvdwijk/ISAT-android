// Ayn Stars And Time patches, part 10 of 18: Map with fog of war and markers.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3a. Map with fog of war (feature 4) ──────────────────────────────────────
// Walkability from the game's own $gameMap.isPassable (any direction). Seen tiles: a radius
// round the player, kept per map in the save ($gameSystem._asatSeen, hex bit strings; the PC
// game ignores the extra field). Only seen tiles are ever sent: '.' floor, '#' wall, ' '
// unseen. No map names (ISAT's are spoilers).
asat.SEEN_RADIUS = 5;
asat.mapCache = { id: 0, w: 0, h: 0, pass: null, seen: null, dirty: false };

asat.loadSeen = (id, n) => {
    const bits = new Uint8Array(n);
    const store = $gameSystem._asatSeen || {};
    const hex = store[id];
    if (hex) {
        for (let i = 0; i < n; i++) {
            const c = parseInt(hex[i >> 2], 16) || 0;
            bits[i] = (c >> (i & 3)) & 1;
        }
    }
    return bits;
};

asat.storeSeen = () => {
    const c = asat.mapCache;
    if (!c.seen) return;
    let hex = "";
    for (let i = 0; i < c.seen.length; i += 4) {
        hex += ((c.seen[i] | (c.seen[i + 1] << 1) | (c.seen[i + 2] << 2) | (c.seen[i + 3] << 3)) & 15).toString(16);
    }
    if (!$gameSystem._asatSeen) $gameSystem._asatSeen = {};
    $gameSystem._asatSeen[c.id] = hex;
};

/** Brings the cache up to the current map, marks the player's surroundings as seen. True when something changed. */
asat.updateMap = () => {
    const id = $gameMap.mapId();
    const c = asat.mapCache;
    if (!$dataMap || $gameMap.width() <= 1 || $gameMap.height() <= 1) return false;
    if (c.id !== id || c.w !== $gameMap.width() || c.h !== $gameMap.height()) {
        const w = $gameMap.width(), h = $gameMap.height();
        const pass = new Uint8Array(w * h);
        for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
            pass[y * w + x] = [2, 4, 6, 8].some((d) => $gameMap.isPassable(x, y, d)) ? 1 : 0;
        }
        Object.assign(c, { id: id, w: w, h: h, pass: pass, seen: asat.loadSeen(id, w * h), dirty: true, revealed: false });
    }
    const r = asat.SEEN_RADIUS, px = $gamePlayer.x, py = $gamePlayer.y;
    let changed = false;
    for (let y = Math.max(0, py - r); y <= Math.min(c.h - 1, py + r); y++) {
        for (let x = Math.max(0, px - r); x <= Math.min(c.w - 1, px + r); x++) {
            const i = y * c.w + x;
            if (!c.seen[i]) { c.seen[i] = 1; changed = true; }
        }
    }
    // Auto-reveal: once 95 % of the walkable tiles are seen, the rest of the map is shown too
    // (the last corners rarely matter, and a nearly-complete map looks broken).
    if (changed && !c.revealed) {
        let walk = 0, seenWalk = 0;
        for (let i = 0; i < c.pass.length; i++) if (c.pass[i]) { walk++; if (c.seen[i]) seenWalk++; }
        if (walk > 0 && seenWalk / walk >= asat.REVEAL_AT) { c.seen.fill(1); c.revealed = true; }
    }
    if (changed) { asat.storeSeen(); c.dirty = true; }
    return c.dirty;
};
asat.REVEAL_AT = 0.95;

// Map markers (option Map Markers): save points (the event's page calls a common event that
// opens the save screen, command 352; ISAT has one shared save common event) and people to
// talk to (action-button page with a sprite that shows a message). Kind only, never the event's
// name (editor names can spoil). Only on tiles already seen; follows the event's current page.
asat.markerKind = new WeakMap();
asat.ceOpensSave = (id, depth) => {
    const ce = $dataCommonEvents[id];
    if (!ce || depth > 4) return false;
    return ce.list.some((c) => c.code === 352 || (c.code === 117 && asat.ceOpensSave(c.parameters[0], depth + 1)));
};
asat.pageKind = (page) => {
    if (!page) return null;
    if (asat.markerKind.has(page)) return asat.markerKind.get(page);
    let kind = null;
    if (page.list.some((c) => c.code === 352 || (c.code === 117 && asat.ceOpensSave(c.parameters[0], 0)))) kind = "save";
    else if (page.trigger === 0 && page.image && page.image.characterName && page.list.some((c) => c.code === 101)) kind = "talk";
    asat.markerKind.set(page, kind);
    return kind;
};
asat.markers = () => {
    const c = asat.mapCache;
    if (!asat.option("asatMarkers") || !c.seen || c.id !== $gameMap.mapId()) return [];
    const out = [];
    for (const ev of $gameMap.events()) {
        if (!ev || ev._erased || ev.isTransparent()) continue;
        const kind = asat.pageKind(ev.page());
        if (!kind) continue;
        const x = ev.x, y = ev.y;
        if (x < 0 || y < 0 || x >= c.w || y >= c.h || !c.seen[y * c.w + x]) continue;
        out.push([x, y, kind]);
    }
    return out;
};

asat.pushMapIfChanged = () => {
    if (!asat.updateMap()) return;
    const c = asat.mapCache;
    const rows = [];
    for (let y = 0; y < c.h; y++) {
        let row = "";
        for (let x = 0; x < c.w; x++) {
            const i = y * c.w + x;
            row += !c.seen[i] ? " " : c.pass[i] ? "." : "#";
        }
        rows.push(row);
    }
    asatNative.pushMap(JSON.stringify({ id: c.id, w: c.w, h: c.h, rows: rows }));
    c.dirty = false;
};
