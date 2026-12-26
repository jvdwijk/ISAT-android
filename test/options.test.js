// Our options in the game's OPTIONS menu (asat-parts 1e), fast forward speed and repeat (1a),
// rumble strength (3f).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set } = require("./harness");

test("every option has a symbol, values and a default inside them", () => {
    const { asat } = load();
    const seen = new Set();
    for (const o of asat.OPTIONS) {
        assert.match(o.symbol, /^asat[A-Z]\w+$/);
        assert.ok(!seen.has(o.symbol), "duplicate " + o.symbol);
        seen.add(o.symbol);
        assert.ok(o.values.length >= 2, o.symbol);
        assert.ok(o.def >= 0 && o.def < o.values.length, o.symbol);
        assert.ok(o.help && o.name, o.symbol);
    }
});

test("option(): the default before the config is read, the stored value once it is valid", () => {
    const ctx = load();
    const { asat } = ctx;
    assert.equal(asat.option("asatAutoText"), 0); // no ConfigManager yet
    set(ctx, { ConfigManager: { asatAutoText: 2 } });
    assert.equal(asat.option("asatAutoText"), 2);
    for (const bad of [4, -1, "2", null, 1.5 + 10]) {
        set(ctx, { ConfigManager: { asatAutoText: bad } });
        assert.equal(asat.option("asatAutoText"), 0, String(bad));
    }
    assert.equal(asat.option("asatNoSuchOption"), 0);
});

test("Touch is always ON: a stored OFF is ignored", () => {
    const ctx = load({ ConfigManager: { asatTouch: 0 } });
    assert.equal(ctx.asat.option("asatTouch"), 1);
});

test("stepOption clamps or wraps, and redraws only on a change", () => {
    const ctx = load({ ConfigManager: { asatRumble: 2 } });
    let redraws = 0, sounds = 0;
    set(ctx, { SoundManager: { playCursor: () => sounds++ } });
    const win = { findSymbol: (s) => s, redrawItem: () => redraws++ };
    ctx.asat.stepOption(win, "asatRumble", 1, false); // already at the last value
    assert.equal(ctx.ConfigManager.asatRumble, 2);
    assert.equal(redraws, 0);
    ctx.asat.stepOption(win, "asatRumble", 1, true); // wraps to the first
    assert.equal(ctx.ConfigManager.asatRumble, 0);
    ctx.asat.stepOption(win, "asatRumble", -1, false); // clamps at the first
    assert.equal(ctx.ConfigManager.asatRumble, 0);
    assert.equal(redraws, 1);
    assert.equal(sounds, 1);
});

test("R2 speed follows the option, the badge tap steps through and saves", () => {
    const ctx = load();
    const { asat } = ctx;
    assert.equal(asat.fastSpeed(), 2); // default x2
    let saves = 0;
    set(ctx, { ConfigManager: { asatFastSpeed: 3, save: () => saves++ } });
    assert.equal(asat.fastSpeed(), 4);
    asat.stepFastSpeed();
    assert.equal(ctx.ConfigManager.asatFastSpeed, 0);
    assert.equal(asat.fastSpeed(), 1.5);
    assert.equal(saves, 1);
});

test("key repeat scales with the speed, so a press repeats after the same real time", () => {
    const ctx = load();
    const Input = { keyRepeatWait: 24, keyRepeatInterval: 6 };
    const TouchInput = { keyRepeatWait: 24, keyRepeatInterval: 6 };
    const speeds = [];
    set(ctx, { Input, TouchInput, ConfigManager: { asatFastSpeed: 3 }, asatNative: { speedApplied: (s) => speeds.push(s) } });
    ctx.asat.applySpeed(2); // R2 on: x4
    assert.equal(Input.keyRepeatWait, 96);
    assert.equal(Input.keyRepeatInterval, 24);
    assert.equal(TouchInput.keyRepeatWait, 96);
    ctx.asat.applySpeed(2); // same speed: nothing new to report
    ctx.asat.applySpeed(1); // off: back to the game's own values
    assert.equal(Input.keyRepeatWait, 24);
    assert.equal(Input.keyRepeatInterval, 6);
    assert.deepEqual(speeds, [4, 1]);
});

test("rumble: scaled by the option, clamped to what the motor takes, silent when OFF", () => {
    const pulses = [];
    const ctx = load({ asatNative: { rumble: (ms, amp) => pulses.push([ms, amp]) } });
    ctx.asat.rumble(100, 200); // LIGHT by default: 0.6
    set(ctx, { ConfigManager: { asatRumble: 2 } });
    ctx.asat.rumble(5000, 999);
    ctx.asat.rumble(1, 0);
    set(ctx, { ConfigManager: { asatRumble: 0 } });
    ctx.asat.rumble(100, 200);
    assert.deepEqual(pulses, [[100, 120], [1000, 255], [20, 1]]);
});
