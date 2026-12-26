// asat.js loads on its own and registers the same patches in the same order; index.html loads
// our scripts where they must run.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { scriptOrder, load, plain } = require("./harness");

// The order matters: patches of the same stage run in this order, and a later patch wraps the
// methods an earlier one already wrapped. A change here should be on purpose.
const PATCHES = [
    "asat-thor-pad", "asat-speed", "asat-scale", "asat-wide-windows", "asat-view-log", "asat-sidebars",
    "asat-activity", "asat-rumble", "asat-quit", "asat-pause-audio", "asat-keep-frame",
    "asat-config-loaded", "asat-options", "asat-battle-lists", "asat-tap-foes", "asat-touch",
    "asat-touch-options", "asat-touch-files", "asat-touch-menu", "asat-backlog", "asat-auto-text",
    "asat-story", "asat-state", "asat-achievements", "asat-60fps",
];

test("asat.js registers the expected patches in order", () => {
    const ctx = load();
    const patches = ctx.nwcompat.patches;
    assert.deepEqual(plain(patches.map((p) => p.name)), PATCHES);
    for (const p of patches) {
        assert.equal(p.stage, "onload", p.name);
        assert.equal(p.target, "common", p.name);
        assert.equal(typeof p.patch, "function", p.name);
    }
});

test("the shared asat object is the page's window.asat", () => {
    const ctx = load();
    assert.equal(ctx.window.asat, ctx.asat);
    assert.equal(typeof ctx.asat.option, "function");
});

test("index.html: asat.js right after nwcompat's bundle, asat-mods.js between plugins.js and main.js", () => {
    const order = scriptOrder();
    assert.deepEqual(order.slice(0, 3), ["nwcompat.js", "bundle.js", "asat.js"]);
    const mods = order.indexOf("asat-mods.js");
    assert.equal(order[mods - 1], "js/plugins.js");
    assert.equal(order[mods + 1], "js/main.js");
});

test("the greenworks shim gets the calls ISAT's Steam plugin needs, without replacing existing ones", () => {
    const own = () => "own";
    const ctx = load({ greenworks: { activateAchievement() {}, getCurrentUILanguage: own } });
    const gw = ctx.greenworks;
    for (const name of ["getSteamId", "isSteamRunning", "storeStats", "isCloudEnabled", "clearAchievement"]) {
        assert.equal(typeof gw[name], "function", name);
    }
    assert.equal(gw.getCurrentUILanguage, own);
    assert.equal(gw.isSteamRunning(), true);
    assert.equal(gw.getSteamId().isValid(), true);
});

test("a missing greenworks module doesn't stop the rest of asat.js", () => {
    const ctx = load({ require: () => { throw new Error("no module"); }, console: { ...console, warn() {} } });
    assert.equal(ctx.nwcompat.patches.length, PATCHES.length);
});
