// Ayn Stars And Time patches, registered through nwcompat's patch API (same pattern as
// Omori Dual Space's omorids.js). Loaded after bundle.js, so these run after nwcompat's own
// patches of the same stage. Native side: window.asatNative (AsatBridge.kt).
// Targets: "common" = any game, "instarsandtime" = nwcompat's id for ISAT (page title).

const asat = (window.asat = window.asat || {});

// 1. Thor controller → nwcompat's VirtualGamepad.
//    Android WebView does not hand physical gamepads to the page, so the native side catches
//    the Thor's buttons (ThorPad.kt) and we copy that state into VirtualGamepad (which nwcompat
//    returns first from navigator.getGamepads) every time the game polls.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-thor-pad",
    patch: () => {
        // The on-screen pad (and its hidden editor <input>s) is not needed on the Thor.
        const root = document.querySelector(".nwcompat-gamepad");
        if (root) root.remove();

        if (!window.asatNative) {
            console.warn("asat: no native bridge, controller disabled");
            return;
        }
        const previous = navigator.getGamepads;
        navigator.getGamepads = function () {
            const list = previous.call(navigator);
            const pad = list[0];
            if (!pad || !pad.buttons || !pad.axes) return list;
            const parts = asatNative.padState().split(",");
            const mask = parseInt(parts[0], 10) || 0;
            for (let i = 0; i < pad.buttons.length; i++) {
                pad.buttons[i].pressed = (mask & (1 << i)) !== 0;
            }
            pad.axes[0] = parseFloat(parts[1]) || 0;
            pad.axes[1] = parseFloat(parts[2]) || 0;
            asat.applySpeed(parseInt(parts[3], 10) || 1);
            return list;
        };
        console.log("asat: Thor controller bridge active");
    },
});

// 1a. Fast forward (R2, toggled natively). ISAT runs RPG Maker MV 1.6.2's own fixed-step loop
//     (SceneManager.updateMain: an accumulator of 1/60 s steps from _getTimeInMsWithoutMobileSafari),
//     unlike OMORI 1.0.8, so it already runs 60 updates/s on the Thor's 120 Hz screen. Speed
//     is a virtual clock: real time × speed feeds that same accumulator (its 0.25 s cap per
//     frame stays, so a hitch doesn't fast-forward).
//     The fast speed is our option "R2 Speed" (1e): ×1.5 / ×2 / ×3 / ×4, default ×2.
asat.FAST_SPEEDS = [1.5, 2, 3, 4];
asat.fastSpeed = () => asat.FAST_SPEEDS[asat.option("asatFastSpeed")] || 2;
asat.appliedSpeed = 1;
asat.reportedSpeed = 1;
/** Badge tap on the top screen: next fast speed, saved like a change in OPTIONS. */
asat.stepFastSpeed = () => {
    ConfigManager.asatFastSpeed = (asat.option("asatFastSpeed") + 1) % asat.FAST_SPEEDS.length;
    try { ConfigManager.save(); } catch (e) {}
};
// Key repeat in real time (player, 0.1.36: at x4 Start opened and closed the menu, A on a save
// also answered the overwrite question, a move in battle also picked the first foe). RPG Maker
// counts a held button in updates: after keyRepeatWait (24) updates isRepeated() fires again,
// and menus take OK / cancel on isRepeated. At x4 a normal 0.1 s press is already 24 updates.
// The wait and interval scale with the speed, so a press repeats after the same real time as
// at x1; the game itself still runs at the chosen speed.
asat.repeatBase = null;
asat.applyRepeat = (speed) => {
    if (typeof Input === "undefined" || typeof TouchInput === "undefined") return;
    const b = asat.repeatBase || (asat.repeatBase = {
        iw: Input.keyRepeatWait, ii: Input.keyRepeatInterval, tw: TouchInput.keyRepeatWait, ti: TouchInput.keyRepeatInterval,
    });
    Input.keyRepeatWait = Math.round(b.iw * speed);
    Input.keyRepeatInterval = Math.max(1, Math.round(b.ii * speed));
    TouchInput.keyRepeatWait = Math.round(b.tw * speed);
    TouchInput.keyRepeatInterval = Math.max(1, Math.round(b.ti * speed));
};
asat.applySpeed = (toggle) => {
    const speed = toggle > 1 ? asat.fastSpeed() : 1;
    if (speed !== asat.appliedSpeed) asat.applyRepeat(speed);
    asat.appliedSpeed = speed;
    if (speed !== asat.reportedSpeed) {
        asat.reportedSpeed = speed;
        if (window.asatNative) asatNative.speedApplied(speed);
    }
};

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-speed",
    patch: () => {
        const realNow = SceneManager._getTimeInMsWithoutMobileSafari;
        let lastReal = null;
        let virtual = 0;
        SceneManager._getTimeInMsWithoutMobileSafari = function () {
            const now = realNow.call(this);
            if (lastReal === null) {
                lastReal = now;
                virtual = now;
            }
            virtual += (now - lastReal) * asat.appliedSpeed;
            lastReal = now;
            return virtual;
        };
    },
});

// 1b. Full-height picture. YEP_CoreEngine (UpdateRealScale) snaps the scale to 0.5 / 1 / 1.5 /
//     2 / 3; the WebView's viewport is 833×469 CSS px (devicePixelRatio 2.3), so ISAT's 816×624
//     got 0.5 = a 940×720 picture in the middle of the 1080p screen (seen 2026-12-06). MV's own
//     stretch (largest scale that fits) gives 0.75 = 1412×1080.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-scale",
    patch: () => {
        Graphics._updateRealScale = function () {
            if (this._stretchEnabled) {
                this._realScale = Math.min(window.innerWidth / this._width, window.innerHeight / this._height);
            } else {
                this._realScale = this._scale;
            }
        };
    },
});

// 1b1. Widescreen mod (Mods.kt, asat-mods.js sets window.asatWide): its menu framing moves each
//      menu's window layer to 152,3 at 816×624 inside the 1120×630 picture. nwcompat's window
//      layer (MZ backport) draws into a filter area copied from the layer itself; with a layer
//      smaller than the picture, every window's scissor clear wiped the windows drawn before it,
//      so the save screen showed only its last window over the title art (seen 0.1.13).
//      The whole picture as the filter area fixes it (same as without the mod, where the layer
//      is the whole picture anyway).
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-wide-windows",
    patch: () => {
        if (!window.asatWide) return;
        const render = WindowLayer.prototype.render;
        WindowLayer.prototype.render = function (renderer) {
            const area = this.filterArea;
            const copyFrom = area.copyFrom;
            area.copyFrom = function () {
                this.x = 0;
                this.y = 0;
                this.width = Graphics.width;
                this.height = Graphics.height;
                return this;
            };
            try {
                return render.call(this, renderer);
            } finally {
                area.copyFrom = copyFrom;
            }
        };
    },
});

