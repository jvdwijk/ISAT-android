// The dialogue backlog (asat-parts 3d), long talks and story scenes (3c).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, plain } = require("./harness");

/** A context with a party (made-up names) whose first member is the player character. */
function withParty(names = ["Ana", "Bo", "Cy"]) {
    const ctx = load();
    const actors = names.map((n) => ({ name: () => n }));
    set(ctx, {
        $gameActors: { actor: (id) => actors[id - 1] },
        $gameParty: { allMembers: () => actors },
    });
    return ctx;
}

/** Commits one message and returns the backlog's last line. */
function say(ctx, msg) {
    ctx.asat.msg = { conv: "m1:1:1", ...msg };
    ctx.asat.commitMessage();
    return plain(ctx.asat.backlog[ctx.asat.backlog.length - 1] || null);
}

test("a line keeps its text and line breaks with spaces tidied; a name box speaker gets its icon", () => {
    const ctx = withParty();
    const line = say(ctx, { text: "  Hello\n  there  ", speaker: "Bo", icon: 5 });
    assert.equal(line.text, "Hello\nthere");
    assert.equal(line.speaker, "Bo");
    assert.equal(line.icon, 5);
    assert.equal(line.self, false);
});

test("a portrait code's leftover digits are dropped, a real number is kept", () => {
    const ctx = withParty();
    assert.equal(say(ctx, { text: "0,0](What?" }).text, "(What?");
    assert.equal(say(ctx, { text: "100 coins, please." }).text, "100 coins, please.");
    assert.equal(say(ctx, { text: "3.5 times" }).text, "3.5 times");
});

test("bust portraits name the speaker by initial, only when one party member fits", () => {
    const ctx = withParty(["Ana", "Bo", "Bee"]);
    const mine = say(ctx, { text: "Me again.", face: "A_happy_1[BUST]" });
    assert.equal(mine.speaker, "Ana");
    assert.equal(mine.self, true);
    assert.equal(mine.icon, 0);
    assert.equal(say(ctx, { text: "Who?", face: "B_sad_1[BUST]" }).speaker, "");
    assert.equal(say(ctx, { text: "Sheet face.", face: "ana_battle_1#5" }).speaker, "");
    assert.equal(say(ctx, { text: "Stranger.", face: "Zed_1[BUST]" }).speaker, "");
});

test("repeats, skipped and empty messages are not added; the backlog keeps the last 60", () => {
    const ctx = withParty();
    say(ctx, { text: "Once.", speaker: "Bo" });
    say(ctx, { text: "Once.", speaker: "Bo" });
    say(ctx, { text: "Battle log.", skip: true });
    say(ctx, { text: "   " });
    assert.deepEqual(plain(ctx.asat.backlog.map((l) => l.text)), ["Once."]);
    for (let i = 0; i < 70; i++) say(ctx, { text: "Line " + i });
    assert.equal(ctx.asat.backlog.length, 60);
    assert.equal(ctx.asat.backlog[0].text, "Line 10");
    const before = ctx.asat.backlogSeq;
    ctx.asat.clearBacklog();
    assert.equal(ctx.asat.backlog.length, 0);
    assert.ok(ctx.asat.backlogSeq > before, "the app must see the clear as a change");
});

test("countAhead: Show Text at the same or a lower indent counts, a branch doesn't, Exit stops", () => {
    const ctx = load();
    set(ctx, { $dataCommonEvents: { 4: { list: [{ code: 101, indent: 0 }, { code: 101, indent: 0 }] } } });
    const list = [
        { code: 101, indent: 0 }, // current
        { code: 101, indent: 0 }, // 1
        { code: 111, indent: 0 },
        { code: 101, indent: 1 }, // inside a branch: maybe
        { code: 412, indent: 0 },
        { code: 117, indent: 0, parameters: [4] }, // 2 more
        { code: 115, indent: 0 }, // exit
        { code: 101, indent: 0 },
    ];
    assert.equal(ctx.asat.countAhead(list, 1, 0), 3);
    // Inside a branch: its rest, then the lines after the branch.
    assert.equal(ctx.asat.countAhead(list, 4, 0), 2);
    assert.equal(ctx.asat.countAhead(null, 0, 0), 0);
});

test("countAhead follows a common event that calls itself only so deep", () => {
    const ctx = load();
    set(ctx, { $dataCommonEvents: { 9: { list: [{ code: 101, indent: 0 }, { code: 117, indent: 0, parameters: [9] }] } } });
    // One line per level, levels 1 to 5; level 6 is cut off.
    assert.equal(ctx.asat.countAhead([{ code: 117, indent: 0, parameters: [9] }], 0, 0), 5);
});

test("storyScene: autorun events and game-started common events count, talking to someone and menus don't", () => {
    const ctx = load();
    class Scene_Map {}
    const interp = { isRunning: () => true, _eventId: 3 };
    let trigger = 3;
    set(ctx, {
        Scene_Map, SceneManager: { _scene: new Scene_Map() },
        $gameMap: { isEventRunning: () => true, _interpreter: interp, event: () => ({ _trigger: trigger }) },
    });
    assert.equal(ctx.asat.storyScene(), true);
    trigger = 0; // action button
    assert.equal(ctx.asat.storyScene(), false);
    interp._asatTrigger = 3; // started as autorun, then moved to another page
    assert.equal(ctx.asat.storyScene(), true);
    interp._eventId = 0; // a common event the game started
    assert.equal(ctx.asat.storyScene(), true);
    interp._asatMenu = true; // ...from the menu
    assert.equal(ctx.asat.storyScene(), false);
    set(ctx, { SceneManager: { _scene: {} } });
    assert.equal(ctx.asat.storyScene(), false);
});
