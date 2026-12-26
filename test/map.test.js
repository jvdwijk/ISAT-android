// The map with fog of war (asat-parts 3a): seen tiles kept in the save, the auto-reveal, what goes
// to the app, and the save / talk markers.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, gameMap, openRows, plain } = require("./harness");

/** Runs pushMapIfChanged and returns what went to the app (null when nothing was sent). */
function pushed(ctx) {
    let sent = null;
    set(ctx, { asatNative: { pushMap: (json) => { sent = JSON.parse(json); } } });
    ctx.asat.pushMapIfChanged();
    return sent;
}

test("only tiles within the radius round the player are sent; walls as #, unseen as spaces", () => {
    const ctx = load();
    const rows = openRows(20, 3).map((r, y) => (y === 1 ? r.slice(0, 2) + "#" + r.slice(3) : r));
    gameMap(ctx, { rows, player: [0, 1] });
    const map = pushed(ctx);
    assert.equal(map.w, 20);
    assert.equal(map.h, 3);
    // Radius 5: columns 0–5 seen.
    assert.equal(map.rows[1], "..#..." + " ".repeat(14));
    assert.equal(map.rows[0], "......" + " ".repeat(14));
});

test("nothing is sent again until the player sees something new", () => {
    const ctx = load();
    gameMap(ctx, { rows: openRows(30, 2), player: [0, 0] });
    assert.ok(pushed(ctx));
    assert.equal(pushed(ctx), null);
    ctx.$gamePlayer.x = 1;
    assert.equal(pushed(ctx).rows[0].trimEnd().length, 7);
});

test("seen tiles survive in the save as hex and come back on the next visit", () => {
    const ctx = load();
    const id = gameMap(ctx, { rows: openRows(30, 2), player: [0, 0] });
    ctx.asat.updateMap();
    const store = plain(ctx.$gameSystem._asatSeen);
    assert.match(store[id], /^[0-9a-f]+$/);
    assert.equal(store[id].length, Math.ceil(60 / 4));
    const bits = ctx.asat.loadSeen(id, 60);
    for (let i = 0; i < 60; i++) assert.equal(bits[i], i % 30 <= 5 ? 1 : 0, "tile " + i);
    // A fresh page (the game reloaded) reads them back from $gameSystem.
    const again = load();
    set(again, { $gameSystem: { _asatSeen: store } });
    assert.deepEqual([...again.asat.loadSeen(id, 60)], [...bits]);
});

test("at 95 % of the walkable tiles seen, the whole map is shown", () => {
    const ctx = load();
    // 40 × 2 walkable tiles and a wall column; walking right, the player has seen columns 0..x+5.
    gameMap(ctx, { rows: openRows(40, 2).map((r) => r + "#"), player: [0, 0] });
    for (let x = 0; x <= 31; x++) { ctx.$gamePlayer.x = x; ctx.asat.updateMap(); }
    // 37 columns = 74 of 80 walkable = 92.5 %: still fogged.
    assert.equal(ctx.asat.mapCache.revealed, false);
    assert.equal(pushed(ctx).rows[0], ".".repeat(37) + "    ");
    ctx.$gamePlayer.x = 32; // 38 columns = 95 %
    assert.equal(pushed(ctx).rows[0], ".".repeat(40) + "#");
    assert.equal(ctx.asat.mapCache.revealed, true);
});

test("a map of one row (title, splash) is never sent", () => {
    const ctx = load();
    gameMap(ctx, { rows: ["....."] });
    assert.equal(pushed(ctx), null);
});

test("markers: save points and people to talk to, only on seen tiles, never erased or invisible ones", () => {
    const ctx = load();
    const savePage = { list: [{ code: 117, parameters: [7] }] }; // calls a common event that opens the save menu
    const talkPage = { trigger: 0, image: { characterName: "Someone" }, list: [{ code: 101 }] };
    const doorPage = { trigger: 1, image: { characterName: "" }, list: [{ code: 201 }] };
    const silentPage = { trigger: 0, image: { characterName: "Someone" }, list: [{ code: 230 }] };
    set(ctx, { $dataCommonEvents: { 7: { list: [{ code: 117, parameters: [8] }] }, 8: { list: [{ code: 352 }] } } });
    gameMap(ctx, {
        rows: openRows(30, 2),
        player: [0, 0],
        events: [
            { x: 1, y: 0, page: savePage },
            { x: 2, y: 0, page: talkPage },
            { x: 3, y: 0, page: doorPage },
            { x: 4, y: 0, page: silentPage },
            { x: 5, y: 0, page: talkPage, erased: true },
            { x: 5, y: 0, page: talkPage, transparent: true },
            { x: 20, y: 0, page: talkPage }, // not seen yet
            { x: 2, y: 0, page: null },
        ],
    });
    ctx.asat.updateMap();
    assert.deepEqual(plain(ctx.asat.markers()), [[1, 0, "save"], [2, 0, "talk"]]);
    set(ctx, { ConfigManager: { asatMarkers: 0 } });
    assert.deepEqual(plain(ctx.asat.markers()), []);
});

test("a save common event chain deeper than the limit is not followed", () => {
    const ctx = load();
    const ce = {};
    for (let i = 1; i <= 10; i++) ce[i] = { list: [{ code: 117, parameters: [i + 1] }] };
    ce[11] = { list: [{ code: 352 }] };
    set(ctx, { $dataCommonEvents: ce });
    assert.equal(ctx.asat.ceOpensSave(8, 0), true);
    assert.equal(ctx.asat.ceOpensSave(1, 0), false);
});
