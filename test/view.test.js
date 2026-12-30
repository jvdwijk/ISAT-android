// What reaches the screen: the picture's scale (asat-parts 1b, patch asat-scale), the renderer that
// keeps its last frame (1f, asat-keep-frame) and drawing only after a game update (1g, asat-60fps).
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

test("the picture gets the largest scale that fits, on either axis", () => {
    const ctx = load({ innerWidth: 1200, innerHeight: 450 });
    const Graphics = { _stretchEnabled: true, _scale: 1, _width: 800, _height: 600 };
    set(ctx, { Graphics });
    patch(ctx, "asat-scale");
    Graphics._updateRealScale();
    assert.equal(Graphics._realScale, 0.75); // height is the limit; not snapped to 0.5
    set(ctx, { innerWidth: 400 });
    Graphics._updateRealScale();
    assert.equal(Graphics._realScale, 0.5); // width is the limit
});

test("without stretching, the game's own scale is used", () => {
    const ctx = load();
    const Graphics = { _stretchEnabled: false, _scale: 1.25, _width: 800, _height: 600 };
    set(ctx, { Graphics });
    patch(ctx, "asat-scale");
    Graphics._updateRealScale();
    assert.equal(Graphics._realScale, 1.25);
});

/** Graphics with asat-keep-frame applied; `Renderer` stands in for PIXI's. */
function keepFrame(Renderer) {
    const warnings = [];
    const ctx = load({ console: { ...console, warn: (...a) => warnings.push(a) } });
    const Graphics = { _canvas: { id: "game" }, _width: 800, _height: 600, _renderer: "old" };
    set(ctx, { Graphics, PIXI: { Renderer } });
    patch(ctx, "asat-keep-frame");
    Graphics._createRenderer();
    return { Graphics, warnings };
}

test("the renderer keeps its last frame, on the game's canvas at the game's size", () => {
    let opts;
    const { Graphics } = keepFrame(class { constructor(o) { opts = o; } }); // no accessibility plugin
    assert.equal(opts.preserveDrawingBuffer, true);
    assert.equal(opts.view, Graphics._canvas);
    assert.deepEqual([opts.width, opts.height, opts.resolution], [800, 600, 1]);
    assert.ok(Graphics._renderer);
});

test("pictures no longer on screen are freed at the next check, as in the engine", () => {
    const { Graphics } = keepFrame(class { constructor() { this.textureGC = { maxIdle: 3600 }; } });
    assert.equal(Graphics._renderer.textureGC.maxIdle, 1);
});

test("PIXI's accessibility overlay is switched off, and can be destroyed again safely", () => {
    for (const fails of [false, true]) {
        let destroyed = 0;
        const accessibility = { destroy() { destroyed++; if (fails) throw new Error("no"); } };
        const { Graphics } = keepFrame(class { constructor() { this.plugins = { accessibility }; } });
        assert.equal(destroyed, 1);
        assert.notEqual(Graphics._renderer.plugins.accessibility, accessibility);
        Graphics._renderer.plugins.accessibility.destroy(); // PIXI destroys every plugin at the end
        assert.equal(destroyed, 1);
    }
});

test("a renderer that can't be made leaves none, with a warning", () => {
    const { Graphics, warnings } = keepFrame(class { constructor() { throw new Error("no WebGL"); } });
    assert.equal(Graphics._renderer, null);
    assert.equal(warnings.length, 1);
});

test("a frame without a game update isn't drawn; several updates draw once", () => {
    const calls = [];
    const ctx = load();
    const SceneManager = {
        updateScene(...a) { calls.push(["update", this === SceneManager, ...a]); return "u"; },
        renderScene(...a) { calls.push(["render", this === SceneManager, ...a]); return "r"; },
    };
    set(ctx, { SceneManager });
    patch(ctx, "asat-60fps");
    SceneManager.renderScene(); // the first frame is always drawn
    SceneManager.renderScene();
    assert.equal(calls.length, 1);
    assert.equal(SceneManager.updateScene(7), "u");
    SceneManager.updateScene(8); // fast forward
    assert.equal(SceneManager.renderScene(9), "r");
    SceneManager.renderScene();
    assert.deepEqual(calls, [["render", true], ["update", true, 7], ["update", true, 8], ["render", true, 9]]);
});

test("an answer from a variable that wraps gets the lines it takes, so the next isn't drawn over it", () => {
    const ctx = load();
    // As the game's own: finds a note by the raw text, and stops at the empty one.
    class Window_ChoiceList {
        calcLines(i) {
            const key = Object.keys(this._choicesRec).find((k) => choices[i].includes(k));
            return key ? this._choicesRec[key] : 1;
        }
    }
    const choices = ["Short", "Long one", '"\\v[7]"<<v[1] < 2>>', "After it", "Last"];
    const vars = { 7: "From \\V[8]", 8: "a variable" };
    set(ctx, { Window_ChoiceList, $gameMessage: { choices: () => choices }, $gameVariables: { value: (n) => vars[n] } });
    patch(ctx, "asat-choice-lines");
    const w = new Window_ChoiceList();
    w._choicesRec = { _doneList: ["Short"], "Long one": 2, '"From a variable"': 2, "": 2, "After it": 3 };
    assert.deepEqual([0, 1, 2, 3, 4].map((i) => w.calcLines(i)), [1, 2, 2, 3, 1]);
});

test("answers go next to a portrait that is still loading, and to the left without one", () => {
    const ctx = load();
    const $gameTemp = { _displayingBust: null };
    class Window_ChoiceList {
        constructor(bust) { this._messageWindow = { _messageBodyBustSprite: bust }; }
        // As the game's own newLineX: room for the portrait only when it counts as shown.
        updatePlacement() {
            if (this.fails) throw new Error("no");
            this.x = $gameTemp._displayingBust ? 239 : 20;
        }
    }
    set(ctx, { Window_ChoiceList, $gameTemp });
    patch(ctx, "asat-choice-portrait");
    const x = (bust) => { const w = new Window_ChoiceList(bust); w.updatePlacement(); return w.x; };
    assert.equal(x({ _bustName: "A[BUST]", _opacityTarget: 255 }), 239); // no bitmap yet
    assert.equal(x({ _bustName: "", _opacityTarget: 255 }), 20);
    assert.equal(x({ _bustName: "A[BUST]", _opacityTarget: 0 }), 20); // on its way out
    assert.equal(x(undefined), 20);
    const w = new Window_ChoiceList({ _bustName: "A[BUST]", _opacityTarget: 255 });
    w.fails = true;
    assert.throws(() => w.updatePlacement());
    assert.equal($gameTemp._displayingBust, null); // always put back
});
