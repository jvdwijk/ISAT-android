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
