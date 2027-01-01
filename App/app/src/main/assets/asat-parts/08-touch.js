// Ayn Stars And Time patches, part 8 of 18: Touch in menus and dialogue.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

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

        // The prologue turns the mouse off by never listening (AS_InputSettings): listen after all.
        if (asat.game === "prologue") {
            TouchInput.initialize = function () {
                this.clear();
                this._setupEventHandlers();
            };
        }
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
