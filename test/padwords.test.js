// The prologue's messages name keyboard keys; the app shows its own buttons (asat-pad-words).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

test("the prologue's key names become buttons, other text and codes stay", () => {
    const ctx = load({ asatNative: { game: () => "prologue" } });
    class Game_Message { allText() { return this.text; } }
    set(ctx, { Game_Message });
    patch(ctx, "asat-pad-words");
    const read = (text) => Object.assign(new Game_Message(), { text }).allText();
    assert.equal(read("Arrow keys : Move\\!<br>ENTER or Z : Interact, Confirm"), "D-pad or stick : Move\\!<br>A : Interact, Confirm");
    assert.equal(read("ESC or X or 0 : Cancel, Menu"), "B : Cancel, START or Y : Menu");
    assert.equal(read("SHIFT while moving : Run\\!"), "X while moving : Run\\!");
    assert.equal(read("by pressing ESC or X or 0."), "by pressing START or Y.");
    assert.equal(read("X or Z, ENTER the room"), "X or Z, ENTER the room");
});

test("In Stars and Time's messages are left alone", () => {
    assert.ok(!load().nwcompat.patches.some((p) => p.name === "asat-pad-words"));
});
