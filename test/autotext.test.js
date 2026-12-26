// Auto text (option Auto Text, asat-parts 3e): a waiting message moves on by itself after a reading
// pause that grows with the text drawn since the last stop. Choices always wait.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

/**
 * The game's message window with the auto-text patch on. `pressed` is what the player does
 * (the game's own isTriggered); the clock is the game's (follows fast forward).
 */
function setup(option) {
    const ctx = load();
    const clock = { now: 10000 };
    const state = { pressed: false, subWindow: false };
    class Window_Message {
        isTriggered() { return state.pressed; }
        isAnySubWindowActive() { return state.subWindow; }
    }
    set(ctx, {
        Window_Message,
        SceneManager: { _getTimeInMsWithoutMobileSafari: () => clock.now },
        ConfigManager: option === undefined ? {} : { asatAutoText: option },
    });
    patch(ctx, "asat-auto-text");
    const win = new Window_Message();
    win.pause = true;
    return { ctx, clock, state, win };
}

/** Milliseconds from the first waiting check until the window moves on by itself (or null). */
function waitFor(t, drawn, limit = 20000) {
    if (drawn !== undefined) t.win._asatDrawn = drawn;
    const start = t.clock.now;
    for (let ms = 0; ms <= limit; ms += 10) {
        t.clock.now = start + ms;
        if (t.win.isTriggered()) return ms;
    }
    return null;
}

test("OFF (the default): the message waits for the player", () => {
    assert.equal(waitFor(setup(), 0), null);
    assert.equal(waitFor(setup(0), 50), null);
});

test("the pause grows with the text since the last stop: 750 ms + 27 ms a character, at least 1 s", () => {
    assert.equal(waitFor(setup(2), 0), 1000); // NORMAL, a short line
    assert.equal(waitFor(setup(2), 40), 1830);
    assert.equal(waitFor(setup(1), 40), 2750); // SLOW ×1.5 (2745, on the next 10 ms check)
    assert.equal(waitFor(setup(3), 40), 1100); // FAST ×0.6 (1098)
});

test("a very long page waits at most 8 s (× the speed)", () => {
    assert.equal(waitFor(setup(2), 1000), 8000);
    assert.equal(waitFor(setup(3), 1000), 4800);
});

test("the next stop counts only what was drawn after the last one", () => {
    const t = setup(2);
    assert.equal(waitFor(t, 40), 1830);
    // Nothing drawn since (the count is left as the window has it): the short wait again.
    assert.equal(waitFor(t), 1000);
    t.win._asatDrawn += 20; // 20 more characters drawn, then the next stop
    assert.equal(waitFor(t), 1290);
});

test("a press by the player still works, and starts the count again", () => {
    const t = setup(2);
    t.win._asatDrawn = 100;
    t.state.pressed = true;
    assert.equal(t.win.isTriggered(), true);
    assert.equal(t.win._asatDrawn, 0);
    t.state.pressed = false;
    assert.equal(waitFor(t, 0), 1000);
});

test("choices, number input and item choice are never answered", () => {
    const t = setup(3);
    t.state.subWindow = true;
    assert.equal(waitFor(t, 0), null);
});

test("while text is still being drawn nothing moves on, and the wait starts at the stop", () => {
    const t = setup(2);
    t.win.pause = false;
    assert.equal(waitFor(t, 0, 5000), null);
    t.win.pause = true;
    assert.equal(waitFor(t, 0), 1000);
});

test("fast forward: the wait is in game time, so at ×2 it passes twice as fast", () => {
    const t = setup(2);
    // The game's clock runs ×2: 500 real ms = 1000 game ms.
    t.win._asatDrawn = 0;
    const start = t.clock.now;
    let real = 0;
    for (; real <= 5000; real += 10) {
        t.clock.now = start + real * 2;
        if (t.win.isTriggered()) break;
    }
    assert.equal(real, 500);
});
