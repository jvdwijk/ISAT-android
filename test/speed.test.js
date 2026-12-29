// Fast forward's clock (asat-parts 1a, patch asat-speed): the game's own clock runs `speed` times
// as fast as the real one, without a jump when the speed changes.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

/** The patched clock over a real clock the test sets by hand. */
function world(start) {
    const real = { now: start, self: null };
    const ctx = load();
    set(ctx, { SceneManager: { _getTimeInMsWithoutMobileSafari() { real.self = this; return real.now; } } });
    patch(ctx, "asat-speed");
    return { ctx, real, clock: () => ctx.SceneManager._getTimeInMsWithoutMobileSafari() };
}

test("at x1 the game's clock is the real clock", () => {
    const { ctx, real, clock } = world(5000);
    assert.equal(clock(), 5000); // no jump at the first call
    real.now = 5016;
    assert.equal(clock(), 5016);
    assert.equal(clock(), 5016); // no real time passed
    assert.equal(real.self, ctx.SceneManager);
});

test("fast forward multiplies only the time that passes while it is on", () => {
    const { ctx, real, clock } = world(1000);
    clock();
    set(ctx, { ConfigManager: { asatFastSpeed: 3 } });
    ctx.asat.applySpeed(2); // x4
    assert.equal(clock(), 1000); // switching on doesn't jump
    real.now = 1010;
    assert.equal(clock(), 1040);
    ctx.asat.applySpeed(1);
    assert.equal(clock(), 1040); // switching off doesn't jump back
    real.now = 1020;
    assert.equal(clock(), 1050);
});
