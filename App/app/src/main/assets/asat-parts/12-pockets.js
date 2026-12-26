// Ayn Stars And Time patches, part 12 of 18: POCKET tab.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3b2. POCKET tab (PLAN step 6, player 2026-12-23) ─────────────────────────────────────────
// What the game's Pockets menu holds, by the game's own code instead of a copy of its rules:
// the categories from Window_ItemCategory.makeCommandList (YEP_X_ItemCategories' order and
// names), each list from Window_ItemList's includes + ALOE's sortPriorityList, both run on a
// stand-in object (no window is made or drawn). Like the game's list: the bag plus the gear the
// party wears (YEP_ItemCore's listEquippedItems, which the game's Pockets runs; found in the
// 0.1.32 test), sorted together.
// Rebuilt and sent (asatNative.pushPockets) only when the bag changes.
asat.pocketsSig = null;
// A description as the game's help window shows it: its own text codes resolved (\v[n] → the
// variable, e.g. "an ally"; names), <br> as a line break; other codes dropped (0.1.33 test: the
// plain strip left "of 's HP.<br>").
asat.descText = (s) => {
    let t = String(s || "").replace(/<br\s*\/?>/gi, "\n");
    try { t = Window_Base.prototype.convertEscapeCharacters.call(Object.create(Window_Base.prototype), t); } catch (e) { return asat.clean(t); }
    return t.replace(/\x1b[A-Za-z]+(\[[^\]]*\])?/g, "").replace(/\x1b./g, "").replace(/[ \t]+/g, " ").trim();
};
asat.usableHere = (it) => !!it && DataManager.isItem(it) && (it.occasion === 0 || it.occasion === 2) &&
    // Items that start a game event when used stay in the game's own menu (player, 2026-12-23).
    !(it.effects || []).some((e) => e.code === Game_Action.EFFECT_COMMON_EVENT);
asat.pockets = () => {
    const cats = [];
    const cmd = Object.create(Window_ItemCategory.prototype);
    cmd._list = [];
    cmd.addCommand = (name, symbol, enabled, ext) => cats.push({ name: name, symbol: symbol, ext: ext === undefined ? null : ext });
    Window_ItemCategory.prototype.makeCommandList.call(cmd);
    const all = $gameParty.allItems();
    return cats.map((c) => {
        const list = Object.create(Window_ItemList.prototype);
        list._category = c.symbol;
        list._ext = c.ext === null ? "none" : c.ext;
        list._data = all.filter((it) => it && list.includes(it));
        if (list.listEquippedItems) list.listEquippedItems();
        if (list.sortPriorityList) list.sortPriorityList();
        return {
            label: asat.clean(c.name),
            items: list._data.filter((it) => it).map((it) => ({
                kind: DataManager.isItem(it) ? "i" : DataManager.isWeapon(it) ? "w" : "a",
                id: it.id,
                name: asat.clean(it.name),
                count: $gameParty.numItems(it),
                // Everyone wearing it, in party order (0.1.36: POCKET's gear lists by person).
                wornBy: $gameParty.members().filter((a) => a.equips().includes(it)).map((a) => a.actorId()),
                worn: $gameParty.members().filter((a) => a.equips().includes(it)).map((a) => a.name()).join(", "),
                icon: it.iconIndex || 0,
                text: asat.descText(it.description),
                // use = what the game's menu would do with it here: "use" (from POCKET),
                // "menu" (only from the game's Pockets: starts an event), "battle", or "".
                use: !DataManager.isItem(it) ? "" : asat.usableHere(it) ? "use" :
                    (it.occasion === 0 || it.occasion === 2) ? "menu" : it.occasion === 1 ? "battle" : "",
                all: DataManager.isItem(it) && [8, 10].includes(it.scope),
            })),
        };
    });
};
asat.pushPocketsIfChanged = () => {
    const sig = JSON.stringify([$gameParty._items, $gameParty._weapons, $gameParty._armors,
        $gameParty.members().map((a) => a.equips().map((e) => e ? e.id : 0))]);
    if (sig === asat.pocketsSig) return;
    asat.pocketsSig = sig;
    asatNative.pushPockets(JSON.stringify(asat.pockets()));
};

// An item from POCKET, the way the game's menu uses it (Scene_ItemBase): user = the movable
// member with the best pharmacology (Scene_ItemBase.user); one member, the whole party, or the
// user by the item's scope; testApply first (the menu's isItemEffectsValid: buzz when nothing
// would change); then useItem (uses it up) + apply per repeat + applyGlobal + the use sound.
// Only on the map while nothing runs. Reports back with asatNative.pocketUsed.
asat.useItem = (id, actorId) => {
    const item = $dataItems[id];
    const report = (ok, results) => {
        asatNative.pocketUsed(JSON.stringify({ ok: ok, item: item ? asat.clean(item.name) : "", results: results || [] }));
        if (!ok) SoundManager.playBuzzer();
    };
    if (!asat.canChangeGear() || !asat.usableHere(item) || !$gameParty.hasItem(item)) return report(false);
    const members = $gameParty.movableMembers();
    let user = members[0];
    for (const m of members) if (m.pha > user.pha) user = m;
    if (!user || !user.canUse(item)) return report(false);
    const action = new Game_Action(user);
    action.setItemObject(item);
    const party = $gameParty.members();
    const targets = !action.isForFriend() ? [] : action.isForUser() ? [user] : action.isForAll() ? party :
        party.filter((a) => a.actorId() === actorId);
    if (!targets.length || !targets.some((t) => action.testApply(t))) return report(false);
    const before = targets.map((t) => t.hp);
    user.useItem(item);
    for (const t of targets) for (let i = 0; i < action.numRepeats(); i++) action.apply(t);
    action.applyGlobal();
    SoundManager.playUseItem();
    $gamePlayer.refresh();
    report(true, targets.map((t, i) => ({ name: t.name(), hp: t.hp - before[i] })));
};
