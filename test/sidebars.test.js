// The bars beside the picture (asat-parts 1g, patch asat-sidebars): BLUR copies the frame small,
// STARS draws one canvas per bar, both dimmed by the game's fades.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

/** A 1000 × 500 page with the game's picture in the middle; `option` = the Side Bars value. */
function world(option, picture = { left: 200, right: 800 }) {
    const canvases = [], body = [], timers = [], order = [];
    const time = { now: 1000 };
    class Scene_Map {}
    class Scene_Battle {}
    class Scene_Title {}
    const canvas = () => {
        const c = { tag: "canvas", style: {}, width: 0, height: 0, copies: [], arcs: [], fills: [] };
        const g = {
            drawImage: (...a) => { order.push("copy"); c.copies.push(a); },
            fillRect: (...a) => c.fills.push(a),
            beginPath() {}, fill() {},
            arc: (x, y, r) => c.arcs.push({ x, y, r }),
        };
        c.getContext = () => g;
        canvases.push(c);
        return c;
    };
    const ctx = load();
    const src = { width: 800, height: 600, getBoundingClientRect: () => ({ ...picture }) };
    const SceneManager = { _scene: new Scene_Map(), renderScene(...a) { order.push("render"); this.args = a; } };
    set(ctx, {
        SceneManager, Scene_Map, Scene_Battle,
        Graphics: { _canvas: src },
        $gameScreen: { value: 255, brightness() { return this.value; } },
        ConfigManager: { asatSidebars: option },
        performance: { now: () => time.now },
        setInterval: (fn) => timers.push(fn),
    });
    ctx.document.createElement = (tag) =>
        tag === "canvas" ? canvas() : { tag, style: {}, children: [], appendChild(c) { this.children.push(c); } };
    ctx.document.body = { get firstChild() { return body[0] || null; }, insertBefore: (el) => body.unshift(el) };
    ctx.document.documentElement = { clientWidth: 1000, clientHeight: 500 };
    patch(ctx, "asat-sidebars");
    const tick = () => timers.forEach((fn) => fn());
    tick();
    const [bg, left, right] = canvases;
    const frames = (n) => { for (let i = 0; i < n; i++) SceneManager.renderScene(); };
    return { ctx, SceneManager, Scene_Title, bg, sky: body.find((e) => e.tag === "div"), left, right, src, order, time, tick, frames };
}

test("the option picks BLUR or STARS, also while playing", () => {
    const w = world(0);
    assert.deepEqual([w.bg.style.display, w.sky.style.display], ["", "none"]);
    w.ctx.ConfigManager.asatSidebars = 1;
    w.tick();
    assert.deepEqual([w.bg.style.display, w.sky.style.display], ["none", ""]);
    assert.equal(w.bg.style.pointerEvents, "none"); // never in the way of a touch
    assert.equal(w.sky.style.pointerEvents, "none");
});

test("BLUR: every 4th frame is copied small, after the game has drawn it", () => {
    const w = world(0);
    w.SceneManager.renderScene("x");
    assert.deepEqual(w.SceneManager.args, ["x"]);
    w.frames(7);
    assert.equal(w.bg.copies.length, 2);
    assert.deepEqual(w.bg.copies[0], [w.src, 0, 0, 48, 27]);
    assert.deepEqual(w.order.slice(0, 5), ["render", "render", "render", "render", "copy"]);
    assert.equal(w.left.fills.length, 0); // no stars meanwhile
    w.src.width = 0; // no picture yet
    w.frames(4);
    assert.equal(w.bg.copies.length, 2);
});

test("BLUR dims with the screen fade and the scene fade, whichever is darker", () => {
    const w = world(0);
    const opacity = () => { w.frames(4); return Number(w.bg.style.opacity); };
    assert.equal(opacity(), 1);
    w.ctx.$gameScreen.value = 127.5;
    assert.equal(opacity(), 0.5);
    w.SceneManager._scene._fadeSprite = { visible: true, opacity: 204 };
    assert.equal(opacity(), 0.2);
    w.SceneManager._scene._fadeSprite.visible = false;
    assert.equal(opacity(), 0.5);
    w.SceneManager._scene = new w.Scene_Title(); // the screen fade belongs to map and battle
    assert.equal(opacity(), 1);
});

test("STARS: one canvas per bar, sized to it in device pixels, every 6th frame", () => {
    const w = world(1, { left: 200, right: 700 });
    set(w.ctx, { devicePixelRatio: 2 });
    w.frames(1);
    assert.deepEqual([w.left.style.left, w.left.style.width, w.left.width, w.left.height], ["0px", "200px", 400, 1000]);
    assert.deepEqual([w.right.style.left, w.right.style.width, w.right.width], ["700px", "300px", 600]);
    assert.ok(w.left.arcs.length > 0 && w.right.arcs.length > 0);
    w.frames(5);
    assert.equal(w.left.fills.length, 1);
    w.frames(1);
    assert.equal(w.left.fills.length, 2);
    assert.equal(w.bg.copies.length, 0); // no blur meanwhile
});

test("STARS drift left with time, never more than 0.3 s in one step", () => {
    const step = (ms) => {
        const w = world(1);
        w.frames(1);
        const before = w.left.arcs.splice(0);
        w.time.now += ms;
        w.frames(6);
        // A star can enter or leave the bar: match by height and size.
        const moved = w.left.arcs.flatMap((s) => before.filter((b) => b.y === s.y && b.r === s.r).map((b) => s.x - b.x));
        assert.ok(moved.length > 5);
        return moved;
    };
    const short = step(300);
    assert.ok(short.every((d) => d < 0));
    assert.deepEqual(step(60000), short); // back from the background: no jump
});

test("STARS go black with the game, and a picture that fills the screen has no bars", () => {
    const w = world(1);
    w.ctx.$gameScreen.value = 0;
    w.frames(1);
    assert.equal(w.left.fills.length, 1); // black
    assert.equal(w.left.arcs.length, 0); // no stars
    const full = world(1, { left: 0, right: 1000 });
    full.frames(1);
    assert.deepEqual([full.left.style.display, full.right.style.display], ["none", "none"]);
});
