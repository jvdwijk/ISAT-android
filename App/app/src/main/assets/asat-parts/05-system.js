// Ayn Stars And Time patches, part 5 of 18: Activity, rumble, quitting, sleep, keep the last frame.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1g. The prologue's VE_BasicModule finds its settings by its script's address, which nwcompat
//     replaces (its fix, patches/instarsandtime/loader.js, only runs for In Stars and Time).
if (asat.game === "prologue") {
    nwcompat.patches.push({
        stage: "scriptload",
        target: "common",
        name: "asat-ve-loader",
        scripts: ["VE_BasicModule"],
        patch: (script) => {
            script.source = script.source.replace(/script\.src/g, "script._url");
        },
    });
}

// 1g2. The prologue's title has a link to a store page (YEP_ExternalLinks). In a WebView
//      window.open puts that page in place of the game: leave the entry out and open nothing.
if (asat.game === "prologue") {
    nwcompat.patches.push({
        stage: "onload",
        target: "common",
        name: "asat-no-links",
        patch: () => {
            window.open = () => ({ focus() {}, close() {} });
            const make = Window_TitleCommand.prototype.makeCommandList;
            Window_TitleCommand.prototype.makeCommandList = function () {
                make.apply(this, arguments);
                this._list = this._list.filter((c) => c.symbol !== "homePage");
            };
        },
    });
    // START opens and closes the menu, as in In Stars and Time (the prologue itself only has Y).
    nwcompat.patches.push({
        stage: "onload",
        target: "common",
        name: "asat-start-menu",
        patch: () => {
            Input.gamepadMapper[9] = Input.gamepadMapper[9] || "escape";
        },
    });
    // The prologue explains its keyboard keys: show this app's buttons instead (player, 2027-01-01).
    // Swapped as the message is read, so the screen and the backlog both follow. Only these exact
    // phrases; the map's menu opens on START / Y, not on B.
    asat.PAD_WORDS = [
        ["Arrow keys : Move", "D-pad or stick : Move"],
        ["ENTER or Z : Interact", "A : Interact"],
        ["ESC or X or 0 : Cancel, Menu", "B : Cancel, START or Y : Menu"],
        ["SHIFT while moving : Run", "X while moving : Run"],
        ["pressing ESC or X or 0", "pressing START or Y"],
    ];
    asat.padWords = (text) => asat.PAD_WORDS.reduce((t, [keys, pad]) => t.split(keys).join(pad), text);
    nwcompat.patches.push({
        stage: "onload",
        target: "common",
        name: "asat-pad-words",
        patch: () => {
            const all = Game_Message.prototype.allText;
            Game_Message.prototype.allText = function () {
                return asat.padWords(all.apply(this, arguments));
            };
        },
    });
    // The grey bar behind the chosen line sat up and left of it: nwcompat's cursor leaves out the
    // window's padding and lies over the text. MV's own (rpg_core _refreshCursor) adds the padding
    // and draws it under the text. Here and not in _refreshCursor: SRD_BattleStatusCustomizer
    // keeps its own copy of that one.
    nwcompat.patches.push({
        stage: "onload",
        target: "common",
        name: "asat-cursor-place",
        patch: () => {
            const place = Window.prototype._setRectPartsGeometry;
            if (!place) return;
            Window.prototype._setRectPartsGeometry = function (sprite, srect, drect, m) {
                if (sprite !== this._windowCursorSprite) return place.apply(this, arguments);
                const text = this.children.indexOf(this._windowContentsSprite);
                if (text >= 0 && this.children.indexOf(sprite) > text) this.addChildAt(sprite, text);
                const pad = this._padding;
                place.call(this, sprite, srect, {
                    x: drect.x + pad - this.origin.x, y: drect.y + pad - this.origin.y,
                    width: drect.width, height: drect.height,
                }, m);
            };
        },
    });
}

// 1h. Activity, for Dim When Idle (the 2nd screen dims after no button or touch for a while).
asat.lastActivity = Date.now();
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-activity",
    patch: () => {
        const inputUpdate = Input.update;
        Input.update = function () {
            inputUpdate.apply(this, arguments);
            for (const k in this._currentState) {
                if (this._currentState[k]) { asat.lastActivity = Date.now(); return; }
            }
        };
        const touchUpdate = TouchInput.update;
        TouchInput.update = function () {
            touchUpdate.apply(this, arguments);
            if (this.isPressed()) asat.lastActivity = Date.now();
        };
    },
});

