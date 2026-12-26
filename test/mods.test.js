// asat-mods.js: the ON mods' plugins join the game's list; the widescreen mod gets its size.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { loadMods } = require("./harness");

const plugin = (name, status = true, parameters = {}) => ({ name, status, description: "", parameters });

function run(mods, plugins) {
    const $plugins = plugins;
    const ctx = loadMods({
        $plugins,
        asatMods: { loaderJson: () => JSON.stringify({ mods }) },
        console: { ...console, log() {}, error() {} },
    });
    return { ctx, $plugins };
}

test("a mod's plugins are added once, after the game's own", () => {
    const { $plugins } = run(
        [{ name: "Some Mod", plugins: [plugin("ModA"), plugin("YEP_CoreEngine"), plugin("ModB")] }],
        [plugin("YEP_CoreEngine", true, { "Screen Width": "816" })],
    );
    assert.deepEqual($plugins.map((p) => p.name), ["YEP_CoreEngine", "ModA", "ModB"]);
    assert.equal($plugins[0].parameters["Screen Width"], "816");
});

test("the 16:9 widescreen mod sets the game to 1120 × 630 and tells our patches", () => {
    const { ctx, $plugins } = run(
        [{ name: "16x9-Widescreen", plugins: [plugin("Lev_Widescreen"), plugin("Lev_WidescreenLayout")] }],
        [plugin("YEP_CoreEngine", true, { "Screen Width": "816", "Screen Height": "624" })],
    );
    assert.equal($plugins[0].parameters["Screen Width"], "1120");
    assert.equal($plugins[0].parameters["Screen Height"], "630");
    assert.equal(ctx.asatWide, true);
});

test("widescreen with one of its two plugins switched off leaves the size alone", () => {
    const { ctx, $plugins } = run(
        [{ name: "16x9-Widescreen", plugins: [plugin("Lev_Widescreen"), plugin("Lev_WidescreenLayout", false)] }],
        [plugin("YEP_CoreEngine", true, { "Screen Width": "816" })],
    );
    assert.equal($plugins[0].parameters["Screen Width"], "816");
    assert.equal(ctx.asatWide, undefined);
});

test("no bridge, or a broken list from the app: the game's plugins stay as they are", () => {
    const game = [plugin("YEP_CoreEngine")];
    loadMods({ $plugins: game });
    loadMods({ $plugins: game, asatMods: { loaderJson: () => "{oops" }, console: { ...console, error() {} } });
    assert.equal(game.length, 1);
});
