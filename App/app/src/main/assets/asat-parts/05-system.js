// Ayn Stars And Time patches, part 5 of 18: Activity, rumble, quitting, sleep, keep the last frame.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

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
