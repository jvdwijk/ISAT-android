// TOUCH on the top screen (asat-parts, patch asat-touch): menus, back by tapping beside a menu,
// other panels, two fingers, swipes in Profile, the L / R badges, short last rows, text.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { patch } = require("./harness");
const { touchWorld } = require("./touchworld");

/** The world with asat-touch on, a menu at (0, 0) 200 × 200 that is the active one. */
function setup(extraBefore) {
    const w = touchWorld();
    if (extraBefore) extraBefore(w);
    patch(w.ctx, "asat-touch");
    const scene = w.scene(w.ctx.Scene_Map);
    const menu = scene.add(new w.ctx.Window_Selectable({ active: true }));
    return { ...w, scene, menu };
}

test("touch reaches the game; no tap-to-walk, no cancel from a second finger", () => {
    const t = setup();
    assert.equal(t.TouchInput._touchInputEnabled, true); // Touch is always on
    t.TouchInput._touchInputEnabled = false; // nwcompat's gamepad can't switch it off
    assert.equal(t.TouchInput._touchInputEnabled, true);
    t.scene.processMapTouch();
    assert.equal(t.scene.walked, undefined);
    assert.equal(t.TouchInput.isCancelled(), false);
});

test("a tap inside the menu is the game's own (cursor / OK)", () => {
    const t = setup();
    t.tap(50, 50);
    assert.deepEqual(t.menu.log, ["touch", "touch"]);
});

test("a tap beside the menu goes back, when the finger lifts", () => {
    const t = setup();
    t.press(500, 500);
    t.frame();
    assert.deepEqual(t.menu.log, [], "not while the finger is down");
    t.frame();
    assert.deepEqual(t.menu.log, ["touch"]);
    t.release();
    t.frame();
    assert.ok(t.menu.log.includes("cancel"));
});

test("no back in battle, on choices, or when the menu can't be cancelled", () => {
    const battle = setup();
    battle.ctx.SceneManager._scene = new battle.ctx.Scene_Battle();
    battle.ctx.SceneManager._scene.add(battle.menu);
    battle.tap(500, 500);
    assert.ok(!battle.menu.log.includes("cancel"));

    const choices = setup();
    const list = choices.scene.add(new choices.ctx.Window_ChoiceList({ active: true }));
    choices.menu.active = false;
    choices.tap(500, 500);
    assert.ok(!list.log.includes("cancel"));

    const fixed = setup();
    fixed.menu.isCancelEnabled = () => false;
    fixed.tap(500, 500);
    assert.ok(!fixed.menu.log.includes("cancel"));
});

test("a second finger before the lift cancels the back", () => {
    const t = setup();
    t.press(500, 500);
    t.frame();
    t.TouchInput._onTouchStart({ touches: [1, 2], preventDefault() {} });
    t.release();
    t.frame();
    assert.ok(!t.menu.log.includes("cancel"));
});

test("two fingers: the first finger's tap is dropped and nothing counts until all are up", () => {
    const t = setup();
    const TI = t.TouchInput;
    let prevented = 0;
    TI._onTouchStart({ touches: [1] });
    TI._onTouchStart({ touches: [1, 2], preventDefault: () => prevented++ });
    assert.equal(TI._events.triggered, false);
    assert.equal(prevented, 1);
    TI._onTouchStart({ touches: [1] }); // still a multi-finger touch
    TI._onTouchEnd({ touches: [1] });
    TI._onTouchEnd({ touches: [] }); // all up
    TI._onTouchStart({ touches: [1] });
    assert.equal(TI.started, 2);
    assert.equal(TI._asatMulti, false);
});

test("a tap on another menu panel that's showing = OK on the active one, unless you came from it", () => {
    const t = setup();
    const side = t.scene.add(new t.ctx.Window_Selectable({ x: 300, y: 0, width: 200, height: 200 }));
    t.tap(350, 50);
    assert.deepEqual(t.menu.log.filter((x) => x !== "touch"), ["ok"]);
    // Came from the side panel: OK there, then this menu was activated.
    side.active = true;
    side.processOk();
    side.active = false;
    t.menu.activate();
    t.menu.log = [];
    t.tap(350, 50);
    assert.ok(t.menu.log.includes("cancel"));
    assert.ok(!t.menu.log.includes("ok"));
});

test("hidden windows ignore taps: invisible, or drawn at alpha 0, or inside a hidden parent", () => {
    const t = setup();
    t.menu.alpha = 0;
    t.tap(50, 50);
    assert.deepEqual(t.menu.log, []);
    const box = t.scene.add(new t.ctx.Window_Base());
    box.visible = false;
    const inner = new t.ctx.Window_Selectable({ active: true });
    inner.parent = box;
    box.children.push(inner);
    t.tap(50, 50);
    assert.deepEqual(inner.log, []);
});

