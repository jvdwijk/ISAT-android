// The state push (asat-parts 2, patch asat-state): every 250 ms the bottom screen gets the game's
// state when it changed. And the asat-story patch that decides when a game is being played.
// The helpers the push calls (party, battleState, markers, …) have their own tests; here they
// are stand-ins, so these tests are about the push itself: when, what, and failing parts.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

class Scene_Boot {}
class Scene_Title {}
class Scene_Gameover {}
class Scene_Map {}
class Scene_Battle {}

/** A loaded game on the map, the push patch on; `tick()` runs one 250 ms step. */
function setup({ bridge = true } = {}) {
    let tick = null;
    const pushes = [], backlogs = [], warnings = [];
    const ctx = load({
        setInterval: (fn, ms) => { tick = fn; return ms; },
        console: { ...console, warn: (m) => warnings.push(m), log() {} },
    });
    const world = { inBattle: false, mapId: 5, busy: false };
    set(ctx, {
        Scene_Boot, Scene_Title, Scene_Gameover, Scene_Map, Scene_Battle,
        SceneManager: { _scene: new Scene_Map() },
        $gameParty: { inBattle: () => world.inBattle, gold: () => 42 },
        $gameMap: { mapId: () => world.mapId, _interpreter: null, event: () => null },
        $gamePlayer: { x: 3, y: 4, direction: () => 2 },
        $gameMessage: { isBusy: () => world.busy },
    });
    if (bridge) {
        set(ctx, { asatNative: { push: (json) => pushes.push(JSON.parse(json)), pushBacklog: (json) => backlogs.push(JSON.parse(json)) } });
    }
    const { asat } = ctx;
    const calls = { map: 0, pockets: 0 };
    Object.assign(asat, {
        started: true,
        battleState: () => (world.inBattle ? { turn: 1 } : null),
        storyScene: () => false,
        longTalk: () => false,
        pushMapIfChanged: () => { calls.map++; },
        pushPocketsIfChanged: () => { calls.pockets++; },
        markers: () => [[1, 1, "save"]],
        party: () => [{ name: "Ana" }],
        paramNames: () => ["Max HP"],
        canChangeGear: () => true,
    });
    patch(ctx, "asat-state");
    return { ctx, asat, world, pushes, backlogs, warnings, calls, tick: () => tick && tick(), hasTimer: () => !!tick };
}

test("without the app's bridge (a desktop browser) nothing runs", () => {
    const t = setup({ bridge: false });
    assert.equal(t.hasTimer(), false);
});

test("on the map: the scene, options, gold, position, markers, party; map and pockets sent apart", () => {
    const t = setup();
    t.tick();
    const s = t.pushes[0];
    assert.equal(s.scene, "Scene_Map");
    assert.equal(s.inBattle, false);
    assert.deepEqual(s.opts, { scenes: 2, sidePanel: 1, markers: 1, clock: 1 });
    assert.equal(s.gold, 42);
    assert.equal(s.battle, null);
    assert.equal(s.story, false);
    assert.deepEqual(s.player, [3, 4, 2]);
    assert.equal(s.mapId, 5);
    assert.deepEqual(s.marks, [[1, 1, "save"]]);
    assert.deepEqual(s.party, [{ name: "Ana" }]);
    assert.equal(s.canGear, true);
    assert.equal(s.preview, null);
    assert.deepEqual(t.calls, { map: 1, pockets: 1 });
});

test("in battle: the battle state, nothing from the map", () => {
    const t = setup();
    t.world.inBattle = true;
    t.ctx.SceneManager._scene = new Scene_Battle();
    t.tick();
    const s = t.pushes[0];
    assert.deepEqual(s.battle, { turn: 1 });
    assert.equal(s.party, undefined);
    assert.equal(s.player, undefined);
    assert.deepEqual(t.calls, { map: 0, pockets: 0 });
});

test("the same state isn't sent twice; a change is sent on the next tick", () => {
    const t = setup();
    t.tick();
    t.tick();
    assert.equal(t.pushes.length, 1);
    t.ctx.$gamePlayer.x = 9;
    t.tick();
    assert.equal(t.pushes.length, 2);
    assert.deepEqual(t.pushes[1].player, [9, 4, 2]);
});

test("title screen, game over and before a game starts: no game data", () => {
    const t = setup();
    t.ctx.SceneManager._scene = new Scene_Title();
    t.tick();
    assert.equal(t.pushes[0].scene, "Scene_Title");
    assert.equal(t.pushes[0].party, undefined);
    t.ctx.SceneManager._scene = new Scene_Gameover();
    t.tick();
    assert.equal(t.pushes[1].scene, "Scene_Gameover");
    assert.equal(t.pushes[1].party, undefined);
    t.ctx.SceneManager._scene = new Scene_Map();
    t.asat.started = false; // OPTIONS from the title: the splash map is still loaded
    t.tick();
    assert.equal(t.pushes[2].party, undefined);
    t.asat.started = true;
    t.world.mapId = 0; // no map yet
    t.tick();
    assert.equal(t.pushes.length, 3);
});

test("options wait until the saved settings are read (no clock flash at start)", () => {
    const t = setup();
    t.asat.configLoaded = false;
    t.ctx.SceneManager._scene = new Scene_Boot();
    t.tick();
    assert.equal(t.pushes[0].opts, null);
    t.ctx.SceneManager._scene = new Scene_Title(); // past boot: the config has been read
    t.tick();
    assert.deepEqual(t.pushes[1].opts, { scenes: 2, sidePanel: 1, markers: 1, clock: 1 });
});

