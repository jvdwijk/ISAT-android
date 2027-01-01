// Ayn Stars And Time patches, part 13 of 18: Dialogue backlog.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3d. Dialogue backlog (Select on the controller; scenes with During Scenes = DIALOGUE) ──
// Port of Omori Dual Space 3e. The text is recorded as the message window DRAWS it
// (processNormalCharacter), so every custom text code ISAT uses (shaking words, macros,
// pauses) is already resolved: only what was on screen ends up here. Speaker = YEP's name box
// (Window_NameBox.refresh, also reached through macros). A line is added when its message
// closes, so the bottom screen never repeats the line that is on the top screen right now.
// Battle log messages (BattleLogToMessage) are left out; battle-event dialogue is kept.
// Memory only, cleared on load / new game, so lines never mix between saves.
asat.backlog = [];
asat.backlogSeq = 0;
asat.BACKLOG_MAX = 60;
asat.msg = null;
asat.conversation = () => {
    if ($gameParty.inBattle()) return "b" + ($gameTroop._troopId || 0) + ":" + ($gameTroop._turnCount || 0);
    const i = $gameMap._interpreter;
    return "m" + $gameMap.mapId() + ":" + (i ? i._eventId : 0) + ":" + (asat.runSeq || 0);
};
asat.commitMessage = () => {
    const m = asat.msg;
    asat.msg = null;
    if (!m || m.skip) return;
    // A portrait code at the very start (\bustClear[0,0] in the "clear" macro) leaves its last
    // number behind as drawn text (seen 2026-12-10: "0(Who …"): drop a leftover run of digits,
    // commas and ] glued to the first real character. "100 coins" (a space after) is untouched.
    // Line breaks the writer put in stay; empty lines don't.
    const text = m.text.replace(/[^\S\n]+/g, " ").replace(/ ?\n[ \n]*/g, "\n").trim().replace(/^[\d,\]]+(?=[^\s\d.,%:\]])/, "");
    if (!text) return;
    // Most ISAT lines show their speaker only as a bust portrait ("X_mood_1[BUST]" in img/faces);
    // the name box is used only for lines without one (checked over all data, 2026-12-09: never
    // both). So the line carries the portrait, and the app draws it like the game did.
    // Portrait lines have no name box (player, 2026-12-10: "the name is missing"): the portrait's
    // one-letter code is the speaker's initial (checked 2026-12-10: each code fits one name). Only
    // party members get a name, so the bottom screen never names someone the game hasn't yet.
    // Some lines show a bust without a face name: the game puts it up itself (Irina_VisualNovelBusts'
    // message bust, e.g. Siffrin's thoughts, 2026-12-14). Then the bust on screen is the portrait.
    if (!m.face) m.face = asat.shownBust();
    const speaker = m.speaker || asat.bustSpeaker(m.face || "");
    const last = asat.backlog[asat.backlog.length - 1];
    if (last && last.text === text && last.speaker === speaker) return;
    asat.backlog.push({ id: ++asat.backlogSeq, conv: m.conv, speaker: speaker, face: m.face || "", icon: m.speaker ? (m.icon || 0) : 0, text: text, self: asat.isSelf(speaker) || asat.isSelfFace(m.face || "") });
    if (asat.backlog.length > asat.BACKLOG_MAX) asat.backlog.shift();
};
/** The message bust the game shows right now ("S_awkward_1[BUST]"), or "". */
asat.shownBust = () => {
    try {
        const b = SceneManager._scene._messageWindow._messageBodyBustSprite;
        const shown = b && b.visible && b.opacity > 0 && !(b._opacityTarget === 0 && b._opacityDuration > 0);
        return shown && /\[BUST\]/i.test(b._bustName || "") ? b._bustName : "";
    } catch (e) { return ""; }
};
/** The player character's lines (actor 1) sit on the right in the app, like a chat's own side. */
asat.isSelf = (speaker) => {
    try { const a = $gameActors.actor(1); return !!speaker && !!a && a.name() === speaker; } catch (e) { return false; }
};
/** The prologue names no speakers: there the portrait tells the player character ("mc_sif_mood_1[BUST]"). */
asat.isSelfFace = (face) => asat.game === "prologue" && /^mc_sif_/i.test(face);
// A face for the app: busts ("X_mood_1[BUST]") are one picture per file; other faces are
// standard sheets of 144 px cells, 4 a row (xxx_battle_1: 4x7, two rows per character), so
// those also carry the cell: "xxx_battle_1#5" (player, 2026-12-13: whole sheet was drawn).
asat.faceRef = () => {
    const name = $gameMessage.faceName();
    if (!name || /\[BUST\]/i.test(name)) return name;
    return name + "#" + $gameMessage.faceIndex();
};
asat.bustSpeaker = (face) => {
    try {
        if (!/\[BUST\]/i.test(face)) return "";
        const code = face.split("_")[0].toLowerCase();
        if (code.length !== 1) return "";
        const names = new Set($gameParty.allMembers().map(a => a.name()).filter(n => n && n.toLowerCase().startsWith(code)));
        return names.size === 1 ? [...names][0] : "";
    } catch (e) { return ""; }
};
asat.clearBacklog = () => {
    asat.backlog = [];
    asat.msg = null;
    asat.backlogSeq++;
};
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-backlog",
    patch: () => {
        const W = Window_Message.prototype;
        const start = W.startMessage;
        W.startMessage = function () {
            try {
                asat.commitMessage(); // one that never got its terminateMessage
                const battleLog = $gameParty.inBattle() && !$gameTroop.isEventRunning();
                // Lines shown in this run of the main event (asat.longTalk).
                if (!$gameParty.inBattle() && $gameMap._interpreter && $gameMap._interpreter.isRunning()) {
                    if (asat.runLines.seq !== asat.runSeq) asat.runLines = { seq: asat.runSeq, n: 0 };
                    asat.runLines.n++;
                }
                asat.msg = { conv: asat.conversation(), speaker: "", text: "", face: asat.faceRef(), skip: battleLog };
            } catch (e) { asat.msg = null; }
            this._asatDrawn = 0;
            this._asatPauseAt = 0;
            return start.apply(this, arguments);
        };
        const drawChar = W.processNormalCharacter;
        // Only the message's own text state: YEP's word wrap measures each word first by running it
        // through drawTextEx with a fresh text state (seen 2026-12-09: every word twice).
        W.processNormalCharacter = function (textState) {
            if (textState && textState === this._textState) {
                if (asat.msg && textState.text) asat.msg.text += textState.text[textState.index] || "";
                this._asatDrawn = (this._asatDrawn || 0) + 1;
            }
            return drawChar.apply(this, arguments);
        };
        const newLine = W.processNewLine;
        W.processNewLine = function (textState) {
            // A real line break stands on "\n"; YEP's word wrap calls this on a space, and the app
            // wraps by itself (player, 2027-01-01: the list of controls ran on as one line).
            if (asat.msg && textState && textState === this._textState) {
                asat.msg.text += textState.text && textState.text[textState.index] === "\n" ? "\n" : " ";
            }
            return newLine.apply(this, arguments);
        };
        // The answer picked in a choice list (player, 2026-12-12: the talk after it is about it).
        // The question is committed first, so the answer comes after it; a cancel adds nothing.
        const onChoice = Game_Message.prototype.onChoice;
        Game_Message.prototype.onChoice = function (n) {
            try {
                // ALOE_ConditionalChoices passes n as the index in the FULL list (hidden choices
                // included) and keeps that list in $gameTemp._originalChoices; the game's own
                // recorder reads it the same way (player, 2026-12-14: an answer after a hidden one
                // was missing from the backlog).
                const all = ($gameTemp && $gameTemp._originalChoices) || this._choices;
                const label = n >= 0 && all ? all[n] : null;
                if (label != null && !$gameParty.inBattle()) {
                    asat.commitMessage();
                    // Variables / names / macros resolved the way the game draws them, then codes stripped.
                    const win = SceneManager._scene && SceneManager._scene._messageWindow;
                    // ALOE_ConditionalChoices: "<<v[1] > 1>>" etc. say when a choice shows; never drawn.
                    let raw = String(label).replace(/<<[\s\S]*?>>/g, "");
                    try { if (win) raw = win.convertEscapeCharacters(raw); } catch (e) {}
                    const text = asat.clean(raw.replace(/\x1b/g, "\\")).replace(/\s+/g, " ").trim();
                    if (text) {
                        // The portrait the game shows with the choice (Siffrin's bust, 2026-12-14), if any.
                        const face = asat.shownBust();
                        asat.backlog.push({ id: ++asat.backlogSeq, conv: asat.conversation(), speaker: "", face: face, text: text, choice: true });
                        if (asat.backlog.length > asat.BACKLOG_MAX) asat.backlog.shift();
                    }
                }
            } catch (e) {}
            return onChoice.apply(this, arguments);
        };
        const terminate = W.terminateMessage;
        W.terminateMessage = function () {
            try { asat.commitMessage(); } catch (e) {}
            return terminate.apply(this, arguments);
        };
        if (window.Window_NameBox) {
            const refresh = Window_NameBox.prototype.refresh;
            Window_NameBox.prototype.refresh = function (text) {
                if (asat.msg) {
                    const raw = String(text || "").replace(/\x1b/g, "\\");
                    asat.msg.speaker = asat.clean(raw);
                    // Some speakers get a small icon in the name box instead of a portrait
                    // ("\c[6]\i[153]  NAME", seen 2026-12-12): keep the IconSet index for the app.
                    const ic = raw.match(/\\i\[(\d+)\]/i);
                    asat.msg.icon = ic ? Number(ic[1]) : 0;
                }
                return refresh.apply(this, arguments);
            };
        }
        // A new run of the map interpreter = a new conversation (divider on the bottom screen).
        const setup = Game_Interpreter.prototype.setup;
        Game_Interpreter.prototype.setup = function () {
            if ($gameMap && this === $gameMap._interpreter) asat.runSeq = (asat.runSeq || 0) + 1;
            return setup.apply(this, arguments);
        };
        const load = DataManager.loadGame;
        DataManager.loadGame = function () {
            const ok = load.apply(this, arguments);
            if (ok) asat.clearBacklog();
            return ok;
        };
        const newGame = DataManager.setupNewGame;
        DataManager.setupNewGame = function () {
            asat.clearBacklog();
            return newGame.apply(this, arguments);
        };
    },
});
