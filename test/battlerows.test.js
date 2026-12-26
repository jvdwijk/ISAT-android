// Battle command rows (asat-parts 2c, inputState / tapBack): whatever the game is asking for right
// now, as rows for the bottom screen. Stand-in battle windows; made-up people, foes and moves.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, plain } = require("./harness");

const ESC = "\x1b";

/** A battle window: active and open unless told otherwise. */
function windowOf(extra = {}) {
    return {
        active: true, isOpen: () => true, index: () => 0, maxCols: () => 1,
        isCancelEnabled: () => true,
        // The game's escape conversion: \v[2] is a variable holding a word.
        convertEscapeCharacters: (s) => s.replace(/\\/g, ESC).replace(/\x1bv\[2\]/gi, "Talk"),
        ...extra,
    };
}

/** A battle scene with the given windows, in the input phase; Bo is choosing. */
function setup(windows, { phase = "input", atb = false } = {}) {
    const ctx = load();
    class Scene_Battle {}
    const scene = Object.assign(new Scene_Battle(), windows);
    const actors = ["Ana", "Bo"].map((n) => ({ name: () => n }));
    set(ctx, {
        Scene_Battle,
        SceneManager: { _scene: scene },
        BattleManager: { _phase: phase, isATB: () => atb, actor: () => actors[1] },
        TextManager: { attack: "Hit", guard: "Brace", skill: "Moves", item: "Things", fight: "Go", escape: "Run" },
        $gameParty: { battleMembers: () => actors, numItems: (it) => it.count },
    });
    return ctx;
}

test("nothing to show outside the input phase or outside a battle", () => {
    assert.equal(setup({ _actorCommandWindow: windowOf() }, { phase: "action" }).asat.inputState(), null);
    const ctx = setup({ _actorCommandWindow: windowOf() });
    set(ctx, { SceneManager: { _scene: {} } });
    assert.equal(ctx.asat.inputState(), null);
    // An ATB battle asks at any phase.
    const atb = setup({ _actorCommandWindow: windowOf({ _list: [] }) }, { phase: "turn", atb: true });
    assert.equal(atb.asat.inputState().kind, "command");
});

test("the window the game is asking with: the last active, open one in the game's order", () => {
    const ctx = setup({
        _partyCommandWindow: windowOf({ _list: [] }),
        _actorCommandWindow: windowOf({ _list: [] }),
        _skillWindow: windowOf({ _data: [] }),
        _enemyWindow: windowOf({ _enemies: [], isOpen: () => false }),
        _actorWindow: windowOf({ active: false }),
    });
    assert.equal(ctx.asat.inputState().kind, "skill");
});

test("command rows: codes resolved, the icon kept, the game's word for a row without text", () => {
    const ctx = setup({
        _actorCommandWindow: windowOf({
            index: () => 1,
            _list: [
                { name: "\\#\\i[164]\\#\\v[2]", symbol: "talk", enabled: true },
                { name: "", symbol: "guard", enabled: false },
                { name: "", symbol: "custom", enabled: true },
            ],
        }),
    });
    const s = plain(ctx.asat.inputState());
    assert.deepEqual(s.rows, [
        { label: "Talk", on: true, icon: 164 },
        { label: "Brace", on: false },
        { label: "custom", on: true },
    ]);
    assert.deepEqual([s.kind, s.index, s.cols, s.canBack, s.actor], ["command", 1, 1, true, "Bo"]);
});

test("the party command (fight / run) never offers BACK", () => {
    const ctx = setup({ _partyCommandWindow: windowOf({ _list: [{ name: "", symbol: "fight", enabled: true }] }) });
    const s = plain(ctx.asat.inputState());
    assert.deepEqual(s.rows, [{ label: "Go", on: true }]);
    assert.equal(s.canBack, false);
});

test("skill and item rows: name, usable, icon, count for items, description in one line", () => {
    const move = { name: "\\C[2]Spin\\C[0]", iconIndex: 30, description: "Hits \\v[2]<br>twice." };
    const snack = { name: "Apple", iconIndex: 10, description: "Crunchy.", count: 3 };
    const skills = setup({ _skillWindow: windowOf({ maxCols: () => 2, _data: [move, null], isEnabled: () => false }) });
    const s = plain(skills.asat.inputState());
    assert.deepEqual(s.rows, [
        { label: "Spin", on: false, icon: 30, text: "Hits Talk twice." },
        { label: "", on: false },
    ]);
    assert.equal(s.cols, 2);
    const items = setup({ _itemWindow: windowOf({ _data: [snack], isEnabled: () => true }) });
    assert.deepEqual(plain(items.asat.inputState()).rows, [{ label: "Apple", on: true, icon: 10, count: 3, text: "Crunchy." }]);
});

test("target rows: foes with their troop place, or the party", () => {
    const foe = (name, i) => ({ name: () => name, index: () => i });
    const foes = setup({ _enemyWindow: windowOf({ _enemies: [foe("\\C[2]Blob", 0), foe("Blob B", 2)] }) });
    assert.deepEqual(plain(foes.asat.inputState()).rows, [
        { label: "Blob", on: true, troop: 0 },
        { label: "Blob B", on: true, troop: 2 },
    ]);
    const allies = setup({ _actorWindow: windowOf() });
    assert.deepEqual(plain(allies.asat.inputState()).rows.map((r) => r.label), ["Ana", "Bo"]);
});

test("BACK on the bottom screen cancels in the active window, only when the game allows it", () => {
    let cancels = 0;
    const win = windowOf({ _data: [], processCancel: () => cancels++ });
    const ctx = setup({ _skillWindow: win });
    ctx.asat.tapBack();
    win.isCancelEnabled = () => false;
    ctx.asat.tapBack();
    assert.equal(cancels, 1);
});
