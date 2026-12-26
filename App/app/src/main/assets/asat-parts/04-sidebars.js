// Ayn Stars And Time patches, part 4 of 18: Side bars.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

// 1g. Side bars (option Side Bars, Omori Dual Space 1c): a tiny copy of each frame, stretched
//     over the whole screen behind the game and blurred, instead of black bars. Copied right
//     after rendering (renderScene). Fades with the game (screen fade, scene fade), so a fade
//     to black darkens the bars too.
nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-sidebars",
    patch: () => {
        const bg = document.createElement("canvas");
        bg.width = 48; // tiny on purpose: upscaling does most of the blurring for free
        bg.height = 27;
        Object.assign(bg.style, {
            position: "fixed", left: "0", top: "0", width: "100vw", height: "100vh", zIndex: "0",
            pointerEvents: "none", filter: "blur(14px) brightness(0.45) saturate(1.2)",
            transform: "scale(1.15)", // hides the blur's dark edges
        });
        document.body.insertBefore(bg, document.body.firstChild);
        const ctx = bg.getContext("2d");
        const brightness = () => {
            let k = 1;
            try {
                const s = SceneManager._scene;
                if (s && typeof $gameScreen !== "undefined" && $gameScreen && (s instanceof Scene_Map || s instanceof Scene_Battle)) {
                    k = Math.min(k, $gameScreen.brightness() / 255);
                }
                const f = s && s._fadeSprite;
                if (f && f.visible !== false && f.opacity > 0) k = Math.min(k, 1 - f.opacity / 255);
            } catch (e) {}
            return Math.max(0, Math.min(1, k));
        };
        // STARS (player, 2026-12-12): black bars with the companion's night sky, drifting left
        // slowly and twinkling, dimmed with the game's fades like the blur.
        // 0.1.5: one small canvas per bar, redrawn 10× a second (was one full-screen canvas at
        // 30×: about 0.5 W, more than the game itself). The drift and twinkle are slow enough.
        const sky = document.createElement("div");
        Object.assign(sky.style, {
            position: "fixed", left: "0", top: "0", width: "100vw", height: "100vh", zIndex: "0",
            pointerEvents: "none", display: "none",
        });
        document.body.insertBefore(sky, document.body.firstChild);
        const bars = [0, 1].map(() => {
            const c = document.createElement("canvas");
            Object.assign(c.style, { position: "absolute", top: "0", height: "100vh", display: "none" });
            sky.appendChild(c);
            return { c, ctx: c.getContext("2d") };
        });
        let seed = 5;
        const rnd = () => ((seed = (seed * 16807) % 2147483647) - 1) / 2147483646;
        const stars = Array.from({ length: 160 }, () => ({
            x: rnd(), y: rnd(), k: rnd(), phase: rnd() * 6.283, rate: 0.6 + rnd() * 1.8,
            tw: rnd() < 0.4 ? 0.55 : 0.2,
        }));
        let skyT = 0, skyLast = 0;
        // Stars live in whole-screen coordinates; each bar draws the ones over it.
        const drawBar = (bar, x0, bw, W, H, dpr, b) => {
            const { c, ctx: bc } = bar;
            const w = Math.round(bw * dpr), h = Math.round(H * dpr);
            if (w <= 0) { if (c.style.display !== "none") c.style.display = "none"; return; }
            if (c.style.display === "none") c.style.display = "";
            const left = x0 + "px", width = bw + "px";
            if (c.style.left !== left) c.style.left = left;
            if (c.style.width !== width) c.style.width = width;
            if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
            bc.fillStyle = "#000";
            bc.fillRect(0, 0, w, h);
            if (b <= 0) return;
            for (const s of stars) {
                const r = (0.7 + 1.2 * s.k) * dpr * 1.6;
                const x = ((((s.x - skyT * (0.0011 + 0.0023 * s.k)) % 1) + 1) % 1) * W - x0;
                if (x * dpr < -r || x * dpr > w + r) continue;
                const glow = 1 - s.tw * (0.5 + 0.5 * Math.sin(skyT * s.rate + s.phase));
                const a = Math.min(1, (0.12 + 0.4 * s.k) * glow * b);
                bc.fillStyle = "rgba(242,242,242," + a.toFixed(3) + ")";
                bc.beginPath();
                bc.arc(x * dpr, s.y * h, r, 0, 6.283);
                bc.fill();
            }
        };
        const drawSky = () => {
            const dpr = window.devicePixelRatio || 1;
            // clientWidth, not innerWidth: innerWidth grows with anything sticking out of the page.
            const W = document.documentElement.clientWidth, H = document.documentElement.clientHeight;
            const g = Graphics._canvas && Graphics._canvas.getBoundingClientRect();
            const left = g ? Math.max(0, Math.round(g.left)) : 0;
            const right = g ? Math.max(0, Math.round(W - g.right)) : 0;
            const now = performance.now();
            if (skyLast) skyT += Math.min(300, now - skyLast) / 1000;
            skyLast = now;
            const b = brightness();
            drawBar(bars[0], 0, left, W, H, dpr, b);
            drawBar(bars[1], W - right, right, W, H, dpr, b);
        };
        setInterval(() => {
            try {
                const v = asat.option("asatSidebars");
                bg.style.display = v === 0 ? "" : "none";
                sky.style.display = v === 1 ? "" : "none";
                if (v !== 1) skyLast = 0;
            } catch (e) {}
        }, 1000);
        let frame = 0, skyFrame = 0;
        const renderScene = SceneManager.renderScene;
        SceneManager.renderScene = function () {
            renderScene.apply(this, arguments);
            if (sky.style.display !== "none" && skyFrame++ % 6 === 0) { try { drawSky(); } catch (e) {} }
            if (bg.style.display === "none") return;
            if (++frame % 4 !== 0) return; // 15–30 copies a second is plenty for a blur
            const src = Graphics._canvas;
            if (!src || !src.width) return;
            try {
                ctx.drawImage(src, 0, 0, bg.width, bg.height);
                const o = String(Math.round(brightness() * 50) / 50);
                if (bg.style.opacity !== o) bg.style.opacity = o;
            } catch (e) {}
        };
    },
});