// 1b2. View diary (ViewLog.kt): the player once saw the whole picture zoomed in until a restart
//      (2026-12-18, not reproducible). Every 2 s, and on any resize, one line when something
//      that sets the picture's size changed: page size, page zoom, device pixel ratio, the
//      game's picture scale, the canvas's on-screen size.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-view-log",
    patch: () => {
        if (!window.asatNative || !asatNative.viewLog) return;
        let last = "";
        const check = (why) => {
            try {
                const vv = window.visualViewport;
                const c = Graphics._canvas;
                const r = c ? c.getBoundingClientRect() : null;
                const now = [
                    "page " + innerWidth + "x" + innerHeight,
                    "zoom " + (vv ? vv.scale.toFixed(3) + " at " + Math.round(vv.offsetLeft) + "," + Math.round(vv.offsetTop) : "?"),
                    "dpr " + devicePixelRatio.toFixed(3),
                    "picture scale " + (Graphics._realScale || 0).toFixed(4),
                    "canvas " + (r ? Math.round(r.left) + "," + Math.round(r.top) + " " + Math.round(r.width) + "x" + Math.round(r.height) : "none"),
                ].join(" | ");
                if (now === last) return;
                last = now;
                const s = SceneManager._scene;
                asatNative.viewLog(why + " | " + now + " | " + (s ? s.constructor.name : "-"));
            } catch (e) {}
        };
        addEventListener("resize", () => check("resize"));
        if (window.visualViewport) visualViewport.addEventListener("resize", () => check("zoom"));
        setInterval(() => check("check"), 2000);
        check("start");
    },
});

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

// 1g. Side bars (option Side Bars, Omori Dual Space 1c): a tiny copy of each frame, stretched
//     over the whole screen behind the game and blurred, instead of black bars. Copied right
//     after rendering (renderScene). Fades with the game (screen fade, scene fade), so a fade
//     to black darkens the bars too.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-sidebars",
    patch: () => {
        const bg = document.createElement("canvas");
        bg.width = 48; // tiny on purpose: upscaling does most of the blurring for free
        bg.height = 27;
        Object.assign(bg.style, {
            position: "fixed", left: "0", top: "0", width: "100vw", height: "100vh", zIndex: "0",
            pointerEvents: "none", filter: "blur(14px) brightness(0.45) saturate(1.2)",
            transform: "scale(1.15)", // hides the blur's dark edges
        });
        document.body.insertBefore(bg, document.body.firstChild);
        const ctx = bg.getContext("2d");
        const brightness = () => {
            let k = 1;
            try {
                const s = SceneManager._scene;
                if (s && typeof $gameScreen !== "undefined" && $gameScreen && (s instanceof Scene_Map || s instanceof Scene_Battle)) {
                    k = Math.min(k, $gameScreen.brightness() / 255);
                }
                const f = s && s._fadeSprite;
                if (f && f.visible !== false && f.opacity > 0) k = Math.min(k, 1 - f.opacity / 255);
            } catch (e) {}
            return Math.max(0, Math.min(1, k));
        };
        // STARS (player, 2026-12-12): black bars with the companion's night sky, drifting left
        // slowly and twinkling, dimmed with the game's fades like the blur.
        // 0.1.5: one small canvas per bar, redrawn 10× a second (was one full-screen canvas at
        // 30×: about 0.5 W, more than the game itself). The drift and twinkle are slow enough.
        const sky = document.createElement("div");
        Object.assign(sky.style, {
            position: "fixed", left: "0", top: "0", width: "100vw", height: "100vh", zIndex: "0",
            pointerEvents: "none", display: "none",
        });
        document.body.insertBefore(sky, document.body.firstChild);
        const bars = [0, 1].map(() => {
            const c = document.createElement("canvas");
            Object.assign(c.style, { position: "absolute", top: "0", height: "100vh", display: "none" });
            sky.appendChild(c);
            return { c, ctx: c.getContext("2d") };
        });
        let seed = 5;
        const rnd = () => ((seed = (seed * 16807) % 2147483647) - 1) / 2147483646;
        const stars = Array.from({ length: 160 }, () => ({
            x: rnd(), y: rnd(), k: rnd(), phase: rnd() * 6.283, rate: 0.6 + rnd() * 1.8,
            tw: rnd() < 0.4 ? 0.55 : 0.2,
        }));
        let skyT = 0, skyLast = 0;
        // Stars live in whole-screen coordinates; each bar draws the ones over it.
        const drawBar = (bar, x0, bw, W, H, dpr, b) => {
            const { c, ctx: bc } = bar;
            const w = Math.round(bw * dpr), h = Math.round(H * dpr);
            if (w <= 0) { if (c.style.display !== "none") c.style.display = "none"; return; }
            if (c.style.display === "none") c.style.display = "";
            const left = x0 + "px", width = bw + "px";
            if (c.style.left !== left) c.style.left = left;
            if (c.style.width !== width) c.style.width = width;
            if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
            bc.fillStyle = "#000";
            bc.fillRect(0, 0, w, h);
            if (b <= 0) return;
            for (const s of stars) {
                const r = (0.7 + 1.2 * s.k) * dpr * 1.6;
                const x = ((((s.x - skyT * (0.0011 + 0.0023 * s.k)) % 1) + 1) % 1) * W - x0;
                if (x * dpr < -r || x * dpr > w + r) continue;
                const glow = 1 - s.tw * (0.5 + 0.5 * Math.sin(skyT * s.rate + s.phase));
                const a = Math.min(1, (0.12 + 0.4 * s.k) * glow * b);
                bc.fillStyle = "rgba(242,242,242," + a.toFixed(3) + ")";
                bc.beginPath();
                bc.arc(x * dpr, s.y * h, r, 0, 6.283);
                bc.fill();
            }
        };
        const drawSky = () => {
            const dpr = window.devicePixelRatio || 1;
            // clientWidth, not innerWidth: innerWidth grows with anything sticking out of the page.
            const W = document.documentElement.clientWidth, H = document.documentElement.clientHeight;
            const g = Graphics._canvas && Graphics._canvas.getBoundingClientRect();
            const left = g ? Math.max(0, Math.round(g.left)) : 0;
            const right = g ? Math.max(0, Math.round(W - g.right)) : 0;
            const now = performance.now();
            if (skyLast) skyT += Math.min(300, now - skyLast) / 1000;
            skyLast = now;
            const b = brightness();
            drawBar(bars[0], 0, left, W, H, dpr, b);
            drawBar(bars[1], W - right, right, W, H, dpr, b);
        };
        setInterval(() => {
            try {
                const v = asat.option("asatSidebars");
                bg.style.display = v === 0 ? "" : "none";
                sky.style.display = v === 1 ? "" : "none";
                if (v !== 1) skyLast = 0;
            } catch (e) {}
        }, 1000);
        let frame = 0, skyFrame = 0;
        const renderScene = SceneManager.renderScene;
        SceneManager.renderScene = function () {
            renderScene.apply(this, arguments);
            if (sky.style.display !== "none" && skyFrame++ % 6 === 0) { try { drawSky(); } catch (e) {} }
            if (bg.style.display === "none") return;
            if (++frame % 4 !== 0) return; // 15–30 copies a second is plenty for a blur
            const src = Graphics._canvas;
            if (!src || !src.width) return;
            try {
                ctx.drawImage(src, 0, 0, bg.width, bg.height);
                const o = String(Math.round(brightness() * 50) / 50);
                if (bg.style.opacity !== o) bg.style.opacity = o;
            } catch (e) {}
        };
    },
});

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

