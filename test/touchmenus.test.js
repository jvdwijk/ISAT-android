// Touch in particular places (asat-parts): foes and allies in battle (asat-tap-foes), OPTIONS rows
// and volume bars, the gear stats panel (asat-touch-options), the save list (asat-touch-files),
// the pause menu (asat-touch-menu).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { patch } = require("./harness");
const { touchWorld } = require("./touchworld");

// ── Foes and allies ─────────────────────────────────────────────────────────

function battle() {
    const t = touchWorld();
    patch(t.ctx, "asat-tap-foes");
    const scene = t.scene(t.ctx.Scene_Battle);
    const taps = [];
    let asking = ["enemy", { _enemies: ["foe A", "foe B"] }];
    Object.assign(t.ctx.asat, {
        activeInput: () => asking,
        foeAt: (enemies, x) => (x < 100 ? -1 : enemies.length - 1),
        allyAt: (s, x) => (x > 500 ? 0 : -1),
        tapRow: (kind, i) => taps.push(kind + " " + i),
    });
    const pointer = (x, y) => t.listeners.pointerdown.forEach((fn) => fn({ pageX: x, pageY: y }));
    return { ...t, scene, taps, pointer, ask: (a) => { asking = a; } };
}

test("a tap on a foe while the game asks for one picks it, once, in the next battle frame", () => {
    const t = battle();
    t.pointer(300, 200);
    assert.deepEqual(t.taps, [], "not from the browser event itself");
    t.scene.update();
    t.scene.update();
    assert.deepEqual(t.taps, ["enemy 1"]);
    t.pointer(50, 200); // beside every foe
    t.scene.update();
    assert.deepEqual(t.taps, ["enemy 1"]);
});

test("a tap on a party portrait picks that ally when the game asks for one", () => {
    const t = battle();
    t.ask(["actor", {}]);
    t.pointer(600, 400);
    t.scene.update();
    assert.deepEqual(t.taps, ["actor 0"]);
    t.ask(["skill", {}]); // asking for a move: taps on the battle field do nothing
    t.pointer(600, 400);
    t.scene.update();
    assert.deepEqual(t.taps, ["actor 0"]);
});

test("taps outside a battle are not kept for later", () => {
    const t = battle();
    const battleScene = t.scene;
    t.ctx.SceneManager._scene = new t.ctx.Scene_Map();
    t.pointer(300, 200);
    t.ctx.SceneManager._scene = battleScene;
    battleScene.update();
    assert.deepEqual(t.taps, []);
});

// ── OPTIONS ─────────────────────────────────────────────────────────────────

/** An OPTIONS list: 36 px rows, 400 wide, the value column the right 160 px (x 240–400). */
function options({ touch = true } = {}) {
    const t = touchWorld();
    const values = { asatClock: 1, bgmVolume: 50, locked: 0 };
    const symbols = ["asatClock", "bgmVolume", "locked"];
    class Window_Options extends t.ctx.Window_Selectable {
        constructor() { super({ items: 3, width: 400, height: 108 }); this.padding = 0; this._scrollX = 0; }
        onTouch(triggered) { this.log.push("game touch " + triggered); }
        hitTest(x, y) { return x >= 0 && x < 400 && y >= 0 && y < 108 ? Math.floor(y / 36) : -1; }
        itemRectForText(row) { return { x: 0, y: row * 36, width: 400, height: 36 }; }
        statusWidth() { return 160; }
        commandSymbol(row) { return symbols[row]; }
        getConfigValue(sym) { return values[sym]; }
        changeValue(sym, v) { values[sym] = v; this.log.push(sym + "=" + v); }
        isCommandEnabled(row) { return symbols[row] !== "locked"; }
        cursorLeft() { this.log.push("left"); }
        cursorRight() { this.log.push("right"); }
    }
    t.ctx.Window_Options = Window_Options;
    patch(t.ctx, "asat-touch-options");
    t.ctx.asat.touchOn = () => touch;
    const win = new Window_Options();
    const touchAt = (x, y, triggered = true) => { t.TouchInput.x = x; t.TouchInput.y = y; win.onTouch(triggered); };
    return { ...t, win, values, touchAt };
}

test("a tap in a value column: left half = left, right half = right; the row gets the cursor", () => {
    const t = options();
    t.win._index = 2;
    t.touchAt(260, 10);
    t.touchAt(390, 10);
    assert.deepEqual(t.win.log, ["select 0", "left", "right"]);
});

test("a tap on the option's name works like any menu (the game's own)", () => {
    const t = options();
    t.touchAt(100, 10);
    assert.deepEqual(t.win.log, ["game touch true"]);
});

test("volume bars follow the finger in 5 % steps, also while dragging", () => {
    const t = options();
    t.touchAt(280, 40); // a quarter into the bar
    assert.equal(t.values.bgmVolume, 25);
    t.touchAt(371, 40, false); // drag: 131 / 160 → 81.9 % → 80
    assert.equal(t.values.bgmVolume, 80);
    t.touchAt(500, 40, false); // past the end
    assert.equal(t.values.bgmVolume, 100);
    t.touchAt(260, 10); // a new tap elsewhere ends the drag
    t.touchAt(240, 40, false);
    assert.equal(t.values.bgmVolume, 100);
});

