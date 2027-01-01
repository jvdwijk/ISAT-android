// Party card and gear (asat-parts 3b): what the PARTY tab gets per person, the equip menu's stat
// preview, and changing gear through the game's own rules. A stand-in game with made-up people
// and gear, never the game's own data.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, plain } = require("./harness");

// Slot types: 1 hand, 2 head, 3 charm. Params: 0 Max HP, 2 Attack, 3 Defense, 6 Agility, 7 Luck.
function gear() {
    return {
        stick: { t: "w", id: 1, etypeId: 1, name: "\\C[3]Stick\\C[0]", iconIndex: 20, description: "Pointy\n  and long.", params: { 2: 5 } },
        club: { t: "w", id: 2, etypeId: 1, name: "Club", iconIndex: 21, description: "Heavy.", params: { 2: 9, 6: -2 } },
        hat: { t: "a", id: 1, etypeId: 2, name: "Hat", iconIndex: 30, description: "Warm.", params: { 3: 2 } },
        crown: { t: "a", id: 2, etypeId: 2, name: "Crown", iconIndex: 31, description: "Only for Bo.", params: { 7: 3 } },
    };
}

/** A person: base stats, slots [hand, head, charm], what they wear, what they may wear. */
class Actor {
    constructor(id, name, { equips, canWear, locked = [], battle = true, maxLevel = false }) {
        Object.assign(this, { _id: id, _name: name, _equips: equips, _canWear: canWear, _locked: locked, _battle: battle, _maxLevel: maxLevel });
        this.level = 4; this.hp = 30; this.mhp = 40;
    }
    actorId() { return this._id; }
    name() { return this._name; }
    isDead() { return this.hp <= 0; }
    isMaxLevel() { return this._maxLevel; }
    nextRequiredExp() { return 120; }
    isBattleMember() { return this._battle; }
    equipSlots() { return [1, 2, 3]; }
    equips() { return this._equips; }
    canEquip(it) { return this._canWear.includes(it.name); }
    isEquipChangeOk(slot) { return !this._locked.includes(slot); }
    param(p) { return 10 + this._equips.reduce((sum, it) => sum + ((it && it.params[p]) || 0), 0); }
    forceChangeEquip(slot, item) { this._equips[slot] = item; }
    changeEquip(slot, item) { this._equips[slot] = item; this.changed = (this.changed || 0) + 1; }
}

function setup() {
    const ctx = load();
    const g = gear();
    const ana = new Actor(1, "Ana", { equips: [g.stick, null, null], canWear: ["\\C[3]Stick\\C[0]", "Club", "Hat"] });
    const bo = new Actor(2, "Bo", { equips: [null, g.crown, null], canWear: ["Crown", "Hat"], locked: [1], maxLevel: true });
    const cy = new Actor(3, "Cy", { equips: [null, null, null], canWear: [], battle: false });
    const people = [ana, bo, cy];
    const bag = new Set([g.club, g.hat]);
    class Scene_Map {}
    const sounds = [];
    let running = false;
    set(ctx, {
        Scene_Map,
        $dataActors: [],
        SceneManager: { _scene: new Scene_Map() },
        DataManager: { isWeapon: (it) => !!it && it.t === "w" },
        $dataSystem: { equipTypes: ["", "\\C[1]Hand", "Head", "Charm"], terms: { params: ["Max HP", "MP", "Attack", "Defense", "", "", "\\C[2]Agility", "Luck"] } },
        $dataWeapons: [null, g.stick, g.club],
        $dataArmors: [null, g.hat, g.crown],
        $gameParty: { members: () => people, equipItems: () => [...bag], hasItem: (it) => bag.has(it) },
        $gameActors: { actor: (id) => people[id - 1] },
        $gameVariables: { value: () => 1 },
        $gameMap: { isEventRunning: () => running },
        $gameMessage: { isBusy: () => false },
        $gamePlayer: { isTransferring: () => false },
        ImageManager: {},
        JsonEx: { makeDeepCopy: (o) => Object.assign(Object.create(Object.getPrototypeOf(o)), o, { _equips: [...o._equips] }) },
        SoundManager: { playBuzzer: () => sounds.push("buzz"), playEquip: () => sounds.push("equip") },
    });
    return { ctx, g, people, bag, sounds, setRunning: (v) => { running = v; } };
}

test("party card: level, HP, stats in the tab's order, experience to the next level", () => {
    const { ctx } = setup();
    const [ana, bo, cy] = plain(ctx.asat.party());
    assert.deepEqual(
        { name: ana.name, level: ana.level, hp: ana.hp, mhp: ana.mhp, dead: ana.dead, toNext: ana.toNext, extra: ana.extra },
        { name: "Ana", level: 4, hp: 30, mhp: 40, dead: false, toNext: 120, extra: false },
    );
    assert.deepEqual(ana.params, [10, 15, 10, 10, 10]); // the stick adds 5 Attack
    assert.equal(bo.toNext, 0); // max level
    assert.equal(cy.extra, true); // not a fighter: shown as an extra
    assert.deepEqual(plain(ctx.asat.paramNames()), ["Max HP", "Attack", "Defense", "Agility", "Luck"]);
});

