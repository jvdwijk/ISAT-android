// Ayn Stars And Time patches, part 7 of 18: State helpers, battle timeline, command rows, tapping foes and allies.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 2. State push for the companion screen, every 250 ms when something changed. Raw values
//    only; the app decides what to show. Spoiler rule (PLAN section 2): nothing here may come
//    from variable/switch names or editor map names.

/** Plain text of a name or label: RPG Maker escape codes (\C[n], \I[n], \{ …) removed. */
asat.clean = (s) => String(s || "").replace(/\\[A-Za-z]+(\[[^\]]*\])?/g, "").replace(/\\./g, "").trim();

// ── 2a. Battle: matchups — removed in 0.0.24 ────────────────────────────────
// (Player, 2026-12-13: the game wants you to read a foe's type from how it looks, so the
// bottom screen no longer shows weak spots or damage rates.)

// ── 2b. Battle: turn timeline (feature 2) ────────────────────────────────────
// YEP X_BattleSysATB: each tick a battler's gauge (_atbSpeed) grows by atbSpeedTick() until it
// reaches BattleManager.atbTarget(); then it acts (after a charge, for skills that have one).
// Ticks left = what's missing ÷ gain per tick. Later turns add a full gauge each. Only the
// order is shown, not times. Gauges not started yet (atbRate() would start them) count as empty.
asat.timeline = (party, enemies) => {
    if (!BattleManager.isATB || !BattleManager.isATB()) return [];
    const target = BattleManager.atbTarget();
    const acting = BattleManager.actor ? BattleManager.actor() : null;
    const out = [];
    const add = (b, kind, id, name) => {
        if (!b.isAlive() || !b.canMove()) return;
        const tick = Math.max(1e-6, b.atbSpeedTick());
        let eta;
        if (b === acting) eta = -1; // choosing right now
        else if (b.isATBCharging && b.isATBCharging()) eta = Math.max(0, b.atbChargeDenom() - (b._atbCharge || 0)) / tick;
        else eta = Math.max(0, target - (b._atbSpeed || 0)) / tick;
        for (let k = 0; k < 3; k++) out.push({ kind: kind, id: id, name: name, eta: eta + k * (target / tick) });
    };
    party.forEach((a) => add(a, "actor", a.actorId(), a.name()));
    enemies.forEach((e) => add(e, "enemy", e.index(), asat.clean(e.name())));
    out.sort((x, y) => x.eta - y.eta);
    return out.slice(0, 8).map((t) => ({ kind: t.kind, id: t.id, name: t.name, now: t.eta < 0 }));
};

// ── 2c. Battle: touch commands (feature 3) ───────────────────────────────────
// Whatever the game is asking for right now, as a list the 2nd screen can show: the party
// command (fight / escape), the acting member's commands, the skill or item list, or a
// target. A tap selects that row in the game's own window and confirms it (processOk), so
// the game's rules (disabled rows, costs, cooldowns) apply as if pressed on the pad.
asat.inputWindows = () => {
    const s = SceneManager._scene;
    if (!(s instanceof Scene_Battle)) return [];
    return [
        ["party", s._partyCommandWindow], ["command", s._actorCommandWindow], ["skill", s._skillWindow],
        ["item", s._itemWindow], ["enemy", s._enemyWindow], ["actor", s._actorWindow],
    ].filter((p) => p[1]);
};

asat.activeInput = () => {
    if (BattleManager._phase !== "input" && !(BattleManager.isATB && BattleManager.isATB())) return null;
    const found = asat.inputWindows().filter((p) => p[1].active && (p[1].isOpen ? p[1].isOpen() : true));
    return found.length ? found[found.length - 1] : null;
};

/** The game's own word for a command whose window row has no stored text. */
asat.commandWord = (symbol) => ({ attack: TextManager.attack, guard: TextManager.guard, skill: TextManager.skill, item: TextManager.item, fight: TextManager.fight, escape: TextManager.escape })[symbol] || symbol;