// 1e. Our own entries in the game's OPTIONS (rule from Omori Dual Space: everything we add can
//     be turned off). ISAT's menu is YEP_OptionsCore: categories in Yanfly.Param.OptionsCategories,
//     each option a set of code strings the plugin evals (JSON-encoded, like the plugin
//     parameters). Our category "Thor" (speech-bubble icon 7; "Dual Screen" didn't fit the 240 px
//     column) sits before Controls; values are stored in the
//     game's own config.rpgsave under our symbols (the PC game ignores them).
asat.OPTIONS = [
    { symbol: "asatScenes", name: "During Scenes", values: ["MAP", "STAR", "DIALOGUE"], def: 2,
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
    { symbol: "asatDimIdle", name: "Dim When Idle", values: ["OFF", "1 MIN", "5 MIN"], def: 2,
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
            ShowHide: js("show = true;"),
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
            HelpDesc: js("<wordwrap>Bottom screen, fast forward, rumble and other additions from ISAT-android."),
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
// The help window (the move's description) stays visible.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-battle-lists",
    patch: () => {
        for (const C of [Window_BattleSkill, Window_BattleItem]) {
            const up = C.prototype.update;
            C.prototype.update = function () {
                up.apply(this, arguments);
                this.alpha = 0;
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


// TOUCH (OPTIONS → Thor, port of Omori Dual Space 0.6.50+, player's pick 2026-12-23): tapping
// menus and dialogue on the top screen. nwcompat's virtual gamepad (patches/common/gamepad.js)
// wraps every TouchInput handler in `this._touchInputEnabled && !Draggable.inEditMode`, with the
// switch off, so the game never saw a tap (0.1.23: TouchInput.x stayed 0). Our option drives
// that switch; RPG Maker's own menu tapping then works (tap = cursor there, tap the selected
// entry = OK). On top of it:
//  - No tap-to-walk on the map, no two-finger cancel (it zoomed the page / opened the menu).
//  - Windows that aren't shown ignore taps: not visible, or drawn at alpha 0 (our battle skill
//    and item lists, asat-battle-lists: they live on the 2nd screen).
//  - Battle targets keep 0.1.23's own tap code (asat-tap-foes); the game's target windows take no
//    taps, so a foe is never picked twice.
//  - Tap outside the active menu = back (B). Not in battle, not on choices / number input /
//    item choice, where "cancel" would be an answer. A tap on another menu panel that's showing
//    = A on the active menu (Omori 0.6.60), unless you came from that panel.
//  - A quick tap advances text (RPG Maker wanted the finger still down a frame later).
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-touch",
    patch: () => {
        const on = () => { try { return asat.option("asatTouch") === 1; } catch (e) { return false; } };
        Object.defineProperty(TouchInput, "_touchInputEnabled", { configurable: true, get: on, set() {} });

        Scene_Map.prototype.processMapTouch = function () {};
        TouchInput.isCancelled = function () { return false; };
        // Extra fingers do nothing (player, 0.1.36: a two-finger tap went back). RPG Maker turns a
        // second finger into a cancel at that finger's spot, which also moved TouchInput.x / y
        // there, so the first finger's tap counted beside the menu = back. Now a second finger
        // drops the first one's tap if it hasn't been used yet, and nothing counts until all
        // fingers are up again.
        let multi = false;
        const touchStart = TouchInput._onTouchStart;
        TouchInput._onTouchStart = function (event) {
            if (event.touches && event.touches.length >= 2) {
                multi = true;
                this._asatMulti = true; // this touch was a multi-finger one (the save list's tap-on-release reads it)
                this._events.triggered = false;
                event.preventDefault();
                return;
            }
            if (multi) return;
            this._asatMulti = false;
            return touchStart.apply(this, arguments);
        };
        const touchEnd = TouchInput._onTouchEnd;
        TouchInput._onTouchEnd = function (event) {
            if (multi) {
                if (!event.touches || event.touches.length === 0) { multi = false; this._screenPressed = false; }
                return;
            }
            return touchEnd.apply(this, arguments);
        };
        const touchCancel = TouchInput._onTouchCancel;
        TouchInput._onTouchCancel = function () {
            multi = false;
            return touchCancel.apply(this, arguments);
        };
        const touchMove = TouchInput._onTouchMove;
        TouchInput._onTouchMove = function () {
            if (multi) return;
            return touchMove.apply(this, arguments);
        };
        TouchInput._onCancel = function () {};

        // ISAT's L / R badges (master2015hp_InStarTimeSnippet's Sprite_helpLR, in the top corners
        // of Profile, gear and other menus with more than one member) take taps (player, 0.1.36):
        // a tap = that button, so the game does what L / R do there. Runs before the scene's
        // windows see the tap, so it doesn't also count as "beside the menu = back".
        // "Beside the menu = back" waits for the finger to lift (0.1.37): two fingers rarely land
        // in the same frame, so the first one's tap had already counted as back by the time the
        // second arrived. A second finger before the lift cancels it.
        // Checked in TouchInput.update (every frame, every scene): MOG's pause menu never runs
        // Scene_Base.update (0.1.37 test).
        // A sideways swipe on the top screen (player, 0.2.0): never "beside the menu = back"; in
        // Profile (asat.pager) it is L / R on release: left = R (next member), right = L.
        let pendingBack = null;
        let swipe = null;
        asat.backOnRelease = (w) => { pendingBack = w; };
        const touchUpdate = TouchInput.update;
        TouchInput.update = function () {
            const r = touchUpdate.apply(this, arguments);
            if (this.isTriggered()) swipe = { x: this.x, y: this.y, moved: false };
            if (swipe) {
                const dx = this.x - swipe.x, dy = this.y - swipe.y;
                if (Math.abs(dx) > 30 && Math.abs(dx) > Math.abs(dy)) swipe.moved = true;
                if (swipe.moved) pendingBack = null;
                if (!this.isPressed()) {
                    if (swipe.moved && on() && !this._asatMulti && Math.abs(dx) > 80 && asat.pager()) {
                        asat.pagePress(dx < 0 ? "pagedown" : "pageup");
                    }
                    swipe = null;
                }
            }
            if (pendingBack) {
                if (this._asatMulti || !on()) pendingBack = null;
                else if (!this.isPressed()) {
                    const w = pendingBack;
                    pendingBack = null;
                    if (w.active && w.isOpen() && w.isCancelEnabled()) w.processCancel();
                }
            }
            return r;
        };
        // A swipe on the top screen while Profile is open (asat.pager): one L / R press, given
        // to the game in its next frame (Input.update clears _latestButton otherwise).
        let pendingPage = null;
        asat.pagePress = (key) => { pendingPage = key; };
        asat.pager = () => {
            const w = SceneManager._scene && SceneManager._scene._commonEventMenuWindow;
            return !!(w && w.active && w.isOpen() && w.maxPageRows() === 1 && w.maxRows() > 1);
        };
        const sceneUpdate = Scene_Base.prototype.update;
        Scene_Base.prototype.update = function () {
            if (pendingPage) {
                if (asat.pager()) { Input._latestButton = pendingPage; Input._pressedTime = 0; }
                pendingPage = null;
            }
            if (on() && TouchInput.isTriggered()) {
                for (const [s, key] of [[this._lrSpriteLeft, "pageup"], [this._lrSpriteRight, "pagedown"]]) {
                    if (!s || !s.worldVisible || !s.bitmap || !s.bitmap.isReady()) continue;
                    const p = s.worldTransform.applyInverse(new PIXI.Point(TouchInput.x, TouchInput.y));
                    const w = s._frame.width || 32, h = s._frame.height || 32, pad = 20;
                    if (p.x >= -w * s.anchor.x - pad && p.x < w * (1 - s.anchor.x) + pad &&
                        p.y >= -h * s.anchor.y - pad && p.y < h * (1 - s.anchor.y) + pad) {
                        TouchInput._triggered = false;
                        Input._latestButton = key;
                        Input._pressedTime = 0;
                        break;
                    }
                }
            }
            return sceneUpdate.apply(this, arguments);
        };

        // Down in a list of columns whose last row is short (player, 0.2.0: skills, 7 in 2
        // columns, down on the 6th did nothing): go to the last item instead of staying.
        const cursorDown = Window_Selectable.prototype.cursorDown;
        Window_Selectable.prototype.cursorDown = function (wrap) {
            const i = this.index(), n = this.maxItems(), c = this.maxCols();
            if (c > 1 && i >= 0 && i >= n - c && Math.floor(i / c) < Math.floor((n - 1) / c)) return this.select(n - 1);
            return cursorDown.apply(this, arguments);
        };

        // Profile (YEP_CommonEventMenu, one member per row, one row shown): L / R are page up /
        // down, which stopped at the first and last member. They wrap now (player, 0.1.37: L on
        // Siffrin goes to Bonnie, R on Bonnie to Siffrin). Only for menus that show one row.
        if (window.Window_CommonEventMenu) {
            const P = Window_CommonEventMenu.prototype;
            const pageUp = P.cursorPageup, pageDown = P.cursorPagedown;
            const wrapTo = (w, row) => {
                const col = w.index() % w.maxCols();
                w.setTopRow(row);
                w.select(Math.min(row * w.maxCols() + col, w.maxItems() - 1));
            };
            P.cursorPageup = function () {
                if (this.maxPageRows() === 1 && this.maxRows() > 1 && this.topRow() === 0) return wrapTo(this, this.maxRows() - 1);
                return pageUp.apply(this, arguments);
            };
            P.cursorPagedown = function () {
                if (this.maxPageRows() === 1 && this.maxRows() > 1 && this.topRow() >= this.maxRows() - 1) return wrapTo(this, 0);
                return pageDown.apply(this, arguments);
            };
        }

        const shown = (w) => {
            for (let o = w; o; o = o.parent) if (!o.visible || o.alpha <= 0) return false;
            return true;
        };
        const noBack = ["Window_ChoiceList", "Window_NumberInput", "Window_EventItem"];
        let lastOk = null, lastOkFrame = 0;
        const processOk = Window_Selectable.prototype.processOk;
        Window_Selectable.prototype.processOk = function () {
            lastOk = this;
            lastOkFrame = Graphics.frameCount;
            return processOk.apply(this, arguments);
        };
        const activate = Window_Selectable.prototype.activate;
        Window_Selectable.prototype.activate = function () {
            if (lastOk && lastOk !== this && !lastOk.active && Graphics.frameCount - lastOkFrame <= 60) this._asatFrom = lastOk;
            lastOk = null;
            return activate.apply(this, arguments);
        };
        const cameFrom = (w, p) => {
            for (let f = w._asatFrom, n = 0; f && n < 10; f = f._asatFrom, n++) if (f === p) return true;
            return false;
        };
        const shownPanelTouched = (active) => {
            let hit = null;
            const walk = (o) => {
                for (const c of o.children || []) {
                    if (hit) return;
                    if (c !== active && c instanceof Window_Selectable && !c.active && shown(c) &&
                        c.isOpen() && c.isTouchedInsideFrame()) { hit = c; return; }
                    walk(c);
                }
            };
            walk(SceneManager._scene);
            return !!hit && !cameFrom(active, hit);
        };
        const processTouch = Window_Selectable.prototype.processTouch;
        Window_Selectable.prototype.processTouch = function () {
            if (!shown(this)) { this._touching = false; return; }
            if (this.isOpenAndActive() && TouchInput.isTriggered() && !this.isTouchedInsideFrame() &&
                !(SceneManager._scene instanceof Scene_Battle) && !noBack.some((n) => window[n] && this instanceof window[n]) &&
                this.isCancelEnabled()) {
                const open = shownPanelTouched(this);
                TouchInput._triggered = false;
                if (open) {
                    if (this.isCurrentItemEnabled()) this.processOk();
                    else this.playBuzzerSound();
                    return;
                }
                asat.backOnRelease(this);
                return;
            }
            return processTouch.apply(this, arguments);
        };
        const msgTriggered = Window_Message.prototype.isTriggered;
        Window_Message.prototype.isTriggered = function () {
            return msgTriggered.apply(this, arguments) || (on() && TouchInput.isTriggered());
        };
        for (const n of ["Window_BattleEnemy", "Window_BattleActor"]) {
            if (window[n]) window[n].prototype.processTouch = function () {};
        }
        asat.touchOn = on;
    },
});

// TOUCH in OPTIONS and gear (0.1.28, from Omori Dual Space 0.6.59 / 0.6.61).
//  - OPTIONS (YEP_OptionsCore): a tap in a row's value column sets it: left half = left, right
//    half = right (two-value rows draw both words side by side, so a tap picks the word; our
//    ◀ VALUE ▶ rows step that way). Volume bars follow the finger: touch = that volume, drag
//    keeps setting it (5 % steps). A tap on the name still points / opens like any menu.
//  - Gear (YEP_EquipCore): its "tap the stats panel to flip pages" check used the panel's own
//    x / y (and x + width as the width), so with the 16:9 mod it was 152 px off. Now through the
//    panel's place on screen.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-touch-options",
    patch: () => {
        if (window.Window_Options) {
            const O = Window_Options.prototype;
            const onTouch = O.onTouch;
            const isVolume = function (sym) {
                return /Volume$/.test(String(sym || "")) && typeof this.getConfigValue(sym) === "number";
            };
            const where = function () {
                const lx = this.canvasToLocalX(TouchInput.x), ly = this.canvasToLocalY(TouchInput.y);
                return { hit: this.hitTest(lx, ly), cx: lx - this.padding + this._scrollX };
            };
            const statusOf = function (row) {
                const r = this.itemRectForText(row);
                const sw = this.statusWidth();
                return { left: r.x + r.width - sw, width: sw };
            };
            const setVolume = function (row, cx) {
                const sym = this.commandSymbol(row);
                const st = statusOf.call(this, row);
                const v = Math.max(0, Math.min(100, Math.round(((cx - st.left) / st.width) * 20) * 5));
                if (v !== this.getConfigValue(sym)) this.changeValue(sym, v);
            };
            O.onTouch = function (triggered) {
                if (!asat.touchOn || !asat.touchOn()) return onTouch.apply(this, arguments);
                const p = where.call(this);
                if (triggered) {
                    this._asatBar = -1;
                    if (p.hit >= 0) {
                        const st = statusOf.call(this, p.hit);
                        if (p.cx >= st.left) {
                            if (p.hit !== this.index()) this.select(p.hit);
                            const sym = this.commandSymbol(p.hit);
                            if (!this.isCommandEnabled(p.hit)) { this.playBuzzerSound(); return; }
                            if (isVolume.call(this, sym)) {
                                this._asatBar = p.hit;
                                setVolume.call(this, p.hit, p.cx);
                            } else if (p.cx < st.left + st.width / 2) {
                                this.cursorLeft(false);
                            } else {
                                this.cursorRight(false);
                            }
                            return;
                        }
                    }
                } else if (this._asatBar >= 0) {
                    setVolume.call(this, this._asatBar, p.cx);
                    return;
                }
                return onTouch.apply(this, arguments);
            };
        }
        if (window.Scene_Equip && Scene_Equip.prototype.isLowerWindowTouched) {
            Scene_Equip.prototype.isLowerWindowTouched = function () {
                const w = this._compareWindow;
                // Window_StatCompare is a plain Window_Base: no isTouchedInsideFrame (crashed 0.1.28).
                if (!w || !w.visible || !TouchInput.isTriggered()) return false;
                const p = w.worldTransform.applyInverse(new PIXI.Point(TouchInput.x, TouchInput.y));
                return p.x >= 0 && p.y >= 0 && p.x < w.width && p.y < w.height;
            };
        }
    },
});

// TOUCH in the save / load list (Window_SavefileList, YEP_SaveCore), from Omori Dual Space 0.6.57
// (player there: "you should still be able to swipe in your saves list. so swipe, tap and
// another tap to confirm"). RPG Maker's own handling picked rows while the finger moved, so a
// swipe moved the cursor or even opened LOAD / SAVE / DELETE (0.1.26 test). Now a drag scrolls
// the list by whole rows with the finger; a tap only counts on release without a drag: a new
// file = cursor there, the file under the cursor = OK. Taps beside the list go to the shared
// handling (back).
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-touch-files",
    patch: () => {
        if (!window.Window_SavefileList) return;
        const DRAG = 8; // game px before a touch counts as a swipe
        const P = Window_SavefileList.prototype;
        const shared = Window_Selectable.prototype.processTouch; // asat-touch's (back, hidden)
        const rowAt = function () {
            const x = this.canvasToLocalX(TouchInput.x), y = this.canvasToLocalY(TouchInput.y);
            return this.hitTest(x, y);
        };
        P.processTouch = function () {
            const g = this._asatGesture;
            if (!asat.touchOn || !asat.touchOn() || !this.isOpenAndActive()) {
                this._asatGesture = null;
                return shared.apply(this, arguments);
            }
            if (TouchInput.isTriggered() && this.isTouchedInsideFrame()) {
                this._asatGesture = { y0: TouchInput.y, rows: 0, row: rowAt.call(this), dragged: false };
                return;
            }
            if (g) {
                if (TouchInput.isPressed()) {
                    const dy = TouchInput.y - g.y0;
                    if (!g.dragged && Math.abs(dy) > DRAG) g.dragged = true;
                    if (g.dragged) {
                        // Finger up = later files come into view (the list moves with the finger).
                        const rows = Math.trunc(-dy / this.itemHeight());
                        if (rows !== g.rows) {
                            this.setTopRow(this.topRow() + rows - g.rows);
                            g.rows = rows;
                        }
                    }
                    return;
                }
                this._asatGesture = null;
                if (!g.dragged && g.row >= 0 && !TouchInput._asatMulti) {
                    if (g.row === this.index()) {
                        if (this.isCurrentItemEnabled()) this.processOk(); else this.playBuzzerSound();
                    } else {
                        this.select(g.row);
                        SoundManager.playCursor();
                    }
                }
                return;
            }
            return shared.apply(this, arguments);
        };
    },
});

