// Ayn Stars And Time patches, part 17 of 18: Achievements screen.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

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
        if (asat.game !== "isat") return; // the prologue has none on Steam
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
