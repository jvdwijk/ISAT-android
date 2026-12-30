// Ayn Stars And Time patches, part 2 of 18: Full-height picture, widescreen mod windows, view diary.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1b0. Devices with one screen (OneScreen.kt): 0 = there is a 2nd screen, 1 = the companion sits
//      beside the battle picture, 2 = one screen too narrow for that. Asked once here, before the
//      first scene; the app sets it again when a 2nd screen came or went.
asat.oneScreen = 0;
asat.setOneScreen = (mode) => { asat.oneScreen = mode; };
try { asat.oneScreen = asatNative.oneScreen(); } catch (e) {}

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

// 1b3. Images wider or taller than the GPU takes (player, 2026-12-26: a boss fight showed a black
//      block where the boss should be). The WebView's WebGL takes textures up to
//      MAX_TEXTURE_SIZE (4096 on the Thor); a PC usually takes 16384. Some battler sheets are
//      bigger (one is 9792 x 2640), and an over-size texture draws as solid black. The game's own
//      tint path (Sprite._executeTint, used while a foe flashes when targeted) already copies just
//      the frame into a small canvas, which is why it showed then. This does the same, without
//      the tint, for any sprite whose image is too big. Only the frame in use goes to the GPU.
asat.maxTexture = 0;
asat.textureLimit = () => {
    if (!asat.maxTexture) {
        const gl = Graphics._renderer && Graphics._renderer.gl;
        asat.maxTexture = (gl && gl.getParameter(gl.MAX_TEXTURE_SIZE)) || Infinity;
    }
    return asat.maxTexture;
};
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-big-images",
    patch: () => {
        const refresh = Sprite.prototype._refresh;
        Sprite.prototype._refresh = function () {
            refresh.call(this);
            const b = this._bitmap;
            // Tinted sprites already draw from their own small canvas.
            if (!b || !b.baseTexture || this.texture.baseTexture !== b.baseTexture) return;
            const max = asat.textureLimit();
            if (b.width <= max && b.height <= max) return;
            const f = this._realFrame;
            if (!(f.width > 0 && f.height > 0)) return;
            let k = this._asatCrop;
            if (!k) {
                const canvas = document.createElement("canvas");
                k = this._asatCrop = { canvas, context: canvas.getContext("2d"), texture: null };
            }
            k.canvas.width = f.width; // also clears it
            k.canvas.height = f.height;
            k.context.drawImage(b.__canvas || b._image || b.canvas, f.x, f.y, f.width, f.height, 0, 0, f.width, f.height);
            if (!k.texture) k.texture = new PIXI.BaseTexture(k.canvas);
            k.texture.width = f.width;
            k.texture.height = f.height;
            k.texture.scaleMode = b.baseTexture.scaleMode;
            k.texture.update();
            this.texture.baseTexture = k.texture;
            this.texture.frame = new Rectangle(0, 0, f.width, f.height);
            this.texture._updateID++;
        };
    },
});

// 1i. Answers drawn over each other (player, 2026-12-30). The game notes how many lines an answer
//     took when it wraps, but finds that note by the answer's raw text. An answer that comes from a
//     variable (\v[n]) never matches, so it counts as one line and the next answer is drawn over its
//     second. The note it can't place gets an empty name, which also hides the notes after it.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-choice-lines",
    patch: () => {
        const calcLines = Window_ChoiceList.prototype.calcLines;
        if (!calcLines) return;
        Window_ChoiceList.prototype.calcLines = function (index) {
            const lines = calcLines.apply(this, arguments);
            const raw = $gameMessage.choices()[index];
            const notes = this._choicesRec;
            if (lines !== 1 || !raw || !notes) return lines;
            let text = raw;
            for (let i = 0; i < 5 && /\\v\[\d+\]/i.test(text); i++) {
                text = text.replace(/\\v\[(\d+)\]/gi, (_, n) => $gameVariables.value(Number(n)));
            }
            const key = Object.keys(notes).find((k) => k && notes[k] > 1 && text.includes(k));
            return key ? notes[key] : lines;
        };
    },
});

// 1j. Answers drawn over the portrait (player, 2026-12-30). The game puts the answers next to the
//     portrait only if its image has loaded by then. The first portrait after a map change can still be
//     loading here, and the answers are placed once, so they stayed at the left, over it. A portrait
//     that is on its way in counts as shown while they're placed.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-choice-portrait",
    patch: () => {
        const place = Window_ChoiceList.prototype.updatePlacement;
        Window_ChoiceList.prototype.updatePlacement = function () {
            const bust = this._messageWindow && this._messageWindow._messageBodyBustSprite;
            if (!bust || !bust._bustName || !(bust._opacityTarget > 0)) return place.apply(this, arguments);
            const before = $gameTemp._displayingBust;
            $gameTemp._displayingBust = true;
            try {
                return place.apply(this, arguments);
            } finally {
                $gameTemp._displayingBust = before;
            }
        };
    },
});
