// Optional mods (Mods.kt, PLAN "Mods"). Runs after the game's js/plugins.js and before its
// js/main.js. Does what a mod's own main.js does on Windows (theirs needs NW.js file paths that
// nwcompat doesn't have, so the app never loads it): each ON mod's plugin lists are added to the
// game's $plugins, then known mods get their settings. The plugin files themselves are served
// from the mod's folder by GameWebView.
(function () {
    if (!window.asatMods || typeof $plugins === "undefined") return;
    let info;
    try {
        info = JSON.parse(asatMods.loaderJson());
    } catch (e) {
        console.error("asat-mods: " + e);
        return;
    }
    const entry = (name) => $plugins.find((p) => p.name === name);
    for (const m of info.mods) {
        let added = 0;
        for (const p of m.plugins) {
            if (entry(p.name)) continue;
            $plugins.push(p);
            added++;
        }
        console.log("asat-mods: " + m.name + ": " + added + " plugin(s) added");
    }
    const active = (name) => {
        const p = entry(name);
        return !!(p && p.status);
    };
    // 16x9 Widescreen (Nexus, Sobek061): the whole game at 1120×630, set in YEP_CoreEngine before
    // any plugin loads, exactly as its main.js does.
    if (active("Lev_Widescreen") && active("Lev_WidescreenLayout")) {
        const core = entry("YEP_CoreEngine");
        if (core) {
            core.parameters["Screen Width"] = "1120";
            core.parameters["Screen Height"] = "630";
        }
        window.asatWide = true;
    }
})();