// TOUCH in the pause menu (MOG_SceneMenu): the menu has its own tapping (a command icon = open
// it, a party portrait = pick, the arrows = scroll), but checks taps against each sprite's own
// x / y. With the 16:9 mod the menu sits 152 px to the right, so every tap missed (0.1.26 test:
// icon at x 213 in the menu, 365 on screen). Taps now go through the sprite's place on screen.
// A tap that hits nothing = back (B), like the other menus.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-touch-menu",
    patch: () => {
        if (!Scene_Menu.prototype.isOnSprite || !Scene_Menu.prototype.checkTouchOnSprites) return;
        Scene_Menu.prototype.isOnSprite = function (sprite) {
            if (!sprite || !sprite.bitmap || sprite.visible === false || sprite.opacity === 0) return false;
            const cw = sprite.bitmap.width / 2, ch = sprite.bitmap.height / 2;
            const p = sprite.worldTransform.applyInverse(new PIXI.Point(TouchInput.x, TouchInput.y));
            return p.x >= -cw && p.x <= cw && p.y >= -ch && p.y <= ch;
        };
        const check = Scene_Menu.prototype.checkTouchOnSprites;
        Scene_Menu.prototype.checkTouchOnSprites = function () {
            const list = this._statusWindow && this._statusWindow.active
                ? (this._selection || []).concat(this._arrow || [])
                : (this._commands || []);
            if (list.some((sp) => this.isOnSprite(sp))) return check.apply(this, arguments);
            const w = this._statusWindow && this._statusWindow.active ? this._statusWindow : this._commandWindow;
            if (w && w.active && w.isCancelEnabled()) asat.backOnRelease(w);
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

// ── 3a. Map with fog of war (feature 4) ──────────────────────────────────────
// Walkability from the game's own $gameMap.isPassable (any direction). Seen tiles: a radius
// round the player, kept per map in the save ($gameSystem._asatSeen, hex bit strings; the PC
// game ignores the extra field). Only seen tiles are ever sent: '.' floor, '#' wall, ' '
// unseen. No map names (ISAT's are spoilers).
asat.SEEN_RADIUS = 5;
asat.mapCache = { id: 0, w: 0, h: 0, pass: null, seen: null, dirty: false };

asat.loadSeen = (id, n) => {
    const bits = new Uint8Array(n);
    const store = $gameSystem._asatSeen || {};
    const hex = store[id];
    if (hex) {
        for (let i = 0; i < n; i++) {
            const c = parseInt(hex[i >> 2], 16) || 0;
            bits[i] = (c >> (i & 3)) & 1;
        }
    }
    return bits;
};

asat.storeSeen = () => {
    const c = asat.mapCache;
    if (!c.seen) return;
    let hex = "";
    for (let i = 0; i < c.seen.length; i += 4) {
        hex += ((c.seen[i] | (c.seen[i + 1] << 1) | (c.seen[i + 2] << 2) | (c.seen[i + 3] << 3)) & 15).toString(16);
    }
    if (!$gameSystem._asatSeen) $gameSystem._asatSeen = {};
    $gameSystem._asatSeen[c.id] = hex;
};

/** Brings the cache up to the current map, marks the player's surroundings as seen. True when something changed. */
asat.updateMap = () => {
    const id = $gameMap.mapId();
    const c = asat.mapCache;
    if (!$dataMap || $gameMap.width() <= 1 || $gameMap.height() <= 1) return false;
    if (c.id !== id || c.w !== $gameMap.width() || c.h !== $gameMap.height()) {
        const w = $gameMap.width(), h = $gameMap.height();
        const pass = new Uint8Array(w * h);
        for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
            pass[y * w + x] = [2, 4, 6, 8].some((d) => $gameMap.isPassable(x, y, d)) ? 1 : 0;
        }
        Object.assign(c, { id: id, w: w, h: h, pass: pass, seen: asat.loadSeen(id, w * h), dirty: true, revealed: false });
    }
    const r = asat.SEEN_RADIUS, px = $gamePlayer.x, py = $gamePlayer.y;
    let changed = false;
    for (let y = Math.max(0, py - r); y <= Math.min(c.h - 1, py + r); y++) {
        for (let x = Math.max(0, px - r); x <= Math.min(c.w - 1, px + r); x++) {
            const i = y * c.w + x;
            if (!c.seen[i]) { c.seen[i] = 1; changed = true; }
        }
    }
    // Auto-reveal: once 95 % of the walkable tiles are seen, the rest of the map is shown too
    // (the last corners rarely matter, and a nearly-complete map looks broken).
    if (changed && !c.revealed) {
        let walk = 0, seenWalk = 0;
        for (let i = 0; i < c.pass.length; i++) if (c.pass[i]) { walk++; if (c.seen[i]) seenWalk++; }
        if (walk > 0 && seenWalk / walk >= asat.REVEAL_AT) { c.seen.fill(1); c.revealed = true; }
    }
    if (changed) { asat.storeSeen(); c.dirty = true; }
    return c.dirty;
};
asat.REVEAL_AT = 0.95;

// Map markers (option Map Markers): save points (the event's page calls a common event that
// opens the save screen, command 352; ISAT has one shared save common event) and people to
// talk to (action-button page with a sprite that shows a message). Kind only, never the event's
// name (editor names can spoil). Only on tiles already seen; follows the event's current page.
asat.markerKind = new WeakMap();
asat.ceOpensSave = (id, depth) => {
    const ce = $dataCommonEvents[id];
    if (!ce || depth > 4) return false;
    return ce.list.some((c) => c.code === 352 || (c.code === 117 && asat.ceOpensSave(c.parameters[0], depth + 1)));
};
asat.pageKind = (page) => {
    if (!page) return null;
    if (asat.markerKind.has(page)) return asat.markerKind.get(page);
    let kind = null;
    if (page.list.some((c) => c.code === 352 || (c.code === 117 && asat.ceOpensSave(c.parameters[0], 0)))) kind = "save";
    else if (page.trigger === 0 && page.image && page.image.characterName && page.list.some((c) => c.code === 101)) kind = "talk";
    asat.markerKind.set(page, kind);
    return kind;
};
asat.markers = () => {
    const c = asat.mapCache;
    if (!asat.option("asatMarkers") || !c.seen || c.id !== $gameMap.mapId()) return [];
    const out = [];
    for (const ev of $gameMap.events()) {
        if (!ev || ev._erased || ev.isTransparent()) continue;
        const kind = asat.pageKind(ev.page());
        if (!kind) continue;
        const x = ev.x, y = ev.y;
        if (x < 0 || y < 0 || x >= c.w || y >= c.h || !c.seen[y * c.w + x]) continue;
        out.push([x, y, kind]);
    }
    return out;
};

asat.pushMapIfChanged = () => {
    if (!asat.updateMap()) return;
    const c = asat.mapCache;
    const rows = [];
    for (let y = 0; y < c.h; y++) {
        let row = "";
        for (let x = 0; x < c.w; x++) {
            const i = y * c.w + x;
            row += !c.seen[i] ? " " : c.pass[i] ? "." : "#";
        }
        rows.push(row);
    }
    asatNative.pushMap(JSON.stringify({ id: c.id, w: c.w, h: c.h, rows: rows }));
    c.dirty = false;
};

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
    if (!ImageManager.loadMenusFaces3) return "";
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
    try { t = Window_Base.prototype.convertEscapeCharacters.call(Object.create(Window_Base.prototype), t); } catch (e) { return asat.clean(s); }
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
    const text = m.text.replace(/\s+/g, " ").trim().replace(/^[\d,\]]+(?=[^\s\d.,%:\]])/, "");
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
    asat.backlog.push({ id: ++asat.backlogSeq, conv: m.conv, speaker: speaker, face: m.face || "", icon: m.speaker ? (m.icon || 0) : 0, text: text, self: asat.isSelf(speaker) });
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
            if (asat.msg && textState === this._textState) asat.msg.text += " ";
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