test("one part failing sends its fallback and the rest; it is logged once", () => {
    const t = setup();
    t.asat.party = () => { throw new Error("odd data"); };
    t.tick();
    t.ctx.$gamePlayer.x = 8;
    t.tick();
    assert.deepEqual(t.pushes.map((s) => s.party), [[], []]);
    assert.equal(t.pushes[1].gold, 42);
    assert.deepEqual(t.warnings, ["asat state part failed: party: Error: odd data"]);
});

test("a suspended page sends nothing; game objects not ready yet are skipped quietly", () => {
    const t = setup();
    t.ctx.document.hidden = true;
    t.tick();
    assert.equal(t.pushes.length, 0);
    t.ctx.document.hidden = false;
    t.ctx.SceneManager = undefined; // boot: not there yet
    assert.doesNotThrow(() => t.tick());
    assert.equal(t.pushes.length, 0);
});

test("Dim When Idle: minutes, and the last activity in 10 s steps", () => {
    const t = setup();
    t.ctx.ConfigManager = { asatDimIdle: 1 };
    t.asat.lastActivity = 1234567;
    t.tick();
    assert.equal(t.pushes[0].dimIdle, 1);
    assert.equal(t.pushes[0].activeAt, 1230000);
    t.asat.lastActivity = 1239999; // same 10 s step: nothing new to send
    t.tick();
    assert.equal(t.pushes.length, 1);
});

test("a new achievement card is sent for 8 s", () => {
    const t = setup();
    t.asat.achUnlock = { seq: 1, at: Date.now(), name: "First Step" };
    t.tick();
    assert.equal(t.pushes[0].achUnlock.name, "First Step");
    t.asat.achUnlock.at = Date.now() - 9000;
    t.tick();
    assert.equal(t.pushes[1].achUnlock, undefined);
});

test("the backlog goes to the app only when it changed", () => {
    const t = setup();
    t.tick();
    t.tick();
    t.asat.backlog = [{ id: 1, text: "Hi." }];
    t.asat.backlogSeq++;
    t.tick();
    assert.deepEqual(t.backlogs, [[], [{ id: 1, text: "Hi." }]]);
});

// ── asat-story ──────────────────────────────────────────────────────────────

/** The asat-story patch on stand-in title, loading, interpreter and menu code. */
function story() {
    const ctx = load();
    class Game_Interpreter { setup() {} }
    class Game_Temp { reserveCommonEvent() {} }
    class Scene_MenuBase {}
    class Scene_Item extends Scene_MenuBase {}
    const titleProto = { start() {}, commandNewGame() {} };
    function SceneTitle() {}
    SceneTitle.prototype = titleProto;
    const world = { loadOk: true };
    set(ctx, {
        Scene_Title: SceneTitle, Game_Interpreter, Game_Temp, Scene_MenuBase,
        DataManager: { loadGame: () => world.loadOk },
        SceneManager: { _scene: null },
        $gameMap: { mapId: () => 5, event: (id) => ({ _trigger: id === 2 ? 3 : 0 }) },
        $dataCommonEvents: [null, { list: ["menu page"] }, { list: ["other"] }],
    });
    patch(ctx, "asat-story");
    set(ctx, { $gameTemp: new Game_Temp() });
    return { ctx, world, Scene_Item, interp: () => { const i = new Game_Interpreter(); i._mapId = 5; return i; } };
}

test("a game counts as started after New Game or a loaded save, not on the title", () => {
    const { ctx, world } = story();
    const title = new ctx.Scene_Title();
    title.commandNewGame();
    assert.equal(ctx.asat.started, true);
    title.start();
    assert.equal(ctx.asat.started, false);
    world.loadOk = false;
    ctx.DataManager.loadGame(1);
    assert.equal(ctx.asat.started, false);
    world.loadOk = true;
    ctx.DataManager.loadGame(1);
    assert.equal(ctx.asat.started, true);
});

test("an event's trigger is kept from when it started; other maps' events don't count", () => {
    const { ctx, interp } = story();
    const auto = interp();
    auto.setup([], 2); // event 2 is an autorun
    assert.equal(auto._asatTrigger, 3);
    const talk = interp();
    talk.setup([], 1);
    assert.equal(talk._asatTrigger, 0);
    const elsewhere = interp();
    elsewhere._mapId = 9;
    elsewhere.setup([], 2);
    assert.equal(elsewhere._asatTrigger, null);
});

test("a common event reserved from the menu is marked as part of the menu, once", () => {
    const { ctx, Scene_Item, interp } = story();
    ctx.SceneManager._scene = new Scene_Item();
    ctx.$gameTemp.reserveCommonEvent(1);
    const fromMenu = interp();
    fromMenu.setup(ctx.$dataCommonEvents[1].list, 0);
    assert.equal(fromMenu._asatMenu, true);
    const again = interp();
    again.setup(ctx.$dataCommonEvents[1].list, 0); // the mark was used up
    assert.equal(again._asatMenu, false);
    ctx.SceneManager._scene = new Scene_Map(); // reserved by the game on the map: a scene
    ctx.$gameTemp.reserveCommonEvent(1);
    const fromMap = interp();
    fromMap.setup(ctx.$dataCommonEvents[1].list, 0);
    assert.equal(fromMap._asatMenu, false);
});
