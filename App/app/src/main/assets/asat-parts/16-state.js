// Ayn Stars And Time patches, part 16 of 18: The state push to the app.
// index.html loads every part in order; they share the global `asat` (defined in 01-input.js).

nwcompat.patches.push({
    stage: "onload",
    target: "common",
    name: "asat-state",
    patch: () => {
        if (!window.asatNative) return;
        let last = null;
        const warned = {};
        // One part failing (odd party data mid-scene, …) must not freeze the whole screen on an
        // old state: each part is tried on its own, and a failure is logged once (ASAT-js).
        const part = (name, fn, fallback) => {
            try { return fn(); } catch (e) {
                if (!warned[name]) { warned[name] = true; console.warn("asat state part failed: " + name + ": " + e); }
                return fallback;
            }
        };
        let lastMsgEvent = null;
        let lastBacklog = -1;
        setInterval(() => {
            try {
                if (document.hidden) return; // suspended: nothing to show
                const scene = SceneManager._scene ? SceneManager._scene.constructor.name : null;
                const ready = typeof $gameParty !== "undefined" && $gameParty && typeof $gameMap !== "undefined" && $gameMap;
                const inBattle = ready ? $gameParty.inBattle() : false;
                const state = { scene: scene, inBattle: inBattle };
                // Only once the saved settings are read (player, 2026-12-10: the clock flashed at
                // start with Clock OFF, from the defaults sent before config.rpgsave loaded).
                // Fallback: past Scene_Boot the config has been read (Scene_Boot.create loads it).
                if (scene && scene !== "Scene_Boot") asat.configLoaded = true;
                state.opts = asat.configLoaded ? part("opts", () => ({
                    scenes: asat.option("asatScenes"),
                    sidePanel: asat.option("asatCompanion"),
                    markers: asat.option("asatMarkers"),
                    clock: asat.option("asatClock"),
                }), null) : null;
                // Dim When Idle: minutes, and when the player last pressed anything (10 s steps,
                // so holding a button doesn't resend the state every tick).
                state.dimIdle = [0, 1, 5][asat.option("asatDimIdle")] || 0;
                state.activeAt = Math.floor(asat.lastActivity / 10000) * 10000;
                if (asat.achUnlock && Date.now() - asat.achUnlock.at < 8000) state.achUnlock = asat.achUnlock;
                if (asat.backlogSeq !== lastBacklog) {
                    lastBacklog = asat.backlogSeq;
                    part("backlog", () => asatNative.pushBacklog(JSON.stringify(asat.backlog)));
                }
                // Game data only once a game is running (title screen: no party).
                if (ready && asat.playing() && ($gameMap.mapId() > 0 || inBattle)) {
                    state.gold = part("gold", () => $gameParty.gold(), 0);
                    state.battle = part("battle", () => asat.battleState(), null);
                    if (!inBattle) {
                        state.story = part("story", () => asat.storyScene() || asat.longTalk(), false);
                        part("map", () => asat.pushMapIfChanged());
                        state.player = [$gamePlayer.x, $gamePlayer.y, $gamePlayer.direction()];
                        state.mapId = $gameMap.mapId();
                        state.marks = part("marks", () => asat.markers(), []);
                        state.party = part("party", () => asat.party(), []);
                        state.paramNames = part("paramNames", () => asat.paramNames(), []);
                        state.canGear = part("canGear", () => asat.canChangeGear(), false);
                        state.preview = asat.equipPreview || null;
                        part("pockets", () => asat.pushPocketsIfChanged());
                        // Diagnosis: a message on screen that isn't counted as a scene, logged
                        // once per event (mechanics only: ids and triggers, never text).
                        const i = $gameMap._interpreter;
                        const key = i && i.isRunning() ? $gameMap.mapId() + ":" + i._eventId : null;
                        if (key && $gameMessage.isBusy() && !state.story && key !== lastMsgEvent) {
                            lastMsgEvent = key;
                            const ev = $gameMap.event(i._eventId);
                            console.log("asat message, not a scene: map " + key + " startTrigger " + i._asatTrigger +
                                " nowTrigger " + (ev ? ev._trigger : "-"));
                        }
                    }
                }
                const json = JSON.stringify(state);
                if (json !== last) {
                    last = json;
                    asatNative.push(json);
                }
            } catch (e) {
                // Game objects are not ready during boot; try again next tick.
            }
        }, 250);
    },
});
