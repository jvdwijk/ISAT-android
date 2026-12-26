// Battle helpers: the turn timeline (asat-parts 2b), touch rows (2c), tapping foes and party
// portraits on the top screen.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, plain } = require("./harness");

/** An ATB battler: gauge `gauge` of 100, growing `tick` per tick. */
function battler(name, id, gauge, tick, extra = {}) {
    return {
        name: () => name, actorId: () => id, index: () => id,
        isAlive: () => true, canMove: () => true,
        atbSpeedTick: () => tick, _atbSpeed: gauge,
        ...extra,
    };
}

test("timeline: who acts next, three turns each, at most 8, the one choosing now first", () => {
    const ctx = load();
    const ana = battler("Ana", 1, 90, 1); // 10 ticks
    const bo = battler("Bo", 2, 0, 1); // choosing right now
    const foe = battler("\\C[2]Blob", 0, 50, 2); // 25 ticks
    set(ctx, { BattleManager: { isATB: () => true, atbTarget: () => 100, actor: () => bo } });
    const order = plain(ctx.asat.timeline([ana, bo], [foe]));
    assert.equal(order.length, 8);
    assert.deepEqual(order[0], { kind: "actor", id: 2, name: "Bo", now: true });
    assert.deepEqual(order.slice(1, 3).map((t) => t.name), ["Ana", "Blob"]);
    assert.equal(order.filter((t) => t.now).length, 1);
    assert.equal(order.filter((t) => t.name === "Blob").length, 3);
});

test("timeline: fallen or stunned battlers are left out; nothing outside an ATB battle", () => {
    const ctx = load();
    const down = battler("Ana", 1, 0, 1, { isAlive: () => false });
    const stunned = battler("Bo", 2, 0, 1, { canMove: () => false });
    const charging = battler("Cy", 3, 0, 1, { isATBCharging: () => true, atbChargeDenom: () => 30, _atbCharge: 20 });
    set(ctx, { BattleManager: { isATB: () => true, atbTarget: () => 100, actor: () => null } });
    assert.deepEqual(plain(ctx.asat.timeline([down, stunned, charging], [])).map((t) => t.name), ["Cy", "Cy", "Cy"]);
    set(ctx, { BattleManager: { isATB: () => false } });
    assert.deepEqual(plain(ctx.asat.timeline([charging], [])), []);
});

/** A foe drawn at (x, y) with its anchor at the bottom middle, w × h at scale 1. */
function foe(x, y, w, h, extra = {}) {
    const sprite = { visible: true, anchor: { x: 0.5, y: 1 }, worldTransform: { a: 1, d: 1, tx: x, ty: y } };
    return { battler: () => sprite, isAlive: () => true, spriteWidth: () => w, spriteHeight: () => h, ...extra };
}

test("foeAt: a tap on a foe, or just outside its edge, picks it; overlapping foes go to the nearest middle", () => {
    const { asat } = load();
    const enemies = [foe(100, 200, 100, 100), foe(170, 200, 100, 100), foe(500, 200, 50, 50)];
    assert.equal(asat.foeAt(enemies, 60, 150), 0);
    assert.equal(asat.foeAt(enemies, 200, 150), 1); // inside both, nearer the second's middle
    assert.equal(asat.foeAt(enemies, 470, 210), 2); // 5 px below the third: within the pad
    assert.equal(asat.foeAt(enemies, 800, 150), -1);
});

test("foeAt: fallen or hidden foes can't be tapped", () => {
    const { asat } = load();
    const hidden = foe(100, 200, 100, 100);
    hidden.battler().visible = false;
    assert.equal(asat.foeAt([foe(100, 200, 100, 100, { isAlive: () => false }), hidden, null], 100, 150), -1);
});

test("allyAt: finds an open party portrait however deep it sits in the scene", () => {
    const ctx = load();
    class Window_BattleStatusUpgrade {
        constructor(actor, x) {
            this._actor = actor; this.visible = true; this.width = 100; this.height = 80; this.children = [];
            this.worldTransform = { applyInverse: (p) => ({ x: p.x - x, y: p.y }) };
        }
        isOpen() { return true; }
    }
    const a = { id: "a" }, b = { id: "b" };
    const closed = new Window_BattleStatusUpgrade(a, 0);
    closed.isOpen = () => false;
    const scene = { children: [{ visible: true, children: [{ visible: true, children: [closed, new Window_BattleStatusUpgrade(b, 200)] }] }] };
    set(ctx, { PIXI: { Point: function (x, y) { this.x = x; this.y = y; } }, $gameParty: { battleMembers: () => [a, b] } });
    assert.equal(ctx.asat.allyAt(scene, 250, 40), 1);
    assert.equal(ctx.asat.allyAt(scene, 50, 40), -1); // closed portrait
    assert.equal(ctx.asat.allyAt(scene, 350, 40), -1);
});

test("tapRow: selects and confirms through the game's window; a disabled row buzzes", () => {
    const ctx = load();
    class Scene_Battle {}
    const calls = [];
    const win = {
        active: true, isOpen: () => true, maxItems: () => 3,
        select: (i) => calls.push("select " + i),
        isCurrentItemEnabled: () => calls.length < 2,
        processOk: () => calls.push("ok"),
    };
    const scene = new Scene_Battle();
    scene._skillWindow = win;
    set(ctx, {
        Scene_Battle, SceneManager: { _scene: scene }, BattleManager: { _phase: "input" },
        SoundManager: { playBuzzer: () => calls.push("buzz") },
    });
    ctx.asat.tapRow("skill", 1);
    ctx.asat.tapRow("item", 0); // not the window the game is asking with
    ctx.asat.tapRow("skill", 3); // no such row
    ctx.asat.tapRow("skill", 2);
    assert.deepEqual(calls, ["select 1", "ok", "select 2", "buzz"]);
});