// ── 3e. Auto text (option Auto Text) ─────────────────────────────────────────
// Port of Omori Dual Space 3d. While a message waits for input (Window_Message.pause: end of a
// page, or a \! wait inside it), isTriggered reports a press after a delay that grows with the
// characters drawn since the previous stop. Choices, number input and item choice are never
// answered (isAnySubWindowActive).
asat.AUTO_TEXT_RATE = [0, 1.5, 1, 0.6]; // OFF, SLOW, NORMAL, FAST (wait multiplier)
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-auto-text",
    patch: () => {
        const W = Window_Message.prototype;
        const isTriggered = W.isTriggered;
        W.isTriggered = function () {
            if (isTriggered.apply(this, arguments)) {
                this._asatPauseAt = 0;
                this._asatDrawn = 0;
                return true;
            }
            const rate = asat.AUTO_TEXT_RATE[asat.option("asatAutoText")] || 0;
            if (!rate || !this.pause || this.isAnySubWindowActive()) {
                this._asatPauseAt = 0;
                return false;
            }
            // Game time (1a's clock: follows fast forward), not Graphics.frameCount, which counts
            // drawn frames (120/s on the Thor's screen).
            const now = SceneManager._getTimeInMsWithoutMobileSafari();
            if (!this._asatPauseAt) {
                this._asatPauseAt = now;
                this._asatSegLen = this._asatDrawn || 0;
                this._asatDrawn = 0;
            }
            const wait = Math.min(8000, Math.max(1000, 750 + this._asatSegLen * 27)) * rate; // ms
            if (now - this._asatPauseAt >= wait) {
                this._asatPauseAt = 0;
                return true;
            }
            return false;
        };
    },
});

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

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-state",
    patch: () => {
        if (!window.asatNative) return;
        let last = null;
        const warned = {};
        // One part failing (odd party data mid-scene, …) must not freeze the whole screen on an
        // old state: each part is tried on its own, and a failure is logged once (ASAT-js).
        const part = (name, fn, fallback) => {
            try { return fn(); } catch (e) {
                if (!warned[name]) { warned[name] = true; console.warn("asat state part failed: " + name + ": " + e); }
                return fallback;
            }
        };
        let lastMsgEvent = null;
        let lastBacklog = -1;
        setInterval(() => {
            try {
                if (document.hidden) return; // suspended: nothing to show
                const scene = SceneManager._scene ? SceneManager._scene.constructor.name : null;
                const ready = typeof $gameParty !== "undefined" && $gameParty && typeof $gameMap !== "undefined" && $gameMap;
                const inBattle = ready ? $gameParty.inBattle() : false;
                const state = { scene: scene, inBattle: inBattle };
                // Only once the saved settings are read (player, 2026-12-10: the clock flashed at
                // start with Clock OFF, from the defaults sent before config.rpgsave loaded).
                // Fallback: past Scene_Boot the config has been read (Scene_Boot.create loads it).
                if (scene && scene !== "Scene_Boot") asat.configLoaded = true;
                state.opts = asat.configLoaded ? part("opts", () => ({
                    scenes: asat.option("asatScenes"),
                    markers: asat.option("asatMarkers"),
                    clock: asat.option("asatClock"),
                }), null) : null;
                // Dim When Idle: minutes, and when the player last pressed anything (10 s steps,
                // so holding a button doesn't resend the state every tick).
                state.dimIdle = [0, 1, 5][asat.option("asatDimIdle")] || 0;
                state.activeAt = Math.floor(asat.lastActivity / 10000) * 10000;
                if (asat.achUnlock && Date.now() - asat.achUnlock.at < 8000) state.achUnlock = asat.achUnlock;
                if (asat.backlogSeq !== lastBacklog) {
                    lastBacklog = asat.backlogSeq;
                    part("backlog", () => asatNative.pushBacklog(JSON.stringify(asat.backlog)));
                }
                // Game data only once a game is running (title screen: no party).
                if (ready && asat.playing() && ($gameMap.mapId() > 0 || inBattle)) {
                    state.gold = part("gold", () => $gameParty.gold(), 0);
                    state.battle = part("battle", () => asat.battleState(), null);
                    if (!inBattle) {
                        state.story = part("story", () => asat.storyScene() || asat.longTalk(), false);
                        part("map", () => asat.pushMapIfChanged());
                        state.player = [$gamePlayer.x, $gamePlayer.y, $gamePlayer.direction()];
                        state.mapId = $gameMap.mapId();
                        state.marks = part("marks", () => asat.markers(), []);
                        state.party = part("party", () => asat.party(), []);
                        state.paramNames = part("paramNames", () => asat.paramNames(), []);
                        state.canGear = part("canGear", () => asat.canChangeGear(), false);
                        state.preview = asat.equipPreview || null;
                        part("pockets", () => asat.pushPocketsIfChanged());
                        // Diagnosis: a message on screen that isn't counted as a scene, logged
                        // once per event (mechanics only: ids and triggers, never text).
                        const i = $gameMap._interpreter;
                        const key = i && i.isRunning() ? $gameMap.mapId() + ":" + i._eventId : null;
                        if (key && $gameMessage.isBusy() && !state.story && key !== lastMsgEvent) {
                            lastMsgEvent = key;
                            const ev = $gameMap.event(i._eventId);
                            console.log("asat message, not a scene: map " + key + " startTrigger " + i._asatTrigger +
                                " nowTrigger " + (ev ? ev._trigger : "-"));
                        }
                    }
                }
                const json = JSON.stringify(state);
                if (json !== last) {
                    last = json;
                    asatNative.push(json);
                }
            } catch (e) {
                // Game objects are not ready during boot; try again next tick.
            }
        }, 250);
    },
});

