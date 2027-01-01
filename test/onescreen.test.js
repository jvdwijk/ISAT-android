// Devices with one screen (asat-parts 1b0, OneScreen.kt): what the game keeps on its own picture
// when the companion has no screen of its own, and which options make no sense there.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, patch, set } = require("./harness");

const start = (mode) => load(mode === undefined ? {} : { asatNative: { oneScreen: () => mode } });

test("an app without the setting counts as two screens", () => {
    assert.equal(start(undefined).asat.oneScreen, 0);
    assert.equal(load({ asatNative: {} }).asat.oneScreen, 0);
});

test("the game hides its battle lists only when the companion shows them", () => {
    for (const [mode, alpha] of [[0, 0], [1, 0], [2, 1]]) {
        const ctx = start(mode);
        class Window_BattleSkill { constructor() { this.alpha = 1; } update() {} }
        class Window_BattleItem { constructor() { this.alpha = 1; } update() {} }
        set(ctx, { Window_BattleSkill, Window_BattleItem });
        patch(ctx, "asat-battle-lists");
        for (const C of [Window_BattleSkill, Window_BattleItem]) {
            const w = new C();
            w.update();
            assert.equal(w.alpha, alpha, C.name + " in mode " + mode);
        }
    }
});

test("Side Panel OFF: the game draws its own lists, and two screens ignore it", () => {
    for (const [mode, own] of [[0, false], [1, true], [2, true]]) {
        const ctx = start(mode);
        set(ctx, { ConfigManager: { asatCompanion: 0 } });
        assert.equal(ctx.asat.ownLists(), own, "mode " + mode);
    }
});

test("lists come back when the 2nd screen goes away during a battle", () => {
    const ctx = start(0);
    class Window_BattleSkill { constructor() { this.alpha = 1; } update() {} }
    class Window_BattleItem extends Window_BattleSkill {}
    set(ctx, { Window_BattleSkill, Window_BattleItem });
    patch(ctx, "asat-battle-lists");
    const w = new Window_BattleSkill();
    w.update();
    assert.equal(w.alpha, 0);
    ctx.asat.setOneScreen(2);
    w.update();
    assert.equal(w.alpha, 1);
});

test("prologue: a hidden list doesn't clear what is behind it, a shown one does", () => {
    for (const [game, hidden] of [["prologue", false], ["isat", true]]) {
        const ctx = load({ asatNative: { game: () => game, oneScreen: () => 0 } });
        class Window_BattleSkill { constructor() { this.alpha = 1; this._isWindow = true; } update() {} }
        class Window_BattleItem extends Window_BattleSkill {}
        set(ctx, { Window_BattleSkill, Window_BattleItem });
        patch(ctx, "asat-battle-lists");
        const w = new Window_BattleSkill();
        w.update();
        assert.equal(w._isWindow, hidden, game);
        ctx.asat.setOneScreen(2);
        w.update();
        assert.equal(w._isWindow, true, game);
    }
});

test("options about the 2nd screen show only when there is one", () => {
    const ctx = start(0);
    set(ctx, {
        Yanfly: { Param: { OptionsCategories: [], OptionsSymbols: {} } },
        StorageManager: { load: () => null },
        ConfigManager: {},
    });
    patch(ctx, "asat-options");
    const list = ctx.Yanfly.Param.OptionsCategories[0].OptionsList;
    // The game evals each entry's ShowHide code when it builds the menu.
    const shown = () => list.filter((o) => new Function("asat", "let show; " + JSON.parse(o.ShowHide) + " return show;")(ctx.asat)).map((o) => o.Symbol);
    const two = shown();
    assert.equal(two.length, list.length - 1);
    assert.ok(!two.includes("asatCompanion"));
    ctx.asat.setOneScreen(1);
    const one = shown();
    assert.deepEqual(Array.from(two.filter((s) => !one.includes(s))), ["asatScenes", "asatDimIdle"]);
    assert.ok(one.includes("asatCompanion"));
});
