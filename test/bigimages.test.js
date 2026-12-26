// Images bigger than the GPU takes (asat-parts 1b3, patch asat-big-images): such a sprite gets
// just its frame, copied into a small canvas, instead of the whole over-size sheet (which WebGL
// draws as solid black). Stand-in sprites and bitmaps, no game data.
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { load, set, patch } = require("./harness");

/** A world with RPG Maker's Sprite._refresh (the texture part of it) and a WebGL limit. */
function world(maxTexture) {
    const drawn = [];
    class BaseTexture {
        constructor(source) { this.source = source; this.updates = 0; }
        update() { this.updates++; }
    }
    class Rectangle {
        constructor(x, y, width, height) { Object.assign(this, { x, y, width, height }); }
    }
    class Sprite {
        constructor(bitmap, frame, tinted = false) {
            this._bitmap = bitmap;
            this._realFrame = new Rectangle(...frame);
            this._tinted = tinted;
            this._tintTexture = new BaseTexture("tint");
            this.texture = { baseTexture: null, frame: null, _updateID: 0 };
        }
        // As the game: the tint path draws from its own canvas, otherwise the bitmap's texture.
        _refresh() {
            this.texture.baseTexture = this._tinted ? this._tintTexture : this._bitmap.baseTexture;
            this.texture.frame = this._realFrame;
            this.texture._updateID++;
        }
    }
    const gl = maxTexture && { MAX_TEXTURE_SIZE: 0x0d33, getParameter: (p) => (p === 0x0d33 ? maxTexture : null) };
    const ctx = load();
    set(ctx, {
        Sprite, Rectangle,
        PIXI: { BaseTexture },
        Graphics: { _renderer: gl ? { gl } : {} },
    });
    ctx.document.createElement = (tag) => {
        assert.equal(tag, "canvas");
        const canvas = { width: 0, height: 0 };
        canvas.getContext = () => ({ drawImage: (...a) => drawn.push({ canvas, args: a }) });
        return canvas;
    };
    patch(ctx, "asat-big-images");
    const bitmap = (width, height) => ({ width, height, _image: "image " + width, baseTexture: new BaseTexture("bitmap"), __canvas: null });
    return { ctx, Sprite, bitmap, drawn };
}

test("an over-size sheet: only the frame goes to the GPU", () => {
    const { Sprite, bitmap, drawn } = world(4096);
    const b = bitmap(9000, 2000);
    const s = new Sprite(b, [1000, 0, 1000, 400]);
    s._refresh();
    assert.equal(drawn.length, 1);
    assert.deepEqual(drawn[0].args, ["image 9000", 1000, 0, 1000, 400, 0, 0, 1000, 400]);
    assert.equal(drawn[0].canvas.width, 1000);
    assert.equal(drawn[0].canvas.height, 400);
    assert.notEqual(s.texture.baseTexture, b.baseTexture);
    assert.equal(s.texture.baseTexture.source, drawn[0].canvas);
    assert.equal(s.texture.baseTexture.updates, 1);
    assert.deepEqual([s.texture.frame.x, s.texture.frame.y, s.texture.frame.width, s.texture.frame.height], [0, 0, 1000, 400]);

    // The next frame of its animation reuses the canvas and texture.
    const tex = s.texture.baseTexture;
    s._realFrame = { x: 2000, y: 400, width: 1000, height: 400 };
    s._refresh();
    assert.equal(drawn.length, 2);
    assert.deepEqual(drawn[1].args.slice(1, 5), [2000, 400, 1000, 400]);
    assert.equal(drawn[1].canvas, drawn[0].canvas);
    assert.equal(s.texture.baseTexture, tex);
    assert.equal(tex.updates, 2);
});

test("a sheet the bitmap already drew on is copied from its canvas", () => {
    const { Sprite, bitmap, drawn } = world(4096);
    const b = bitmap(100, 5000);
    b.__canvas = "canvas with text";
    new Sprite(b, [0, 0, 100, 100])._refresh();
    assert.equal(drawn[0].args[0], "canvas with text");
});

test("images within the limit, tinted sprites and empty frames are left alone", () => {
    const { Sprite, bitmap, drawn } = world(4096);
    const small = bitmap(4096, 4096);
    const s = new Sprite(small, [0, 0, 64, 64]);
    s._refresh();
    assert.equal(s.texture.baseTexture, small.baseTexture);

    const tinted = new Sprite(bitmap(9000, 100), [0, 0, 64, 64], true);
    tinted._refresh();
    assert.equal(tinted.texture.baseTexture, tinted._tintTexture);

    const empty = new Sprite(bitmap(9000, 100), [0, 0, 0, 0]);
    empty._refresh();
    assert.equal(drawn.length, 0);
});

test("without WebGL (canvas renderer) nothing changes", () => {
    const { Sprite, bitmap, drawn } = world(0);
    const b = bitmap(20000, 20000);
    const s = new Sprite(b, [0, 0, 64, 64]);
    s._refresh();
    assert.equal(s.texture.baseTexture, b.baseTexture);
    assert.equal(drawn.length, 0);
});
