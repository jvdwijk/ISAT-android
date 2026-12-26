// POCKET tab (asat-parts 3b2): the game's Pockets categories and lists, rebuilt from the game's own
// window code; using an item from the bottom screen the way the game's menu does.
// A tiny stand-in game: made-up items and people, never the game's own data.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, plain } = require("./harness");

const EFFECT_COMMON_EVENT = 44;

/** Made-up items. t: i item / w weapon / a armor. occasion 0 always, 1 battle, 2 menu, 3 never. */
function items() {
    return {
        apple: { t: "i", id: 1, name: "Apple", iconIndex: 10, description: "Heals \\C[2]a bit\\C[0].<br>Crunchy.", occasion: 0, scope: 7, effects: [] },
        tonic: { t: "i", id: 2, name: "Tonic", iconIndex: 11, description: "Heals everyone.", occasion: 2, scope: 8, effects: [] },
        letter: { t: "i", id: 3, name: "Letter", iconIndex: 12, description: "Read it.", occasion: 0, scope: 7, effects: [{ code: EFFECT_COMMON_EVENT }] },
        bomb: { t: "i", id: 4, name: "Bomb", iconIndex: 13, description: "", occasion: 1, scope: 2, effects: [] },
        pebble: { t: "i", id: 5, name: "Pebble", description: "Just a pebble.", occasion: 3, scope: 0, effects: [] },
        stick: { t: "w", id: 1, name: "\\C[3]Stick\\C[0]", iconIndex: 20, description: "Pointy." },
        hat: { t: "a", id: 1, name: "Hat", iconIndex: 21, description: "Warm." },
    };
}

/** People in the party: Ana wears the stick and a hat, Bo a hat (the same item twice). */
function party(it) {
    const actor = (id, name, equips, pha, hp, mhp) => ({
        actorId: () => id, name: () => name, equips: () => equips, pha, hp, mhp,
        canUse: () => true, useItem() { this.used = (this.used || 0) + 1; },
    });
    return [actor(1, "Ana", [it.stick, it.hat], 1, 50, 100), actor(2, "Bo", [null, it.hat], 1.2, 100, 100)];
}

/** A context with the game's Pockets windows, bag and party. */
function setup() {
    const ctx = load();
    const it = items();
    const members = party(it);
    // The bag: apples ×3, a tonic, the letter, a bomb, a pebble, a spare hat.
    const counts = new Map([[it.apple, 3], [it.tonic, 1], [it.letter, 1], [it.bomb, 1], [it.pebble, 1], [it.hat, 1]]);
    function Window_ItemCategory() {}
    Window_ItemCategory.prototype.makeCommandList = function () {
        this.addCommand("\\C[2]Snacks\\C[0]", "item", true);
        this.addCommand("Gear", "gear", true);
        this.addCommand("Odd Things", "Category", true, "Odd");
    };
    function Window_ItemList() {}
    Window_ItemList.prototype.includes = function (item) {
        if (this._category === "item") return item.t === "i" && item.occasion !== 3;
        if (this._category === "gear") return item.t !== "i";
        if (this._category === "Category") return this._ext === "Odd" && item === it.pebble;
        return false;
    };
    // YEP_ItemCore: the gear the party wears joins the list.
    Window_ItemList.prototype.listEquippedItems = function () {
        for (const a of members) for (const e of a.equips()) if (e && this.includes(e) && !this._data.includes(e)) this._data.push(e);
    };
    // ALOE's order: by name here.
    const plainName = (x) => x.name.replace(/\\C\[\d+\]/gi, "");
    Window_ItemList.prototype.sortPriorityList = function () {
        this._data.sort((x, y) => plainName(x).localeCompare(plainName(y)));
    };
    // The game's escape conversion (always there once the game has loaded).
    function Window_Base() {}
    Window_Base.prototype.convertEscapeCharacters = (s) => s.replace(/\\/g, "\x1b");
    set(ctx, {
        Window_ItemCategory, Window_ItemList, Window_Base,
        Game_Action: { EFFECT_COMMON_EVENT },
        DataManager: { isItem: (x) => !!x && x.t === "i", isWeapon: (x) => !!x && x.t === "w" },
        $gameParty: {
            _items: {}, _weapons: {}, _armors: {},
            allItems: () => [...counts.keys()].filter((x) => counts.get(x) > 0),
            numItems: (x) => counts.get(x) || 0,
            hasItem: (x) => (counts.get(x) || 0) > 0,
            members: () => members,
            movableMembers: () => members,
        },
    });
    return { ctx, it, members, counts };
}

test("categories in the game's order and words, each list as the game's Pockets shows it", () => {
    const { ctx } = setup();
    const pockets = plain(ctx.asat.pockets());
    assert.deepEqual(pockets.map((p) => p.label), ["Snacks", "Gear", "Odd Things"]);
    assert.deepEqual(pockets[0].items.map((i) => i.name), ["Apple", "Bomb", "Letter", "Tonic"]);
    // The spare hat in the bag and the worn stick, sorted together.
    assert.deepEqual(pockets[1].items.map((i) => i.name), ["Hat", "Stick"]);
    assert.deepEqual(pockets[2].items.map((i) => i.name), ["Pebble"]);
});

