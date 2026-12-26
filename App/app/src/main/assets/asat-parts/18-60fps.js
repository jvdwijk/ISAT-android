// Ayn Stars And Time patches, part 18 of 18: Draw only when the game changed.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1g. Draw only when the game changed (player, 2026-12-14: "build the 60 fps cap"). MV's loop
//     updates in fixed 1/60 s steps but drew the screen on every requestAnimationFrame: ~100-108
//     draws/s on the Thor's 120 Hz screen, half of them identical to the last (measured: our app
//     6.1-6.3 W vs idle 3.2 W). Now a frame without a game update is not drawn: the canvas keeps
//     its last picture (preserveDrawingBuffer, 1f). Fast forward (R2) still draws once per frame.
//     Pushed last, so it wraps every other renderScene patch (side bars, etc.).
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-60fps",
    patch: () => {
        let changed = true;
        const update = SceneManager.updateScene;
        SceneManager.updateScene = function () {
            changed = true;
            return update.apply(this, arguments);
        };
        const render = SceneManager.renderScene;
        SceneManager.renderScene = function () {
            if (!changed) return;
            changed = false;
            return render.apply(this, arguments);
        };
    },
});
