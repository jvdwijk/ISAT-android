// Ayn Stars And Time patches, part 9 of 18: Touch in OPTIONS and gear, the save list and the pause menu.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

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
