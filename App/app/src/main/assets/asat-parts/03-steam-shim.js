// Ayn Stars And Time patches, part 3 of 18: The greenworks calls ISAT's Steam plugin needs.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1c. Steam calls nwcompat's greenworks shim (node/greenworks.js) doesn't have. ISAT's
//     OrangeGreenworks calls getSteamId() right after initAPI() succeeds; the missing function
//     threw while the plugin loaded (2026-12-06) and the rest of the plugin never ran. Filled
//     with offline answers; achievements stay nwcompat's own (local, in www/save/nwcompat.json).
//     Runs now (top level), before the game's plugins load.
try {
    const gw = require("./greenworks");
    const add = (name, fn) => { if (typeof gw[name] !== "function") gw[name] = fn; };
    add("getSteamId", () => ({ screenName: "Thor", steamId: "0", accountId: 0, isValid: () => true }));
    // Checked by OrangeGreenworks before every unlock; missing until 0.1.6, so each unlock threw
    // (YEP_CoreEngine only logs script call errors) and nothing was ever recorded.
    add("isSteamRunning", () => true);
    add("getCurrentUILanguage", () => "english");
    add("getCurrentGameLanguage", () => "english");
    add("isGameOverlayEnabled", () => false);
    add("activateGameOverlay", () => {});
    add("activateGameOverlayToWebPage", () => {});
    add("getDLCCount", () => 0);
    add("isDLCInstalled", () => false);
    add("installDLC", () => {});
    add("uninstallDLC", () => {});
    add("getStatInt", () => 0);
    add("getStatFloat", () => 0);
    add("setStat", () => true);
    add("storeStats", (ok) => { if (ok) ok(); });
    add("isCloudEnabled", () => false);
    add("isCloudEnabledForUser", () => false);
    add("enableCloud", () => {});
    add("getFriendCount", () => 0);
    add("isSubscribedApp", () => true);
    add("clearAchievement", (id, ok) => { if (ok) ok(); });
    if (!gw.FriendFlags) gw.FriendFlags = { None: 0, Immediate: 4, All: 0xffff };
    // Unlocks (4a): one the Steam account already has is recorded quietly; a new one gets
    // a card on the 2nd screen (with Steam's name and icon when known), a rumble, and goes to Steam when the player signed in there.
    const activate = gw.activateAchievement;
    gw.activateAchievement = function (id, ok, err) {
        const saved = window.nwcompat && nwcompat.savedData && nwcompat.savedData.achievements;
        if (!saved || saved[id] === true || !window.asatNative) return activate.apply(this, arguments);
        const data = asat.achievements();
        const item = data.list.find((a) => a.id === id);
        if (item && item.steamAt > 0) {
            saved[id] = true;
            nwcompat.saveData();
            console.log("asat: achievement already on Steam, recorded quietly");
            if (ok) ok(true);
            return;
        }
        const r = activate.apply(this, arguments);
        if (saved[id] === true) {
            asat.achUnlock = {
                seq: (asat.achUnlock ? asat.achUnlock.seq : 0) + 1, at: Date.now(),
                name: item ? item.name : id, desc: item ? item.desc : "", icon: item ? item.icon : "",
                steam: data.signedIn ? 0 : 2,
            };
            asat.rumble(180, 200);
            try { asatNative.achievementUnlocked(); } catch (e) {}
        }
        return r;
    };
} catch (e) {
    console.warn("asat: greenworks shim not extended", e);
}
// No popup on the top screen (player, 2026-12-15): the card on the 2nd screen is enough.
// nwcompat still adds an element and removes it by id after 5 s, so hand it an empty, hidden one.
if (window.nwcompat) {
    nwcompat.createAchievementElement = function (name, description, icon, id) {
        const el = document.createElement("div");
        el.id = id;
        el.style.display = "none";
        return el;
    };
}
