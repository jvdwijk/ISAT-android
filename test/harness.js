// Loads our page scripts (App/app/src/main/assets/asat-parts/, asat-mods.js) into a fresh Node vm
// context with just enough of a browser for the top level to run. The game itself (RPG Maker,
// ISAT's plugins) is not loaded: tests stub the few globals a helper reads.
// Same pattern as Omori Dual Space's test/harness.js.
// Spoiler rule: tests never use the game's own data (names, maps, events). Everything here is
// made up.
"use strict";
const fs = require("fs");
const path = require("path");
const vm = require("vm");

const ASSETS = path.join(__dirname, "..", "App", "app", "src", "main", "assets");

/** The script files index.html loads, in order (ours and the game's). */
function scriptOrder() {
    const html = fs.readFileSync(path.join(ASSETS, "index.html"), "utf8");
    return [...html.matchAll(/<script[^>]*src="([^"]+)"/g)].map((m) => m[1]);
}

/** Our patch files (asat-parts/NN-name.js), in the order index.html loads them. */
function partFiles() {
    return scriptOrder().filter((f) => f.startsWith("asat-parts/"));
}

/** A DOM element stand-in: accepts anything the top level does to one. */
function fakeElement() {
    return {
        style: {},
        dataset: {},
        children: [],
        classList: { add() {}, remove() {}, toggle() {}, contains: () => false },
        appendChild(c) { this.children.push(c); return c; },
        insertBefore(c) { this.children.push(c); return c; },
        removeChild(c) { return c; },
        remove() {},
        setAttribute() {},
        getAttribute: () => null,
        addEventListener() {},
        removeEventListener() {},
        getContext: () => null,
        getBoundingClientRect: () => ({ left: 0, top: 0, width: 0, height: 0 }),
        querySelector: () => null,
        querySelectorAll: () => [],
    };
}

/** A bare browser-ish context with `globals` set on it. */
function context(globals = {}) {
    const document = {
        createElement: () => fakeElement(),
        createElementNS: () => fakeElement(),
        getElementById: () => null,
        querySelector: () => null,
        querySelectorAll: () => [],
        addEventListener() {},
        removeEventListener() {},
        body: fakeElement(),
        head: fakeElement(),
        documentElement: fakeElement(),
    };
    const ctx = {
        console,
        document,
        navigator: { userAgent: "node", getGamepads: () => [] },
        location: { href: "http://game/index.html", search: "" },
        performance: { now: () => 0 },
        setTimeout: () => 0,
        clearTimeout() {},
        setInterval: () => 0,
        clearInterval() {},
        requestAnimationFrame: () => 0,
        addEventListener() {},
        removeEventListener() {},
        devicePixelRatio: 1,
        innerWidth: 1920,
        innerHeight: 1080,
        nwcompat: { patches: [] },
        // nwcompat's greenworks shim, reached through its require(); 03-steam-shim.js fills in the gaps.
        greenworks: { activateAchievement() {} },
        require: (name) => {
            if (name === "./greenworks") return ctx.greenworks;
            throw new Error("no module " + name);
        },
        ...globals,
    };
    ctx.window = ctx;
    ctx.globalThis = ctx;
    vm.createContext(ctx);
    return ctx;
}

function run(ctx, name) {
    const file = path.join(ASSETS, name);
    vm.runInContext(fs.readFileSync(file, "utf8"), ctx, { filename: file });
}

/**
 * Runs our patch parts (in index.html's order) in a fresh context and returns it. `globals` are set first (stubs for game
 * objects such as $gameMap); the page's `asat` object is `ctx.asat`.
 */
function load(globals = {}) {
    const ctx = context(globals);
    for (const f of partFiles()) run(ctx, f);
    return ctx;
}

/** Runs asat-mods.js in a fresh context with `globals` (its $plugins, asatMods). */
function loadMods(globals = {}) {
    const ctx = context(globals);
    run(ctx, "asat-mods.js");
    return ctx;
}

/** Sets or replaces globals in a loaded context (e.g. a new $gameMap for the next case). */
function set(ctx, globals) {
    Object.assign(ctx, globals);
}

let nextMapId = 1000;

/**
 * A loaded map, drawn as text: "." walkable, anything else not. Sets the game objects the map
 * helpers read. Every call is a new map id, so asat.updateMap() starts a fresh cache.
 *   rows    the map, one string per row (all the same length)
 *   player  [x, y], default the first walkable tile
 *   events  [{ x, y, page, erased, transparent }] for asat.markers()
 *   seen    an existing $gameSystem._asatSeen store
 *   config  ConfigManager values (our options)
 */
function gameMap(ctx, { rows, player, events = [], seen, config = {} }) {
    const id = nextMapId++;
    const h = rows.length, w = rows[0].length;
    if (!player) {
        const i = rows.join("").indexOf(".");
        player = [i % w, Math.floor(i / w)];
    }
    set(ctx, {
        $dataMap: {},
        $gameMap: {
            mapId: () => id,
            width: () => w,
            height: () => h,
            isPassable: (x, y) => rows[y][x] === ".",
            events: () => events.map((e) => ({
                x: e.x, y: e.y, _erased: !!e.erased,
                isTransparent: () => !!e.transparent,
                page: () => e.page,
            })),
        },
        $gamePlayer: { x: player[0], y: player[1] },
        $gameSystem: seen ? { _asatSeen: seen } : {},
        ConfigManager: { ...config },
    });
    return id;
}

/** `rows` of `w` × `h`, all walkable. */
function openRows(w, h) {
    return Array.from({ length: h }, () => ".".repeat(w));
}

/** Runs one registered patch by name, as nwcompat does once the game has loaded. */
function patch(ctx, name) {
    const p = ctx.nwcompat.patches.find((q) => q.name === name);
    if (!p) throw new Error("no patch " + name);
    p.patch();
}

/** A value from the vm context as plain Node data, so deepEqual doesn't trip over its prototypes. */
function plain(x) {
    return JSON.parse(JSON.stringify(x));
}

module.exports = { ASSETS, scriptOrder, partFiles, load, loadMods, set, gameMap, openRows, patch, plain };