asat.inputState = () => {
    const p = asat.activeInput();
    if (!p) return null;
    const kind = p[0], w = p[1];
    let rows = [];
    if (kind === "party" || kind === "command") {
        // ISAT's command names hold codes: "\#\i[164]\#\v[317]" (icon + a variable's text), so the
        // window's own conversion first; the icon goes along like the game draws it (2026-12-13).
        rows = w._list.map((c) => {
            const raw = String(w.convertEscapeCharacters ? w.convertEscapeCharacters(c.name || "") : c.name || "").replace(/\x1b/g, "\\");
            const ic = /\\I\[(\d+)\]/i.exec(raw);
            const row = { label: asat.clean(raw) || asat.commandWord(c.symbol), on: !!c.enabled };
            if (ic) row.icon = Number(ic[1]);
            return row;
        });
    } else if (kind === "skill" || kind === "item") {
        rows = (w._data || []).map((it) => it ? {
            label: asat.clean(it.name), on: w.isEnabled(it), icon: it.iconIndex,
            count: kind === "item" ? $gameParty.numItems(it) : undefined,
            // The game's own escape conversion first (\v[n] fills in words like "friends", seen
            // 2026-12-13), then <br> line breaks as spaces, then the leftover codes (icons) out.
            text: asat.clean(String(w.convertEscapeCharacters ? w.convertEscapeCharacters(it.description || "") : it.description || "")
                .replace(/\x1b/g, "\\").replace(/<br\s*\/?>/gi, " ")).replace(/\s+/g, " "),
        } : { label: "", on: false });
    } else if (kind === "enemy") {
        rows = (w._enemies || []).map((e) => ({ label: asat.clean(e.name()), on: true, troop: e.index() }));
    } else if (kind === "actor") {
        rows = $gameParty.battleMembers().map((a) => ({ label: a.name(), on: true }));
    }
    const actor = BattleManager.actor ? BattleManager.actor() : null;
    return {
        kind: kind, rows: rows, index: w.index(), cols: w.maxCols ? w.maxCols() : 1,
        canBack: kind !== "party" && w.isCancelEnabled ? w.isCancelEnabled() : false,
        actor: actor ? actor.name() : "",
    };
};

/** Tap on row `i` of the window the game is asking with (`kind` must still be the active one). */
asat.tapRow = (kind, i) => {
    const p = asat.activeInput();
    if (!p || p[0] !== kind) return;
    const w = p[1];
    if (i < 0 || i >= w.maxItems()) return;
    w.select(i);
    if (w.isCurrentItemEnabled()) w.processOk(); else SoundManager.playBuzzer();
};

/** BACK on the 2nd screen = the game's cancel in the active window. */
asat.tapBack = () => {
    const p = asat.activeInput();
    if (p && p[1].isCancelEnabled()) p[1].processCancel();
};

// The skill and item lists live on the bottom screen (0.0.24, like Omori Dual Space): the game's
// own windows keep working (cursor, input, help text) but are drawn fully transparent on top.
// The help window (the move's description) stays visible. On one screen without room for the
// companion beside the battle, or with Side Panel OFF (asat.ownLists), the game keeps drawing them.
// The engine's WindowLayer first clears the area under every window it draws, also under a see-through
// one. In the prologue the lists sit on top of the party's portraits, which vanished (player,
// 2027-01-01): without _isWindow (read only there) the layer leaves a hidden list's area alone.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-battle-lists",
    patch: () => {
        for (const C of [Window_BattleSkill, Window_BattleItem]) {
            const up = C.prototype.update;
            C.prototype.update = function () {
                up.apply(this, arguments);
                if (!asat.ownLists()) {
                    this._asatHid = true;
                    this.alpha = 0;
                    if (asat.game === "prologue") this._isWindow = false;
                } else if (this._asatHid) {
                    this._asatHid = false;
                    this.alpha = 1;
                    if (asat.game === "prologue") this._isWindow = true;
                }
            };
        }
    },
});

