// Backlog capture (asat-parts 3d, patch asat-backlog): lines are recorded as the message window
// draws them, with the name box speaker, the portrait, chosen answers, and a conversation id;
// cleared on load / new game. A stand-in message window draws text character by character the
// way RPG Maker does. Made-up people and lines only.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch, plain } = require("./harness");

const ESC = "\x1b";

function setup() {
    const ctx = load();
    const calls = [];
    const world = { inBattle: false, troopEvent: false, face: "", faceIndex: 0, running: true, loadOk: true };

    class Window_Message {
        startMessage() { calls.push("start"); }
        processNormalCharacter(ts) { ts.index++; }
        processNewLine(ts) { ts.index++; }
        terminateMessage() { calls.push("terminate"); }
        convertEscapeCharacters(s) { return s.replace(/\\/g, ESC).replace(/\x1bv\[1\]/gi, "a friend"); }
    }
    class Window_NameBox { refresh() { calls.push("namebox"); } }
    class Game_Message { onChoice(n) { calls.push("choice " + n); } }
    class Game_Interpreter { setup() {} isRunning() { return world.running; } }
    const mapInterp = new Game_Interpreter();
    mapInterp._eventId = 7;
    const actors = ["Ana", "Bo", "Cy"].map((n) => ({ name: () => n }));
    const win = new Window_Message();

    set(ctx, {
        Window_Message, Window_NameBox, Game_Message, Game_Interpreter,
        DataManager: { loadGame: () => world.loadOk, setupNewGame() {} },
        SceneManager: { _scene: { _messageWindow: win } },
        $gameParty: { inBattle: () => world.inBattle, allMembers: () => actors },
        $gameTroop: { isEventRunning: () => world.troopEvent, _troopId: 4, _turnCount: 2 },
        $gameMap: { _interpreter: mapInterp, mapId: () => 12 },
        $gameMessage: { faceName: () => world.face, faceIndex: () => world.faceIndex },
        $gameActors: { actor: (id) => actors[id - 1] },
        $gameTemp: {},
    });
    patch(ctx, "asat-backlog");

    /** One message: started, drawn ("\n" = a new line), optionally a name box, then closed. */
    const show = (text, { name, close = true } = {}) => {
        win.startMessage();
        if (name !== undefined) new Window_NameBox().refresh(name);
        win._textState = { text, index: 0 };
        while (win._textState.index < text.length) {
            if (text[win._textState.index] === "\n") win.processNewLine(win._textState);
            else win.processNormalCharacter(win._textState);
        }
        if (close) win.terminateMessage();
    };
    const lines = () => plain(ctx.asat.backlog);
    return { ctx, calls, world, win, mapInterp, show, lines, choose: (choices, n) => {
        const m = new Game_Message();
        m._choices = choices;
        m.onChoice(n);
    } };
}

test("a message is added when it closes, as drawn, with its line breaks", () => {
    const t = setup();
    t.show("Hello\nthere.", { close: false });
    assert.equal(t.lines().length, 0, "not while it's still on the top screen");
    t.win.terminateMessage();
    assert.deepEqual(t.lines().map((l) => l.text), ["Hello\nthere."]);
    assert.deepEqual(t.calls, ["start", "terminate"]); // the game's own methods still run
});

test("line breaks: empty lines and spaces around them go, a word wrap is a space", () => {
    const t = setup();
    t.show("\n One  \n\n two \n");
    assert.equal(t.lines()[0].text, "One\ntwo");
    t.win.startMessage();
    t.win._textState = { text: "a b", index: 0 };
    t.win.processNormalCharacter(t.win._textState);
    t.win.processNewLine(t.win._textState); // YEP wraps on the space
    t.win.processNormalCharacter(t.win._textState);
    t.win.terminateMessage();
    assert.equal(t.lines()[1].text, "a b");
});

test("word wrap measuring a word with its own text state isn't recorded", () => {
    const t = setup();
    t.win.startMessage();
    t.win._textState = { text: "Hi", index: 0 };
    t.win.processNormalCharacter({ text: "Hi", index: 0 }); // YEP measures a word first
    t.win.processNormalCharacter(t.win._textState);
    t.win.processNormalCharacter(t.win._textState);
    t.win.terminateMessage();
    assert.equal(t.lines()[0].text, "Hi");
    assert.equal(t.win._asatDrawn, 2, "auto text counts only the real characters too");
});

test("the name box gives the speaker, and its icon when it has one", () => {
    const t = setup();
    t.show("Over here!", { name: ESC + "c[6]" + ESC + "i[153]  Bo" });
    const [line] = t.lines();
    assert.equal(line.speaker, "Bo");
    assert.equal(line.icon, 153);
    assert.ok(t.calls.includes("namebox"));
});