test("a disabled option buzzes; with Touch off the game handles everything", () => {
    const t = options();
    t.touchAt(300, 80);
    assert.deepEqual(t.win.log, ["select 2", "buzz"]);
    const off = options({ touch: false });
    off.touchAt(300, 10);
    assert.deepEqual(off.win.log, ["game touch true"]);
});

test("gear: a tap on the stats panel counts where the panel is on screen (16:9 shifts it)", () => {
    const t = touchWorld();
    class Scene_Equip { isLowerWindowTouched() { return "game's"; } }
    t.ctx.Scene_Equip = Scene_Equip;
    patch(t.ctx, "asat-touch-options");
    const scene = new Scene_Equip();
    scene._compareWindow = { visible: true, width: 300, height: 200, worldTransform: t.at(152 + 400, 100) };
    t.press(560, 150);
    assert.equal(scene.isLowerWindowTouched(), true);
    t.press(450, 150); // where the panel's own x says it is, without the shift
    assert.equal(scene.isLowerWindowTouched(), false);
    t.press(560, 150);
    scene._compareWindow.visible = false;
    assert.equal(scene.isLowerWindowTouched(), false);
});

// ── Save list ───────────────────────────────────────────────────────────────

/** A save list of 10 files, 50 px rows, 4 shown, at (0, 0) 300 × 200; the touch patches on. */
function saves() {
    const t = touchWorld();
    class Window_SavefileList extends t.ctx.Window_Selectable {
        constructor() { super({ active: true, items: 10, width: 300, height: 200 }); this._top = 0; }
        itemHeight() { return 50; }
        topRow() { return this._top; }
        setTopRow(r) { this._top = r; this.log.push("top " + r); }
        hitTest(x, y) { return x >= 0 && x < 300 && y >= 0 && y < 200 ? this._top + Math.floor(y / 50) : -1; }
    }
    t.ctx.Window_SavefileList = Window_SavefileList;
    patch(t.ctx, "asat-touch");
    patch(t.ctx, "asat-touch-files");
    const scene = t.scene(t.ctx.Scene_Base);
    const list = scene.add(new Window_SavefileList());
    return { ...t, list };
}

test("save list: a tap picks a file on release, a tap on the picked file opens it", () => {
    const t = saves();
    t.press(100, 120); // file 2
    t.frame();
    assert.deepEqual(t.list.log, [], "nothing while the finger is down");
    t.release();
    t.frame();
    assert.deepEqual(t.list.log, ["select 2"]);
    t.tap(100, 120);
    assert.deepEqual(t.list.log, ["select 2", "ok"]);
});

test("save list: a drag scrolls by whole rows with the finger and picks nothing", () => {
    const t = saves();
    t.press(100, 180);
    t.frame();
    t.move(100, 120); // 60 px up: one row
    t.frame();
    t.move(100, 60); // 120 px: two rows
    t.frame();
    t.release();
    t.frame();
    assert.deepEqual(t.list.log, ["top 1", "top 2"]);
});

test("save list: a two-finger touch picks nothing; a tap beside the list goes back", () => {
    const t = saves();
    t.press(100, 120);
    t.frame();
    t.TouchInput._asatMulti = true;
    t.release();
    t.frame();
    assert.deepEqual(t.list.log, []);
    t.TouchInput._asatMulti = false;
    t.tap(500, 120);
    assert.ok(t.list.log.includes("cancel"));
    assert.ok(!t.list.log.some((x) => x === "ok" || x.startsWith("select")));
});

// ── Pause menu ──────────────────────────────────────────────────────────────

function pauseMenu() {
    const t = touchWorld();
    const checks = [];
    t.ctx.Scene_Menu.prototype.isOnSprite = () => "game's";
    t.ctx.Scene_Menu.prototype.checkTouchOnSprites = function () { checks.push("game's check"); };
    patch(t.ctx, "asat-touch");
    patch(t.ctx, "asat-touch-menu");
    const scene = t.scene(t.ctx.Scene_Menu);
    const icon = (x, y) => ({ bitmap: { width: 64, height: 64 }, visible: true, opacity: 255, worldTransform: t.at(x, y) });
    scene._commands = [icon(152 + 213, 100)]; // centred sprite, 16:9 shifted
    scene._commandWindow = new t.ctx.Window_Selectable({ active: true });
    return { ...t, scene, checks };
}

test("pause menu: an icon is hit where it is on screen, then the menu's own tap code runs", () => {
    const t = pauseMenu();
    t.press(365, 100);
    t.scene.checkTouchOnSprites();
    assert.deepEqual(t.checks, ["game's check"]);
    assert.equal(t.scene.isOnSprite({ ...t.scene._commands[0], opacity: 0 }), false);
});

test("pause menu: a tap that hits nothing goes back on release", () => {
    const t = pauseMenu();
    t.press(213, 100); // the icon's own x, without the 16:9 shift: a miss
    t.scene.checkTouchOnSprites();
    assert.deepEqual(t.checks, []);
    t.release();
    t.TouchInput.update();
    assert.deepEqual(t.scene._commandWindow.log, ["cancel"]);
});
