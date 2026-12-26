// Names and descriptions as the bottom screen gets them (asat-parts 2 clean, 3b2 descText).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set } = require("./harness");

const ESC = "\x1b";

test("clean(): RPG Maker codes go, the words stay", () => {
    const { asat } = load();
    assert.equal(asat.clean("\\C[2]Big Stick\\C[0]"), "Big Stick");
    assert.equal(asat.clean("\\I[164]  Pebble \\{"), "Pebble");
    assert.equal(asat.clean("Half\\.way\\|"), "Halfway");
    assert.equal(asat.clean(null), "");
    assert.equal(asat.clean(42), "42");
});

/** The game's escape conversion: \v[n] → a variable's text, other codes kept as ESC codes. */
function withWindow(vars) {
    const ctx = load();
    function Window_Base() {}
    Window_Base.prototype.convertEscapeCharacters = function (t) {
        return t.replace(/\\/g, ESC).replace(/\x1bV\[(\d+)\]/gi, (m, n) => vars[n] || "");
    };
    set(ctx, { Window_Base });
    return ctx;
}

test("descText(): variables filled in, <br> as a line break, other codes dropped", () => {
    const { asat } = withWindow({ 3: "a friend" });
    assert.equal(asat.descText("Heals \\v[3] a bit.<br>Tastes \\C[2]odd\\C[0]."), "Heals a friend a bit.\nTastes odd.");
    assert.equal(asat.descText("Lots   of\tspace"), "Lots of space");
});

test("descText() without the game's window code still gives clean text", () => {
    const { asat } = load();
    assert.equal(asat.descText("\\C[2]Shiny\\C[0] thing"), "Shiny thing");
    assert.equal(asat.descText("Shiny<br>thing"), "Shiny\nthing");
});