// ── 4a. Achievements (player, 2026-12-09: like Omori Dual Space's, in the game) ──
// Title screen → "Achievements": every achievement in a grid. Unlocked ones in colour, locked
// ones greyed; hidden locked ones show as "?" until the player presses X (RPG Maker "shift")
// on that one. The list comes from AchievementList.kt: Steam's schema after a Steam sign-in
// in the app's setup screen (real icons, hidden flags), else nwcompat's list, where every
// locked one counts as hidden. Icons: Steam's images, served at asat-ach/<file>.
asat.achievements = () => {
    try {
        return JSON.parse(asatNative.achievements());
    } catch (e) {
        return { list: [] };
    }
};
asat.achUnlocked = (a) => a.steamAt > 0 || a.here;

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-achievements",
    patch: () => {
        if (!window.asatNative || typeof Window_TitleCommand === "undefined") return;
        const MONTHS = ["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"];
        const ICON = 64;

        // Icon bitmaps (colour, or our own grey version), loaded with a plain Image from the
        // same origin, so the game's canvas stays drawable. onReady runs once one arrives.
        const cache = {};
        const iconBitmap = (file, gray, onReady) => {
            if (!file) return null;
            const key = file + (gray ? "#g" : "");
            let e = cache[key];
            if (!e) {
                e = cache[key] = { bmp: null, waiting: [] };
                const img = new Image();
                img.onload = () => {
                    const bmp = new Bitmap(img.width, img.height);
                    if (gray) bmp.context.filter = "grayscale(1) brightness(0.6)";
                    bmp.context.drawImage(img, 0, 0);
                    bmp.context.filter = "none";
                    bmp._setDirty();
                    e.bmp = bmp;
                    const w = e.waiting;
                    e.waiting = [];
                    w.forEach((f) => f());
                };
                img.onerror = () => { e.waiting = []; };
                img.src = "asat-ach/" + file;
            }
            if (!e.bmp && onReady) e.waiting.push(onReady);
            return e.bmp;
        };
        /** What may be shown of `a` right now. */
        const view = (a, revealed) => {
            const on = asat.achUnlocked(a);
            const secret = a.hidden && !on && !revealed[a.id];
            let status = "LOCKED";
            if (a.steamAt > 0) {
                const d = new Date(a.steamAt * 1000);
                status = "UNLOCKED " + d.getDate() + " " + MONTHS[d.getMonth()] + " " + d.getFullYear();
            } else if (a.here) {
                status = "UNLOCKED";
            }
            return { on: on, secret: secret, status: status };
        };
        const frame = (c, x, y, size, color) => {
            c.fillRect(x, y, size, 2, color);
            c.fillRect(x, y + size - 2, size, 2, color);
            c.fillRect(x, y, 2, size, color);
            c.fillRect(x + size - 2, y, 2, size, color);
        };
        const drawIcon = (win, a, revealed, x, y, size, onReady) => {
            const v = view(a, revealed);
            const c = win.contents;
            if (v.secret) {
                c.fillRect(x, y, size, size, "rgba(255,255,255,0.08)");
                frame(c, x, y, size, "rgba(255,255,255,0.35)");
                const fs = c.fontSize;
                c.fontSize = Math.round(size * 0.55);
                c.textColor = "rgba(255,255,255,0.6)";
                c.drawText("?", x, y, size, size, "center");
                c.fontSize = fs;
                win.resetTextColor();
                return;
            }
            // Steam's own grey icon when there is one; else ours.
            const bmp = v.on ? iconBitmap(a.icon, false, onReady)
                : a.iconGray ? iconBitmap(a.iconGray, false, onReady) : iconBitmap(a.icon, true, onReady);
            if (bmp) {
                c.paintOpacity = v.on ? 255 : 190;
                c.blt(bmp, 0, 0, bmp.width, bmp.height, x, y, size, size);
                c.paintOpacity = 255;
            } else {
                c.fillRect(x, y, size, size, v.on ? "rgba(255,255,255,0.5)" : "rgba(255,255,255,0.15)");
            }
        };

        // --- windows ---
        function Window_AsatAchHeader() { this.initialize.apply(this, arguments); }
        Window_AsatAchHeader.prototype = Object.create(Window_Base.prototype);
        Window_AsatAchHeader.prototype.constructor = Window_AsatAchHeader;
        Window_AsatAchHeader.prototype.setData = function (data) {
            this.contents.clear();
            const done = data.list.filter(asat.achUnlocked).length;
            // 48 px in from each side: ISAT's window frame draws its L / R badges in the corners.
            this.drawText("Achievements", 48, 0, 400);
            this.drawText(data.list.length ? done + " / " + data.list.length : "", 0, 0, this.contents.width - 48, "right");
        };

        function Window_AsatAchGrid() { this.initialize.apply(this, arguments); }
        Window_AsatAchGrid.prototype = Object.create(Window_Selectable.prototype);
        Window_AsatAchGrid.prototype.constructor = Window_AsatAchGrid;
        Window_AsatAchGrid.prototype.initialize = function (x, y, w, h) {
            this._data = { list: [] };
            this.revealed = {};
            Window_Selectable.prototype.initialize.call(this, x, y, w, h);
        };
        Window_AsatAchGrid.prototype.maxCols = function () { return 8; };
        Window_AsatAchGrid.prototype.spacing = function () { return 0; };
        Window_AsatAchGrid.prototype.itemHeight = function () { return 80; };
        Window_AsatAchGrid.prototype.maxItems = function () { return this._data.list.length; };
        Window_AsatAchGrid.prototype.item = function () { return this._data.list[this.index()]; };
        Window_AsatAchGrid.prototype.setData = function (data) {
            this._data = data;
            this.refresh();
            this.select(0);
        };
        Window_AsatAchGrid.prototype.drawItem = function (index) {
            const a = this._data.list[index];
            if (!a) return;
            const r = this.itemRect(index);
            const x = r.x + Math.floor((r.width - ICON) / 2);
            const y = r.y + Math.floor((r.height - ICON) / 2);
            drawIcon(this, a, this.revealed, x, y, ICON, () => { if (this.contents) this.redrawItem(index); });
        };
        Window_AsatAchGrid.prototype.update = function () {
            Window_Selectable.prototype.update.call(this);
            if (this.active && Input.isTriggered("shift")) {
                const a = this.item();
                if (a && a.hidden && !asat.achUnlocked(a)) {
                    this.revealed[a.id] = !this.revealed[a.id];
                    SoundManager.playCursor();
                    this.redrawItem(this.index());
                    this.updateHelp();
                }
            }
        };
        // TOUCH (0.1.28): a tap on the hidden achievement under the cursor shows / hides it, like X.
        Window_AsatAchGrid.prototype.onTouch = function (triggered) {
            if (triggered && this.active && asat.touchOn && asat.touchOn()) {
                const hit = this.hitTest(this.canvasToLocalX(TouchInput.x), this.canvasToLocalY(TouchInput.y));
                const a = this.item();
                if (hit >= 0 && hit === this.index() && a && a.hidden && !asat.achUnlocked(a)) {
                    this.revealed[a.id] = !this.revealed[a.id];
                    SoundManager.playCursor();
                    this.redrawItem(this.index());
                    this.updateHelp();
                    return;
                }
            }
            return Window_Selectable.prototype.onTouch.apply(this, arguments);
        };
        // A tap on the info box below (player, 0.1.36: it went back like a tap beside the
        // menu): shows / hides a hidden achievement, like X; else it does nothing.
        Window_AsatAchGrid.prototype.processTouch = function () {
            const info = this._helpWindow;
            if (info && this.isOpenAndActive() && asat.touchOn && asat.touchOn() && TouchInput.isTriggered()) {
                const p = info.worldTransform.applyInverse(new PIXI.Point(TouchInput.x, TouchInput.y));
                if (p.x >= 0 && p.y >= 0 && p.x < info.width && p.y < info.height) {
                    TouchInput._triggered = false;
                    const a = this.item();
                    if (a && a.hidden && !asat.achUnlocked(a)) {
                        this.revealed[a.id] = !this.revealed[a.id];
                        SoundManager.playCursor();
                        this.redrawItem(this.index());
                        this.updateHelp();
                    }
                    return;
                }
            }
            return Window_Selectable.prototype.processTouch.apply(this, arguments);
        };
        Window_AsatAchGrid.prototype.updateHelp = function () {
            if (this._helpWindow) this._helpWindow.setItem(this.item(), this.revealed);
        };

        function Window_AsatAchInfo() { this.initialize.apply(this, arguments); }
        Window_AsatAchInfo.prototype = Object.create(Window_Base.prototype);
        Window_AsatAchInfo.prototype.constructor = Window_AsatAchInfo;
        Window_AsatAchInfo.prototype.setItem = function (a, revealed) {
            this.contents.clear();
            this._item = a;
            this._revealed = revealed;
            if (!a) {
                this.drawText("No achievement list yet.", 0, 0, this.contents.width);
                return;
            }
            const v = view(a, revealed);
            const big = 96;
            drawIcon(this, a, revealed, 0, Math.floor((this.contents.height - big) / 2), big, () => {
                if (this._item === a) this.setItem(a, this._revealed);
            });
            const tx = big + 16;
            const w = this.contents.width - tx;
            this.contents.fontSize = 20;
            const sw = this.textWidth(v.status);
            this.changeTextColor(v.on ? this.normalColor() : this.systemColor());
            this.drawText(v.status, tx, 0, w, "right");
            this.resetTextColor();
            this.contents.fontSize = this.standardFontSize();
            this.drawText(v.secret ? "Hidden achievement" : a.name, tx, 0, w - sw - 12);
            this.contents.fontSize = 22;
            const text = v.secret ? "Press X or tap here to show its name and description." : a.desc;
            const words = String(text || "").split(/\s+/);
            const lines = [];
            let line = "";
            for (const word of words) {
                const t = line ? line + " " + word : word;
                if (this.textWidth(t) > w && line) { lines.push(line); line = word; } else line = t;
            }
            if (line) lines.push(line);
            if (!v.secret && a.hidden && !v.on) lines.push("(Hidden: X or a tap here hides it again.)");
            lines.slice(0, 3).forEach((l, i) => this.drawText(l, tx, 40 + i * 28, w));
            this.contents.fontSize = this.standardFontSize();
        };

        // --- the scene ---
        function Scene_AsatAchievements() { this.initialize.apply(this, arguments); }
        Scene_AsatAchievements.prototype = Object.create(Scene_Base.prototype);
        Scene_AsatAchievements.prototype.constructor = Scene_AsatAchievements;
        window.Scene_AsatAchievements = Scene_AsatAchievements;
        Scene_AsatAchievements.prototype.create = function () {
            Scene_Base.prototype.create.call(this);
            const back = new Sprite(SceneManager.backgroundBitmap());
            back.setColorTone([-90, -90, -90, 0]);
            this.addChild(back);
            this.createWindowLayer();
            // 816×624 in the middle, also with the widescreen mod (like its framed menus).
            const W = Math.min(Graphics.boxWidth, 816), H = Math.min(Graphics.boxHeight, 624);
            const X = Math.floor((Graphics.boxWidth - W) / 2), Y = Math.floor((Graphics.boxHeight - H) / 2);
            this._data = asat.achievements();
            const header = new Window_AsatAchHeader(X, Y, W, 72);
            const infoH = 170;
            const grid = new Window_AsatAchGrid(X, Y + 72, W, H - 72 - infoH);
            const info = new Window_AsatAchInfo(X, Y + H - infoH, W, infoH);
            header.setData(this._data);
            grid.setHelpWindow(info);
            grid.setHandler("cancel", this.popScene.bind(this));
            grid.setHandler("ok", () => grid.activate());
            grid.setData(this._data);
            if (!this._data.list.length) info.setItem(null);
            grid.activate();
            this.addWindow(header);
            this.addWindow(grid);
            this.addWindow(info);
        };
        // No L / R badges here (player, 0.1.36: they did nothing). ISAT's snippet plugin adds them
        // to every scene it doesn't list (Scene_Base.start → createLRSprite).
        Scene_AsatAchievements.prototype.createLRSprite = function () {};
        Scene_AsatAchievements.prototype.start = function () {
            Scene_Base.prototype.start.call(this);
            this.startFadeIn(this.fadeSpeed(), false);
        };

        // --- title command, before Options ---
        const makeList = Window_TitleCommand.prototype.makeCommandList;
        Window_TitleCommand.prototype.makeCommandList = function () {
            makeList.call(this);
            this.addCommand("Achievements", "asatAch", true);
            const mine = this._list.pop();
            const at = this._list.findIndex((c) => c.symbol === "options");
            this._list.splice(at >= 0 ? at : this._list.length, 0, mine);
        };
        const createCommands = Scene_Title.prototype.createCommandWindow;
        Scene_Title.prototype.createCommandWindow = function () {
            createCommands.call(this);
            this._commandWindow.setHandler("asatAch", () => {
                this._commandWindow.close();
                SceneManager.push(Scene_AsatAchievements);
            });
        };
        console.log("asat: achievements screen ready");
    },
});

// 1g. Draw only when the game changed (player, 2026-12-14: "build the 60 fps cap"). MV's loop
//     updates in fixed 1/60 s steps but drew the screen on every requestAnimationFrame: ~100-108
//     draws/s on the Thor's 120 Hz screen, half of them identical to the last (measured: our app
//     6.1-6.3 W vs idle 3.2 W). Now a frame without a game update is not drawn: the canvas keeps
//     its last picture (preserveDrawingBuffer, 1f). Fast forward (R2) still draws once per frame.
//     Pushed last, so it wraps every other renderScene patch (side bars, etc.).
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-60fps",
    patch: () => {
        let changed = true;
        const update = SceneManager.updateScene;
        SceneManager.updateScene = function () {
            changed = true;
            return update.apply(this, arguments);
        };
        const render = SceneManager.renderScene;
        SceneManager.renderScene = function () {
            if (!changed) return;
            changed = false;
            return render.apply(this, arguments);
        };
    },
});
