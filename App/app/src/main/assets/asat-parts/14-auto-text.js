// Ayn Stars And Time patches, part 14 of 18: Auto text.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// ── 3e. Auto text (option Auto Text) ─────────────────────────────────────────
// Port of Omori Dual Space 3d. While a message waits for input (Window_Message.pause: end of a
// page, or a \! wait inside it), isTriggered reports a press after a delay that grows with the
// characters drawn since the previous stop. Choices, number input and item choice are never
// answered (isAnySubWindowActive).
asat.AUTO_TEXT_RATE = [0, 1.5, 1, 0.6]; // OFF, SLOW, NORMAL, FAST (wait multiplier)
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-auto-text",
    patch: () => {
        const W = Window_Message.prototype;
        const isTriggered = W.isTriggered;
        W.isTriggered = function () {
            if (isTriggered.apply(this, arguments)) {
                this._asatPauseAt = 0;
                this._asatDrawn = 0;
                return true;
            }
            const rate = asat.AUTO_TEXT_RATE[asat.option("asatAutoText")] || 0;
            if (!rate || !this.pause || this.isAnySubWindowActive()) {
                this._asatPauseAt = 0;
                return false;
            }
            // Game time (1a's clock: follows fast forward), not Graphics.frameCount, which counts
            // drawn frames (120/s on the Thor's screen).
            const now = SceneManager._getTimeInMsWithoutMobileSafari();
            if (!this._asatPauseAt) {
                this._asatPauseAt = now;
                this._asatSegLen = this._asatDrawn || 0;
                this._asatDrawn = 0;
            }
            const wait = Math.min(8000, Math.max(1000, 750 + this._asatSegLen * 27)) * rate; // ms
            if (now - this._asatPauseAt >= wait) {
                this._asatPauseAt = 0;
                return true;
            }
            return false;
        };
    },
});
