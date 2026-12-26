// A stand-in for the bits of RPG Maker the touch patches use (asat-parts: asat-touch,
// asat-tap-foes, asat-touch-options, asat-touch-files, asat-touch-menu): TouchInput with a
// frame loop, selectable windows with a place on screen, scenes. Fingers go down, move and lift
// with press() / move() / release(); frame() runs one game frame the way RPG Maker orders it
// (TouchInput.update, then the scene, then the windows).
"use strict";
const { load, set } = require("./harness");

function touchWorld(globals = {}) {
    const listeners = {};
    const ctx = load(globals);
    ctx.document.addEventListener = (type, fn) => { (listeners[type] = listeners[type] || []).push(fn); };

    const TouchInput = {
        x: 0, y: 0, _triggered: false, _pressed: false, _events: {}, started: 0,
        isTriggered() { return this._triggered; },
        isPressed() { return this._pressed; },
        update() {},
        _onTouchStart() { this.started++; },
        _onTouchEnd() {},
        _onTouchCancel() {},
        _onTouchMove() {},
        _onCancel() {},
    };
    const Input = { _latestButton: null, _pressedTime: 5 };
    const Graphics = { frameCount: 0, pageToCanvasX: (x) => x, pageToCanvasY: (y) => y };
    function Point(x, y) { this.x = x; this.y = y; }
    /** A world transform that only moves things: (x, y) on screen = (dx, dy) + local. */
    const at = (dx, dy) => ({ tx: dx, ty: dy, applyInverse: (p) => new Point(p.x - dx, p.y - dy) });

    class Window_Base {
        constructor({ x = 0, y = 0, width = 200, height = 200 } = {}) {
            Object.assign(this, { x, y, width, height, visible: true, alpha: 1, parent: null, children: [] });
            this.worldTransform = at(x, y);
        }
        isOpen() { return true; }
    }
    class Window_Selectable extends Window_Base {
        constructor(opts = {}) {
            super(opts);
            Object.assign(this, { active: !!opts.active, _index: opts.index || 0, _n: opts.items || 3, _cols: opts.cols || 1 });
            this.log = [];
        }
        index() { return this._index; }
        maxItems() { return this._n; }
        maxCols() { return this._cols; }
        select(i) { this._index = i; this.log.push("select " + i); }
        processOk() { this.log.push("ok"); }
        processCancel() { this.log.push("cancel"); }
        playBuzzerSound() { this.log.push("buzz"); }
        isOpenAndActive() { return this.active && this.isOpen(); }
        isCancelEnabled() { return true; }
        isCurrentItemEnabled() { return true; }
        isTouchedInsideFrame() {
            const tx = TouchInput.x, ty = TouchInput.y;
            return tx >= this.x && ty >= this.y && tx < this.x + this.width && ty < this.y + this.height;
        }
        activate() { this.active = true; }
        deactivate() { this.active = false; }
        cursorDown() { this.log.push("down"); }
        processTouch() { this.log.push("touch"); }
        canvasToLocalX(x) { return x - this.x; }
        canvasToLocalY(y) { return y - this.y; }
    }
    class Window_Message extends Window_Base { isTriggered() { return false; } }
    class Window_ChoiceList extends Window_Selectable {}
    class Window_BattleEnemy extends Window_Selectable {}
    class Window_BattleActor extends Window_Selectable {}
    // A scene is a PIXI stage: visible, alpha 1.
    class Scene_Base { constructor() { this.children = []; this.visible = true; this.alpha = 1; } update() {} add(w) { w.parent = this; this.children.push(w); return w; } }
    class Scene_Map extends Scene_Base { processMapTouch() { this.walked = true; } }
    class Scene_Battle extends Scene_Base {}
    class Scene_Menu extends Scene_Base {}

    set(ctx, {
        TouchInput, Input, Graphics, PIXI: { Point },
        Window_Base, Window_Selectable, Window_Message, Window_ChoiceList, Window_BattleEnemy, Window_BattleActor,
        Scene_Base, Scene_Map, Scene_Battle, Scene_Menu,
        SceneManager: { _scene: new Scene_Base() },
        SoundManager: { playCursor() {} },
    });

    const world = {
        ctx, TouchInput, Input, Graphics, at, listeners,
        scene: (S = Scene_Base) => (ctx.SceneManager._scene = new S()),
        /** One game frame: TouchInput.update, the scene, then every window's processTouch. */
        frame() {
            Graphics.frameCount++;
            TouchInput.update();
            const s = ctx.SceneManager._scene;
            if (s && s.update) s.update();
            const walk = (o) => { for (const c of o.children || []) { if (c.processTouch) c.processTouch(); walk(c); } };
            if (s) walk(s);
            TouchInput._triggered = false;
        },
        press(x, y) { TouchInput.x = x; TouchInput.y = y; TouchInput._triggered = true; TouchInput._pressed = true; },
        move(x, y) { TouchInput.x = x; TouchInput.y = y; },
        release() { TouchInput._pressed = false; },
        /** A whole tap at (x, y): down for one frame, up the next. */
        tap(x, y) { world.press(x, y); world.frame(); world.release(); world.frame(); },
    };
    return world;
}

module.exports = { touchWorld };
