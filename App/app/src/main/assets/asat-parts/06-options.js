// Ayn Stars And Time patches, part 6 of 18: Our entries in the game's OPTIONS.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1e. Our own entries in the game's OPTIONS (rule from Omori Dual Space: everything we add can
//     be turned off). ISAT's menu is YEP_OptionsCore: categories in Yanfly.Param.OptionsCategories,
//     each option a set of code strings the plugin evals (JSON-encoded, like the plugin
//     parameters). Our category "Thor" (speech-bubble icon 7; "Dual Screen" didn't fit the 240 px
//     column) sits before Controls; values are stored in the
//     game's own config.rpgsave under our symbols (the PC game ignores them).
//     second: about the 2nd screen, so not shown on a device with one screen; one: the reverse.
asat.OPTIONS = [
    { symbol: "asatCompanion", one: true, name: "Side Panel", values: ["OFF", "ON"], def: 1,
        help: "The companion beside the game. OFF: only the game, with its own battle lists." },
    { symbol: "asatScenes", second: true, name: "During Scenes", values: ["MAP", "STAR", "DIALOGUE"], def: 2,
        help: "Bottom screen during scenes: the map, a calm star, or the dialogue so far." },
    { symbol: "asatAutoText", name: "Auto Text", values: ["OFF", "SLOW", "NORMAL", "FAST"], def: 0,
        help: "Dialogue moves on by itself after a reading pause. Choices always wait for you." },
    { symbol: "asatFastSpeed", name: "R2 Speed", values: ["x1.5", "x2", "x3", "x4"], def: 1,
        help: "How fast R2 fast forward runs. Tapping the speed badge changes it too." },
    { symbol: "asatMarkers", name: "Map Markers", values: ["OFF", "ON"], def: 1,
        help: "Save points and people to talk to on the map, only where you've been." },
    { symbol: "asatClock", name: "Clock", values: ["OFF", "ON"], def: 1,
        help: "Time and battery in the bar left of the picture." },
    { symbol: "asatSidebars", name: "Side Bars", values: ["BLUR", "STARS"], def: 1, // STARS: player's pick, 2026-12-14
        help: "Beside the picture: a blurred, darkened copy of the game, or a starry night sky." },
    { symbol: "asatRumble", name: "Rumble", values: ["OFF", "LIGHT", "STRONG"], def: 1,
        help: "Rumble on hits, falls in battle, screen shakes and new achievements." },
    { symbol: "asatDimIdle", second: true, name: "Dim When Idle", values: ["OFF", "1 MIN", "5 MIN"], def: 2,
        help: "Bottom screen goes dark after that long without input. Never in battle." },
    // Always ON and not in the menu since 0.1.36 (player): a stored OFF is ignored.
    { symbol: "asatTouch", name: "Touch", values: ["OFF", "ON"], def: 1, hidden: true,
        help: "Tap menus, choices and text on the top screen. Tap outside a menu to go back." },
];
asat.optionDef = (symbol) => asat.OPTIONS.find((o) => o.symbol === symbol);
/** True once ConfigManager has applied the saved settings (or found none). */
asat.configLoaded = false;
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-config-loaded",
    patch: () => {
        const apply = ConfigManager.applyData;
        ConfigManager.applyData = function () {
            const r = apply.apply(this, arguments);
            asat.configLoaded = true;
            return r;
        };
    },
});
/** Current value index of one of our options (its default until the config is read). */
asat.option = (symbol) => {
    const o = asat.optionDef(symbol);
    if (o && o.hidden) return o.def;
    const v = typeof ConfigManager !== "undefined" ? ConfigManager[symbol] : undefined;
    return typeof v === "number" && o && v >= 0 && v < o.values.length ? v : o ? o.def : 0;
};
/** One screen: does the game draw its own battle lists? (Too narrow for the companion, or it's OFF.) */
asat.ownLists = () => asat.oneScreen === 2 || (asat.oneScreen === 1 && !asat.option("asatCompanion"));
asat.stepOption = (win, symbol, delta, wrap) => {
    const o = asat.optionDef(symbol);
    const n = o.values.length;
    const old = asat.option(symbol);
    const v = wrap ? (old + delta + n) % n : Math.max(0, Math.min(n - 1, old + delta));
    if (v === old) return;
    ConfigManager[symbol] = v;
    win.redrawItem(win.findSymbol(symbol));
    SoundManager.playCursor();
};
/** Value column: both words for two-value options (the current one bright), else ◀ VALUE ▶. */
asat.drawOption = (win, index, symbol) => {
    const o = asat.optionDef(symbol);
    const rect = win.itemRectForText(index);
    const sw = win.statusWidth();
    const tw = rect.width - sw;
    win.resetTextColor();
    win.changePaintOpacity(true);
    win.drawOptionsName(index);
    const v = asat.option(symbol);
    if (o.values.length === 2) {
        const half = sw / 2;
        for (let i = 0; i < 2; i++) {
            win.changePaintOpacity(i === v);
            win.drawText(o.values[i], tw + half * i, rect.y, half, "center");
        }
        win.changePaintOpacity(true);
    } else {
        win.drawText((v > 0 ? "◀ " : "  ") + o.values[v] + (v < o.values.length - 1 ? " ▶" : "  "), tw, rect.y, sw, "center");
    }
};
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-options",
    patch: () => {
        if (!window.Yanfly || !Yanfly.Param || !Array.isArray(Yanfly.Param.OptionsCategories)) {
            console.warn("asat: YEP_OptionsCore not found, no Dual Screen options");
            return;
        }
        const js = (code) => JSON.stringify(code);
        const entry = (o) => ({
            Name: "\\i[70]" + o.name,
            HelpDesc: js("<wordwrap>" + o.help),
            Symbol: o.symbol,
            ShowHide: js(o.second ? "show = !asat.oneScreen;" : o.one ? "show = !!asat.oneScreen;" : "show = true;"),
            Enable: js("enabled = true;"),
            Ext: js("ext = 0;"),
            MakeCommandCode: js("this.addCommand(name, symbol, enabled, ext);"),
            DrawItemCode: js("asat.drawOption(this, index, symbol);"),
            ProcessOkCode: js("asat.stepOption(this, this.commandSymbol(this.index()), 1, true);"),
            CursorRightCode: js("asat.stepOption(this, this.commandSymbol(this.index()), 1, false);"),
            CursorLeftCode: js("asat.stepOption(this, this.commandSymbol(this.index()), -1, false);"),
            DefaultConfigCode: js(""),
            SaveConfigCode: js("config[symbol] = asat.option(symbol);"),
            LoadConfigCode: js("if (typeof config[symbol] === 'number') ConfigManager[symbol] = config[symbol];"),
        });
        const cats = Yanfly.Param.OptionsCategories;
        const category = {
            Name: "\\i[7]Companion", // player, 0.1.37 (was "Thor": one device's name)
            HelpDesc: js("<wordwrap>" + (asat.oneScreen ? "Map markers" : "Bottom screen") + ", fast forward, rumble and other additions from ISAT-android."),
            OptionsList: asat.OPTIONS.filter((o) => !o.hidden).map(entry),
        };
        // The game's Fullscreen switch (General): our picture is always full screen (player, 0.1.36).
        for (const c of cats) for (const o of c.OptionsList || []) {
            if (o && o.Symbol === "fullscreen") o.ShowHide = js("show = false;");
        }
        const controls = cats.findIndex((c) => /Controls/i.test(String(c.Name)));
        cats.splice(controls >= 0 ? controls : cats.length, 0, category);
        for (const o of asat.OPTIONS) {
            Yanfly.Param.OptionsSymbols[o.symbol] = {
                SaveConfigCode: js("config[symbol] = asat.option(symbol);"),
                LoadConfigCode: js("if (typeof config[symbol] === 'number') ConfigManager[symbol] = config[symbol];"),
            };
        }
        // The config may already have been read before this patch ran: read our values now, so
        // the next save can't overwrite them with defaults.
        try {
            const raw = StorageManager.load(-1);
            const config = raw ? JSON.parse(raw) : {};
            for (const o of asat.OPTIONS) if (typeof config[o.symbol] === "number") ConfigManager[o.symbol] = config[o.symbol];
        } catch (e) {
            console.warn("asat: config not read", e);
        }
    },
});