test("a quick tap moves the text on", () => {
    const t = setup();
    const msg = new t.ctx.Window_Message();
    assert.equal(msg.isTriggered(), false);
    t.press(10, 10);
    assert.equal(msg.isTriggered(), true);
});

test("battle target windows take no taps (the foe tap does that)", () => {
    const t = setup();
    const foes = new t.ctx.Window_BattleEnemy({ active: true });
    foes.processTouch();
    assert.deepEqual(foes.log, []);
});

test("down in columns with a short last row goes to the last item", () => {
    const t = setup();
    const skills = new t.ctx.Window_Selectable({ items: 7, cols: 2, index: 5 }); // 6th of 7
    skills.cursorDown();
    assert.deepEqual(skills.log, ["select 6"]);
    skills.log = [];
    skills._index = 4; // a full row below: the game's own move
    skills.cursorDown();
    skills._index = 6; // the last row already
    skills.cursorDown();
    assert.deepEqual(skills.log, ["down", "down"]);
});

test("the L / R badges are buttons: a tap = that button, not a tap beside the menu", () => {
    const t = setup();
    const badge = (x) => ({
        worldVisible: true, bitmap: { isReady: () => true }, worldTransform: t.at(x, 0),
        _frame: { width: 32, height: 32 }, anchor: { x: 0, y: 0 },
    });
    t.scene._lrSpriteLeft = badge(600);
    t.scene._lrSpriteRight = badge(900);
    t.press(610, 10);
    t.frame();
    assert.equal(t.Input._latestButton, "pageup");
    assert.equal(t.Input._pressedTime, 0);
    t.release();
    t.frame();
    assert.ok(!t.menu.log.includes("cancel"));
    t.press(940, 40); // within the 20 px pad
    t.frame();
    assert.equal(t.Input._latestButton, "pagedown");
});

/** A Profile-like menu: one member per row, one row shown. */
function profile(t, { rows = 4, top = 0 } = {}) {
    let topRow = top;
    const w = {
        active: true, isOpen: () => true, maxPageRows: () => 1, maxRows: () => rows,
        maxCols: () => 1, maxItems: () => rows, index: () => topRow,
        topRow: () => topRow, setTopRow: (r) => { topRow = r; }, select() {},
        cursorPageup() { this.paged = "up"; }, cursorPagedown() { this.paged = "down"; },
    };
    t.scene._commonEventMenuWindow = w;
    return w;
}

test("in Profile a sideways swipe is given to the game once, and never counts as back", () => {
    const t = setup();
    profile(t);
    t.press(500, 300);
    t.frame();
    t.move(380, 310); // 120 px left
    t.frame();
    t.release();
    t.frame(); // the swipe ends here
    t.Input._latestButton = null;
    t.frame(); // the game gets R
    assert.equal(t.Input._latestButton, null, "given once, in the frame after the lift");
    assert.ok(!t.menu.log.includes("cancel"));
});

test("Profile swipe: left = next member (R), right = previous (L); too short does nothing", () => {
    for (const [to, key] of [[380, "pagedown"], [620, "pageup"], [450, null]]) {
        const t = setup();
        profile(t);
        t.press(500, 300);
        t.frame();
        t.move(to, 300);
        t.frame();
        t.release();
        t.TouchInput.update(); // the lift, seen by TouchInput
        t.ctx.SceneManager._scene.update(); // the scene's next update hands it over
        assert.equal(t.Input._latestButton, key, "to " + to);
    }
});

test("Profile's L / R wrap from the first member to the last and back", () => {
    const t = setup((w) => {
        class Window_CommonEventMenu extends w.ctx.Window_Selectable {
            constructor() { super({ items: 4 }); this._top = 0; }
            maxPageRows() { return 1; } maxRows() { return 4; }
            topRow() { return this._top; } setTopRow(r) { this._top = r; }
            cursorPageup() { this.log.push("pageup"); } cursorPagedown() { this.log.push("pagedown"); }
        }
        w.ctx.Window_CommonEventMenu = Window_CommonEventMenu;
    });
    const p = new t.ctx.Window_CommonEventMenu();
    p.cursorPageup(); // L on the first: to the last
    assert.equal(p.topRow(), 3);
    assert.equal(p.index(), 3);
    p.cursorPagedown(); // R on the last: to the first
    assert.equal(p.topRow(), 0);
    p.cursorPagedown(); // in the middle: the game's own
    assert.ok(p.log.includes("pagedown"));
});
