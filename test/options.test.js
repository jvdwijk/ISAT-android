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

test("the prologue's plain OPTIONS list gets our entries, steps them and stores them", () => {
    function Window_Options() { this._list = []; this.i = 0; }
    Object.assign(Window_Options.prototype, {
        makeCommandList() { this.addCommand("Fullscreen", "fullscreen"); this.addCommand("Music", "bgmVolume"); },
        addCommand(name, symbol) { this._list.push({ name, symbol }); },
        commandSymbol(i) { return this._list[i].symbol; },
        findSymbol(s) { return this._list.findIndex((c) => c.symbol === s); },
        index() { return this.i; },
        redrawItem() {},
        windowWidth: () => 400, statusWidth: () => 120,
        statusText: () => "game", processOk() { this.game = "ok"; }, cursorRight() { this.game = "right"; }, cursorLeft() {},
    });
    const ConfigManager = { makeData: () => ({ bgmVolume: 100 }), applyData() {} };
    const ctx = load();
    set(ctx, { Window_Options, ConfigManager, SoundManager: { playCursor() {} }, StorageManager: { load: () => '{"asatRumble":2}' } });
    ctx.asat.plainOptions();
    ctx.asat.readStoredOptions();
    assert.equal(ConfigManager.asatRumble, 2);
    const w = new Window_Options();
    w.makeCommandList();
    const symbols = w._list.map((c) => c.symbol);
    assert.equal(symbols[0], "bgmVolume"); // fullscreen is gone
    assert.ok(symbols.includes("asatScenes"));
    assert.ok(!symbols.includes("asatCompanion")); // one screen only
    assert.ok(!symbols.includes("asatTouch")); // hidden
    w.processOk(); // the game's own entry still does the game's thing
    assert.equal(w.game, "ok");
    assert.equal(w.statusText(0), "game");
    w.i = w.findSymbol("asatRumble");
    w.game = "";
    assert.equal(w.statusText(w.i), "◀ STRONG  ");
    w.cursorRight(); // clamps
    assert.equal(ConfigManager.asatRumble, 2);
    w.processOk(); // wraps
    assert.equal(ConfigManager.asatRumble, 0);
    assert.equal(w.game, "");
    const data = ConfigManager.makeData();
    assert.equal(data.asatRumble, 0);
    assert.equal(data.bgmVolume, 100);
    ConfigManager.applyData({ asatRumble: 1 });
    assert.equal(ConfigManager.asatRumble, 1);
});

test("the prologue's highlight bar sits on the text, behind it; other parts are left alone", () => {
    const { patch } = require("./harness");
    const calls = [];
    function Window() {
        this._windowContentsSprite = { n: "text" };
        this._windowCursorSprite = { n: "bar" };
        this.children = [this._windowContentsSprite, this._windowCursorSprite];
        this._padding = 18;
        this.origin = { x: 0, y: 5 };
    }
    Window.prototype._setRectPartsGeometry = (sprite, s, d, m) => calls.push([sprite.n, d.x, d.y, d.width, d.height, m]);
    Window.prototype.addChildAt = function (c, i) {
        this.children.splice(this.children.indexOf(c), 1);
        this.children.splice(i, 0, c);
    };
    const ctx = load({ asatNative: { game: () => "prologue" } });
    set(ctx, { Window });
    patch(ctx, "asat-cursor-place");
    const w = new Window();
    w._setRectPartsGeometry(w._windowCursorSprite, {}, { x: 10, y: 20, width: 100, height: 36 }, 4);
    w._setRectPartsGeometry(w._windowContentsSprite, {}, { x: 1, y: 2, width: 3, height: 4 }, 5);
    assert.deepEqual(calls, [["bar", 28, 33, 100, 36, 4], ["text", 1, 2, 3, 4, 5]]);
    assert.deepEqual(w.children.map((c) => c.n), ["bar", "text"]);
    assert.throws(() => patch(load(), "asat-cursor-place")); // In Stars and Time doesn't get it
});

test("the game id comes from the app, In Stars and Time without one", () => {
    assert.equal(load().asat.game, "isat");
    assert.equal(load({ asatNative: { game: () => "prologue" } }).asat.game, "prologue");
});
