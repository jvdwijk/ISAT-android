// Ayn Stars And Time patches, part 11 of 18: Party card and gear.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3b. Party card + gear (feature 5) ────────────────────────────────────────
// Level, HP, stats, and the equipment slots the way the game's equip menu works. A slot is
// only listed once something is in it or something owned fits it, so a slot the story hasn't
// introduced yet stays hidden. Changes go through Game_Actor.changeEquip (the game's rules:
// fixed / sealed slots, items traded with the bag) and only when the player is free on the map.
asat.PARAMS = [0, 2, 3, 6, 7]; // Max HP, Attack, Defense, Atk.Speed, Luck ($dataSystem.terms.params)

asat.itemInfo = (it) => it ? {
    kind: DataManager.isWeapon(it) ? "w" : "a", id: it.id, name: asat.clean(it.name), icon: it.iconIndex,
    text: asat.clean(it.description).replace(/\s+/g, " "),
} : null;

asat.canChangeGear = () => SceneManager._scene instanceof Scene_Map && !$gameMap.isEventRunning() &&
    !$gameMessage.isBusy() && !$gamePlayer.isTransferring();

// The big portrait the game's own menu shows for this actor right now (MOG_SceneMenu's
// loadMenusFaces3 picks the folder from the game's state). We ask that function for its path
// by briefly catching loadBitmap, so the art always matches what the game itself would show.
asat._artCache = {};
asat.menuArt = (id) => {
    // The prologue's menu (SRD_AltMenuScreen_BustIcons) has one portrait per actor, from its notes.
    if (!ImageManager.loadMenusFaces3) {
        const note = /<Menu\s*Bust\s*:\s*(.*?)\s*>/i.exec(($dataActors[id] || {}).note || "");
        return note ? "img/SumRndmDde/menu/" + note[1] : "";
    }
    const key = id + ":" + $gameVariables.value(2);
    if (key in asat._artCache) return asat._artCache[key];
    let path = "";
    const orig = ImageManager.loadBitmap;
    try {
        ImageManager.loadBitmap = function (folder, name) { path = folder + name; return null; };
        ImageManager.loadMenusFaces3("Actor_" + id);
    } catch (e) { path = ""; } finally { ImageManager.loadBitmap = orig; }
    return (asat._artCache[key] = path);
};

asat.party = () => $gameParty.members().map((a) => ({
    actorId: a.actorId(),
    art: asat.menuArt(a.actorId()),
    name: a.name(),
    level: a.level,
    hp: a.hp,
    mhp: a.mhp,
    dead: a.isDead(),
    toNext: a.isMaxLevel() ? 0 : a.nextRequiredExp(),
    // The 5th member doesn't fight (not in battleMembers): the game shows them as a fun extra.
    extra: !a.isBattleMember(),
    params: asat.PARAMS.map((p) => a.param(p)),
    slots: a.equipSlots().map((etype, slot) => {
        const cur = a.equips()[slot];
        const opts = $gameParty.equipItems().filter((it) => it.etypeId === etype && a.canEquip(it));
        if (!cur && !opts.length) return null;
        return {
            slot: slot, label: asat.clean($dataSystem.equipTypes[etype]),
            item: asat.itemInfo(cur), options: opts.map(asat.itemInfo), locked: !a.isEquipChangeOk(slot),
        };
    }).filter((s) => s),
}));

asat.paramNames = () => asat.PARAMS.map((p) => asat.clean($dataSystem.terms.params[p]));

asat.gearItem = (kind, id) => id <= 0 ? null : kind === "w" ? $dataWeapons[id] : $dataArmors[id];

/** Stats the actor would have with that item in that slot (the equip menu's preview). */
asat.previewEquip = (actorId, slot, kind, id) => {
    const a = $gameActors.actor(actorId);
    if (!a) return;
    const tmp = JsonEx.makeDeepCopy(a);
    tmp.forceChangeEquip(slot, asat.gearItem(kind, id));
    asat.equipPreview = { actorId: actorId, slot: slot, kind: kind, id: id, params: asat.PARAMS.map((p) => tmp.param(p)) };
};

asat.equip = (actorId, slot, kind, id) => {
    const a = $gameActors.actor(actorId);
    if (!a || !asat.canChangeGear() || !a.isEquipChangeOk(slot)) { SoundManager.playBuzzer(); return; }
    const item = asat.gearItem(kind, id);
    if (item && (!a.canEquip(item) || !$gameParty.hasItem(item))) { SoundManager.playBuzzer(); return; }
    a.changeEquip(slot, item);
    SoundManager.playEquip();
    asat.equipPreview = null;
};