test("each item: kind, count, icon, description as the help window shows it", () => {
    const { ctx } = setup();
    const [snacks, gear, odd] = plain(ctx.asat.pockets());
    const apple = snacks.items[0];
    assert.deepEqual(
        { kind: apple.kind, id: apple.id, count: apple.count, icon: apple.icon, text: apple.text },
        { kind: "i", id: 1, count: 3, icon: 10, text: "Heals a bit.\nCrunchy." },
    );
    assert.equal(gear.items[1].kind, "w");
    assert.equal(gear.items[0].kind, "a");
    assert.equal(odd.items[0].icon, 0); // no icon in the data
});

test("worn gear lists everyone wearing it, in party order", () => {
    const { ctx } = setup();
    const gear = plain(ctx.asat.pockets())[1].items;
    assert.deepEqual(gear[0].wornBy, [1, 2]);
    assert.equal(gear[0].worn, "Ana, Bo");
    assert.deepEqual(gear[1].wornBy, [1]);
});

test("what a tap would do: use here, only from the game's menu, battle only, or nothing", () => {
    const { ctx } = setup();
    const [snacks, gear, odd] = plain(ctx.asat.pockets());
    const use = Object.fromEntries(snacks.items.map((i) => [i.name, i.use]));
    assert.deepEqual(use, { Apple: "use", Tonic: "use", Letter: "menu", Bomb: "battle" });
    assert.equal(odd.items[0].use, "");
    assert.equal(gear.items[0].use, "");
    assert.deepEqual(snacks.items.map((i) => i.all), [false, false, false, true]); // the tonic is for everyone
});

test("the list goes to the app only when the bag or what people wear changes", () => {
    const { ctx, members, it } = setup();
    let sent = 0;
    set(ctx, { asatNative: { pushPockets: () => sent++ } });
    ctx.asat.pushPocketsIfChanged();
    ctx.asat.pushPocketsIfChanged();
    assert.equal(sent, 1);
    ctx.$gameParty._items = { 1: 2 };
    ctx.asat.pushPocketsIfChanged();
    assert.equal(sent, 2);
    members[1].equips = () => [it.stick, it.hat];
    ctx.asat.pushPocketsIfChanged();
    assert.equal(sent, 3);
});

/** setup() plus what using an item needs: the map, sounds, the game's Game_Action rules. */
function setupUse() {
    const t = setup();
    const { ctx, it } = t;
    class Scene_Map {}
    const reports = [], sounds = [];
    let running = false;
    class Game_Action {
        constructor(user) { this.user = user; }
        setItemObject(item) { this.item = item; }
        isForFriend() { return this.item.scope >= 7; }
        isForUser() { return this.item.scope === 11; }
        isForAll() { return this.item.scope === 8 || this.item.scope === 10; }
        testApply(target) { return target.hp < target.mhp; }
        numRepeats() { return 1; }
        apply(target) { target.hp = Math.min(target.mhp, target.hp + 30); }
        applyGlobal() {}
    }
    Game_Action.EFFECT_COMMON_EVENT = EFFECT_COMMON_EVENT;
    set(ctx, {
        Scene_Map, Game_Action,
        SceneManager: { _scene: new Scene_Map() },
        $gameMap: { isEventRunning: () => running },
        $gameMessage: { isBusy: () => false },
        $gamePlayer: { isTransferring: () => false, refresh() {} },
        $dataItems: { 1: it.apple, 2: it.tonic, 3: it.letter, 4: it.bomb },
        SoundManager: { playUseItem: () => sounds.push("use"), playBuzzer: () => sounds.push("buzz") },
        asatNative: { pocketUsed: (json) => reports.push(JSON.parse(json)) },
    });
    return { ...t, reports, sounds, setRunning: (v) => { running = v; } };
}

test("using an apple on Ana: the best healer uses it, Ana gains HP, the app hears back", () => {
    const { ctx, members, reports, sounds } = setupUse();
    ctx.asat.useItem(1, 1);
    assert.deepEqual(reports, [{ ok: true, item: "Apple", results: [{ name: "Ana", hp: 30 }] }]);
    assert.equal(members[0].hp, 80);
    assert.equal(members[1].used, 1); // Bo has the better pharmacology
    assert.equal(members[0].used, undefined);
    assert.deepEqual(sounds, ["use"]);
});

test("a whole-party item reaches everyone; nobody to help means a buzz and nothing used", () => {
    const { ctx, members, reports, sounds } = setupUse();
    ctx.asat.useItem(2, 0);
    assert.deepEqual(reports[0].results, [{ name: "Ana", hp: 30 }, { name: "Bo", hp: 0 }]);
    members[0].hp = 100;
    ctx.asat.useItem(1, 1); // Ana is fine already
    assert.deepEqual(reports[1], { ok: false, item: "Apple", results: [] });
    assert.deepEqual(sounds, ["use", "buzz"]);
    assert.equal(members[1].used, 1);
});

test("refused: during an event, items that start an event or are for battle, items not owned", () => {
    const { ctx, counts, it, reports, setRunning } = setupUse();
    ctx.asat.useItem(3, 1); // the letter starts an event: only from the game's own menu
    ctx.asat.useItem(4, 1); // the bomb is for battle
    counts.set(it.apple, 0);
    ctx.asat.useItem(1, 1); // none left
    counts.set(it.apple, 3);
    setRunning(true);
    ctx.asat.useItem(1, 1); // a scene is playing
    ctx.asat.useItem(99, 1); // no such item
    assert.deepEqual(reports.map((r) => r.ok), [false, false, false, false, false]);
    assert.equal(reports[4].item, "");
});
