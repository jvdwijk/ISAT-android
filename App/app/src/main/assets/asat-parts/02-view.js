// Ayn Stars And Time patches, part 2 of 18: Full-height picture, widescreen mod windows, view diary.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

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