test("the prologue tells the player character by the portrait, In Stars and Time doesn't", () => {
    const t = setup();
    const say = (face, text) => { t.world.face = face; t.show(text); };
    t.ctx.asat.game = "prologue";
    say("mc_sif_happy_1[BUST]", "Mine.");
    say("mc_bo_happy_1[BUST]", "Theirs.");
    t.ctx.asat.game = "isat";
    say("mc_sif_happy_1[BUST]", "Another game.");
    assert.deepEqual(t.lines().map((l) => l.self), [true, false, false]);
});

test("portraits: a bust goes as its name, a face sheet with its cell", () => {
    const t = setup();
    t.world.face = "A_happy_1[BUST]";
    t.show("Me.");
    t.world.face = "cy_battle_1";
    t.world.faceIndex = 5;
    t.show("Them.");
    const [a, b] = t.lines();
    assert.deepEqual([a.face, a.speaker, a.self], ["A_happy_1[BUST]", "Ana", true]);
    assert.equal(b.face, "cy_battle_1#5");
});

test("a message that never closed is added when the next one starts", () => {
    const t = setup();
    t.show("First.", { close: false });
    t.show("Second.");
    assert.deepEqual(t.lines().map((l) => l.text), ["First.", "Second."]);
});

test("battle log lines are left out, dialogue from a battle event is kept", () => {
    const t = setup();
    t.world.inBattle = true;
    t.show("Ana attacks!");
    t.world.troopEvent = true;
    t.show("Hold on!");
    assert.deepEqual(t.lines().map((l) => [l.text, l.conv]), [["Hold on!", "b4:2"]]);
});

test("a chosen answer follows its question, without ALOE's condition tags", () => {
    const t = setup();
    t.show("Are you coming?", { close: false });
    t.choose(["<<v[3] > 1>>Yes, with \\v[1]", "No"], 0);
    const lines = t.lines();
    assert.deepEqual(lines.map((l) => l.text), ["Are you coming?", "Yes, with a friend"]);
    assert.equal(lines[1].choice, true);
    assert.ok(t.calls.includes("choice 0"));
});

test("with hidden choices the answer is read from the full list; a cancel or a battle adds nothing", () => {
    const t = setup();
    t.ctx.$gameTemp._originalChoices = ["Hidden one", "Shown one"];
    t.choose(["Shown one"], 1);
    t.choose(["Shown one"], -1);
    t.world.inBattle = true;
    t.choose(["Shown one"], 1);
    assert.deepEqual(t.lines().map((l) => l.text), ["Shown one"]);
});

test("a new run of the map's own interpreter starts a new conversation; others don't", () => {
    const t = setup();
    t.mapInterp.setup();
    t.show("One.");
    new t.ctx.Game_Interpreter().setup(); // a parallel event
    t.show("Two.");
    t.mapInterp.setup();
    t.show("Three.");
    const [a, b, c] = t.lines().map((l) => l.conv);
    assert.match(a, /^m12:7:\d+$/);
    assert.equal(a, b);
    assert.notEqual(b, c);
});

test("long talks: lines shown in this run plus those certain to come", () => {
    const t = setup();
    class Scene_Map {}
    set(t.ctx, { Scene_Map, SceneManager: { _scene: new Scene_Map() }, $dataCommonEvents: {} });
    t.mapInterp.setup();
    t.mapInterp._list = [{ code: 101, indent: 0 }, { code: 101, indent: 0 }, { code: 0, indent: 0 }];
    t.mapInterp._index = 0;
    t.show("Line one.");
    assert.equal(t.ctx.asat.longTalk(), false); // 1 shown + 1 ahead
    t.mapInterp._list.splice(1, 0, { code: 101, indent: 0 });
    assert.equal(t.ctx.asat.longTalk(), true); // 1 shown + 2 ahead
    t.mapInterp.setup(); // a new talk starts from zero
    assert.equal(t.ctx.asat.longTalk(), false);
});

test("loading a save or a new game clears the backlog; a failed load keeps it", () => {
    const t = setup();
    t.show("Keep me.");
    t.world.loadOk = false;
    t.ctx.DataManager.loadGame(1);
    assert.equal(t.lines().length, 1);
    t.world.loadOk = true;
    t.ctx.DataManager.loadGame(1);
    assert.equal(t.lines().length, 0);
    t.show("Again.");
    t.ctx.DataManager.setupNewGame();
    assert.equal(t.lines().length, 0);
});