test("slots: only those with something in them or something owned that fits", () => {
    const { ctx } = setup();
    const [ana, bo, cy] = plain(ctx.asat.party());
    // Ana: hand (stick worn, club fits), head (the hat fits); no charm owned → no charm slot.
    assert.deepEqual(ana.slots.map((s) => s.label), ["Hand", "Head"]);
    assert.deepEqual(ana.slots[0].item, { kind: "w", id: 1, name: "Stick", icon: 20, text: "Pointy and long." });
    assert.deepEqual(ana.slots[0].options.map((o) => o.name), ["Club"]);
    assert.equal(ana.slots[1].item, null);
    assert.deepEqual(ana.slots[1].options.map((o) => o.name), ["Hat"]);
    // Bo: no weapon fits him; his head slot is fixed by the game.
    assert.deepEqual(bo.slots.map((s) => [s.slot, s.label, s.locked]), [[1, "Head", true]]);
    assert.deepEqual(cy.slots, []);
});

test("menu portraits: the path the game's own menu would load, asked once per story stage", () => {
    const { ctx } = setup();
    let asked = 0;
    const loadBitmap = () => "real";
    ctx.ImageManager.loadBitmap = loadBitmap;
    ctx.ImageManager.loadMenusFaces3 = function (name) { asked++; return this.loadBitmap("img/menus/stage1/", name); };
    assert.equal(ctx.asat.menuArt(1), "img/menus/stage1/Actor_1");
    assert.equal(ctx.asat.menuArt(1), "img/menus/stage1/Actor_1");
    assert.equal(asked, 1);
    assert.equal(ctx.ImageManager.loadBitmap, loadBitmap, "the game's loadBitmap is put back");
    ctx.$gameVariables.value = () => 2; // the story moved on: ask again
    ctx.asat.menuArt(1);
    assert.equal(asked, 2);
    // Without MOG's menu (or if it throws) there is no portrait, and loadBitmap is still restored.
    ctx.ImageManager.loadMenusFaces3 = () => { throw new Error("boom"); };
    assert.equal(ctx.asat.menuArt(2), "");
    assert.equal(ctx.ImageManager.loadBitmap, loadBitmap);
});

test("menu portraits in the prologue: the actor's own note, nothing without one", () => {
    const { ctx } = setup();
    set(ctx, { $dataActors: [null, { note: "<Other: x>\n<Menu Bust: Ana_1>\n" }, { note: "" }] });
    assert.equal(ctx.asat.menuArt(1), "img/SumRndmDde/menu/Ana_1");
    assert.equal(ctx.asat.menuArt(2), "");
    assert.equal(ctx.asat.menuArt(3), "");
});

test("preview: the stats with another item, without touching what the person wears", () => {
    const { ctx, people, g } = setup();
    ctx.asat.previewEquip(1, 0, "w", 2); // Ana with the club
    assert.deepEqual(plain(ctx.asat.equipPreview), { actorId: 1, slot: 0, kind: "w", id: 2, params: [10, 19, 10, 8, 10] });
    assert.equal(people[0].equips()[0], g.stick);
    ctx.asat.previewEquip(1, 0, "w", 0); // nothing in the hand
    assert.deepEqual(plain(ctx.asat.equipPreview.params), [10, 10, 10, 10, 10]);
    ctx.asat.previewEquip(9, 0, "w", 1); // nobody: the last preview stays
    assert.equal(ctx.asat.equipPreview.actorId, 1);
});

test("changing gear goes through the game's changeEquip and clears the preview", () => {
    const { ctx, people, g, sounds } = setup();
    ctx.asat.previewEquip(1, 0, "w", 2);
    ctx.asat.equip(1, 0, "w", 2);
    assert.equal(people[0].equips()[0], g.club);
    assert.equal(people[0].changed, 1);
    assert.equal(ctx.asat.equipPreview, null);
    ctx.asat.equip(1, 0, "w", 0); // take it off
    assert.equal(people[0].equips()[0], null);
    assert.deepEqual(sounds, ["equip", "equip"]);
});

test("refused with a buzz: a fixed slot, gear that doesn't fit or isn't owned, during a scene", () => {
    const { ctx, people, sounds, bag, g, setRunning } = setup();
    ctx.asat.equip(2, 1, "a", 1); // Bo's head slot is fixed
    ctx.asat.equip(2, 0, "w", 2); // the club doesn't fit Bo
    ctx.asat.equip(9, 0, "w", 2); // nobody
    setRunning(true);
    ctx.asat.equip(1, 1, "a", 1); // a scene is playing
    setRunning(false);
    bag.delete(g.hat);
    ctx.asat.equip(1, 1, "a", 1); // the hat fits Ana but isn't in the bag any more
    assert.deepEqual(sounds, ["buzz", "buzz", "buzz", "buzz", "buzz"]);
    assert.ok(people.every((p) => !p.changed));
});