// Tap a foe on the TOP screen to target it (player, 2026-12-20; like Omori Dual Space): one tap =
// select + OK. Only while the game asks for a foe. The game's TouchInput stays dead in our WebView
// (checked 2026-12-20: x, y stay 0 after a tap), so listen for the tap ourselves and handle it on
// the next battle frame. The sprite's place comes from its world position, so it also fits the
// widescreen mod's shifted battles. Overlapping foes: the one whose middle is nearest.
asat.FOE_TAP_PAD = 12;
asat.foeAt = (enemies, x, y) => {
    let best = -1, bestDist = Infinity;
    enemies.forEach((e, i) => {
        const sp = e && e.battler ? e.battler() : null;
        if (!sp || !e.isAlive() || !sp.visible) return;
        const m = sp.worldTransform;
        const w = e.spriteWidth() * Math.abs(m.a), h = e.spriteHeight() * Math.abs(m.d);
        const left = m.tx - w * sp.anchor.x, top = m.ty - h * sp.anchor.y, pad = asat.FOE_TAP_PAD;
        if (x < left - pad || x >= left + w + pad || y < top - pad || y >= top + h + pad) return;
        const dist = Math.hypot(x - (left + w / 2), y - (top + h / 2));
        if (dist < bestDist) { best = i; bestDist = dist; }
    });
    return best;
};
// Tap a party portrait to pick that ally (player, 0.1.37: heals in battle). The portraits are
// one Window_BattleStatusUpgrade per fighter (its _actor); the ally list's rows are
// $gameParty.battleMembers(), so the row is that actor's place there.
// The portraits aren't always direct children of the window layer (player, 0.2.1: after a pick
// on the bottom screen they sat 3 levels deep and a tap found nothing), so search the whole scene.
asat.allyAt = (scene, x, y) => {
    let hit = -1;
    const walk = (o) => {
        for (const w of o.children || []) {
            if (hit >= 0) return;
            if (!w.visible) continue;
            if (w._actor && w.constructor.name === "Window_BattleStatusUpgrade" && w.isOpen && w.isOpen()) {
                const p = w.worldTransform.applyInverse(new PIXI.Point(x, y));
                if (p.x >= 0 && p.y >= 0 && p.x < w.width && p.y < w.height) { hit = $gameParty.battleMembers().indexOf(w._actor); return; }
            }
            walk(w);
        }
    };
    walk(scene);
    return hit;
};
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-tap-foes",
    patch: () => {
        let tap = null;
        document.addEventListener("pointerdown", (e) => {
            if (!(SceneManager._scene instanceof Scene_Battle)) return;
            tap = { x: Graphics.pageToCanvasX(e.pageX), y: Graphics.pageToCanvasY(e.pageY) };
        }, true);
        const update = Scene_Battle.prototype.update;
        Scene_Battle.prototype.update = function () {
            const t = tap;
            tap = null;
            if (t) {
                try {
                    const p = asat.activeInput();
                    const i = p && p[0] === "enemy" ? asat.foeAt(p[1]._enemies || [], t.x, t.y) : -1;
                    if (i >= 0) asat.tapRow("enemy", i);
                    const a = p && p[0] === "actor" ? asat.allyAt(this, t.x, t.y) : -1;
                    if (a >= 0) asat.tapRow("actor", a);
                } catch (e) {}
            }
            return update.apply(this, arguments);
        };
    },
});

asat.battleState = () => {
    if (!$gameParty.inBattle()) return null;
    const party = $gameParty.battleMembers();
    const enemies = $gameTroop.members().filter((e) => e.isAppeared() && e.isAlive());
    return {
        turn: $gameTroop.turnCount(),
        order: asat.timeline(party, enemies),
        input: asat.inputState(),
    };
};
