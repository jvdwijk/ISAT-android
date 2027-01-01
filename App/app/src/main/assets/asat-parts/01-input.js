// Ayn Stars And Time patches, part 1 of 18: Controller, fast forward and key repeat.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// Ayn Stars And Time patches, registered through nwcompat's patch API (same pattern as
// Omori Dual Space's omorids.js). Loaded after bundle.js, so these run after nwcompat's own
// patches of the same stage. Native side: window.asatNative (AsatBridge.kt).
// Targets: "common" = any game, "instarsandtime" = nwcompat's id for ISAT (page title).

const asat = (window.asat = window.asat || {});
/** Which game runs: "isat" (In Stars and Time) or "prologue" (START AGAIN), see Game.kt. */
asat.game = "isat";
try { asat.game = asatNative.game() || "isat"; } catch (e) {}

// 1. Thor controller → nwcompat's VirtualGamepad.
//    Android WebView does not hand physical gamepads to the page, so the native side catches
//    the Thor's buttons (ThorPad.kt) and we copy that state into VirtualGamepad (which nwcompat
//    returns first from navigator.getGamepads) every time the game polls.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-thor-pad",
    patch: () => {
        // The on-screen pad (and its hidden editor <input>s) is not needed on the Thor.
        const root = document.querySelector(".nwcompat-gamepad");
        if (root) root.remove();

        if (!window.asatNative) {
            console.warn("asat: no native bridge, controller disabled");
            return;
        }
        const previous = navigator.getGamepads;
        navigator.getGamepads = function () {
            const list = previous.call(navigator);
            const pad = list[0];
            if (!pad || !pad.buttons || !pad.axes) return list;
            const parts = asatNative.padState().split(",");
            const mask = parseInt(parts[0], 10) || 0;
            for (let i = 0; i < pad.buttons.length; i++) {
                pad.buttons[i].pressed = (mask & (1 << i)) !== 0;
            }
            pad.axes[0] = parseFloat(parts[1]) || 0;
            pad.axes[1] = parseFloat(parts[2]) || 0;
            asat.applySpeed(parseInt(parts[3], 10) || 1);
            return list;
        };
        console.log("asat: Thor controller bridge active");
    },
});

// 1a. Fast forward (R2, toggled natively). ISAT runs RPG Maker MV 1.6.2's own fixed-step loop
//     (SceneManager.updateMain: an accumulator of 1/60 s steps from _getTimeInMsWithoutMobileSafari),
//     unlike OMORI 1.0.8, so it already runs 60 updates/s on the Thor's 120 Hz screen. Speed
//     is a virtual clock: real time × speed feeds that same accumulator (its 0.25 s cap per
//     frame stays, so a hitch doesn't fast-forward).
//     The fast speed is our option "R2 Speed" (1e): ×1.5 / ×2 / ×3 / ×4, default ×2.
asat.FAST_SPEEDS = [1.5, 2, 3, 4];
asat.fastSpeed = () => asat.FAST_SPEEDS[asat.option("asatFastSpeed")] || 2;
asat.appliedSpeed = 1;
asat.reportedSpeed = 1;
/** Badge tap on the top screen: next fast speed, saved like a change in OPTIONS. */
asat.stepFastSpeed = () => {
    ConfigManager.asatFastSpeed = (asat.option("asatFastSpeed") + 1) % asat.FAST_SPEEDS.length;
    try { ConfigManager.save(); } catch (e) {}
};
// Key repeat in real time (player, 0.1.36: at x4 Start opened and closed the menu, A on a save
// also answered the overwrite question, a move in battle also picked the first foe). RPG Maker
// counts a held button in updates: after keyRepeatWait (24) updates isRepeated() fires again,
// and menus take OK / cancel on isRepeated. At x4 a normal 0.1 s press is already 24 updates.
// The wait and interval scale with the speed, so a press repeats after the same real time as
// at x1; the game itself still runs at the chosen speed.
asat.repeatBase = null;
asat.applyRepeat = (speed) => {
    if (typeof Input === "undefined" || typeof TouchInput === "undefined") return;
    const b = asat.repeatBase || (asat.repeatBase = {
        iw: Input.keyRepeatWait, ii: Input.keyRepeatInterval, tw: TouchInput.keyRepeatWait, ti: TouchInput.keyRepeatInterval,
    });
    Input.keyRepeatWait = Math.round(b.iw * speed);
    Input.keyRepeatInterval = Math.max(1, Math.round(b.ii * speed));
    TouchInput.keyRepeatWait = Math.round(b.tw * speed);
    TouchInput.keyRepeatInterval = Math.max(1, Math.round(b.ti * speed));
};
asat.applySpeed = (toggle) => {
    const speed = toggle > 1 ? asat.fastSpeed() : 1;
    if (speed !== asat.appliedSpeed) asat.applyRepeat(speed);
    asat.appliedSpeed = speed;
    if (speed !== asat.reportedSpeed) {
        asat.reportedSpeed = speed;
        if (window.asatNative) asatNative.speedApplied(speed);
    }
};

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-speed",
    patch: () => {
        const realNow = SceneManager._getTimeInMsWithoutMobileSafari;
        let lastReal = null;
        let virtual = 0;
        SceneManager._getTimeInMsWithoutMobileSafari = function () {
            const now = realNow.call(this);
            if (lastReal === null) {
                lastReal = now;
                virtual = now;
            }
            virtual += (now - lastReal) * asat.appliedSpeed;
            lastReal = now;
            return virtual;
        };
    },
});