// 3f. Rumble (option Rumble, Omori Dual Space 3i) on the Thor's motor via asatNative.rumble:
//     a party member hit in battle (stronger the more HP lost), knocked out, any screen shake
//     (by power and length; the hit's own shake right after a hit is skipped), a new achievement.
asat.RUMBLE_SCALE = [0, 0.6, 1]; // OFF, LIGHT, STRONG
asat.rumbleQuietUntil = 0;
asat.rumble = (ms, amp) => {
    const scale = asat.RUMBLE_SCALE[asat.option("asatRumble")] || 0;
    if (!scale || !window.asatNative) return;
    const a = Math.round(Math.max(1, Math.min(255, amp * scale)));
    asatNative.rumble(Math.round(Math.max(20, Math.min(1000, ms))), a);
};
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-rumble",
    patch: () => {
        const performDamage = Game_Actor.prototype.performDamage;
        Game_Actor.prototype.performDamage = function () {
            try {
                const hp = this.result() ? this.result().hpDamage : 0;
                const ratio = this.mhp > 0 ? Math.max(0, Math.min(1, hp / this.mhp)) : 0;
                asat.rumble(70 + ratio * 250, 110 + ratio * 145);
                asat.rumbleQuietUntil = Date.now() + 150;
            } catch (e) {}
            return performDamage.apply(this, arguments);
        };
        const performCollapse = Game_Actor.prototype.performCollapse;
        Game_Actor.prototype.performCollapse = function () {
            if ($gameParty.inBattle()) {
                asat.rumble(320, 255);
                asat.rumbleQuietUntil = Date.now() + 150;
            }
            return performCollapse.apply(this, arguments);
        };
        const startShake = Game_Screen.prototype.startShake;
        Game_Screen.prototype.startShake = function (power, speed, duration) {
            if (Date.now() > asat.rumbleQuietUntil) asat.rumble(Number(duration) * 16.7, 50 + Number(power) * 20);
            return startShake.apply(this, arguments);
        };
    },
});

// 1d. Quitting from the game's own menu. RPG Maker ends in SceneManager.terminate() →
//     window.close(), which does nothing in an Android WebView. Hand it to the app.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-quit",
    patch: () => {
        if (!window.asatNative) return;
        SceneManager.terminate = () => asatNative.quit();
        window.close = () => asatNative.quit();
        // The title's Quit (ARP_TitleCommandExit) calls require('nw.gui').Window.get().close() under
        // NW.js, and nwcompat's close() is empty (player, 2026-12-14: Quit left the app running).
        try {
            const win = require("nw.gui").Window.get();
            const proto = Object.getPrototypeOf(win);
            if (proto) proto.close = () => asatNative.quit();
            win.close = () => asatNative.quit();
        } catch (e) {}
    },
});

// 1e. Sleep / leaving the app pauses the game's sound (player, 2026-12-14: the music kept playing
//     with the device asleep). GameActivity sends nw's "minimize" in onPause and "restore" in
//     onResume; OMORI's own code listens to those, ISAT's doesn't. The game loop itself already
//     stops (requestAnimationFrame halts while hidden); only Web Audio runs on.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-pause-audio",
    patch: () => {
        let win;
        try { win = require("nw.gui").Window.get(); } catch (e) { return; }
        const ctx = () => (window.WebAudio && WebAudio._context) || null;
        const on = (name, fn) => {
            if (win.addEventListener) win.addEventListener(name, fn);
            else if (win.on) win.on(name, fn);
        };
        on("minimize", () => { try { const c = ctx(); if (c && c.state === "running") c.suspend(); } catch (e) {} });
        on("restore", () => { try { const c = ctx(); if (c && c.state === "suspended") c.resume(); } catch (e) {} });
    },
});

// 1f. Keep the last frame on screen while a scene loads (Omori Dual Space 1f): nwcompat's
//     renderer without preserveDrawingBuffer showed black frames between scenes.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-keep-frame",
    patch: () => {
        Graphics._createRenderer = function () {
            try {
                this._renderer = new PIXI.Renderer({
                    view: this._canvas,
                    width: this._width,
                    height: this._height,
                    resolution: 1,
                    useContextAlpha: false,
                    preserveDrawingBuffer: true,
                });
            } catch (e) {
                console.warn("asat: renderer with preserveDrawingBuffer failed", e);
                this._renderer = null;
            }
            // As the engine's own _createRenderer does: free pictures the screen no longer uses at
            // the next check. PIXI's default keeps them for 3600 drawn frames; a long session filled
            // the web page's 32-bit memory that way and crashed (player, 2026-12-30).
            if (this._renderer && this._renderer.textureGC) this._renderer.textureGC.maxIdle = 1;
            // The zoom bug (player 2026-12-18, found 0.1.13): PIXI's accessibility manager puts a
            // hidden "enable accessibility" button in the page. The d-pad can move focus onto it;
            // then PIXI adds an overlay the size of the game's own picture (816×624, or 1120×630
            // with the widescreen mod) that only a mouse move removes. The page grows past the
            // screen (833×469 → 980×552), and the next resize zooms the picture in for good.
            // No screen reader uses this game here: switch it off.
            const acc = this._renderer && this._renderer.plugins && this._renderer.plugins.accessibility;
            if (acc) {
                try { acc.destroy(); } catch (e) {}
                this._renderer.plugins.accessibility = { destroy() {} };
            }
        };
    },
});
