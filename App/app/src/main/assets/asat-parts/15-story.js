// Ayn Stars And Time patches, part 15 of 18: Story scenes, long talks, what counts as playing.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3c. Story scenes: a quiet 2nd screen (comfort) ───────────────────────────
// A scene the game plays by itself: the main interpreter runs an autorun event, or a common
// event started by the game (event id 0). Talking to someone (action-button events) doesn't
// count. The app adds a short delay both ways, so quick events don't flash the screen.
// The trigger is taken when the event STARTS (_asatTrigger): an autorun event often flips a
// switch mid-scene, which moves the event to another page with another trigger while the
// scene keeps playing; the event's current trigger would then say "not a scene".
asat.storyScene = () => {
    if (!(SceneManager._scene instanceof Scene_Map) || !$gameMap.isEventRunning()) return false;
    const i = $gameMap._interpreter;
    if (!i || !i.isRunning()) return false;
    // A common event the menu started (Profile pages, player 2026-12-12: it opened the dialogue
    // screen) is part of the menu, not a scene.
    if (i._asatMenu) return false;
    if (i._eventId === 0) return true;
    if (i._asatTrigger != null) return i._asatTrigger === 3;
    const ev = $gameMap.event(i._eventId);
    return !!ev && ev._trigger === 3;
};

// Long conversations (player, 2026-12-12, like Omori Dual Space 3l): a talk the player started
// counts as a scene once it has 3+ lines: lines already shown in this run of the main event plus
// those certain to come (look-ahead: Show Text at the same or a lower indent after the current
// command, through called common events; a branch only sometimes taken sits deeper and doesn't
// count). So a long talk is known at its first line, and 1–2 line chatter keeps the normal screen.
asat.LONG_LINES = 3;
asat.runLines = { seq: -1, n: 0 };
asat.countAhead = (list, from, depth) => {
    if (!list || depth > 5) return 0;
    let min = list[from - 1] ? list[from - 1].indent : (list[from] ? list[from].indent : 0);
    let n = 0;
    for (let j = from; j < list.length; j++) {
        const c = list[j];
        if (c.indent < min) min = c.indent;
        if (c.indent !== min) continue;
        if (c.code === 115) break; // Exit Event Processing
        if (c.code === 101) n++;
        else if (c.code === 117 && $dataCommonEvents[c.parameters[0]]) n += asat.countAhead($dataCommonEvents[c.parameters[0]].list, 0, depth + 1);
    }
    return n;
};
asat.linesAhead = () => {
    let n = 0;
    let i = $gameMap._interpreter;
    for (let d = 0; i && d < 20; d++) {
        n += asat.countAhead(i._list, i._index + 1, 0);
        i = i._childInterpreter;
    }
    return n;
};
asat.longTalk = () => {
    if (!(SceneManager._scene instanceof Scene_Map)) return false;
    const i = $gameMap._interpreter;
    if (!i || !i.isRunning() || i._asatMenu) return false;
    const shown = asat.runLines.seq === asat.runSeq ? asat.runLines.n : 0;
    return shown > 0 && shown + asat.linesAhead() >= asat.LONG_LINES;
};

// Pre-title splash map (HIME_PreTitleEvents), title, game over: no game to show yet. After the
// splash map, $gameMap still holds that map, so mapId > 0 alone doesn't mean "playing".
// asat.started: a game was started from the title (New Game or a loaded save), so OPTIONS
// opened from the title doesn't count as playing (it showed the splash map's MAP tab, 0.0.7 test).
asat.started = false;
asat.playing = () => {
    const s = SceneManager._scene;
    if (!asat.started || !s || s instanceof Scene_Title || s instanceof Scene_Gameover) return false;
    if (window.Scene_AsatAchievements && s instanceof window.Scene_AsatAchievements) return false;
    return !(window.Scene_PretitleMap && s instanceof window.Scene_PretitleMap);
};

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-story",
    patch: () => {
        const titleStart = Scene_Title.prototype.start;
        Scene_Title.prototype.start = function () {
            asat.started = false;
            return titleStart.apply(this, arguments);
        };
        const newGame = Scene_Title.prototype.commandNewGame;
        Scene_Title.prototype.commandNewGame = function () {
            asat.started = true;
            return newGame.apply(this, arguments);
        };
        const loadGame = DataManager.loadGame;
        DataManager.loadGame = function () {
            const ok = loadGame.apply(this, arguments);
            if (ok) asat.started = true;
            return ok;
        };
        const setup = Game_Interpreter.prototype.setup;
        Game_Interpreter.prototype.setup = function (list, eventId) {
            setup.apply(this, arguments);
            const ev = eventId > 0 && $gameMap && $gameMap.mapId() === this._mapId ? $gameMap.event(eventId) : null;
            this._asatTrigger = ev ? ev._trigger : null;
            // The common event the menu just reserved (see reserveCommonEvent below).
            const menuCE = $gameTemp && $gameTemp._asatMenuCE;
            this._asatMenu = !eventId && !!menuCE && !!$dataCommonEvents[menuCE] && list === $dataCommonEvents[menuCE].list;
            if (this._asatMenu) $gameTemp._asatMenuCE = 0;
        };
        const reserve = Game_Temp.prototype.reserveCommonEvent;
        Game_Temp.prototype.reserveCommonEvent = function (id) {
            this._asatMenuCE = SceneManager._scene instanceof Scene_MenuBase ? id : 0;
            return reserve.apply(this, arguments);
        };
    },
});
