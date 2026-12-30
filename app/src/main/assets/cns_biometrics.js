"use strict";

// --- CNS Analytics Engine (Compartmental Body Battery + Spearman + FDR) ---
const CNSAnalytics = (() => {
    function median(arr) {
        if (!arr.length) return 0;
        const s = [...arr].sort((a, b) => a - b);
        const mid = s.length >> 1;
        return s.length % 2 ? s[mid] : (s[mid - 1] + s[mid]) / 2;
    }

    function mad(arr) {
        if (!arr.length) return 0;
        const med = median(arr);
        return median(arr.map(x => Math.abs(x - med)));
    }

    function ranks(arr) {
        const indexed = arr.map((v, i) => ({ v, i })).sort((a, b) => a.v - b.v);
        const r = new Array(arr.length);
        let i = 0;
        while (i < indexed.length) {
            let j = i;
            while (j + 1 < indexed.length && indexed[j + 1].v === indexed[i].v) j++;
            const avgRank = (i + j) / 2 + 1;
            for (let k = i; k <= j; k++) r[indexed[k].i] = avgRank;
            i = j + 1;
        }
        return r;
    }

    function pearson(x, y) {
        const n = x.length;
        let sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0;
        for (let i = 0; i < n; i++) { sx += x[i]; sy += y[i]; }
        const mx = sx / n, my = sy / n;
        for (let i = 0; i < n; i++) {
            const dx = x[i] - mx, dy = y[i] - my;
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy;
        }
        return (sxx === 0 || syy === 0) ? 0 : sxy / Math.sqrt(sxx * syy);
    }

    function spearman(x, y) {
        return pearson(ranks(x), ranks(y));
    }

    function hodgesLehmannShift(yTriggered, yControl) {
        const diffs = [];
        for (const yt of yTriggered) {
            for (const yc of yControl) diffs.push(yt - yc);
        }
        return median(diffs);
    }

    function makeRng(seed = 0x56544E4B) {
        let x = seed | 0;
        return () => {
            x ^= x << 13; x ^= x >>> 17; x ^= x << 5;
            return (x >>> 0) / 4294967296;
        };
    }

    // Strict paired filter: requires real sleep log + next-morning real PVT (no imputation)
    function buildDailyRecords() {
        const byDay = {};
        const ensure = (day) => {
            if (!byDay[day]) {
                byDay[day] = {
                    date: day,
                    lateCaffeineMg: 0,
                    sleepHours: null,
                    highStress: false,
                    heavyWorkout: false,
                    waterMl: 0,
                    pvtMedians: []
                };
            }
            return byDay[day];
        };

        (AppState.sleepLogs || []).forEach(s => {
            const rec = ensure(s.date);
            rec.sleepHours = (rec.sleepHours || 0) + (s.hrs || 0);
        });

        (AppState.events || []).forEach(e => {
            if (!e || e.voided) return;
            const day = window.localDayKey ? window.localDayKey(e) : (e.day || "");
            if (!day) return;
            const rec = ensure(day);
            if (e.type === "caffeine") {
                const hr = new Date(e.occurred_at).getHours();
                if (hr >= 17) rec.lateCaffeineMg += (e.payload?.mg || 0);
            } else if (e.type === "stress") {
                rec.highStress = true;
            } else if (e.type === "workout") {
                rec.heavyWorkout = true;
            } else if (e.type === "water") {
                rec.waterMl += (e.payload?.ml || 0);
            } else if (e.type === "pvt_series" && Number.isFinite(e.payload?.medianMs)) {
                rec.pvtMedians.push(e.payload.medianMs);
            }
        });

        const sortedDays = Object.keys(byDay).sort();
        const waterNorm = window.getWaterNorm ? window.getWaterNorm() : 3000;
        const paired = [];

        for (let i = 0; i < sortedDays.length - 1; i++) {
            const curDayStr = sortedDays[i];
            const nextDayStr = sortedDays[i + 1];
            const curMs = Date.parse(curDayStr + "T00:00:00Z");
            const nextMs = Date.parse(nextDayStr + "T00:00:00Z");
            if (Math.round((nextMs - curMs) / 86400000) !== 1) continue;

            const today = byDay[curDayStr];
            const nextDay = byDay[nextDayStr];
            if (nextDay.pvtMedians.length > 0 && today.sleepHours !== null) {
                paired.push({
                    date: curDayStr,
                    nextMorningPvtMedianMs: median(nextDay.pvtMedians),
                    lateCaffeineMg: today.lateCaffeineMg,
                    sleepHours: today.sleepHours,
                    highStress: today.highStress,
                    heavyWorkout: today.heavyWorkout,
                    waterDeficit: today.waterMl < waterNorm * 0.7
                });
            }
        }
        return paired;
    }

    let cachedTriggersKey = null;
    let cachedTriggersRes = null;

    function discoverTriggers() {
        const valid = buildDailyRecords();
        const evArr = AppState.events || [];
        const activeEvCnt = evArr.filter(e => e && !e.voided).length;
        const sleepCnt = (AppState.sleepLogs || []).length;
        const fp = valid.length + ":" + (valid[valid.length - 1]?.date || "") + ":" + activeEvCnt + ":" + sleepCnt;
        if (cachedTriggersKey === fp && cachedTriggersRes) {
            return cachedTriggersRes;
        }
        if (valid.length < 14) {
            cachedTriggersKey = fp;
            cachedTriggersRes = {
                status: "INSUFFICIENT_DATA",
                daysCollected: valid.length,
                daysRequired: 14,
                insights: []
            };
            return cachedTriggersRes;
        }

        const candidates = [
            { id: "late_caffeine", label: "Кофеин > 60 мг после 17:00", extract: d => d.lateCaffeineMg > 60 ? 1 : 0, continuous: d => d.lateCaffeineMg },
            { id: "short_sleep", label: "Сон менее 6.5 часов", extract: d => d.sleepHours < 6.5 ? 1 : 0, continuous: d => -d.sleepHours },
            { id: "high_stress", label: "Стресс / Тревоги", extract: d => d.highStress ? 1 : 0, continuous: null },
            { id: "heavy_workout", label: "Тренировочная нагрузка", extract: d => d.heavyWorkout ? 1 : 0, continuous: null },
            { id: "dehydration", label: "Недобор воды (< 70% нормы)", extract: d => d.waterDeficit ? 1 : 0, continuous: null }
        ];

        const rng = makeRng();
        const rawResults = [];
        const yVec = valid.map(d => d.nextMorningPvtMedianMs);
        const N = valid.length;

        for (const c of candidates) {
            const yTrig = [], yCtrl = [];
            valid.forEach((d, idx) => (c.extract(d) ? yTrig : yCtrl).push(yVec[idx]));
            if (yTrig.length < 5 || yCtrl.length < 5) continue;

            const xVec = valid.map(d => c.continuous ? c.continuous(d) : c.extract(d));
            const rhoObs = spearman(xVec, yVec);
            const rhoShrunk = rhoObs * ((N - 2) / ((N - 2) + 10));
            const shiftMs = hodgesLehmannShift(yTrig, yCtrl);

            const permY = [...yVec];
            let extremeCount = 0;
            const M = 400;
            for (let m = 0; m < M; m++) {
                for (let i = N - 1; i > 0; i--) {
                    const j = Math.floor(rng() * (i + 1));
                    const tmp = permY[i]; permY[i] = permY[j]; permY[j] = tmp;
                }
                if (Math.abs(spearman(xVec, permY)) >= Math.abs(rhoObs)) extremeCount++;
            }
            const pValue = (extremeCount + 1) / (M + 1);

            rawResults.push({
                id: c.id,
                label: c.label,
                nTriggered: yTrig.length,
                rhoShrunk: +rhoShrunk.toFixed(2),
                shiftMs: Math.round(shiftMs),
                pValue
            });
        }

        rawResults.sort((a, b) => a.pValue - b.pValue);
        const mTotal = rawResults.length;
        let maxPassIdx = -1;
        for (let k = 0; k < mTotal; k++) {
            if (rawResults[k].pValue <= ((k + 1) / mTotal) * 0.10) maxPassIdx = k;
        }

        const verified = rawResults
            .slice(0, maxPassIdx + 1)
            .filter(r => Math.abs(r.shiftMs) >= 10 && Math.abs(r.rhoShrunk) >= 0.20);

        cachedTriggersKey = fp;
        cachedTriggersRes = { status: "OK", daysCollected: N, insights: verified };
        return cachedTriggersRes;
    }

    return { median, mad, buildDailyRecords, discoverTriggers };
})();

// --- Offline WebAudio 432Hz Gentle Chime (Zero MP3 assets) ---
let tankAudioCtx = null;

function unlockAudioCtx() {
    try {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) return null;
        if (!tankAudioCtx) tankAudioCtx = new AudioCtx();
        if (tankAudioCtx.state === "suspended") tankAudioCtx.resume();
        return tankAudioCtx;
    } catch (_) {
        return null;
    }
}

window.suspendAudioCtx = () => {
    try {
        if (tankAudioCtx && tankAudioCtx.state === "running") {
            tankAudioCtx.suspend();
        }
    } catch (_) {}
};

function playGentleChime432() {
    try {
        const ctx = unlockAudioCtx();
        if (!ctx) return;
        const now = ctx.currentTime;
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(432, now);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.exponentialRampToValueAtTime(0.18, now + 0.05);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 1.5);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now);
        osc.stop(now + 1.55);
    } catch (_) {}
}

function playSquatCueTone(freq = 520, dur = 0.09, gainVal = 0.14) {
    try {
        const ctx = unlockAudioCtx();
        if (!ctx) return;
        const now = ctx.currentTime;
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, now);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.exponentialRampToValueAtTime(gainVal, now + 0.015);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + dur);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now);
        osc.stop(now + dur + 0.02);
    } catch (_) {}
}

window.getActiveCaffeineMg = () => {
    let active = 0;
    const now = Date.now();
    (AppState.caffeineDoses || []).forEach(d => {
        const elapsedHours = (now - d.time) / (1000 * 60 * 60);
        if (elapsedHours >= 0 && elapsedHours < 36) {
            const remaining = d.amount * Math.pow(0.5, elapsedHours / 5);
            if (remaining > 3) active += remaining;
        }
    });
    return Math.round(active);
};

window.calculateRecoveryScore = () => {
    const now = Date.now();
    const cutoff24 = now - 24 * 60 * 60 * 1000;
    const today = window.todayKey();

    const recentSleep = (AppState.sleepLogs || []).filter(s => s.ts ? s.ts >= cutoff24 : s.date === today);
    let bb = 65;
    if (recentSleep.length > 0) {
        let totalHrs = 0;
        let qSum = 0;
        recentSleep.forEach(s => {
            totalHrs += (s.hrs || 0);
            qSum += ((s.quality || 4) / 4);
        });
        const avgQ = Math.min(1.2, Math.max(0.5, qSum / recentSleep.length));
        const activeCaf = window.getActiveCaffeineMg();
        const cafDamper = 1 / (1 + activeCaf / 80);
        const startBase = 25;
        bb = 100 - (100 - startBase) * Math.exp(-0.28 * avgQ * cafDamper * totalHrs);
    }

    const recentEvents = (AppState.events || []).filter(e => e && !e.voided && new Date(e.occurred_at).getTime() >= cutoff24);
    const stressCount = recentEvents.filter(e => e.type === "stress").length;
    const workoutCount = recentEvents.filter(e => e.type === "workout").length;
    const recoveryCount = recentEvents.filter(e => e.type === "cns_recovery").length;

    bb -= stressCount * 12;
    bb -= workoutCount * 12;
    bb += recoveryCount * 15;

    // PVT Z-score calibration: apply ONLY if today has a PVT measurement, else neutral Z = 0
    const pvtHist = AppState.pvtHistory || [];
    const hasTodayPvt = pvtHist.some(p => p.date === today);
    if (pvtHist.length >= 3 && hasTodayPvt) {
        const medians = pvtHist.map(p => p.medianMs);
        const latest = medians[medians.length - 1];
        const baseMed = CNSAnalytics.median(medians.slice(0, -1));
        const baseMad = CNSAnalytics.mad(medians.slice(0, -1));
        if (baseMad > 0) {
            const z = (latest - baseMed) / (1.4826 * baseMad);
            if (z > 1.5) bb -= Math.min(20, Math.round(6 * z));
        }
    }

    bb = Math.max(5, Math.min(100, Math.round(bb)));
    AppState.bodyBattery = bb;
    window.updateBodyBatteryUI();
    window.updateWorkoutUI();
    window.updatePvtBaselineUI();
    return bb;
};

window.updateBodyBatteryUI = () => {
    const val = AppState.bodyBattery ?? 85;
    const statusBar = document.getElementById("batteryStatus");
    if (statusBar) statusBar.innerText = `🔋 ЦНС: ${val}/100`;

    const textEl = document.getElementById("dashBatteryText");
    if (textEl) {
        textEl.innerText = `${val}/100`;
        textEl.className = val >= 70 ? "text-success" : (val >= 35 ? "text-warning" : "text-danger");
    }

    const fill = document.getElementById("dashBatteryFill");
    if (fill) {
        fill.style.width = `${val}%`;
        fill.style.backgroundColor = val >= 70 ? "var(--success)" : (val >= 35 ? "var(--warning)" : "var(--danger)");
    }

    const sosSug = document.getElementById("sosSuggestion");
    if (sosSug) {
        if (val <= 25) {
            sosSug.style.display = "block";
            sosSug.innerText = "⚠️ Критическое истощение ЦНС! Активирован режим DELOAD, рекомендуется 15-мин NSDR.";
        } else {
            sosSug.style.display = "none";
        }
    }
};

// --- Event-Delegated Stress Trigger & Custom Mood Chips ---
window.__vtCustomChipVoiceTarget = "";
window.__vtOnCustomChipVoiceResult = (resStr) => {
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.ok && res.text) {
            const inp = document.getElementById(window.__vtCustomChipVoiceTarget || "customChipTextInput");
            if (inp) inp.value = String(res.text).trim();
        } else if (!res.cancelled && res.error) {
            showToast("❌ " + res.error);
        }
    } catch (_) {}
};

window.startCustomChipVoiceUI = (inputId = "customChipTextInput") => {
    window.__vtCustomChipVoiceTarget = inputId;
    if (window.AndroidBridge && window.AndroidBridge.startVoiceInputAsync) {
        window.AndroidBridge.startVoiceInputAsync("Назови триггер или настроение", "__vtOnCustomChipVoiceResult");
    } else if (window.AndroidBridge && window.AndroidBridge.startVoiceFoodAsync) {
        window.AndroidBridge.startVoiceFoodAsync("__vtOnCustomChipVoiceResult");
    } else {
        showToast("🎤 Голосовой ввод доступен в Android APK");
    }
};

window.openCustomTriggerModal = () => {
    if (!window.assertVaultUnlocked()) return;
    window.openAppModal("⚡ Свой триггер стресса", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted">Добавь свой триггер — он появится в быстрых чипах и сразу запишется.</p>
            <div class="flex gap-1">
                <input type="text" id="customChipTextInput" placeholder="Напр.: Шум / Спор / Пробка" maxlength="40" style="flex:1;">
                <button type="button" class="btn btn-outline btn-sm" style="width:auto;min-width:46px;" onclick="startCustomChipVoiceUI('customChipTextInput')">🎤</button>
            </div>
            <div class="grid-2 gap-2 mt-1">
                <button type="button" class="btn btn-primary btn-sm" onclick="saveCustomTriggerModalUI()">💾 Добавить и отметить</button>
                <button type="button" class="btn btn-outline btn-sm" onclick="closeAppModal()">Отмена</button>
            </div>
        </div>
    `);
};

window.saveCustomTriggerModalUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const raw = (document.getElementById("customChipTextInput")?.value || "").trim().slice(0, 40);
    if (!raw) return showToast("Введи название триггера!");
    if (!Array.isArray(AppState.cnsTriggers)) AppState.cnsTriggers = [];
    if (!AppState.cnsTriggers.some(t => String(t).toLowerCase() === raw.toLowerCase())) {
        AppState.cnsTriggers.push(raw);
    }
    window.closeAppModal();
    window.renderTriggerChips();
    window.logStressTrigger(raw);
};

window.openCustomMoodModal = () => {
    if (!window.assertVaultUnlocked()) return;
    window.openAppModal("🎭 Своё настроение / состояние", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted">Сохрани кастомный чип настроения — будет доступен на Главной и в ЦНС.</p>
            <div class="flex gap-1">
                <input type="text" id="customChipTextInput" placeholder="Напр.: Собранный / Драйв / Накачанный" maxlength="48" style="flex:1;">
                <button type="button" class="btn btn-outline btn-sm" style="width:auto;min-width:46px;" onclick="startCustomChipVoiceUI('customChipTextInput')">🎤</button>
            </div>
            <div class="grid-2 gap-2 mt-1">
                <button type="button" class="btn btn-primary btn-sm" onclick="saveCustomMoodModalUI()">💾 Сохранить и отметить</button>
                <button type="button" class="btn btn-outline btn-sm" onclick="closeAppModal()">Отмена</button>
            </div>
        </div>
    `);
};

window.saveCustomMoodModalUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const raw = (document.getElementById("customChipTextInput")?.value || "").trim().slice(0, 48);
    if (!raw) return showToast("Введи состояние!");
    if (!Array.isArray(AppState.customMoods)) AppState.customMoods = [];
    if (!AppState.customMoods.some(m => String(m).toLowerCase() === raw.toLowerCase()) &&
        !QUICK_MOOD_PRESETS.some(m => m.id.toLowerCase() === raw.toLowerCase())) {
        AppState.customMoods.push(raw);
        if (AppState.customMoods.length > 20) AppState.customMoods = AppState.customMoods.slice(-20);
    }
    window.closeAppModal();
    window.logMoodState(raw);
};

function bindTriggerChipsDelegation() {
    const box = document.getElementById("cnsTriggerChips");
    if (!box || box.dataset.delegated) return;
    box.dataset.delegated = "1";
    box.addEventListener("click", (e) => {
        if (e.target.closest("[data-add-custom-trigger]")) {
            window.openCustomTriggerModal();
            return;
        }
        const btn = e.target.closest("[data-trigger]");
        if (!btn) return;
        window.logStressTrigger(btn.dataset.trigger);
    });
}

window.renderTriggerChips = () => {
    bindTriggerChipsDelegation();
    const box = document.getElementById("cnsTriggerChips");
    if (!box) return;
    const triggers = AppState.cnsTriggers || ["Дроны", "Тревога", "Новости", "Недосып", "Тяж. тренировка"];
    box.innerHTML = triggers.map(t => {
        const shortLabel = t === "Тяж. тренировка" ? "Тяж. треня" : t;
        return `<button class="chip-btn" data-trigger="${escapeHtml(t)}">⚡ ${escapeHtml(shortLabel)}</button>`;
    }).join("") + `<button type="button" class="chip-btn" data-add-custom-trigger="1" style="border-style:dashed;">➕ Своё</button>`;
};

window.logStressTrigger = (trigger) => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(40);
    window.logEvent("stress", { trigger });
    window.calculateRecoveryScore();
    saveUIState();
    showToast(`⚡ Триггер "${trigger}" учтён (ЦНС: ${AppState.bodyBattery}/100)`);
};

// --- Quick Mood Chips (1-Tap Mood Tracking) ---
const QUICK_MOOD_PRESETS = [
    { id: "Бодрый / Кайф", icon: "🔥", label: "Бодрый" },
    { id: "Норм / Ровно", icon: "😐", label: "Норм" },
    { id: "Устал / Разбит", icon: "🪫", label: "Устал" },
    { id: "Злой / На взводе", icon: "🤬", label: "Злой" },
    { id: "Тревожно / Накрыло", icon: "😰", label: "Тревога" }
];

function bindMoodChipsDelegation(el) {
    if (!el || el.dataset.delegated) return;
    el.dataset.delegated = "1";
    el.addEventListener("click", (e) => {
        if (e.target.closest("[data-add-custom-mood]")) {
            window.openCustomMoodModal();
            return;
        }
        const btn = e.target.closest("[data-mood]");
        if (!btn) return;
        window.logMoodState(btn.dataset.mood);
    });
}

window.renderMoodChips = () => {
    const today = window.todayKey ? window.todayKey() : "";
    const todayMoods = (AppState.events || []).filter(
        e => e && !e.voided && e.type === "mood" && (window.localDayKey ? window.localDayKey(e) : e.day) === today
    );
    const latestMood = todayMoods.length > 0 ? (todayMoods[todayMoods.length - 1].payload?.mood || "") : "";
    const customList = Array.isArray(AppState.customMoods) ? AppState.customMoods : [];

    const allMoods = [
        ...QUICK_MOOD_PRESETS,
        ...customList.map(m => ({ id: m, icon: "✨", label: m }))
    ];

    const html = allMoods.map(m => {
        const activeCls = latestMood === m.id ? " active-mood" : "";
        return `<button type="button" class="chip-btn${activeCls}" data-mood="${escapeHtml(m.id)}">${m.icon} ${escapeHtml(m.label)}</button>`;
    }).join("") + `<button type="button" class="chip-btn" data-add-custom-mood="1" style="border-style:dashed;">➕ Своё</button>`;

    ["dashMoodChips", "cnsMoodChips"].forEach(containerId => {
        const box = document.getElementById(containerId);
        if (!box) return;
        bindMoodChipsDelegation(box);
        box.innerHTML = html;
    });
};

window.logMoodState = (moodLabel) => {
    if (!window.assertVaultUnlocked()) return;
    const cleanMood = String(moodLabel || "").trim();
    if (!cleanMood) return;
    window.haptic(30);
    const nowTime = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
    window.logEvent("mood", { mood: cleanMood, time: nowTime });
    window.renderMoodChips();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    saveUIState();
    showToast(`🎭 Настроение записано: ${cleanMood} (${nowTime})`);
};

// --- Sleep & Real CNS 14-day Canvas Chart ---
window.recalcSleepHoursFromTimes = (updateHoursInput = true) => {
    const bedEl = document.getElementById("sleepBedTime");
    const wakeEl = document.getElementById("sleepWakeTime");
    const badgeEl = document.getElementById("sleepAutoDurationBadge");
    const hrsEl = document.getElementById("sleepHours");
    const bedStr = (bedEl?.value || "").trim();
    const wakeStr = (wakeEl?.value || "").trim();
    if (!/^\d{1,2}:\d{2}$/.test(bedStr) || !/^\d{1,2}:\d{2}$/.test(wakeStr)) {
        if (badgeEl) badgeEl.innerText = "";
        return null;
    }
    const [bh, bm] = bedStr.split(":").map(Number);
    const [wh, wm] = wakeStr.split(":").map(Number);
    const bedMin = bh * 60 + bm;
    let wakeMin = wh * 60 + wm;
    if (wakeMin <= bedMin) wakeMin += 24 * 60;
    const diffMin = wakeMin - bedMin;
    if (diffMin <= 0 || diffMin > 24 * 60) {
        if (badgeEl) badgeEl.innerText = "";
        return null;
    }
    const hWhole = Math.floor(diffMin / 60);
    const mRem = diffMin % 60;
    if (badgeEl) {
        badgeEl.innerText = `⏱ ${hWhole}ч ${String(mRem).padStart(2, "0")}м (${bedStr}→${wakeStr})`;
    }
    const decimalHrs = Math.round((diffMin / 60) * 100) / 100;
    const roundedQuarter = Math.max(0.5, Math.min(24, Math.round(decimalHrs * 4) / 4));
    if (updateHoursInput && hrsEl) {
        hrsEl.value = String(roundedQuarter);
    }
    return roundedQuarter;
};

window.logSleep = () => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    let hrs = parseFloat(document.getElementById("sleepHours").value);
    const bedStr = (document.getElementById("sleepBedTime")?.value || "").trim();
    const wakeStr = (document.getElementById("sleepWakeTime")?.value || "").trim();
    if ((isNaN(hrs) || hrs <= 0) && bedStr && wakeStr) {
        hrs = window.recalcSleepHoursFromTimes(true) || NaN;
    }
    const quality = safeParseInt(document.getElementById("sleepQuality").value, 4);
    let note = (document.getElementById("sleepNote").value || "").trim();
    if (isNaN(hrs) || hrs <= 0 || hrs > 24) return showToast("Укажи реальные часы сна (0.5–24)!");

    if (bedStr && wakeStr && !note.includes(bedStr)) {
        note = note ? `Сон ${bedStr}–${wakeStr} · ${note}` : `Сон ${bedStr}–${wakeStr}`;
    }

    const today = window.todayKey();
    const sleepEntry = { date: today, ts: Date.now(), hrs, quality, note, score: AppState.bodyBattery || 70 };
    if (bedStr) sleepEntry.bedTime = bedStr;
    if (wakeStr) sleepEntry.wakeTime = wakeStr;
    AppState.sleepLogs.push(sleepEntry);
    window.logEvent("sleep", { hrs, quality, note, bedTime: bedStr || undefined, wakeTime: wakeStr || undefined });
    const bb = window.calculateRecoveryScore();
    sleepEntry.score = bb;
    AppState.dailyHistory[today] = Object.assign({}, AppState.dailyHistory[today] || {}, { bb });
    saveUIState();
    window.renderCnsDashboard();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    document.getElementById("sleepNote").value = "";
    showToast(`✅ Сон (${hrs}ч, кач. ${quality}/5) записан!`);
};

window.logCnsRecovery = () => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(30);
    window.logEvent("cns_recovery", { method: "manual_nsdr_rest" });
    const bb = window.calculateRecoveryScore();
    saveUIState();
    window.renderCnsDashboard();
    showToast(`🧘 Восстановление ЦНС учтено! Ресурс: ${bb}/100`);
};

let activeCnsChartMetric = "bb";
let activeCnsChartRange = 14;

window.setCnsChartMetric = (metric) => {
    if (!["bb", "sleep", "weight", "kcal"].includes(metric)) return;
    activeCnsChartMetric = metric;
    document.querySelectorAll("#cnsChartMetricTabs .chart-tab-btn").forEach(btn => {
        btn.classList.toggle("active", btn.dataset.chartMetric === metric);
    });
    window.renderCnsDashboard();
};

window.setCnsChartRange = (days) => {
    const d = [14, 30, 90].includes(Number(days)) ? Number(days) : 14;
    activeCnsChartRange = d;
    document.querySelectorAll("#cnsChartRangeTabs .chart-tab-btn").forEach(btn => {
        btn.classList.toggle("active", Number(btn.dataset.chartRange) === d);
    });
    window.renderCnsDashboard();
};

function renderProgress30dSummary() {
    const box = document.getElementById("progress30dSummary");
    if (!box) return;

    const now = new Date();
    const today = window.todayKey();
    const dayStr = (ago) => {
        const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - ago, 12, 0, 0, 0);
        return window.dayKeyFromDate ? window.dayKeyFromDate(d) : "";
    };

    const byDay = {};
    const ensure = (d) => {
        if (!d) return null;
        if (!byDay[d]) byDay[d] = { bb: null, kcal: 0, weight: null, workout: false, sleep: 0 };
        return byDay[d];
    };

    Object.keys(AppState.dailyHistory || {}).forEach(d => {
        const h = AppState.dailyHistory[d] || {};
        const r = ensure(d);
        if (!r) return;
        if (Number.isFinite(Number(h.bb))) r.bb = Number(h.bb);
        r.kcal = Math.max(r.kcal, Math.round(Number(h.kcal) || 0));
        if (Number(h.weight) > 0) r.weight = Number(h.weight);
        if (h.workout) r.workout = true;
        if (Number(h.sleepHrs) > 0) r.sleep = Math.max(r.sleep, Number(h.sleepHrs));
    });

    (AppState.events || []).forEach(e => {
        if (!e || e.voided) return;
        const d = window.localDayKey ? window.localDayKey(e) : (e.day || "");
        const r = ensure(d);
        if (!r) return;
        if (e.type === "food") r.kcal += Math.max(0, Math.round(Number(e.payload?.Kcal) || 0));
        else if (e.type === "weight" && Number(e.payload?.weightKg) > 0) r.weight = Number(e.payload.weightKg);
        else if (e.type === "workout") r.workout = true;
    });

    (AppState.sleepLogs || []).forEach(s => {
        const r = ensure(s.date);
        if (!r) return;
        r.sleep = Math.max(r.sleep, Number(s.hrs) || 0);
        if (r.bb === null && Number.isFinite(Number(s.score))) r.bb = Number(s.score);
    });
    (AppState.workoutDays || []).forEach(d => { const r = ensure(d); if (r) r.workout = true; });
    if (today) {
        const tr = ensure(today);
        if (tr) {
            tr.bb = AppState.bodyBattery ?? tr.bb;
            tr.kcal = Math.max(tr.kcal, Math.round(AppState.food?.totalKcal || 0));
        }
    }

    const keysLast30 = [];
    for (let i = 29; i >= 0; i--) keysLast30.push(dayStr(i));
    const keysPrev30 = [];
    for (let i = 59; i >= 30; i--) keysPrev30.push(dayStr(i));

    const summarize = (list) => {
        let bbSum = 0, bbN = 0, kSum = 0, kN = 0, sSum = 0, sN = 0, wo = 0;
        let wFirst = null, wLast = null;
        list.forEach(d => {
            const r = byDay[d];
            if (!r) return;
            if (r.bb !== null) { bbSum += r.bb; bbN++; }
            if (r.kcal > 0) { kSum += r.kcal; kN++; }
            if (r.sleep > 0) { sSum += r.sleep; sN++; }
            if (r.workout) wo++;
            if (r.weight !== null) { if (wFirst === null) wFirst = r.weight; wLast = r.weight; }
        });
        return {
            avgBb: bbN ? Math.round(bbSum / bbN) : null,
            avgKcal: kN ? Math.round(kSum / kN) : null,
            avgSleep: sN ? Math.round((sSum / sN) * 10) / 10 : null,
            workouts: wo,
            wFirst, wLast
        };
    };

    const cur = summarize(keysLast30);
    const prev = summarize(keysPrev30);
    const allWeights = Object.keys(byDay).sort().map(d => byDay[d].weight).filter(w => w !== null);
    const curW = parseFloat(String(AppState.dossier?.weight || "").replace(",", "."));
    const latestW = cur.wLast ?? (Number.isFinite(curW) && curW > 0 ? curW : (allWeights.length ? allWeights[allWeights.length - 1] : null));
    const baseW = prev.wLast ?? cur.wFirst ?? (allWeights.length ? allWeights[0] : null);
    const wDelta = (latestW !== null && baseW !== null && allWeights.length >= 2) ? Math.round((latestW - baseW) * 10) / 10 : null;

    const deltaTag = (val, prevVal, unit = "") => {
        if (val === null || prevVal === null) return "";
        const diff = Math.round((val - prevVal) * 10) / 10;
        if (diff === 0) return "";
        const cls = diff > 0 ? "text-success" : "text-warning";
        return ` <span class="${cls}">(${diff > 0 ? "+" : ""}${diff}${unit})</span>`;
    };

    const totalTracked = Object.keys(byDay).filter(d => {
        const r = byDay[d];
        return r.bb !== null || r.kcal > 0 || r.weight !== null || r.workout || r.sleep > 0;
    }).length;

    box.innerHTML = `<div class="p-2 card bg-dark" style="padding:7px 9px;">
        <div><b>📈 За 30 дней</b> (всего в базе дней: <b>${totalTracked}</b>):
            ЦНС: <b>${cur.avgBb !== null ? cur.avgBb : "—"}</b>${deltaTag(cur.avgBb, prev.avgBb)} ·
            Сон: <b>${cur.avgSleep !== null ? cur.avgSleep + "ч" : "—"}</b>${deltaTag(cur.avgSleep, prev.avgSleep, "ч")}
        </div>
        <div class="mt-1">
            Ккал/день: <b>${cur.avgKcal !== null ? cur.avgKcal : "—"}</b>${deltaTag(cur.avgKcal, prev.avgKcal)} ·
            Трен: <b>${cur.workouts}</b>${deltaTag(cur.workouts, prev.workouts)} ·
            Вес: <b>${latestW !== null ? latestW + " кг" : "—"}</b>${wDelta !== null ? ` (${wDelta > 0 ? "+" : ""}${wDelta} кг)` : ""}
        </div>
    </div>`;
}

window.renderCnsDashboard = () => {
    renderProgress30dSummary();
    const canvas = document.getElementById("cnsChart");
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    const cw = Math.max(280, canvas.parentElement.clientWidth - 16);
    const ch = 180;
    canvas.width = cw;
    canvas.height = ch;
    ctx.clearRect(0, 0, cw, ch);

    const days = [14, 30, 90].includes(activeCnsChartRange) ? activeCnsChartRange : 14;
    const dataPoints = [];
    const now = new Date();
    const today = window.todayKey();
    const titleEl = document.getElementById("cnsChartTitle");
    if (titleEl) {
        const titleMap = {
            bb: `📊 Ресурс ЦНС (${days} дней)`,
            sleep: `😴 Сон, часы (${days} дней)`,
            weight: `⚖️ Вес, кг (${days} дней)`,
            kcal: `🍗 Калории (${days} дней)`
        };
        titleEl.innerText = titleMap[activeCnsChartMetric] || titleMap.bb;
    }

    for (let i = days - 1; i >= 0; i--) {
        const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i, 12, 0, 0, 0);
        const ds = window.dayKeyFromDate ? window.dayKeyFromDate(d) : `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
        let val = null;
        if (activeCnsChartMetric === "bb") {
            if (ds === today) {
                val = AppState.bodyBattery;
            } else if (AppState.dailyHistory && AppState.dailyHistory[ds]?.bb !== undefined) {
                val = AppState.dailyHistory[ds].bb;
            } else {
                const sl = (AppState.sleepLogs || []).find(l => l.date === ds && Number.isFinite(l.score));
                if (sl) val = sl.score;
            }
        } else if (activeCnsChartMetric === "sleep") {
            const logSum = (AppState.sleepLogs || [])
                .filter(l => l && l.date === ds)
                .reduce((s, l) => s + (Number(l.hrs) || 0), 0);
            const evSum = (AppState.events || [])
                .filter(e => e && !e.voided && e.type === "sleep" && (window.localDayKey ? window.localDayKey(e) : e.day) === ds)
                .reduce((s, e) => s + (Number(e.payload?.hrs) || 0), 0);
            const histHrs = Number(AppState.dailyHistory?.[ds]?.sleepHrs) || 0;
            const best = Math.max(logSum, evSum, histHrs);
            if (best > 0) val = Math.round(best * 10) / 10;
        } else if (activeCnsChartMetric === "weight") {
            const wEvs = (AppState.events || []).filter(e => e && !e.voided && e.type === "weight" && (window.localDayKey ? window.localDayKey(e) : e.day) === ds);
            if (wEvs.length > 0) {
                val = Number(wEvs[wEvs.length - 1].payload?.weightKg);
            } else if (AppState.dailyHistory && Number(AppState.dailyHistory[ds]?.weight) > 0) {
                val = Number(AppState.dailyHistory[ds].weight);
            } else if (ds === today) {
                const curW = parseFloat(String(AppState.dossier?.weight || "").replace(",", "."));
                if (Number.isFinite(curW) && curW > 0) val = curW;
            }
        } else if (activeCnsChartMetric === "kcal") {
            if (ds === today) {
                val = Math.round(AppState.food?.totalKcal || 0);
            } else {
                const dayFoodEvs = (AppState.events || []).filter(e => e && e.type === "food" && (window.localDayKey ? window.localDayKey(e) : e.day) === ds);
                if (dayFoodEvs.length > 0) {
                    const sumK = dayFoodEvs.filter(e => !e.voided).reduce((s, e) => s + (Number(e.payload?.Kcal) || 0), 0);
                    if (sumK > 0) val = Math.round(sumK);
                } else if (AppState.dailyHistory && Number(AppState.dailyHistory[ds]?.kcal) > 0) {
                    val = Math.round(AppState.dailyHistory[ds].kcal);
                }
            }
            if (val === 0) val = null;
        }
        dataPoints.push({ date: ds, y: Number.isFinite(val) ? val : null });
    }

    const marginLeft = 36;
    const marginRight = 14;
    const marginY = 22;
    const graphW = cw - marginLeft - marginRight;
    const graphH = ch - marginY * 2;

    ctx.strokeStyle = "#30363d";
    ctx.lineWidth = 1;
    ctx.beginPath();
    for (let i = 0; i <= 4; i++) {
        const y = marginY + (graphH / 4) * i;
        ctx.moveTo(marginLeft, y);
        ctx.lineTo(cw - marginRight, y);
    }
    ctx.stroke();

    const validPts = dataPoints
        .map((pt, idx) => ({ ...pt, idx }))
        .filter(pt => pt.y !== null);

    let minY = 0, maxY = 100;
    if (activeCnsChartMetric === "sleep") {
        const hi = validPts.length > 0 ? Math.max(...validPts.map(p => p.y), 9) : 10;
        minY = 0;
        maxY = Math.max(10, Math.ceil(hi));
    } else if (activeCnsChartMetric === "weight" && validPts.length > 0) {
        const vals = validPts.map(p => p.y);
        const lo = Math.min(...vals);
        const hi = Math.max(...vals);
        minY = Math.floor(lo - 1.5);
        maxY = Math.ceil(hi + 1.5);
        if (maxY - minY < 4) { minY -= 1; maxY += 1; }
    } else if (activeCnsChartMetric === "kcal") {
        const targetK = window.computeMacroTargets ? window.computeMacroTargets().kcal : 2500;
        const hi = validPts.length > 0 ? Math.max(...validPts.map(p => p.y), targetK) : targetK;
        minY = 0;
        maxY = Math.max(1500, Math.ceil(hi / 500) * 500);
    }

    const mapY = (val) => marginY + graphH - ((val - minY) / Math.max(0.001, maxY - minY)) * graphH;

    if (activeCnsChartMetric === "kcal" && window.computeMacroTargets) {
        const targetK = window.computeMacroTargets().kcal;
        const ty = mapY(targetK);
        ctx.save();
        ctx.setLineDash([4, 4]);
        ctx.strokeStyle = "rgba(187, 134, 252, 0.55)";
        ctx.beginPath();
        ctx.moveTo(marginLeft, ty);
        ctx.lineTo(cw - marginRight, ty);
        ctx.stroke();
        ctx.restore();
    } else if (activeCnsChartMetric === "sleep") {
        const ty = mapY(8);
        ctx.save();
        ctx.setLineDash([4, 4]);
        ctx.strokeStyle = "rgba(3, 218, 198, 0.5)";
        ctx.beginPath();
        ctx.moveTo(marginLeft, ty);
        ctx.lineTo(cw - marginRight, ty);
        ctx.stroke();
        ctx.restore();
    }

    const colorMap = {
        bb: "#03dac6",
        sleep: "#58a6ff",
        weight: "#f1c40f",
        kcal: "#bb86fc"
    };
    const lineColor = colorMap[activeCnsChartMetric] || "#03dac6";

    if (validPts.length >= 2) {
        ctx.strokeStyle = lineColor;
        ctx.lineWidth = days >= 90 ? 1.8 : 2.5;
        ctx.beginPath();
        validPts.forEach((pt, k) => {
            const px = marginLeft + (graphW / (days - 1)) * pt.idx;
            const py = mapY(pt.y);
            if (k === 0) ctx.moveTo(px, py);
            else ctx.lineTo(px, py);
        });
        ctx.stroke();
    }

    const dotR = days >= 90 ? 2 : (days >= 30 ? 3 : 4);
    ctx.fillStyle = activeCnsChartMetric === "weight" ? "#03dac6" : "#bb86fc";
    validPts.forEach(pt => {
        const px = marginLeft + (graphW / (days - 1)) * pt.idx;
        const py = mapY(pt.y);
        ctx.beginPath();
        ctx.arc(px, py, dotR, 0, Math.PI * 2);
        ctx.fill();
    });

    if (validPts.length === 0) {
        ctx.fillStyle = "#8b949e";
        ctx.font = "11px sans-serif";
        ctx.fillText(`Пока нет замеров за ${days} дн.`, marginLeft + 16, ch / 2 + 4);
    }

    ctx.fillStyle = "#8b949e";
    ctx.font = "10px monospace";
    const midVal = Math.round(((minY + maxY) / 2) * 10) / 10;
    ctx.fillText(String(maxY), 2, marginY + 4);
    ctx.fillText(String(midVal), 2, marginY + graphH / 2 + 4);
    ctx.fillText(String(minY), 2, ch - marginY + 3);
    if (dataPoints.length >= 2) {
        ctx.fillText(dataPoints[0].date.slice(5), marginLeft, ch - 5);
        ctx.fillText("сегодня", cw - marginRight - 42, ch - 5);
    }

    const statsEl = document.getElementById("cnsChartStatsLine");
    if (statsEl) {
        if (validPts.length === 0) {
            statsEl.innerText = "";
        } else {
            const vals = validPts.map(p => p.y);
            const round1 = (v) => Math.round(v * 10) / 10;
            const minV = round1(Math.min(...vals));
            const maxV = round1(Math.max(...vals));
            const avgV = round1(vals.reduce((s, v) => s + v, 0) / vals.length);
            const lastPt = validPts[validPts.length - 1];
            const lastV = round1(lastPt.y);
            const unit = activeCnsChartMetric === "sleep" ? "ч" : (activeCnsChartMetric === "weight" ? " кг" : (activeCnsChartMetric === "kcal" ? " ккал" : ""));
            statsEl.innerHTML = `Точек: <b>${validPts.length}</b> · Мин: <b>${minV}${unit}</b> · Сред: <b>${avgV}${unit}</b> · Макс: <b>${maxV}${unit}</b><br>Последнее (${lastPt.date.slice(5)}): <b>${lastV}${unit}</b>`;
        }
    }
};

window.renderCnsInsights = () => {
    const box = document.getElementById("cnsInsightsList");
    if (!box) return;
    const res = CNSAnalytics.discoverTriggers();
    if (res.status === "INSUFFICIENT_DATA") {
        box.innerHTML = `<div class="text-muted">Собрано парных дней (сон + утренний PVT): <b>${res.daysCollected} / ${res.daysRequired}</b>. Продолжай замеры для честной статистики без галлюцинаций.</div>`;
        return;
    }
    if (res.insights.length === 0) {
        box.innerHTML = `<div class="text-success">✅ За ${res.daysCollected} дней статистически значимых просадок PVT по триггерам не выявлено (FDR q=0.10).</div>`;
        return;
    }
    box.innerHTML = res.insights.map(ins => `
        <div class="card bg-dark">
            <div class="font-bold text-warning">⚡ ${escapeHtml(ins.label)}</div>
            <div class="text-xs text-muted">Сдвиг PVT: ${ins.shiftMs > 0 ? "+" : ""}${ins.shiftMs} мс | ρ=${ins.rhoShrunk} | дней: ${ins.nTriggered}</div>
        </div>
    `).join("");
};

// --- Heatmap & Workouts (Auto-Deload + Drift-Free Isometric Timers) ---
window.renderHeatmap = () => {
    const grid = document.getElementById("heatmapGrid");
    if (!grid) return;
    grid.innerHTML = "";
    const days = AppState.workoutDays || [];
    const now = new Date();
    for (let i = 13; i >= 0; i--) {
        const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i, 12, 0, 0, 0);
        const ds = window.dayKeyFromDate ? window.dayKeyFromDate(d) : `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
        const cell = document.createElement("div");
        const isDone = days.includes(ds);
        const hist = AppState.dailyHistory?.[ds];
        const isPartial = Boolean(isDone && hist?.workoutPartial);
        cell.className = "heatmap-cell" + (isDone ? " active" : "");
        if (isPartial) {
            cell.style.opacity = "0.78";
            cell.style.border = "1px dashed rgba(3,218,198,0.85)";
            cell.title = `${ds} · частично`;
            cell.innerText = `${d.getDate()}≈`;
        } else {
            cell.title = isDone ? `${ds} · тренировка` : ds;
            cell.innerText = String(d.getDate());
        }
        grid.appendChild(cell);
    }
};

window.updateWorkoutUI = () => {
    window.renderHeatmap();
    if (window.renderWorkoutPlanUI) window.renderWorkoutPlanUI();
    if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
    if (window.renderSabCardUI) window.renderSabCardUI();
    if (window.loadCustomTimerConfigUI) window.loadCustomTimerConfigUI();
    const bb = AppState.bodyBattery ?? 85;
    const wTitle = document.getElementById("workoutModeTitle");
    const block2 = document.getElementById("workoutBlock2");
    const block3 = document.getElementById("workoutBlock3");
    const iso30 = document.getElementById("iso30btn");
    const iso60 = document.getElementById("iso60btn");
    const isoDb = document.getElementById("isoDbbtn");
    if (!wTitle) return;

    if (bb <= 20) {
        wTitle.innerHTML = "<span class='text-danger'>Режим: DELOAD (ЦНС истощена)</span>";
        if (block2) block2.style.display = "none";
        if (iso30) {
            iso30.innerText = "Эспандер 15с (Deload)";
            iso30.onclick = () => window.startIsoTimer(15, "expander_deload");
        }
        if (iso60) iso60.style.display = "none";
        if (isoDb) isoDb.style.display = "none";
    } else {
        wTitle.innerHTML = "<span class='text-success'>Режим: НОРМА</span>";
        if (block2) block2.style.display = "block";
        if (block3) block3.style.display = "block";
        if (iso30) {
            iso30.innerText = "Эспандер 45с";
            iso30.onclick = () => window.startIsoTimer(45, "expander");
        }
        if (iso60) iso60.style.display = "block";
        if (isoDb) isoDb.style.display = "block";
    }
};

function setNativeKeepScreenOn(enabled) {
    try {
        if (window.AndroidBridge && window.AndroidBridge.setKeepScreenOn) {
            window.AndroidBridge.setKeepScreenOn(Boolean(enabled));
        }
    } catch (_) {}
}

let isoTimerInterval = null;
let isoEndAt = 0;
let customIntervalTimer = null;
let customTimerState = null;

function formatTimerMMSS(totalSec) {
    const s = Math.max(0, Math.ceil(totalSec));
    const m = Math.floor(s / 60);
    const rem = s % 60;
    return `${String(m).padStart(2, "0")}:${String(rem).padStart(2, "0")}`;
}

window.loadCustomTimerConfigUI = () => {
    const cfg = AppState.customTimerConfig || { name: "Свой подход", workSec: 45, restSec: 60, rounds: 3 };
    const nEl = document.getElementById("customTimerName");
    const wEl = document.getElementById("customTimerWorkSec");
    const rEl = document.getElementById("customTimerRestSec");
    const cEl = document.getElementById("customTimerRounds");
    if (nEl && !customTimerState) nEl.value = cfg.name || "Свой подход";
    if (wEl && !customTimerState) wEl.value = String(cfg.workSec ?? 45);
    if (rEl && !customTimerState) rEl.value = String(cfg.restSec ?? 60);
    if (cEl && !customTimerState) cEl.value = String(cfg.rounds ?? 3);
};

window.applyCustomTimerPreset = (workSec, restSec, rounds, name) => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(25);
    AppState.customTimerConfig = {
        name: String(name || "Свой подход"),
        workSec: Math.max(5, Math.min(3600, Math.round(Number(workSec) || 45))),
        restSec: Math.max(0, Math.min(600, Math.round(Number(restSec) || 0))),
        rounds: Math.max(1, Math.min(30, Math.round(Number(rounds) || 1)))
    };
    window.loadCustomTimerConfigUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(`⏱ Пресет: ${AppState.customTimerConfig.name} (${AppState.customTimerConfig.workSec}с/${AppState.customTimerConfig.restSec}с × ${AppState.customTimerConfig.rounds})`);
};

window.startCustomIntervalTimer = () => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(35);
    unlockAudioCtx();
    window.stopIsoTimer(true);

    const name = (document.getElementById("customTimerName")?.value || "").trim() || "Свой таймер";
    const workSec = Math.max(5, Math.min(3600, safeParseInt(document.getElementById("customTimerWorkSec")?.value, 45)));
    const restSec = Math.max(0, Math.min(600, safeParseInt(document.getElementById("customTimerRestSec")?.value, 60)));
    const rounds = Math.max(1, Math.min(30, safeParseInt(document.getElementById("customTimerRounds")?.value, 3)));

    AppState.customTimerConfig = { name, workSec, restSec, rounds };
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);

    setNativeKeepScreenOn(true);
    const stopBtnCustom = document.getElementById("btnStopIsoTimer");
    if (stopBtnCustom) stopBtnCustom.disabled = false;
    customTimerState = {
        name,
        workSec,
        restSec,
        rounds,
        round: 1,
        phase: "work",
        phaseEndsAt: Date.now() + workSec * 1000
    };
    playSquatCueTone(520, 0.14);

    const renderTick = () => {
        if (!customTimerState) return;
        const now = Date.now();
        if (now >= customTimerState.phaseEndsAt) {
            if (customTimerState.phase === "work") {
                if (customTimerState.round < customTimerState.rounds && customTimerState.restSec > 0) {
                    customTimerState.phase = "rest";
                    customTimerState.phaseEndsAt = now + customTimerState.restSec * 1000;
                    window.haptic([50, 40, 50]);
                    playSquatCueTone(700, 0.16, 0.15);
                } else if (customTimerState.round < customTimerState.rounds) {
                    customTimerState.round += 1;
                    customTimerState.phase = "work";
                    customTimerState.phaseEndsAt = now + customTimerState.workSec * 1000;
                    window.haptic(40);
                    playSquatCueTone(520, 0.12);
                } else {
                    clearInterval(customIntervalTimer);
                    customIntervalTimer = null;
                    const doneCfg = customTimerState;
                    customTimerState = null;
                    setNativeKeepScreenOn(false);
                    window.haptic([90, 60, 120]);
                    playGentleChime432();
                    const totalWork = doneCfg.workSec * doneCfg.rounds;
                    if (VaultSession.unlocked) {
                        window.logEvent("isometric_done", {
                            type: "custom_interval",
                            label: `${doneCfg.name} (${doneCfg.rounds}×${doneCfg.workSec}с)`,
                            expected: totalWork
                        });
                    }
                    const disp = document.getElementById("isoTimerDisplay");
                    if (disp) disp.innerText = "00:00";
                    const stopBtnDone = document.getElementById("btnStopIsoTimer");
                    if (stopBtnDone) stopBtnDone.disabled = true;
                    const st = document.getElementById("customTimerStatus");
                    if (st) st.innerText = `✅ Завершено: ${doneCfg.name} (${doneCfg.rounds}×${doneCfg.workSec}с)`;
                    showToast(`🔥 Таймер «${doneCfg.name}» завершён!`);
                    return;
                }
            } else {
                customTimerState.round += 1;
                customTimerState.phase = "work";
                customTimerState.phaseEndsAt = now + customTimerState.workSec * 1000;
                window.haptic([50, 40, 50]);
                playSquatCueTone(520, 0.14);
            }
        }
        const remSec = Math.max(0, Math.ceil((customTimerState.phaseEndsAt - now) / 1000));
        const disp = document.getElementById("isoTimerDisplay");
        if (disp) disp.innerText = formatTimerMMSS(remSec);
        const st = document.getElementById("customTimerStatus");
        if (st) {
            const pLabel = customTimerState.phase === "rest" ? "☕ ОТДЫХ" : "🔥 РАБОТА";
            st.innerText = `${customTimerState.name} · Подход ${customTimerState.round}/${customTimerState.rounds} · ${pLabel} (${remSec}с)`;
        }
    };

    renderTick();
    customIntervalTimer = setInterval(renderTick, 200);
};

window.startIsoTimer = (seconds, type) => {
    window.haptic(30);
    unlockAudioCtx();
    window.stopIsoTimer(true);
    setNativeKeepScreenOn(true);
    isoEndAt = Date.now() + seconds * 1000;
    const stopBtn = document.getElementById("btnStopIsoTimer");
    if (stopBtn) stopBtn.disabled = false;
    const display = document.getElementById("isoTimerDisplay");
    if (display) display.innerText = formatTimerMMSS(seconds);
    const st = document.getElementById("customTimerStatus");
    if (st) st.innerText = `⏱ Изометрия: ${seconds}с`;

    isoTimerInterval = setInterval(() => {
        const remSec = Math.max(0, Math.ceil((isoEndAt - Date.now()) / 1000));
        if (display) display.innerText = formatTimerMMSS(remSec);
        if (remSec <= 0) {
            clearInterval(isoTimerInterval);
            isoTimerInterval = null;
            setNativeKeepScreenOn(false);
            if (stopBtn) stopBtn.disabled = true;
            window.haptic([80, 60, 120]);
            playGentleChime432();
            if (VaultSession.unlocked) window.logEvent("isometric_done", { type, expected: seconds });
            if (st) st.innerText = "";
            showToast("🔥 Изометрия завершена!");
        }
    }, 250);
};

window.stopIsoTimer = (silent = false) => {
    if (!silent) window.haptic(25);
    clearInterval(isoTimerInterval);
    isoTimerInterval = null;
    clearInterval(customIntervalTimer);
    customIntervalTimer = null;
    customTimerState = null;
    setNativeKeepScreenOn(false);
    const stopBtn = document.getElementById("btnStopIsoTimer");
    if (stopBtn) stopBtn.disabled = true;
    const display = document.getElementById("isoTimerDisplay");
    if (display) display.innerText = "00:00";
    const st = document.getElementById("customTimerStatus");
    if (st) st.innerText = "";
};

window.renderCustomExercisesUI = () => {
    const box = document.getElementById("customExercisesList");
    if (!box) return;
    const list = Array.isArray(AppState.customExercises) ? AppState.customExercises : [];
    if (list.length === 0) {
        box.innerHTML = `<div class="text-xs text-muted">Пока нет своих упражнений — добавь выше (подтягивания, отжимания, планка, эспандер...).</div>`;
        return;
    }
    box.innerHTML = list.map(ex => {
        const meta = `${ex.sets}×${escapeHtml(ex.reps || "10")}${ex.note ? " · " + escapeHtml(ex.note) : ""}`;
        const lowN = String(ex.name || "").toLowerCase();
        const isStaticEx = /планк|вис|упор|стульчик|гиробол|пончик|эспандер|паутинка|растяж|ходьб|дыхани|медитац|мориарти|джефф|изометр|статик/.test(lowN);
        let autoTempo = "";
        if (isStaticEx) {
            autoTempo = "⏱ Стандартный темп / статика";
        } else if (/бицепс|сгибани.*гантел/.test(lowN)) {
            autoTempo = "⏱ Темп: вверх 1с · вниз 3–4с · пауза 1с";
        } else if (/отжиман|брусь/.test(lowN)) {
            autoTempo = "⏱ Темп: вниз 3–4с · пауза 1с · вверх 1с";
        } else if (/присед/.test(lowN)) {
            autoTempo = "⏱ Темп: вниз 3с · вверх 1с";
        } else if (/пресс|скручиван|колен.*упор/.test(lowN)) {
            autoTempo = "⏱ Темп: подъём 1–2с · вниз 2–3с, без рывков";
        } else if (/штанг|жим|тяга|подтягиван|выпад|наклон|rdl/.test(lowN)) {
            autoTempo = "⏱ Темп: вниз 3–4с · вверх 1с, без рывков";
        }
        const tempoBadge = autoTempo
            ? `<div class="sab-tempo-box${isStaticEx ? " is-static" : ""}" style="margin-top:4px;">${escapeHtml(autoTempo)}</div>`
            : "";
        let customUrl = "";
        try {
            if (window.AndroidBridge && window.AndroidBridge.hasExerciseMedia && window.AndroidBridge.hasExerciseMedia(ex.id)) {
                customUrl = window.AndroidBridge.getExerciseMediaUrl(ex.id) || "";
            }
        } catch (_) {}
        let mediaBlock = "";
        if (customUrl) {
            const isVideo = /\.(mp4|webm|mov|m4v)(\?|$)/i.test(customUrl);
            const mediaInner = isVideo
                ? `<video src="${escapeHtml(customUrl)}" autoplay loop muted playsinline controls class="sab-media-img"></video>`
                : `<img src="${escapeHtml(customUrl)}" alt="${escapeHtml(ex.name)}" class="sab-media-img">`;
            mediaBlock = `
                <div class="sab-media-box mt-1">
                    <div class="sab-media-stage">${mediaInner}</div>
                    <div class="sab-media-foot">
                        <span class="text-xs text-muted">${isVideo ? "🎬 Видео (в бэкапе .tankmon)" : "🖼️ Фото/GIF (в бэкапе .tankmon)"}</span>
                        <button type="button" class="btn btn-danger btn-xs sab-touch-btn" data-ex-media-clear="${escapeHtml(ex.id)}" aria-label="Удалить видео упражнения" title="Удалить видео/картинку">✕</button>
                    </div>
                </div>
            `;
        }
        return `
            <div class="card bg-dark flex-col gap-2" style="padding:10px;">
                <div style="width:100%; min-width:0;">
                    <div class="text-sm font-bold" style="word-break:break-word; line-height:1.3;">${escapeHtml(ex.name)}</div>
                    <div class="text-xs text-muted mt-1" style="word-break:break-word;">${meta}</div>
                    ${tempoBadge}
                </div>
                <div class="flex gap-2 align-center" style="width:100%;">
                    <button type="button" class="btn btn-outline btn-sm" style="flex:0 0 48px; width:48px; min-width:48px; min-height:48px; padding:0;" data-ex-media="${escapeHtml(ex.id)}" title="Видео или GIF" aria-label="Прикрепить видео или картинку">🎬</button>
                    <button type="button" class="btn btn-primary btn-sm" style="flex:1; min-height:48px;" data-ex-log="${escapeHtml(ex.id)}" title="Отметить выполнение" aria-label="Отметить выполнение">Отметить</button>
                    <button type="button" class="btn btn-outline btn-sm" style="flex:0 0 48px; width:48px; min-width:48px; min-height:48px; padding:0; color:var(--danger);" data-ex-del="${escapeHtml(ex.id)}" title="Удалить упражнение" aria-label="Удалить упражнение">✕</button>
                </div>
                ${mediaBlock}
            </div>
        `;
    }).join("");
    if (!box.dataset.boundExList) {
        box.dataset.boundExList = "1";
        box.addEventListener("click", (e) => {
            const mediaBtn = e.target.closest("[data-ex-media]");
            if (mediaBtn) {
                const exId = mediaBtn.dataset.exMedia || "";
                try {
                    if (window.AndroidBridge && window.AndroidBridge.pickExerciseMedia && exId) {
                        window.AndroidBridge.pickExerciseMedia(exId);
                    } else {
                        showToast("Выбор видео/картинки доступен в Android-приложении");
                    }
                } catch (_) {
                    showToast("Не удалось открыть выбор файла");
                }
                return;
            }
            const clearMediaBtn = e.target.closest("[data-ex-media-clear]");
            if (clearMediaBtn) {
                if (!window.assertVaultUnlocked()) return;
                const exId = clearMediaBtn.dataset.exMediaClear || "";
                try {
                    if (window.AndroidBridge && window.AndroidBridge.clearExerciseMedia && exId) {
                        window.AndroidBridge.clearExerciseMedia(exId);
                    }
                } catch (_) {}
                window.renderCustomExercisesUI();
                showToast("🗑 Видео/картинка упражнения удалена");
                return;
            }
            const logBtn = e.target.closest("[data-ex-log]");
            if (logBtn) {
                window.logCustomExerciseUI(logBtn.dataset.exLog || "");
                return;
            }
            const delBtn = e.target.closest("[data-ex-del]");
            if (delBtn) {
                window.deleteCustomExerciseUI(delBtn.dataset.exDel || "");
            }
        });
    }
};

window.addCustomExerciseUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const nameEl = document.getElementById("customExName");
    const setsEl = document.getElementById("customExSets");
    const repsEl = document.getElementById("customExReps");
    const noteEl = document.getElementById("customExNote");
    const name = (nameEl?.value || "").trim().slice(0, 80);
    if (!name) return showToast("Введи название упражнения!");
    const sets = Math.max(1, Math.min(30, safeParseInt(setsEl?.value, 3)));
    const reps = (repsEl?.value || "").trim().slice(0, 30) || "10";
    const note = (noteEl?.value || "").trim().slice(0, 120);

    if (!Array.isArray(AppState.customExercises)) AppState.customExercises = [];
    AppState.customExercises.push({
        id: "ex_" + Date.now().toString(36),
        name,
        sets,
        reps,
        note
    });
    if (nameEl) nameEl.value = "";
    if (noteEl) noteEl.value = "";
    window.renderCustomExercisesUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(`💪 Добавлено: ${name}`);
};

window.deleteCustomExerciseUI = (id) => {
    if (!window.assertVaultUnlocked()) return;
    if (!Array.isArray(AppState.customExercises)) return;
    AppState.customExercises = AppState.customExercises.filter(x => x.id !== id);
    try {
        if (window.AndroidBridge && window.AndroidBridge.clearExerciseMedia && id) {
            window.AndroidBridge.clearExerciseMedia(id);
        }
    } catch (_) {}
    window.renderCustomExercisesUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast("🗑 Упражнение удалено");
};

function markWorkoutDayAndDuration(day, addDurationSec = 0, opts = {}) {
    if (!day) return;
    if (!Array.isArray(AppState.workoutDays)) AppState.workoutDays = [];
    if (!AppState.workoutDays.includes(day)) {
        AppState.workoutDays.push(day);
    }
    if (!AppState.dailyHistory || typeof AppState.dailyHistory !== "object") {
        AppState.dailyHistory = {};
    }
    const prev = AppState.dailyHistory[day] || {};
    const nextDur = Math.max(0, Math.round((Number(prev.workoutSec) || 0) + Math.max(0, Number(addDurationSec) || 0)));
    const hasFullPrev = Boolean(prev.workout && !prev.workoutPartial);
    const nextPartial = !hasFullPrev && Boolean(opts?.partial);
    const nextExCount = Math.max(0, Math.round((Number(prev.workoutExCount) || 0) + Math.max(0, Number(opts?.addExCount) || 0)));
    AppState.dailyHistory[day] = Object.assign({}, prev, {
        workout: true,
        workoutPartial: nextPartial,
        workoutSec: nextDur,
        workoutExCount: nextExCount
    });
}

window.getWorkoutLogWhenAndDuration = ({ clearAfter = false } = {}) => {
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const dEl = document.getElementById("workoutLogDateInput");
    const tEl = document.getElementById("workoutLogTimeInput");
    const mEl = document.getElementById("workoutLogDurationMin");
    const dateVal = String(dEl?.value || "").trim();
    const timeVal = String(tEl?.value || "").trim();
    const durMinRaw = parseInt(String(mEl?.value || "").trim(), 10);
    const durationMin = (Number.isFinite(durMinRaw) && durMinRaw > 0 && durMinRaw <= 300) ? durMinRaw : 0;
    const durationSec = durationMin * 60;
    const when = window.buildTimestampForDayTime
        ? window.buildTimestampForDayTime(dateVal || null, timeVal || null)
        : {
            day: dateVal || today,
            time: timeVal || new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }),
            ts: Date.now(),
            iso: new Date().toISOString()
        };
    const isToday = when.day === today;
    const isCustom = Boolean(dateVal || timeVal || durationMin > 0);
    const hasCustomDateOrTime = Boolean(dateVal || timeVal);
    if (clearAfter) {
        if (dEl) dEl.value = "";
        if (tEl) tEl.value = "";
        if (mEl) mEl.value = "";
    }
    const labelParts = [];
    if (!isToday) labelParts.push(when.day.slice(5));
    if (hasCustomDateOrTime || !isToday) labelParts.push(when.time);
    if (durationMin > 0) labelParts.push(`${durationMin} мин`);
    return {
        when,
        durationMin,
        durationSec,
        isToday,
        isCustom,
        hasCustomDateOrTime,
        label: labelParts.join(" · ")
    };
};

window.logCustomExerciseUI = (id) => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    const ex = (AppState.customExercises || []).find(x => x.id === id);
    if (!ex) return;
    window.haptic(40);
    const meta = window.getWorkoutLogWhenAndDuration({ clearAfter: true });
    const targetDay = meta.when.day;
    markWorkoutDayAndDuration(targetDay, meta.durationSec, { partial: false, addExCount: 1 });
    const detail = `${ex.sets}×${ex.reps || "10"}`;
    const durNote = meta.durationMin > 0 ? ` · ${meta.durationMin} мин` : "";
    const lowName = String(ex.name || "").toLowerCase();
    const matchedTag = (lowName.includes("джефф") || lowName.includes("jeff"))
        ? "jeff"
        : ((lowName.includes("мориарти") || lowName.includes("moriarty")) ? "moriarty" : ((lowName.includes("микулин") || lowName.includes("mikulin")) ? "mikulin" : ""));
    if (matchedTag && meta.isToday) {
        const todayKeyStr = window.todayKey();
        if (!AppState.dailyComment || AppState.dailyComment.day !== todayKeyStr) {
            AppState.dailyComment = {
                day: todayKeyStr,
                text: "",
                doneTags: [],
                updatedAtTime: meta.when.time || "",
                skipCompleted: AppState.dailyComment?.skipCompleted !== false
            };
        }
        if (!Array.isArray(AppState.dailyComment.doneTags)) AppState.dailyComment.doneTags = [];
        if (!AppState.dailyComment.doneTags.includes(matchedTag)) {
            AppState.dailyComment.doneTags.push(matchedTag);
            AppState.dailyComment.updatedAtTime = meta.when.time || new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        }
    }
    window.logEvent("custom_exercise", { id: ex.id, name: ex.name, detail, time: meta.when.time }, meta.when);
    window.logEvent("workout", {
        date: targetDay,
        time: meta.when.time,
        durationSec: meta.durationSec,
        kind: matchedTag === "jeff" ? "jeff_complex" : (matchedTag === "moriarty" ? "moriarty" : "custom_exercise"),
        note: `${ex.name} (${detail})${durNote}`
    }, meta.when);
    if (window.recordExerciseIntoActiveWorkout) {
        window.recordExerciseIntoActiveWorkout(ex.id, ex.name, "done", detail, ex.note || "");
    }
    window.calculateRecoveryScore();
    window.renderHeatmap();
    if (matchedTag && window.renderDailyCommentUI) window.renderDailyCommentUI(true);
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderSabProgramUI) window.renderSabProgramUI();
    if (window.markVaultDirty) window.markVaultDirty("workout");
    if (window.flushVaultNow) window.flushVaultNow(true);
    else saveUIState("workout");
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    const whenTag = meta.label ? ` [${meta.label}]` : "";
    showToast(`✅ Зачтено: ${ex.name} (${detail})${whenTag}`);
};

window.addRep = (intensity = "normal") => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    window.haptic(30);
    const meta = window.getWorkoutLogWhenAndDuration({ clearAfter: true });
    const targetDay = meta.when.day;
    markWorkoutDayAndDuration(targetDay, meta.durationSec, { partial: true, addExCount: 1 });
    const durNote = meta.durationMin > 0 ? ` · ${meta.durationMin} мин` : "";
    window.logEvent("isometric_rep", { intensity, date: targetDay, time: meta.when.time }, meta.when);
    window.logEvent("workout", {
        date: targetDay,
        time: meta.when.time,
        durationSec: meta.durationSec,
        partial: true,
        kind: "partial_rep",
        note: `Частично / подход (${intensity})${durNote}`
    }, meta.when);
    if (window.recordExerciseIntoActiveWorkout) {
        window.recordExerciseIntoActiveWorkout("quick_rep_" + intensity, `Подход (${intensity})`, "partial", durNote.replace(/^\s*·\s*/, "") || "1 подход");
    }
    window.calculateRecoveryScore();
    window.renderHeatmap();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderSabProgramUI) window.renderSabProgramUI();
    if (window.markVaultDirty) window.markVaultDirty("workout");
    if (window.flushVaultNow) window.flushVaultNow(true);
    else saveUIState("workout");
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    const whenTag = meta.label ? ` [${meta.label}]` : "";
    showToast(`✅ Подход (частично) записан${whenTag}!`);
};

window.completeWorkout = () => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    window.haptic(60);
    const meta = window.getWorkoutLogWhenAndDuration({ clearAfter: true });
    const targetDay = meta.when.day;
    markWorkoutDayAndDuration(targetDay, meta.durationSec, { partial: false });
    const note = meta.durationMin > 0 ? `Тренировка (${meta.durationMin} мин)` : "";
    window.logEvent("workout", {
        date: targetDay,
        time: meta.when.time,
        durationSec: meta.durationSec,
        note
    }, meta.when);
    window.calculateRecoveryScore();
    window.renderHeatmap();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderSabProgramUI) window.renderSabProgramUI();
    if (window.markVaultDirty) window.markVaultDirty("workout");
    if (window.flushVaultNow) window.flushVaultNow(true);
    else saveUIState("workout");
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    const whenTag = meta.label ? ` (${meta.label})` : "";
    showToast(`🏋️ Тренировка закрыта и отмечена в календаре${whenTag}!`);
};

window.logJeffComplexDoneUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    window.haptic(50);
    const today = window.todayKey();
    const meta = window.getWorkoutLogWhenAndDuration({ clearAfter: true });
    const targetDay = meta.when.day;
    markWorkoutDayAndDuration(targetDay, meta.durationSec, { partial: false, addExCount: 1 });
    if (meta.isToday) {
        const nowTime = meta.when.time || new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        if (!AppState.dailyComment || AppState.dailyComment.day !== today) {
            AppState.dailyComment = {
                day: today,
                text: "",
                doneTags: [],
                updatedAtTime: nowTime,
                skipCompleted: AppState.dailyComment?.skipCompleted !== false
            };
        }
        if (!Array.isArray(AppState.dailyComment.doneTags)) AppState.dailyComment.doneTags = [];
        if (!AppState.dailyComment.doneTags.includes("jeff")) {
            AppState.dailyComment.doneTags.push("jeff");
        }
        AppState.dailyComment.updatedAtTime = nowTime;
    }
    const durNote = meta.durationMin > 0 ? ` (${meta.durationMin} мин)` : "";
    window.logEvent("workout", {
        date: targetDay,
        time: meta.when.time,
        durationSec: meta.durationSec,
        kind: "jeff_complex",
        note: `Комплекс Джеффа (суглобы + сколиоз + пресс)${durNote}`
    }, meta.when);
    window.calculateRecoveryScore();
    window.renderHeatmap();
    if (window.renderDailyCommentUI) window.renderDailyCommentUI(true);
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderSabProgramUI) window.renderSabProgramUI();
    if (window.markVaultDirty) window.markVaultDirty("workout");
    if (window.flushVaultNow) window.flushVaultNow(true);
    else saveUIState("workout");
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    const whenTag = meta.label ? ` [${meta.label}]` : "";
    showToast(`🦴 Комплекс Джеффа (суглобы + сколиоз + пресс) зачтён${whenTag}!`);
};

// --- Squat Plan (Неумывакин-гибрид) & Weekly Split Editor ---
function ensureWorkoutPlanState() {
    if (!AppState.workoutPlan || typeof AppState.workoutPlan !== "object") {
        AppState.workoutPlan = {};
    }
    if (!Number.isFinite(Number(AppState.workoutPlan.currentWeek)) || Number(AppState.workoutPlan.currentWeek) < 1) {
        AppState.workoutPlan.currentWeek = 1;
    }
    if (!AppState.workoutPlan.squatPlanText) {
        AppState.workoutPlan.squatPlanText = window.DEFAULT_SQUAT_PLAN_TEXT || "";
    }
    if (!AppState.workoutPlan.weeklyScheduleText) {
        AppState.workoutPlan.weeklyScheduleText = window.DEFAULT_WEEKLY_WORKOUT_TEXT || "";
    }
    return AppState.workoutPlan;
}

function getSquatTargetForWeek(weekNum, isDeload = false) {
    const w = Math.max(1, Math.round(Number(weekNum) || 1));
    let sets = 3;
    let reps = 10;
    let depth = "полглубины";
    if (w === 2) { sets = 4; reps = 10; depth = "полглубины"; }
    else if (w === 3) { sets = 4; reps = 10; depth = "до уровня колен"; }
    else if (w === 4) { sets = 5; reps = 10; depth = "до уровня колен"; }
    else if (w >= 5) { sets = 5; reps = 12; depth = "до колен / полная прогрессия"; }
    if (isDeload) {
        sets = Math.max(2, Math.ceil(sets / 2));
        depth += " · DELOAD";
    }
    return { week: w, sets, reps, depth };
}

window.renderWorkoutPlanUI = () => {
    const wp = ensureWorkoutPlanState();
    const weekEl = document.getElementById("squatWeekLabel");
    if (weekEl) weekEl.innerText = `Неделя ${wp.currentWeek}`;
    const sqEl = document.getElementById("squatPlanTextarea");
    if (sqEl) sqEl.value = wp.squatPlanText || "";
    const wkEl = document.getElementById("weeklyWorkoutTextarea");
    if (wkEl) wkEl.value = wp.weeklyScheduleText || "";
    const targetEl = document.getElementById("squatPacerTargetText");
    const isDeload = (AppState.bodyBattery ?? 85) <= 20;
    const t = getSquatTargetForWeek(wp.currentWeek, isDeload);
    if (targetEl) {
        targetEl.innerText = `Цель: ${t.sets} × ${t.reps} (${t.depth}) · Темп: вниз 3с · вверх 1с, без отскоков`;
    }

    const squatMediaBox = document.getElementById("squatMediaPreviewBox");
    if (squatMediaBox) {
        const candidates = ["squat_neumyvakin", "kav_old_squat_3313"];
        let customUrl = "";
        let ownerId = "squat_neumyvakin";
        try {
            if (window.AndroidBridge && window.AndroidBridge.hasExerciseMedia) {
                for (const cid of candidates) {
                    if (window.AndroidBridge.hasExerciseMedia(cid)) {
                        const u = window.AndroidBridge.getExerciseMediaUrl(cid) || "";
                        if (u) {
                            customUrl = u;
                            ownerId = cid;
                            break;
                        }
                    }
                }
            }
        } catch (_) {}
        const isVideo = customUrl && /\.(mp4|webm|mov|m4v)(\?|$)/i.test(customUrl);
        const mediaInner = customUrl
            ? (isVideo
                ? `<video src="${escapeHtml(customUrl)}" autoplay loop muted playsinline controls class="sab-media-img"></video>`
                : `<img src="${escapeHtml(customUrl)}" alt="Приседания Неумывакина" class="sab-media-img">`)
            : `<img src="ex/squat_bw_0.webp" alt="Приседания Неумывакина" class="sab-media-img">`;
        const badgeLabel = customUrl
            ? (isVideo ? "Своё видео (в .tankmon)" : "Своя гифка/файл (в .tankmon)")
            : "Демо (можно свою гифку/видео)";
        squatMediaBox.innerHTML = `
            <div class="sab-media-box">
                <div class="sab-media-stage" style="min-height:108px; max-height:190px;">${mediaInner}</div>
                <div class="sab-media-foot">
                    <span class="text-xs text-muted">${badgeLabel}</span>
                    <div class="flex gap-1">
                        <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabPickCustomMedia('${escapeHtml(ownerId)}')">🎬 Своя гифка</button>
                        ${customUrl ? `<button type="button" class="btn btn-danger btn-xs sab-touch-btn" onclick="sabClearCustomMedia('${escapeHtml(ownerId)}')" aria-label="Сбросить свой файл">✕</button>` : ""}
                    </div>
                </div>
            </div>
        `;
    }

    const hintBox = document.getElementById("workoutOverloadHintBox");
    if (hintBox) {
        const woDays = new Set(Array.isArray(AppState.workoutDays) ? AppState.workoutDays : []);
        const nowDt = new Date();
        let last7 = 0, prev7 = 0;
        for (let i = 0; i < 14; i++) {
            const d = new Date(nowDt.getFullYear(), nowDt.getMonth(), nowDt.getDate() - i, 12, 0, 0, 0);
            const k = window.dayKeyFromDate ? window.dayKeyFromDate(d) : "";
            if (k && woDays.has(k)) {
                if (i < 7) last7++; else prev7++;
            }
        }
        const overloadMsg = isDeload
            ? `⚠️ ЦНС ${AppState.bodyBattery}/100 ≤ 20 — сегодня строгий DELOAD (режь подходы вдвое, без рекордов!).`
            : (last7 >= 3
                ? `🔥 7д: ${last7} трен. (пред. 7д: ${prev7}) · Темп идёт ровно — добавь +1 повтор или +2.5–5 кг на чистой технике.`
                : `📈 7д: ${last7} трен. (пред. 7д: ${prev7}) · Цель приседа: ${t.sets}×${t.reps} (нед. ${t.week}). Сначала закрой объём, потом вес.`);
        hintBox.style.display = "block";
        hintBox.innerHTML = `<div><b>📊 Прогрессия:</b> ${escapeHtml(overloadMsg)}</div><div class="text-muted mt-1">🦾 <b>Плечи / жим / отжимания:</b> держи локти под <b>~45°</b> к корпусу (не разводи в стороны под 90°).</div>`;
    }
};

window.addSabPresetExercisesUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const presets = Array.isArray(window.SAB_PRESET_EXERCISES) ? window.SAB_PRESET_EXERCISES : [];
    if (!Array.isArray(AppState.customExercises)) AppState.customExercises = [];
    const existingIds = new Set(AppState.customExercises.map(x => String(x?.id || "")));
    let added = 0;
    presets.forEach(p => {
        if (!p || p.hidden || existingIds.has(p.id)) return;
        AppState.customExercises.push({
            id: p.id,
            name: p.name,
            sets: p.sets,
            reps: p.reps,
            note: p.note
        });
        existingIds.add(p.id);
        added++;
    });
    if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(added > 0 ? `🏗️ Добавлено ${added} упражнений SAB 5-в-1 (старые не тронуты)!` : "✅ Все упражнения SAB 5-в-1 уже в списке");
};

window.toggleSabShoulderAlertUI = () => {
    const box = document.getElementById("sabShoulderAlertBox");
    if (!box) return;
    const showing = box.style.display !== "none" && box.innerHTML.trim().length > 0;
    if (showing) {
        box.style.display = "none";
        box.innerHTML = "";
        return;
    }
    box.style.display = "block";
    box.innerHTML = `
        <div class="font-bold">🩹 Щадящий режим при боли в плече (&gt; 2 из 10):</div>
        <div>• <b>Брусья:</b> убери отжимания на брусьях! Оставь только упор (просто замри и держи, 2–3×15–20с, плечи вниз) или жим на полу (локти ~45°).</div>
        <div>• <b>Подтягивания:</b> медленно опускайся вниз со стула без прыжка (4–5с, можно помогать носочком), тяни гантели или палку к животу в наклоне (2×12–15) или делай мягкий вис на прямых руках (плечи вниз от ушей).</div>
        <div>• <b>Широкий хват 92 см:</b> закрыт до 0 боли!</div>
        <div>• <b>Что НЕ делать никогда:</b> обратные отжимания от дивана или стула, тяга к подбородку, жим из-за головы, разводка с выворотом как из чайника льёшь, кубинский жим.</div>
        <div class="mt-1"><b>⚠️ Крюк SAB:</b> НЕ вешать тяжёлый боксёрский мешок! (Длинной петли у тебя нет — только короткие мини-резинки на колени или пальцы.)</div>
    `;
};

window.renderSabCardUI = () => {
    const box = document.getElementById("sabMaxRecordsList");
    if (!box) return;
    const list = Array.isArray(AppState.sabMaxRecords) ? AppState.sabMaxRecords : [];
    if (list.length === 0) {
        box.innerHTML = `<div class="text-xs text-muted">Пока нет замеров. Проверяй максимумы раз в 4 недели!</div>`;
        return;
    }
    box.innerHTML = list.slice(-6).reverse().map(r => {
        const parts = [];
        if (r.pullupsPar !== null && r.pullupsPar !== undefined && r.pullupsPar !== "") parts.push(`Паралл.: <b>${escapeHtml(r.pullupsPar)}</b> раз`);
        if (r.hangSec !== null && r.hangSec !== undefined && r.hangSec !== "") parts.push(`Вис: <b>${escapeHtml(r.hangSec)}</b> с`);
        if (r.dipHoldSec !== null && r.dipHoldSec !== undefined && r.dipHoldSec !== "") parts.push(`Упор: <b>${escapeHtml(r.dipHoldSec)}</b> с`);
        if (r.dips90 !== null && r.dips90 !== undefined && r.dips90 !== "") parts.push(`Брусья≤90°: <b>${escapeHtml(r.dips90)}</b> раз`);
        if (r.kneeRaises !== null && r.kneeRaises !== undefined && r.kneeRaises !== "") parts.push(`Колени: <b>${escapeHtml(r.kneeRaises)}</b> раз`);
        return `<div class="card bg-dark" style="padding:6px 8px;"><b>${escapeHtml(r.date || "")}</b> · ${parts.join(" · ") || "—"}</div>`;
    }).join("");
};

window.saveSabMaxRecordUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const getNum = (id) => {
        const raw = (document.getElementById(id)?.value || "").trim();
        if (raw === "") return "";
        const n = Math.max(0, Math.min(600, Math.round(Number(raw) || 0)));
        return n;
    };
    const rec = {
        id: "sabmax_" + Date.now().toString(36),
        date: window.todayKey(),
        pullupsPar: getNum("sabMaxPullupsPar"),
        hangSec: getNum("sabMaxHangSec"),
        dipHoldSec: getNum("sabMaxDipHoldSec"),
        dips90: getNum("sabMaxDips90"),
        kneeRaises: getNum("sabMaxKneeRaises")
    };
    if (rec.pullupsPar === "" && rec.hangSec === "" && rec.dipHoldSec === "" && rec.dips90 === "" && rec.kneeRaises === "") {
        return showToast("Введи хотя бы один результат!");
    }
    if (!Array.isArray(AppState.sabMaxRecords)) AppState.sabMaxRecords = [];
    AppState.sabMaxRecords.push(rec);
    if (AppState.sabMaxRecords.length > 60) AppState.sabMaxRecords = AppState.sabMaxRecords.slice(-60);
    ["sabMaxPullupsPar", "sabMaxHangSec", "sabMaxDipHoldSec", "sabMaxDips90", "sabMaxKneeRaises"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.value = "";
    });
    window.logEvent("sab_max_record", rec);
    window.renderSabCardUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast("📈 Максимумы SAB 5-в-1 записаны!");
};

window.adjustSquatWeek = (delta) => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(25);
    const wp = ensureWorkoutPlanState();
    wp.currentWeek = Math.max(1, Math.min(52, (Number(wp.currentWeek) || 1) + Number(delta || 0)));
    window.renderWorkoutPlanUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(`🦵 Неделя приседаний: ${wp.currentWeek}`);
};

window.saveWorkoutPlan = () => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(30);
    const wp = ensureWorkoutPlanState();
    const sqEl = document.getElementById("squatPlanTextarea");
    const wkEl = document.getElementById("weeklyWorkoutTextarea");
    if (sqEl) wp.squatPlanText = sqEl.value.trim() || window.DEFAULT_SQUAT_PLAN_TEXT || "";
    if (wkEl) wp.weeklyScheduleText = wkEl.value.trim() || window.DEFAULT_WEEKLY_WORKOUT_TEXT || "";
    if (window.flushVaultNow) window.flushVaultNow(); else saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast("✅ План приседаний и недели сохранён!");
};

window.resetWorkoutPlan = () => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(30);
    AppState.workoutPlan = {
        currentWeek: 1,
        squatPlanText: window.DEFAULT_SQUAT_PLAN_TEXT || "",
        weeklyScheduleText: window.DEFAULT_WEEKLY_WORKOUT_TEXT || ""
    };
    window.renderWorkoutPlanUI();
    saveUIState();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast("↩️ Восстановлен базовый план Неумывакин-гибрид");
};

window.logSquatWorkout = () => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    window.haptic(50);
    const wp = ensureWorkoutPlanState();
    const wk = wp.currentWeek || 1;
    const meta = window.getWorkoutLogWhenAndDuration({ clearAfter: true });
    const targetDay = meta.when.day;
    markWorkoutDayAndDuration(targetDay, meta.durationSec, { partial: false, addExCount: 1 });
    const durNote = meta.durationMin > 0 ? ` · ${meta.durationMin} мин` : "";
    const note = `Приседания (вниз 3с · вверх 1с · Неделя ${wk})${durNote}`;
    window.logEvent("workout", {
        date: targetDay,
        time: meta.when.time,
        durationSec: meta.durationSec,
        kind: "squats_neumyvakin",
        week: wk,
        note
    }, meta.when);
    if (window.recordExerciseIntoActiveWorkout) {
        const sqT = getSquatTargetForWeek(wk, (AppState.bodyBattery ?? 85) <= 20);
        window.recordExerciseIntoActiveWorkout("kav_old_squat_3313", "Приседания (ежедневно)", "done", `${sqT.sets}×${sqT.reps}`, "Вниз 3 с · вверх 1 с");
    }
    window.calculateRecoveryScore();
    window.renderHeatmap();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderSabProgramUI) window.renderSabProgramUI();
    if (window.markVaultDirty) window.markVaultDirty("workout");
    if (window.flushVaultNow) window.flushVaultNow(true);
    else saveUIState("workout");
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    const whenTag = meta.label ? ` [${meta.label}]` : "";
    showToast(`🦵 Засчитано: ${note}${whenTag}`);
};

// --- Interactive Squat Tempo Pacer (3s slow down -> 1s fast up + 2m rest) ---
const SQUAT_TEMPO_STEPS = [
    { key: "down", label: "⬇️ ВНИЗ (медленно)", durationMs: 3000, freq: 340 },
    { key: "up", label: "⬆️ ВВЕРХ (быстро)", durationMs: 1000, freq: 620 }
];
const SQUAT_REST_DURATION_MS = 120000;

let squatPacerInterval = null;
let squatPacerState = null;

function updateSquatPacerUI() {
    const dispEl = document.getElementById("squatPacerDisplay");
    const btnToggle = document.getElementById("btnToggleSquatPacer");
    const btnSkip = document.getElementById("btnSkipSquatRest");
    if (!squatPacerState) {
        if (dispEl) dispEl.innerText = "ГОТОВ · 3с↓ / 1с↑";
        if (btnToggle) {
            btnToggle.innerText = "▶ Старт присед 3с↓ / 1с↑";
            btnToggle.className = "btn btn-primary btn-sm";
        }
        if (btnSkip) btnSkip.style.display = "none";
        return;
    }

    const s = squatPacerState;
    const remMs = Math.max(0, s.phaseEndsAt - Date.now());
    if (btnToggle) {
        btnToggle.innerText = "⏹ Стоп";
        btnToggle.className = "btn btn-danger btn-sm";
    }
    if (s.mode === "rest") {
        const remSec = Math.ceil(remMs / 1000);
        const m = Math.floor(remSec / 60);
        const sec = remSec % 60;
        if (dispEl) {
            dispEl.innerText = `☕ ОТДЫХ ${m}:${String(sec).padStart(2, "0")} · след. подход ${s.set + 1}/${s.target.sets}`;
        }
        if (btnSkip) btnSkip.style.display = "block";
    } else {
        const step = SQUAT_TEMPO_STEPS[s.stepIndex];
        const remSec = (remMs / 1000).toFixed(1);
        if (dispEl) {
            dispEl.innerText = `Подход ${s.set}/${s.target.sets} · Повт. ${s.rep}/${s.target.reps} · ${step.label} ${remSec}с`;
        }
        if (btnSkip) btnSkip.style.display = "none";
    }
}

function advanceSquatPacerPhase() {
    if (!squatPacerState) return;
    const s = squatPacerState;
    const now = Date.now();

    if (s.mode === "rest") {
        s.set += 1;
        s.rep = 1;
        s.mode = "rep";
        s.stepIndex = 0;
        s.phaseEndsAt = now + SQUAT_TEMPO_STEPS[0].durationMs;
        window.haptic([50, 40, 50]);
        playSquatCueTone(SQUAT_TEMPO_STEPS[0].freq, 0.14);
        return;
    }

    if (s.stepIndex + 1 < SQUAT_TEMPO_STEPS.length) {
        s.stepIndex += 1;
        const nextStep = SQUAT_TEMPO_STEPS[s.stepIndex];
        s.phaseEndsAt = now + nextStep.durationMs;
        window.haptic(nextStep.key === "up" ? 40 : 20);
        playSquatCueTone(nextStep.freq, 0.09);
        return;
    }

    if (s.rep < s.target.reps) {
        s.rep += 1;
        s.stepIndex = 0;
        const firstStep = SQUAT_TEMPO_STEPS[0];
        s.phaseEndsAt = now + firstStep.durationMs;
        window.haptic(25);
        playSquatCueTone(firstStep.freq, 0.1);
        return;
    }

    if (s.set < s.target.sets) {
        s.mode = "rest";
        s.phaseEndsAt = now + SQUAT_REST_DURATION_MS;
        window.haptic([60, 50, 60]);
        playSquatCueTone(720, 0.18, 0.18);
        showToast(`✅ Подход ${s.set}/${s.target.sets} выполнен! Отдых 2 минуты.`);
        return;
    }

    // All sets finished!
    clearInterval(squatPacerInterval);
    squatPacerInterval = null;
    squatPacerState = null;
    setNativeKeepScreenOn(false);
    window.haptic([100, 70, 120]);
    playGentleChime432();
    updateSquatPacerUI();
    if (VaultSession.unlocked && window.logSquatWorkout) {
        window.logSquatWorkout();
    }
}

window.stopSquatPacer = (silent = false) => {
    clearInterval(squatPacerInterval);
    squatPacerInterval = null;
    const wasRunning = Boolean(squatPacerState);
    squatPacerState = null;
    setNativeKeepScreenOn(false);
    updateSquatPacerUI();
    if (wasRunning && !silent) {
        window.haptic(25);
        showToast("⏹ Темп-таймер приседаний остановлен");
    }
};

window.skipSquatRest = () => {
    if (!squatPacerState || squatPacerState.mode !== "rest") return;
    window.haptic(25);
    unlockAudioCtx();
    squatPacerState.phaseEndsAt = Date.now();
    advanceSquatPacerPhase();
    updateSquatPacerUI();
};

window.toggleSquatPacer = () => {
    if (!window.assertVaultUnlocked()) return;
    if (squatPacerState) {
        window.stopSquatPacer(false);
        return;
    }
    window.haptic(35);
    unlockAudioCtx();
    setNativeKeepScreenOn(true);
    const wp = ensureWorkoutPlanState();
    const isDeload = (AppState.bodyBattery ?? 85) <= 20;
    const target = getSquatTargetForWeek(wp.currentWeek, isDeload);
    const firstStep = SQUAT_TEMPO_STEPS[0];
    squatPacerState = {
        target,
        set: 1,
        rep: 1,
        mode: "rep",
        stepIndex: 0,
        phaseEndsAt: Date.now() + firstStep.durationMs
    };
    playSquatCueTone(firstStep.freq, 0.14);
    updateSquatPacerUI();
    clearInterval(squatPacerInterval);
    squatPacerInterval = setInterval(() => {
        if (!squatPacerState) {
            clearInterval(squatPacerInterval);
            squatPacerInterval = null;
            return;
        }
        if (Date.now() >= squatPacerState.phaseEndsAt) {
            advanceSquatPacerPhase();
        }
        updateSquatPacerUI();
    }, 100);
};

// --- PVT Reaction Test (rAF Single-Frame Stimulus Sync + Coalesced Timestamps + Display Calibration) ---
let pvtState = "idle"; // idle | waiting | arming | ready
let pvtTimeout = null;
let pvtStartPerf = 0;
let pvtTrials = [];
let pvtFalseStarts = 0;
let pvtFrameBudgetMs = 16.7;
let pvtLastRawTs = 0;

let lastPvtPointerTs = 0;

function calibratePvtDisplayFrame(onDone) {
    if (typeof requestAnimationFrame !== "function") {
        pvtFrameBudgetMs = 16.7;
        if (onDone) onDone();
        return;
    }
    const samples = [];
    let prev = 0;
    const step = (ts) => {
        if (prev > 0 && ts > prev) {
            const dt = ts - prev;
            if (dt >= 3.5 && dt <= 40) samples.push(dt);
        }
        prev = ts;
        if (samples.length < 3 && (prev === ts)) {
            requestAnimationFrame(step);
        } else {
            if (samples.length > 0) {
                const avg = samples.reduce((a, b) => a + b, 0) / samples.length;
                pvtFrameBudgetMs = Math.max(4.0, Math.min(35.0, Math.round(avg * 10) / 10));
            }
            if (onDone) onDone();
        }
    };
    requestAnimationFrame(step);
}

function extractPrecisePointerTimestamp(event) {
    const nowPerf = (typeof performance !== "undefined" && performance.now) ? performance.now() : Date.now();
    if (!event) return nowPerf;
    let rawTs = 0;
    try {
        if (typeof event.getCoalescedEvents === "function") {
            const coalesced = event.getCoalescedEvents();
            if (coalesced && coalesced.length > 0 && typeof coalesced[0].timeStamp === "number") {
                rawTs = coalesced[0].timeStamp;
            }
        }
    } catch (_) {}
    if (!(rawTs > 0) && typeof event.timeStamp === "number") {
        rawTs = event.timeStamp;
    }
    if (rawTs > 0 && Math.abs(nowPerf - rawTs) < 500 && rawTs >= (pvtStartPerf - 5)) {
        return rawTs;
    }
    return nowPerf;
}

function computePvtSeriesStats(trials, falseStartsCount) {
    const clean = (Array.isArray(trials) ? trials : []).map(x => Math.max(1, Math.round(Number(x) || 0)));
    const sorted = [...clean].sort((a, b) => a - b);
    const n = sorted.length;
    const medianMs = Math.round(CNSAnalytics.median(clean));
    const madMs = Math.round(CNSAnalytics.mad(clean));
    const meanMs = n ? Math.round(clean.reduce((s, v) => s + v, 0) / n) : 0;
    const fastest10Ms = n ? sorted[0] : 0;
    const slowest10Ms = n ? sorted[n - 1] : 0;
    const jitterMs = n ? Math.max(0, slowest10Ms - fastest10Ms) : 0;
    const lapses = clean.filter(x => x > 500).length;
    const hzEstimate = pvtFrameBudgetMs > 0 ? Math.round(1000 / pvtFrameBudgetMs) : 60;
    return {
        medianMs,
        madMs,
        meanMs,
        fastest10Ms,
        slowest10Ms,
        jitterMs,
        lapses,
        falseStarts: Math.max(0, Math.round(Number(falseStartsCount) || 0)),
        frameBudgetMs: pvtFrameBudgetMs,
        hzEstimate
    };
}

function bindPvtButton() {
    const btn = document.getElementById("pvtButton");
    if (!btn || btn.dataset.bound) return;
    btn.dataset.bound = "1";
    const dispatchOnce = (e, fromPointer) => {
        const now = (typeof performance !== "undefined" && performance.now) ? performance.now() : Date.now();
        if (fromPointer) {
            lastPvtPointerTs = now;
        } else if (now - lastPvtPointerTs < 350) {
            return;
        }
        window.handlePvtPress(e);
    };
    btn.addEventListener("pointerdown", (e) => {
        dispatchOnce(e, true);
    }, { passive: true });
    btn.addEventListener("touchstart", (e) => {
        dispatchOnce(e, true);
    }, { passive: true });
    btn.addEventListener("click", (e) => {
        dispatchOnce(e, false);
    });
}
window.bindPvtButton = bindPvtButton;

function recordCompletedPvtSeries(trialsArr, stats, source = "web_raf") {
    const cleanTrials = (Array.isArray(trialsArr) ? trialsArr : []).map(x => Math.max(1, Math.round(Number(x) || 0)));
    if (cleanTrials.length === 0 || !stats) return;
    const isNativeVsync = source === "native_vsync";
    AppState.pvtHistory.push({
        date: window.todayKey(),
        ts: Date.now(),
        source: isNativeVsync ? "native_vsync" : "web_raf",
        medianMs: stats.medianMs,
        madMs: stats.madMs,
        meanMs: stats.meanMs,
        fastest10Ms: stats.fastest10Ms,
        slowest10Ms: stats.slowest10Ms,
        jitterMs: stats.jitterMs,
        lapses: stats.lapses,
        falseStarts: stats.falseStarts,
        frameBudgetMs: stats.frameBudgetMs,
        trials: cleanTrials
    });
    window.logEvent("pvt_series", {
        source: isNativeVsync ? "native_vsync" : "web_raf",
        medianMs: stats.medianMs,
        madMs: stats.madMs,
        meanMs: stats.meanMs,
        fastest10Ms: stats.fastest10Ms,
        slowest10Ms: stats.slowest10Ms,
        jitterMs: stats.jitterMs,
        lapses: stats.lapses,
        falseStarts: stats.falseStarts,
        frameBudgetMs: stats.frameBudgetMs,
        trials: cleanTrials
    });
    window.calculateRecoveryScore();
    window.updatePvtBaselineUI();
    saveUIState();

    const btn = document.getElementById("pvtButton");
    const prog = document.getElementById("pvtProgress");
    const resEl = document.getElementById("hrvResult");
    if (btn) {
        btn.innerText = "⚡ Повторить серию (5 замеров)";
        btn.className = "btn btn-primary";
    }
    const totalSeriesNow = (AppState.pvtHistory || []).length;
    const modeTag = isNativeVsync ? "Нативный VSYNC" : "WebView rAF";
    if (prog) {
        prog.innerText = `Серия ${cleanTrials.length} / 5 (${modeTag}) · ~${stats.hzEstimate} Гц (${stats.frameBudgetMs} мс/кадр) · Всего серий: ${totalSeriesNow < 3 ? `${totalSeriesNow}/3` : totalSeriesNow}`;
    }
    if (resEl) {
        resEl.style.display = "block";
        resEl.innerHTML = `
            <div class="font-bold text-primary">Медиана RT: ${stats.medianMs} мс · Среднее: ${stats.meanMs} мс (MAD: ${stats.madMs} мс) <span class="badge-pill">${modeTag}</span></div>
            <div class="text-xs text-muted mt-1">Лучший: ${stats.fastest10Ms} мс · Худший: ${stats.slowest10Ms} мс · Джиттер: ${stats.jitterMs} мс</div>
            <div class="text-xs text-muted mt-1">Замеры: ${cleanTrials.join(" / ")} мс</div>
            <div class="text-xs ${stats.lapses > 0 || stats.falseStarts > 0 ? "text-warning" : "text-success"} mt-1">
                ${stats.lapses > 0 ? `⚠️ Провалы (>500 мс): ${stats.lapses}` : "✅ Провалов нет"} · Фальстарты: ${stats.falseStarts} · Экран: ~${stats.hzEstimate} Гц
            </div>
        `;
    }
}

window.__vtOnNativePvtResult = (rawStr) => {
    const prog = document.getElementById("pvtProgress");
    let res = {};
    try {
        res = JSON.parse(rawStr || "{}");
    } catch (_) {}
    if (res.locked) {
        window.assertVaultUnlocked();
        return;
    }
    if (!res.ok) {
        if (res.cancelled) {
            if (prog) prog.innerText = "Нативный PVT отменён (серия не сохранена)";
        } else {
            if (prog) prog.innerText = "Ошибка нативного PVT";
            showToast("❌ " + (res.error || "Не удалось завершить нативный PVT"));
        }
        return;
    }
    const trials = Array.isArray(res.trials) ? res.trials.map(x => Math.max(1, Math.round(Number(x) || 0))) : [];
    if (trials.length === 0) {
        if (prog) prog.innerText = "Нет замеров от нативного PVT";
        return;
    }
    const stats = {
        medianMs: Math.round(Number(res.medianMs) || CNSAnalytics.median(trials)),
        madMs: Math.round(Number(res.madMs) || CNSAnalytics.mad(trials)),
        meanMs: Math.round(Number(res.meanMs) || (trials.reduce((a, b) => a + b, 0) / trials.length)),
        fastest10Ms: Math.round(Number(res.fastest10Ms) || Math.min(...trials)),
        slowest10Ms: Math.round(Number(res.slowest10Ms) || Math.max(...trials)),
        jitterMs: Math.max(0, Math.round(Number(res.jitterMs) || (Math.max(...trials) - Math.min(...trials)))),
        lapses: Math.max(0, Math.round(Number(res.lapses) || trials.filter(x => x > 500).length)),
        falseStarts: Math.max(0, Math.round(Number(res.falseStarts) || 0)),
        frameBudgetMs: Number(res.frameBudgetMs) || 16.7,
        hzEstimate: Math.round(Number(res.hzEstimate) || 60)
    };
    recordCompletedPvtSeries(trials, stats, res.source || "native_vsync");
    showToast(`⚡ Нативный VSYNC PVT: медиана ${stats.medianMs} мс (${stats.hzEstimate} Гц)`);
};

window.resetStalePvtUi = () => {
    const btn = document.getElementById("pvtButton");
    const prog = document.getElementById("pvtProgress");
    if (pvtState === "idle" && btn && /ФАЛЬСТАРТ/i.test(String(btn.innerText || ""))) {
        btn.innerText = "СТАРТ ТЕСТА (5 ЗАМЕРОВ)";
        btn.className = "btn btn-primary";
        if (prog && /Сброшено/i.test(String(prog.innerText || ""))) {
            prog.innerText = "Готов к замеру (0 / 5)";
        }
    }
};

let pvtWaitStartedPerf = 0;

window.launchNativePvtUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (pvtState !== "idle") {
        clearTimeout(pvtTimeout);
        pvtTimeout = null;
        pvtState = "idle";
        setNativeKeepScreenOn(false);
    }
    window.resetStalePvtUi();
    if (window.AndroidBridge && window.AndroidBridge.launchNativePvtAsync) {
        const prog = document.getElementById("pvtProgress");
        if (prog) prog.innerText = "⏳ Запуск нативного VSYNC Compose...";
        window.AndroidBridge.launchNativePvtAsync("__vtOnNativePvtResult");
    } else {
        showToast("⚡ Нативный VSYNC PVT доступен в Android APK — используй WebView-тест ниже");
    }
};

window.handlePvtPress = (event) => {
    if (!window.assertVaultUnlocked()) return;
    const btn = document.getElementById("pvtButton");
    const prog = document.getElementById("pvtProgress");
    const resEl = document.getElementById("hrvResult");

    if (pvtState === "idle") {
        pvtTrials = [];
        pvtFalseStarts = 0;
        resEl.style.display = "none";
        calibratePvtDisplayFrame();
        startNextPvtTrial(btn, prog);
        return;
    }

    if (pvtState === "arming") return;

    if (pvtState === "waiting") {
        // Ignore touch/pointer tail within 300ms after transitioning idle -> waiting
        const nowPerf = (typeof performance !== "undefined" && typeof performance.now === "function") ? performance.now() : Date.now();
        if (pvtWaitStartedPerf > 0 && (nowPerf - pvtWaitStartedPerf) < 300) {
            return;
        }
        clearTimeout(pvtTimeout);
        pvtTimeout = null;
        pvtState = "idle";
        pvtFalseStarts += 1;
        setNativeKeepScreenOn(false);
        window.haptic([60, 60]);
        btn.innerText = "ФАЛЬСТАРТ! Жми для повтора";
        btn.className = "btn btn-danger";
        prog.innerText = `Сброшено (фальстарт · попыток: ${pvtFalseStarts})`;
        return;
    }

    if (pvtState === "ready") {
        const pressPerf = extractPrecisePointerTimestamp(event);
        pvtLastRawTs = pressPerf;
        const rt = Math.max(1, Math.round(pressPerf - pvtStartPerf));
        if (rt < 100) {
            pvtState = "idle";
            pvtFalseStarts += 1;
            setNativeKeepScreenOn(false);
            window.haptic([60, 60]);
            btn.innerText = "ФАЛЬСТАРТ (<100 мс)! Жми для повтора";
            btn.className = "btn btn-danger";
            prog.innerText = `Сброшено (упреждение < 100 мс · фальстартов: ${pvtFalseStarts})`;
            return;
        }
        pvtTrials.push(rt);
        window.haptic(25);

        if (pvtTrials.length < 5) {
            startNextPvtTrial(btn, prog);
        } else {
            pvtState = "idle";
            setNativeKeepScreenOn(false);
            const stats = computePvtSeriesStats(pvtTrials, pvtFalseStarts);
            recordCompletedPvtSeries(pvtTrials, stats, "web_raf");
        }
    }
};

function startNextPvtTrial(btn, prog) {
    pvtState = "waiting";
    pvtWaitStartedPerf = (typeof performance !== "undefined" && typeof performance.now === "function") ? performance.now() : Date.now();
    setNativeKeepScreenOn(true);
    prog.innerText = `Замер ${pvtTrials.length + 1} / 5`;
    btn.innerText = "ЖДИ КРАСНОГО...";
    btn.className = "btn btn-outline";

    const delay = Math.floor(Math.random() * 3500) + 1500;
    pvtTimeout = setTimeout(() => {
        if (document.hidden || pvtState !== "waiting") return;
        pvtState = "arming";
        const armNow = (frameTimestamp) => {
            if (pvtState !== "arming") return;
            // Paint red stimulus and latch pvtStartPerf inside the exact same rAF frame
            btn.innerText = "ЖМИ!!!";
            btn.className = "btn btn-danger";
            pvtStartPerf = (typeof frameTimestamp === "number" && frameTimestamp > 0)
                ? frameTimestamp
                : ((typeof performance !== "undefined" && performance.now) ? performance.now() : Date.now());
            pvtState = "ready";
        };
        if (typeof requestAnimationFrame === "function") {
            requestAnimationFrame(armNow);
            setTimeout(() => {
                if (pvtState === "arming") {
                    const fallbackNow = (typeof performance !== "undefined" && performance.now) ? performance.now() : Date.now();
                    armNow(fallbackNow);
                }
            }, 45);
        } else {
            const nowTs = (typeof performance !== "undefined" && performance.now) ? performance.now() : Date.now();
            armNow(nowTs);
        }
    }, delay);
}

window.updatePvtBaselineUI = () => {
    const el = document.getElementById("pvtBaselineInfo");
    const hdrBadge = document.getElementById("pvtSeriesBadge");
    const hist = AppState.pvtHistory || [];
    const today = window.todayKey();
    const hasTodayPvt = hist.some(h => h.date === today);

    if (hist.length < 3) {
        const msg = `Серий: ${hist.length}/3 — нужно 3 для расчёта личного baseline.`;
        if (el) el.innerText = msg;
        if (hdrBadge) hdrBadge.innerText = `Серий: ${hist.length}/3`;
    } else {
        const med = Math.round(CNSAnalytics.median(hist.map(h => h.medianMs)));
        if (hdrBadge) hdrBadge.innerText = `Baseline: ${med} мс (${hist.length})`;
        if (el) {
            el.innerText = hasTodayPvt
                ? `Личная норма (по ${hist.length} сериям): ${med} мс`
                : `Норма: ${med} мс (${hist.length} сер.) · Сегодня тест не пройден`;
        }
    }
};

// --- Caffeine & Supplements (suppMeta + Archive + Event Delegation) ---
window.addCaffeine = (mg, sourceNote = "") => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    const amount = Math.round(Number(mg) || 0);
    if (amount <= 0) return showToast("Укажи количество кофеина в мг");
    window.haptic(30);
    AppState.caffeineDoses.push({ amount, time: Date.now(), note: String(sourceNote || "").trim() });
    const cutoff = Date.now() - 48 * 60 * 60 * 1000;
    AppState.caffeineDoses = AppState.caffeineDoses.filter(d => d.time >= cutoff);
    window.logEvent("caffeine", sourceNote ? { mg: amount, note: String(sourceNote).trim() } : { mg: amount });
    window.updateCaffeineUI();
    window.calculateRecoveryScore();
    saveUIState();
    showToast(sourceNote ? `☕ +${amount} мг (${sourceNote})` : `☕ +${amount} мг кофеина`);
};

window.addCustomCaffeine = () => {
    if (!window.assertVaultUnlocked()) return;
    const inp = document.getElementById("customCaffeineInput");
    const mg = Math.round(Number(inp?.value) || 0);
    if (mg < 1 || mg > 1500) {
        return showToast("Введи дозу от 1 до 1500 мг");
    }
    window.addCaffeine(mg, "ручной ввод");
    if (inp) inp.value = "";
};

window.updateCaffeineUI = () => {
    const total = window.getActiveCaffeineMg();
    const lvl = document.getElementById("caffeineLevel");
    const bar = document.getElementById("caffeineBar");
    const warn = document.getElementById("caffeineWarning");
    if (lvl) lvl.innerText = total;
    if (bar) bar.style.width = `${Math.min(100, (total / 400) * 100)}%`;
    if (warn) warn.style.display = total > 200 ? "block" : "none";
};

const BEVERAGE_CAFFEINE_PRESETS = {
    instant_coffee: { mg: 60, label: "Растворимый кофе (1 ч.л.)" },
    ground_coffee: { mg: 95, label: "Молотый кофе / заварной" },
    black_tea: { mg: 45, label: "Чёрный чай (пакет/кружка)" },
    green_tea: { mg: 30, label: "Зелёный чай (пакет/кружка)" },
    cocoa: { mg: 12, label: "Какао (теобромин + 12 мг кофеина)" },
    custom: { mg: 80, label: "Напиток (база 80 мг)" }
};

function computeBeverageCaffeineSelection() {
    const typeKey = document.getElementById("cafDrinkType")?.value || "instant_coffee";
    const meta = BEVERAGE_CAFFEINE_PRESETS[typeKey] || BEVERAGE_CAFFEINE_PRESETS.instant_coffee;
    const servings = Math.max(0.5, Math.min(10, parseFloat(document.getElementById("cafDrinkServings")?.value || "1") || 1));
    const sugarTsp = Math.max(0, Math.min(10, parseFloat(document.getElementById("cafSugarTsp")?.value || "0") || 0));
    const addSugarToBju = Boolean(document.getElementById("cafSugarToBjuCheck")?.checked);
    const totalCafMg = Math.max(1, Math.round(meta.mg * servings));
    const sugarCarbs = Math.round(sugarTsp * 5);
    const sugarKcal = Math.round(sugarTsp * 20);
    return { typeKey, meta, servings, sugarTsp, addSugarToBju, totalCafMg, sugarCarbs, sugarKcal };
}

window.updateCaffeineDrinkPreview = () => {
    const prevEl = document.getElementById("cafDrinkCalcPreview");
    if (!prevEl) return;
    const c = computeBeverageCaffeineSelection();
    const sugarPart = c.sugarTsp > 0
        ? ` · сахар: +${c.sugarKcal} ккал (+${c.sugarCarbs}г У${c.addSugarToBju ? " → в КБЖУ" : ""})`
        : "";
    const cocoaHint = c.typeKey === "cocoa" ? " (мягкий тонус за счёт теобромина)" : "";
    prevEl.innerText = `Итого: ~${c.totalCafMg} мг кофеина (${c.servings}×)${sugarPart}${cocoaHint}`;
};

window.addBeverageCaffeineUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const c = computeBeverageCaffeineSelection();
    const desc = `${c.meta.label} ×${c.servings}`;
    window.addCaffeine(c.totalCafMg, desc);
    if (c.sugarTsp > 0 && c.addSugarToBju && window.commitFoodEntry) {
        window.commitFoodEntry({
            name: `Сахар в напиток (${c.sugarTsp} ч.л.)`,
            b: 0,
            f: 0,
            u: c.sugarCarbs,
            kcal: c.sugarKcal,
            note: desc
        });
    }
    window.updateCaffeineDrinkPreview();
};

function parseSuppExpiryDaysLeft(expiresAt) {
    const raw = String(expiresAt || "").trim();
    if (!raw) return null;
    let ms = NaN;
    if (/^\d{4}-\d{2}-\d{2}$/.test(raw)) {
        const [y, m, d] = raw.split("-").map(Number);
        ms = new Date(y, m - 1, d, 23, 59, 59).getTime();
    } else if (/^\d{2}\.\d{4}$/.test(raw)) {
        const [m, y] = raw.split(".").map(Number);
        ms = new Date(y, m, 0, 23, 59, 59).getTime();
    } else if (/^\d{2}\.\d{2}\.\d{4}$/.test(raw)) {
        const [d, m, y] = raw.split(".").map(Number);
        ms = new Date(y, m - 1, d, 23, 59, 59).getTime();
    }
    if (!Number.isFinite(ms)) return null;
    return Math.ceil((ms - Date.now()) / 86400000);
}

function suppContainerWords(unit) {
    const u = String(unit || "").toLowerCase().trim();
    if (u === "доз" || u === "мл") {
        return { nom: "Флакон", loc: "во флаконе", empty: "флакон пуст", into: "во флакон" };
    }
    if (u === "порц") {
        return { nom: "Упаковка", loc: "в упаковке", empty: "упаковка пуста", into: "в упаковку" };
    }
    return { nom: "Банка", loc: "в банке", empty: "банка пуста", into: "в банку" };
}

function formatDosePerUnit(item) {
    const val = Number(item?.doseMg) || 0;
    const u = String(item?.doseUnit || "мг").trim();
    if (val <= 0) return "";
    return `${val} ${u}`;
}

function ensureSuppJarEntry(key) {
    if (!AppState.suppJars || typeof AppState.suppJars !== "object") AppState.suppJars = {};
    if (!AppState.suppsInventory || typeof AppState.suppsInventory !== "object") AppState.suppsInventory = {};
    const cur = AppState.suppJars[key];
    if (!cur || typeof cur !== "object" || !Array.isArray(cur.jars) || cur.jars.length === 0) {
        const seedQty = Math.max(0, Math.round(Number(AppState.suppsInventory[key]) || 0));
        AppState.suppJars[key] = { activeJarIndex: 0, jars: [seedQty] };
    } else {
        cur.jars = cur.jars.slice(0, 20).map(v => Math.max(0, Math.round(Number(v) || 0)));
        if (cur.jars.length === 0) cur.jars = [0];
        cur.activeJarIndex = Math.max(0, Math.min(cur.jars.length - 1, Math.round(Number(cur.activeJarIndex) || 0)));
    }
    const entry = AppState.suppJars[key];
    AppState.suppsInventory[key] = entry.jars.reduce((s, v) => s + v, 0);
    return entry;
}

window.getSuppTotalStock = (key) => {
    const entry = ensureSuppJarEntry(key);
    return entry.jars.reduce((s, v) => s + Math.max(0, Math.round(Number(v) || 0)), 0);
};

window.adjustSuppJarStock = (key, delta) => {
    const entry = ensureSuppJarEntry(key);
    const step = Math.round(Number(delta) || 0);
    if (step > 0) {
        const idx = Math.max(0, Math.min(entry.jars.length - 1, entry.activeJarIndex));
        entry.jars[idx] = Math.max(0, (Number(entry.jars[idx]) || 0) + step);
    } else if (step < 0) {
        let need = -step;
        let idx = Math.max(0, Math.min(entry.jars.length - 1, entry.activeJarIndex));
        const order = [idx];
        for (let i = 0; i < entry.jars.length; i++) {
            if (i !== idx) order.push(i);
        }
        order.forEach(jIdx => {
            if (need <= 0) return;
            const avail = Math.max(0, Math.round(Number(entry.jars[jIdx]) || 0));
            const take = Math.min(avail, need);
            entry.jars[jIdx] = avail - take;
            need -= take;
        });
        if (entry.jars[entry.activeJarIndex] <= 0) {
            const nextNonEmpty = entry.jars.findIndex(v => v > 0);
            if (nextNonEmpty >= 0) entry.activeJarIndex = nextNonEmpty;
        }
    }
    const total = entry.jars.reduce((s, v) => s + Math.max(0, Math.round(Number(v) || 0)), 0);
    AppState.suppsInventory[key] = total;
    return total;
};

function renderJarEditorMarkup(scopeAttr, jarState, unitLabel) {
    const jars = (jarState && Array.isArray(jarState.jars) && jarState.jars.length > 0)
        ? jarState.jars.map(v => Math.max(0, Math.round(Number(v) || 0)))
        : [30];
    const activeIdx = Math.max(0, Math.min(jars.length - 1, Math.round(Number(jarState?.activeJarIndex) || 0)));
    const total = jars.reduce((s, v) => s + v, 0);
    const activeQty = jars[activeIdx] ?? 0;
    const u = escapeHtml(unitLabel || "шт");
    const cWords = suppContainerWords(unitLabel);

    const jarTabs = jars.map((qty, idx) => {
        const isAct = idx === activeIdx;
        return `<button type="button" class="btn ${isAct ? "btn-primary" : "btn-outline"} btn-xs" style="width:auto; min-width:48px; min-height:48px; padding:4px 10px;" data-jar-select="${idx}">${escapeHtml(cWords.nom)} ${idx + 1}: <b>${qty} ${u}.</b></button>`;
    }).join("");

    return `
        <div class="card bg-dark flex-col gap-2" style="padding:8px 10px; border-color:rgba(56,189,248,0.35);" ${scopeAttr}>
            <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                <span class="text-xs font-bold">🫙 Банок: <span data-jar-count-label>${jars.length}</span> · Всего: <b class="text-success" data-jar-total-label>${total}</b> ${u}</span>
                <div class="flex gap-1 align-center">
                    <button type="button" class="btn btn-outline btn-xs" style="min-width:48px; min-height:48px;" data-jar-count-delta="-1" ${jars.length <= 1 ? "disabled" : ""} title="Убрать последнюю банку">−1 б.</button>
                    <button type="button" class="btn btn-primary btn-xs" style="min-width:48px; min-height:48px;" data-jar-count-delta="1" ${jars.length >= 20 ? "disabled" : ""} title="Добавить ещё одну банку (+1)">+1 банка</button>
                </div>
            </div>
            <div class="flex gap-1" style="flex-wrap:wrap;" data-jar-tabs-row>${jarTabs}</div>
            <div class="input-group" style="margin:0;">
                <label style="font-size:11px;" data-jar-active-label>Количество в ${escapeHtml(cWords.nom)} ${activeIdx + 1} (${u}):</label>
                <input type="number" min="0" inputmode="numeric" data-jar-qty-input value="${activeQty}" onfocus="this.select()" style="min-height:48px;">
            </div>
        </div>
    `;
}

function attachJarEditorWidget(rootEl, initialState, unitLabel, onStateChanged) {
    if (!rootEl) return null;
    const state = {
        jars: (initialState && Array.isArray(initialState.jars) && initialState.jars.length > 0)
            ? initialState.jars.slice(0, 20).map(v => Math.max(0, Math.round(Number(v) || 0)))
            : [30],
        activeJarIndex: 0
    };
    state.activeJarIndex = Math.max(0, Math.min(state.jars.length - 1, Math.round(Number(initialState?.activeJarIndex) || 0)));
    const u = unitLabel || "шт";
    const cWords = suppContainerWords(u);

    const redraw = (focusInput = false) => {
        const countEl = rootEl.querySelector("[data-jar-count-label]");
        const totalEl = rootEl.querySelector("[data-jar-total-label]");
        const tabsEl = rootEl.querySelector("[data-jar-tabs-row]");
        const lblEl = rootEl.querySelector("[data-jar-active-label]");
        const inpEl = rootEl.querySelector("[data-jar-qty-input]");
        const minusBtn = rootEl.querySelector("[data-jar-count-delta='-1']");
        const plusBtn = rootEl.querySelector("[data-jar-count-delta='1']");
        const sum = state.jars.reduce((s, v) => s + v, 0);

        if (countEl) countEl.textContent = String(state.jars.length);
        if (totalEl) totalEl.textContent = String(sum);
        if (minusBtn) minusBtn.disabled = state.jars.length <= 1;
        if (plusBtn) plusBtn.disabled = state.jars.length >= 20;
        if (lblEl) lblEl.textContent = `Количество в ${cWords.nom} ${state.activeJarIndex + 1} (${u}):`;
        if (tabsEl) {
            tabsEl.innerHTML = state.jars.map((qty, idx) => {
                const isAct = idx === state.activeJarIndex;
                return `<button type="button" class="btn ${isAct ? "btn-primary" : "btn-outline"} btn-xs" style="width:auto; min-width:48px; min-height:48px; padding:4px 10px;" data-jar-select="${idx}">${escapeHtml(cWords.nom)} ${idx + 1}: <b>${qty} ${escapeHtml(u)}.</b></button>`;
            }).join("");
        }
        if (inpEl) {
            inpEl.value = String(state.jars[state.activeJarIndex] ?? 0);
            if (focusInput) {
                inpEl.focus();
                inpEl.select();
            }
        }
        if (typeof onStateChanged === "function") {
            onStateChanged({
                activeJarIndex: state.activeJarIndex,
                jars: state.jars.slice(),
                total: sum
            });
        }
    };

    rootEl.addEventListener("click", (e) => {
        const deltaBtn = e.target.closest("[data-jar-count-delta]");
        if (deltaBtn) {
            e.preventDefault();
            const d = safeParseInt(deltaBtn.dataset.jarCountDelta, 0);
            if (d > 0 && state.jars.length < 20) {
                // Adding a new jar: start at 0, select the new jar so counter zeroes immediately for typing
                state.jars.push(0);
                state.activeJarIndex = state.jars.length - 1;
                redraw(true);
            } else if (d < 0 && state.jars.length > 1) {
                state.jars.pop();
                if (state.activeJarIndex >= state.jars.length) {
                    state.activeJarIndex = state.jars.length - 1;
                }
                redraw(false);
            }
            return;
        }
        const tabBtn = e.target.closest("[data-jar-select]");
        if (tabBtn) {
            e.preventDefault();
            const nextIdx = safeParseInt(tabBtn.dataset.jarSelect, 0);
            if (nextIdx >= 0 && nextIdx < state.jars.length) {
                state.activeJarIndex = nextIdx;
                redraw(false);
            }
        }
    });

    const inpEl = rootEl.querySelector("[data-jar-qty-input]");
    if (inpEl) {
        inpEl.addEventListener("input", () => {
            const rawStr = String(inpEl.value || "").trim();
            const val = rawStr === "" ? 0 : Math.max(0, safeParseInt(rawStr, 0));
            state.jars[state.activeJarIndex] = val;
            const total = state.jars.reduce((s, v) => s + v, 0);
            const totalEl = rootEl.querySelector("[data-jar-total-label]");
            if (totalEl) totalEl.textContent = String(total);
            const curTab = rootEl.querySelector(`[data-jar-select='${state.activeJarIndex}'] b`);
            if (curTab) curTab.textContent = String(val);
            if (typeof onStateChanged === "function") {
                onStateChanged({
                    activeJarIndex: state.activeJarIndex,
                    jars: state.jars.slice(),
                    total
                });
            }
        });
    }

    return {
        getState: () => ({
            activeJarIndex: state.activeJarIndex,
            jars: state.jars.slice(),
            total: state.jars.reduce((s, v) => s + v, 0)
        })
    };
}

function syncSuppFlagFromCount(key) {
    if (!AppState.suppTakenCounts) AppState.suppTakenCounts = {};
    if (!AppState.supps) AppState.supps = {};
    const cnt = Math.max(0, Math.round(Number(AppState.suppTakenCounts[key]) || 0));
    AppState.suppTakenCounts[key] = cnt;
    AppState.supps[key] = cnt > 0;
    return cnt;
}

function bindSuppsContainerDelegation(el) {
    if (!el || el.dataset.delegated) return;
    el.dataset.delegated = "1";
    el.addEventListener("change", (e) => {
        const cb = e.target.closest("input[data-supp-id]");
        if (!cb) return;
        window.toggleSupp(cb.dataset.suppId, cb.checked);
    });
    el.addEventListener("click", (e) => {
        const stepBtn = e.target.closest("button[data-supp-step]");
        if (stepBtn) {
            e.preventDefault();
            const key = stepBtn.dataset.suppKey;
            const delta = safeParseInt(stepBtn.dataset.suppStep, 1);
            window.takeSuppDose(key, delta);
            return;
        }
        const jarsBtn = e.target.closest("button[data-supp-jars]");
        if (jarsBtn) {
            e.preventDefault();
            window.openSuppJarsModal(jarsBtn.dataset.suppJars);
            return;
        }
        const editBtn = e.target.closest("button[data-supp-edit]");
        if (editBtn) {
            e.preventDefault();
            window.openEditSupplementModal(editBtn.dataset.suppEdit);
            return;
        }
        const archBtn = e.target.closest("button[data-supp-archive]");
        if (archBtn) {
            e.preventDefault();
            window.toggleArchiveSupplementDirect(archBtn.dataset.suppArchive);
        }
    });
}

window.toggleArchiveSupplementDirect = (key) => {
    if (!window.assertVaultUnlocked()) return;
    const item = AppState.suppMeta?.[key];
    if (!item) return;
    item.archived = !item.archived;
    if (item.archived) {
        AppState.supps[key] = false;
    }
    saveUIState();
    window.renderSupps();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(item.archived ? `📦 Скрыто в архив: ${item.label}` : `♻️ Возвращено в стек: ${item.label}`);
};

window.getSelectedSuppLogDay = () => {
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const val = String(document.getElementById("suppLogDateInput")?.value || "").trim();
    return /^\d{4}-\d{2}-\d{2}$/.test(val) ? val : today;
};

window.shiftSuppLogDateUI = (deltaDays) => {
    const el = document.getElementById("suppLogDateInput");
    const cur = window.getSelectedSuppLogDay();
    const p = cur.split("-").map(Number);
    const dt = new Date(p[0], p[1] - 1, p[2] + (Number(deltaDays) || 0), 12, 0, 0, 0);
    const next = `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, "0")}-${String(dt.getDate()).padStart(2, "0")}`;
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    if (el) el.value = next === today ? "" : next;
    window.onSuppLogDateChanged();
};

window.onSuppLogDateChanged = () => {
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const chosen = window.getSelectedSuppLogDay();
    const resetBtn = document.getElementById("btnResetSuppDate");
    if (resetBtn) resetBtn.style.display = chosen !== today ? "inline-flex" : "none";
    const lbl = document.getElementById("suppLogDateHumanLabel");
    if (lbl) {
        const dp = chosen.split("-");
        const ruDate = dp.length === 3 ? `${dp[2]}.${dp[1]}.${dp[0]}` : chosen;
        lbl.textContent = chosen === today ? `Сегодня (${ruDate})` : ruDate;
    }
    window.renderSupps();
};

window.resetSuppLogDateUI = () => {
    const el = document.getElementById("suppLogDateInput");
    if (el) el.value = "";
    const resetBtn = document.getElementById("btnResetSuppDate");
    if (resetBtn) resetBtn.style.display = "none";
    window.onSuppLogDateChanged();
};

function getSuppDayMapForUI(targetDay) {
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    if (targetDay === today) {
        return { isToday: true, counts: AppState.suppTakenCounts || {}, times: AppState.suppTakenTimes || {}, checked: AppState.supps || {} };
    }
    const summary = window.collectSuppSummaryForDay ? window.collectSuppSummaryForDay(targetDay) : { items: [] };
    const counts = {};
    const times = {};
    const checked = {};
    (summary.items || []).forEach(it => {
        counts[it.key] = Math.max(0, Math.round(Number(it.count) || 0));
        if (it.time) times[it.key] = it.time;
        checked[it.key] = counts[it.key] > 0;
    });
    return { isToday: false, counts, times, checked };
}

window.renderSupps = () => {
    const container = document.getElementById("suppsContainer");
    const quick = document.getElementById("quickSuppsList");
    const summaryBar = document.getElementById("suppsDailySummaryBar");
    bindSuppsContainerDelegation(container);
    bindSuppsContainerDelegation(quick);

    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const targetDay = window.getSelectedSuppLogDay();
    const isPastOrCustomDay = targetDay !== today;
    const resetBtn = document.getElementById("btnResetSuppDate");
    if (resetBtn) resetBtn.style.display = isPastOrCustomDay ? "inline-flex" : "none";
    const humanLbl = document.getElementById("suppLogDateHumanLabel");
    if (humanLbl) {
        const dp = targetDay.split("-");
        const ruDate = dp.length === 3 ? `${dp[2]}.${dp[1]}.${dp[0]}` : targetDay;
        humanLbl.textContent = isPastOrCustomDay ? ruDate : `Сегодня (${ruDate})`;
    }

    const meta = AppState.suppMeta || window.DEFAULT_SUPP_META;
    const showArchived = Boolean(document.getElementById("showArchivedSuppsToggle")?.checked);
    const counts = AppState.suppTakenCounts || {};
    const dayView = getSuppDayMapForUI(targetDay);

    // Compute daily intake & warnings summary across active supplements (for selected day)
    if (summaryBar) {
        const activeKeys = Object.keys(meta).filter(k => meta[k] && !meta[k].archived);
        let totalPillsDay = 0;
        let totalDailyNorm = 0;
        let completedSupps = 0;
        let totalMgDay = 0;
        const lowStockNames = [];
        const expiryWarns = [];

        activeKeys.forEach(k => {
            const it = meta[k];
            const daily = Math.max(1, Math.round(Number(it.dailyDose) || 1));
            const taken = dayView.counts[k] !== undefined
                ? Math.max(0, Math.round(Number(dayView.counts[k]) || 0))
                : (dayView.checked?.[k] ? daily : 0);
            totalPillsDay += taken;
            totalDailyNorm += daily;
            if (taken >= daily) completedSupps += 1;

            const dVal = Number(it.doseMg) || 0;
            const dUnit = String(it.doseUnit || "мг").toLowerCase();
            if (taken > 0 && dVal > 0 && (dUnit === "мг" || dUnit === "mg")) {
                totalMgDay += Math.round(taken * dVal);
            }

            const stock = Math.max(0, Math.round(Number(window.getSuppTotalStock(k)) || 0));
            const daysLeft = Math.max(0, Math.floor(stock / daily));
            if (stock === 0 || stock < 10 || daysLeft < 5) {
                lowStockNames.push(`${it.label} (${stock})`);
            }
            const expDays = parseSuppExpiryDaysLeft(it.expiresAt);
            if (expDays !== null && expDays <= 14) {
                expiryWarns.push(expDays < 0 ? `ПРОСРОЧЕН ${it.label}` : `${it.label} (${expDays}д)`);
            }
        });

        const mgStr = totalMgDay > 0 ? ` · Актив: <b>${totalMgDay} мг</b>` : "";
        const dayTag = isPastOrCustomDay ? `за ${escapeHtml(targetDay)}` : "сегодня";
        const dateModeWarn = isPastOrCustomDay
            ? `<div class="text-primary mt-1 font-bold">📅 Отметка и просмотр за ${escapeHtml(targetDay)} (сохраняется в .tankmon)</div>`
            : "";
        let warnLine = dateModeWarn;
        if (expiryWarns.length > 0) {
            warnLine += `<div class="text-danger mt-1">⏰ Срок годности: ${escapeHtml(expiryWarns.slice(0, 3).join(", "))}</div>`;
        }
        if (lowStockNames.length > 0) {
            warnLine += `<div class="text-warning mt-1">🪫 Мало / на исходе: ${escapeHtml(lowStockNames.slice(0, 4).join(", "))}</div>`;
        }
        const summaryTxt = totalDailyNorm === activeKeys.length
            ? `💊 Принято ${dayTag}: <b class="text-success">${completedSupps}/${activeKeys.length}</b>${mgStr}`
            : `💊 Принято ${dayTag}: <b class="text-success">${completedSupps}/${activeKeys.length}</b> поз. (${totalPillsDay}/${totalDailyNorm} доз)${mgStr}`;
        summaryBar.innerHTML = `
            <div class="card bg-dark text-xs" style="padding:8px 10px; border-color:${isPastOrCustomDay ? "rgba(56,189,248,0.55)" : "rgba(3,218,198,0.35)"};">
                <div class="flex justify-between align-center flex-wrap gap-1">
                    <span>${summaryTxt}</span>
                </div>
                ${warnLine}
            </div>
        `;
    }

    const buildRows = (prefix, includeArchived, isQuickView) => {
        const viewCounts = isQuickView ? counts : dayView.counts;
        const viewChecked = isQuickView ? AppState.supps : dayView.checked;
        const viewTimes = isQuickView ? AppState.suppTakenTimes : dayView.times;
        return Object.keys(meta)
            .filter(key => includeArchived || !meta[key].archived)
            .map(key => {
                const item = meta[key];
                const dailyDose = Math.max(1, Math.round(Number(item.dailyDose) || 1));
                const takenCount = viewCounts[key] !== undefined
                    ? Math.max(0, Math.round(Number(viewCounts[key]) || 0))
                    : (viewChecked?.[key] ? dailyDose : 0);
                const isChecked = takenCount > 0;
                const normMet = takenCount >= dailyDose;
                const jarEntry = ensureSuppJarEntry(key);
                const jarCount = jarEntry.jars.length;
                const stock = Math.max(0, jarEntry.jars.reduce((s, v) => s + Math.max(0, Math.round(Number(v) || 0)), 0));
                const unit = item.unit || "шт";
                const doseStr = formatDosePerUnit(item);
                const totalDayDoseVal = (Number(item.doseMg) || 0) * takenCount;
                const takenTime = isChecked && viewTimes?.[key]
                    ? `<span class="text-success font-bold text-xs">✓ ${escapeHtml(viewTimes[key])}</span>`
                    : "";
                const daysLeft = Math.max(0, Math.floor(stock / dailyDose));
                const daysLeftText = stock <= 0 ? "закончился · 0 дн." : `на ~${daysLeft} дн.`;
                const stockClass = (stock < 10 || daysLeft < 5) ? "text-danger font-bold" : "text-muted";
                const jarBreakdown = jarCount > 1 ? ` (${jarCount} б.: ${jarEntry.jars.join("/")})` : "";

                let expiryHtml = "";
                if (item.expiresAt) {
                    const expDays = parseSuppExpiryDaysLeft(item.expiresAt);
                    if (expDays !== null && expDays < 0) {
                        expiryHtml = `<span class="supp-badge-exp">🔴 Просрочен (${escapeHtml(item.expiresAt)})</span>`;
                    } else if (expDays !== null && expDays <= 14) {
                        expiryHtml = `<span class="supp-badge-warn">🟠 До ${escapeHtml(item.expiresAt)} (ост. ${Math.max(0, expDays)} дн.)</span>`;
                    } else {
                        expiryHtml = `<span class="text-xs text-muted">📅 до ${escapeHtml(item.expiresAt)}</span>`;
                    }
                }
                const lotInfo = item.lot ? `<span class="text-xs text-muted">(${escapeHtml(item.lot)})</span>` : "";
                const doseBadge = doseStr ? `<span class="badge-pill">${escapeHtml(doseStr)}</span>` : "";
                const dayLabelWord = (!isQuickView && isPastOrCustomDay) ? targetDay.slice(5) : "Сегодня";
                const normBadge = normMet
                    ? `<span class="supp-badge-ok">✓ ${takenCount}/${dailyDose} ${escapeHtml(unit)}${totalDayDoseVal > 0 ? ` · ${Math.round(totalDayDoseVal)} ${escapeHtml(item.doseUnit || "мг")}` : ""}</span>`
                    : (takenCount > 0 ? `<span class="text-xs text-warning font-bold">${escapeHtml(dayLabelWord)}: ${takenCount}/${dailyDose} ${escapeHtml(unit)}</span>` : `<span class="text-xs text-muted">Не принято</span>`);
                const archBadge = item.archived ? `<span class="badge-pill">архив</span>` : "";
                const archClass = item.archived ? " supp-archived" : "";

                if (isQuickView) {
                    return `
                        <div class="supp-compact-card${archClass}" style="opacity:${normMet ? 0.72 : 1};">
                            <div class="supp-compact-row">
                                <label for="${prefix}_${escapeHtml(key)}" class="supp-compact-label">
                                    <input type="checkbox" id="${prefix}_${escapeHtml(key)}" class="supp-checkbox-sm" data-supp-id="${escapeHtml(key)}" ${isChecked ? "checked" : ""}>
                                    <span class="supp-compact-name">${escapeHtml(item.label)}</span>
                                    ${doseBadge}
                                </label>
                                <div class="supp-compact-actions">
                                    <button type="button" class="supp-stepper-btn" data-supp-step="+1" data-supp-key="${escapeHtml(key)}" title="+1 ${escapeHtml(unit)}">+1</button>
                                    ${takenCount > 0 ? `<button type="button" class="supp-stepper-btn supp-stepper-minus" data-supp-step="-1" data-supp-key="${escapeHtml(key)}" title="-1 ${escapeHtml(unit)}">-1</button>` : ""}
                                </div>
                            </div>
                            <div class="supp-compact-sub">
                                <div class="supp-compact-meta">${normBadge} ${takenTime} · <span class="${stockClass}">Ост: ${stock}${escapeHtml(jarBreakdown)}</span></div>
                            </div>
                        </div>
                    `;
                }

                return `
                    <div class="supp-compact-card supp-card${archClass}" style="opacity:${normMet ? 0.78 : (item.archived ? 0.55 : 1)};">
                        <div class="supp-compact-row">
                            <label for="${prefix}_${escapeHtml(key)}" class="supp-compact-label">
                                <input type="checkbox" id="${prefix}_${escapeHtml(key)}" class="supp-checkbox-sm" data-supp-id="${escapeHtml(key)}" ${isChecked ? "checked" : ""}>
                                <span class="supp-compact-name">${escapeHtml(item.label)}</span>
                                ${doseBadge}${archBadge}
                            </label>
                        </div>
                        <div class="supp-compact-sub">
                            <div class="supp-compact-meta">
                                ${normBadge} ${takenTime} · <span class="${stockClass}">${stock} ${escapeHtml(unit)}${escapeHtml(jarBreakdown)}</span>
                            </div>
                        </div>
                        <div class="supp-compact-actions-row" style="flex-wrap:wrap; gap:6px;">
                            <div class="supp-compact-actions">
                                <button type="button" class="supp-stepper-btn supp-stepper-minus" style="min-width:48px; min-height:48px;" data-supp-step="-1" data-supp-key="${escapeHtml(key)}" ${takenCount <= 0 ? "disabled" : ""}>-1</button>
                                <button type="button" class="supp-stepper-btn" style="min-width:48px; min-height:48px;" data-supp-step="+1" data-supp-key="${escapeHtml(key)}">+1</button>
                                <button type="button" class="supp-stepper-btn" style="min-width:48px; min-height:48px;" data-supp-step="+2" data-supp-key="${escapeHtml(key)}">+2</button>
                            </div>
                            <div class="supp-compact-actions" style="flex-wrap:wrap;">
                                <button type="button" class="supp-icon-btn" style="min-width:48px; min-height:48px; width:auto; padding:0 8px; font-size:11px;" data-supp-jars="${escapeHtml(key)}" title="Сколько банок (${jarCount})" aria-label="Банки и количество">${jarCount > 1 ? `🫙 Банки (${jarCount})` : "🫙 Банки"}</button>
                                <button type="button" class="supp-icon-btn" style="min-width:48px; min-height:48px; width:auto; padding:0 8px; font-size:11px;" data-supp-edit="${escapeHtml(key)}" title="Править БАД">✏️ Править</button>
                                <button type="button" class="supp-icon-btn" style="min-width:48px; min-height:48px; width:auto; padding:0 8px; font-size:11px;" data-supp-archive="${escapeHtml(key)}" title="${item.archived ? "Вернуть из архива" : "Скрыть в архив"}">${item.archived ? "♻️ Вернуть" : "📦 Архив"}</button>
                            </div>
                        </div>
                        <details class="mt-1" style="padding-left:4px;">
                            <summary class="text-xs text-muted" style="cursor:pointer;">Запас и срок (${daysLeftText}) ▾</summary>
                            <div class="text-xs text-muted mt-1" style="line-height:1.35;">
                                <span class="${stockClass}">${stock} ${escapeHtml(unit)}${escapeHtml(jarBreakdown)} (${daysLeftText})</span> ${expiryHtml}${lotInfo}
                            </div>
                        </details>
                    </div>
                `;
            }).join("") || "<p class='text-xs text-muted'>Нет активных добавок. Нажми ➕ БАД или включи архив.</p>";
    };

    if (container) container.innerHTML = buildRows("supp", showArchived, false);
    if (quick) {
        const activeKeys = Object.keys(meta).filter(k => meta[k] && !meta[k].archived);
        let doneCount = 0;
        const chipsHtml = activeKeys.map(key => {
            const item = meta[key];
            const dailyDose = Math.max(1, Math.round(Number(item.dailyDose) || 1));
            const takenCount = counts[key] !== undefined
                ? Math.max(0, Math.round(Number(counts[key]) || 0))
                : (AppState.supps?.[key] ? dailyDose : 0);
            const normMet = takenCount >= dailyDose;
            if (normMet) doneCount += 1;
            const shortName = String(item.label || key).replace(/\s*\([^)]*\)/g, "").trim();
            return `
                <button type="button" class="supp-quick-chip${normMet ? " done" : ""}" data-supp-quick-toggle="${escapeHtml(key)}">
                    <span>${normMet ? "✅" : "⬜"}</span>
                    <span style="min-width:0; overflow:hidden; text-overflow:ellipsis;">${escapeHtml(shortName)}</span>
                </button>
            `;
        }).join("");
        quick.innerHTML = `
            <div class="flex justify-between align-center gap-2 mb-1">
                <span class="text-xs text-muted">Выполнено: <b class="text-success">${doneCount}/${activeKeys.length}</b></span>
                <button type="button" class="btn btn-outline btn-sm" style="width:auto; min-height:48px;" onclick="showModule('pharma')">📦 Банки и запасы</button>
            </div>
            <div class="supp-quick-chip-grid">${chipsHtml || "<span class='text-xs text-muted'>Нет активных добавок.</span>"}</div>
        `;
        quick.querySelectorAll("[data-supp-quick-toggle]").forEach(btn => {
            btn.addEventListener("click", () => {
                const k = btn.dataset.suppQuickToggle;
                if (!k) return;
                const item = AppState.suppMeta?.[k];
                const daily = Math.max(1, Math.round(Number(item?.dailyDose) || 1));
                const cur = AppState.suppTakenCounts?.[k] !== undefined
                    ? Math.max(0, Math.round(Number(AppState.suppTakenCounts[k]) || 0))
                    : (AppState.supps?.[k] ? daily : 0);
                window.takeSuppDose(k, cur >= daily ? -cur : 1, { forceToday: true });
            });
        });
    }
};

window.takeSuppDose = (key, delta = 1, opts = {}) => {
    if (!window.assertVaultUnlocked()) {
        window.renderSupps();
        return;
    }
    if (window.checkDailyReset) window.checkDailyReset();
    window.haptic(25);
    if (!AppState.suppTakenTimes) AppState.suppTakenTimes = {};
    if (!AppState.suppTakenCounts) AppState.suppTakenCounts = {};
    const today = window.todayKey();
    const targetDay = opts?.forceToday ? today : window.getSelectedSuppLogDay();
    const isToday = targetDay === today;
    const item = AppState.suppMeta?.[key];
    const label = item?.label || key;
    const unit = item?.unit || "шт";
    const dailyDose = Math.max(1, Math.round(Number(item?.dailyDose) || 1));
    const dayView = getSuppDayMapForUI(targetDay);
    const curCount = dayView.counts[key] !== undefined
        ? Math.max(0, Math.round(Number(dayView.counts[key]) || 0))
        : (dayView.checked?.[key] ? dailyDose : 0);

    const step = Math.round(Number(delta) || 0);
    if (step === 0) return;
    const cWords = suppContainerWords(unit);
    const nowTime = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
    const when = window.buildTimestampForDayTime
        ? window.buildTimestampForDayTime(targetDay, nowTime)
        : { day: targetDay, time: nowTime, ts: Date.now(), iso: new Date().toISOString() };

    if (step > 0) {
        const avail = window.getSuppTotalStock(key);
        if (avail <= 0) {
            showToast(`❌ ${label}: ${cWords.empty}! Пополни в 🫙 или ⚙️ Банки.`);
            window.renderSupps();
            return;
        }
        const actualAdd = Math.min(step, avail);
        if (isToday) {
            AppState.suppTakenCounts[key] = curCount + actualAdd;
            syncSuppFlagFromCount(key);
            AppState.suppTakenTimes[key] = when.time;
        }
        const newTotal = window.adjustSuppJarStock(key, -actualAdd);

        window.logEvent("supp_taken", {
            key,
            label,
            time: when.time,
            count: actualAdd,
            doseMg: Number(item?.doseMg) || 0,
            doseUnit: item?.doseUnit || "мг",
            remaining: newTotal
        }, when);

        const afterTotal = curCount + actualAdd;
        const dayPrefix = isToday ? "Сегодня" : targetDay.slice(5);
        const leftDays = Math.floor(newTotal / dailyDose);
        if (newTotal < 10 || leftDays < 5) {
            showToast(`⚠️ ${label}: +${actualAdd} ${unit} (${dayPrefix} ${afterTotal}/${dailyDose}). ${cWords.loc} мало: ${newTotal} ${unit}`);
        } else {
            showToast(`💊 ${label}: +${actualAdd} ${unit} · ${dayPrefix} ${afterTotal}/${dailyDose}`);
        }
    } else {
        const actualSub = Math.min(Math.abs(step), curCount);
        if (actualSub <= 0) {
            if (isToday) {
                AppState.suppTakenCounts[key] = 0;
                syncSuppFlagFromCount(key);
                delete AppState.suppTakenTimes[key];
            }
            window.renderSupps();
            return;
        }
        if (isToday) {
            AppState.suppTakenCounts[key] = curCount - actualSub;
            const leftTaken = syncSuppFlagFromCount(key);
            if (leftTaken <= 0) {
                delete AppState.suppTakenTimes[key];
            }
        }
        window.adjustSuppJarStock(key, actualSub);

        // Reduce/void matching targetDay supp_taken events cleanly
        let remToVoid = actualSub;
        const events = AppState.events || [];
        for (let i = events.length - 1; i >= 0 && remToVoid > 0; i--) {
            const e = events[i];
            if (e && !e.voided && e.type === "supp_taken" && window.localDayKey(e) === targetDay && e.payload?.key === key) {
                const evCnt = Math.max(1, Math.round(Number(e.payload?.count) || 1));
                if (evCnt <= remToVoid) {
                    e.voided = true;
                    remToVoid -= evCnt;
                } else {
                    e.payload.count = evCnt - remToVoid;
                    remToVoid = 0;
                }
            }
        }
        showToast(`↩️ ${label}: -${actualSub} ${unit} (${isToday ? "возвращено " + cWords.into : targetDay.slice(5)})`);
    }

    if (window.syncSuppDailyHistorySnapshot) {
        window.syncSuppDailyHistorySnapshot(targetDay);
    }
    saveUIState();
    window.renderSupps();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
};

window.toggleSupp = (key, checkedState) => {
    if (!window.assertVaultUnlocked()) {
        window.renderSupps();
        return;
    }
    if (window.checkDailyReset) window.checkDailyReset();
    if (!AppState.suppTakenCounts) AppState.suppTakenCounts = {};
    const targetDay = window.getSelectedSuppLogDay();
    const today = window.todayKey();
    const dayView = getSuppDayMapForUI(targetDay);
    const item = AppState.suppMeta?.[key];
    const dailyDose = Math.max(1, Math.round(Number(item?.dailyDose) || 1));
    const curCount = dayView.counts[key] !== undefined
        ? Math.max(0, Math.round(Number(dayView.counts[key]) || 0))
        : (dayView.checked?.[key] ? dailyDose : 0);

    if (checkedState) {
        const needed = Math.max(1, dailyDose - curCount);
        window.takeSuppDose(key, needed);
    } else {
        if (curCount > 0) {
            window.takeSuppDose(key, -curCount);
        } else {
            if (targetDay === today) {
                AppState.supps[key] = false;
                delete AppState.suppTakenTimes?.[key];
                saveUIState();
            }
            window.renderSupps();
        }
    }
};

let activeSuppFormJarController = null;

function buildSuppFormHtml(existing) {
    const item = existing || {
        id: "",
        label: "",
        doseMg: "",
        doseUnit: "мг",
        dailyDose: 1,
        unit: "шт",
        stock: 30,
        jarState: { activeJarIndex: 0, jars: [30] },
        expiresAt: "",
        lot: ""
    };
    const dUnit = item.doseUnit || "мг";
    const sUnit = item.unit || "шт";
    const jarState = item.jarState || { activeJarIndex: 0, jars: [Math.max(0, Math.round(Number(item.stock ?? 30)))] };
    const mkOpt = (cur, val, lbl) => `<option value="${val}" ${cur === val ? "selected" : ""}>${lbl}</option>`;
    return `
        <div class="flex-col gap-2">
            <div class="input-group">
                <label>Название добавки / препарата</label>
                <input type="text" id="suppFormName" value="${escapeHtml(item.label || "")}" placeholder="Напр: NOW Adam / Магний B6">
            </div>
            <div class="grid-3 gap-2">
                <div class="input-group">
                    <label>Дозировка (число)</label>
                    <input type="number" step="0.1" id="suppFormDoseMg" value="${escapeHtml(item.doseMg ?? "")}" placeholder="1000">
                </div>
                <div class="input-group">
                    <label>Ед. дозы</label>
                    <select id="suppFormDoseUnit">
                        ${mkOpt(dUnit, "мг", "мг")}
                        ${mkOpt(dUnit, "МЕ", "МЕ (IU)")}
                        ${mkOpt(dUnit, "г", "г")}
                        ${mkOpt(dUnit, "мкг", "мкг")}
                        ${mkOpt(dUnit, "мл", "мл")}
                        ${mkOpt(dUnit, "табл", "табл")}
                    </select>
                </div>
                <div class="input-group">
                    <label>Норма / день</label>
                    <input type="number" min="1" max="20" id="suppFormDailyDose" value="${escapeHtml(item.dailyDose ?? 1)}">
                </div>
            </div>
            <div class="input-group">
                <label>Единица учёта</label>
                <select id="suppFormUnit">
                    ${mkOpt(sUnit, "шт", "шт (табл/капс)")}
                    ${mkOpt(sUnit, "капс", "капс")}
                    ${mkOpt(sUnit, "порц", "порц (мерка)")}
                    ${mkOpt(sUnit, "доз", "доз (приём)")}
                    ${mkOpt(sUnit, "мл", "мл")}
                </select>
            </div>
            <div id="suppFormJarsHost">
                ${renderJarEditorMarkup('data-supp-form-jars="1"', jarState, sUnit)}
            </div>
            <div class="input-group">
                <label>Принять до / Срок годности</label>
                <input type="date" id="suppFormExpiresAt" style="width:100%; min-height:48px;" value="${escapeHtml(/^\d{4}-\d{2}-\d{2}$/.test(item.expiresAt || "") ? item.expiresAt : "")}">
            </div>
            <div class="input-group">
                <label>Заметка / серия (опц.)</label>
                <input type="text" id="suppFormLot" value="${escapeHtml(item.lot || "")}" placeholder="Постоянно (без курса)">
            </div>
        </div>
    `;
}

window.openSuppJarsModal = (key) => {
    if (!window.assertVaultUnlocked()) return;
    const item = AppState.suppMeta?.[key];
    if (!item) return;
    const unit = item.unit || "шт";
    const entry = ensureSuppJarEntry(key);
    let workingState = { activeJarIndex: entry.activeJarIndex, jars: entry.jars.slice() };

    window.openAppModal(`🫙 Банки: ${item.label}`, `
        <div class="text-xs text-muted mb-2">Выбери количество банок (нажми <b>+1 банка</b> — счётчик новой обнулится под ввод), в каждой банке укажи своё количество:</div>
        <div id="suppQuickJarsHost">${renderJarEditorMarkup('data-quick-jars="1"', workingState, unit)}</div>
        <button type="button" id="btnSaveSuppQuickJars" class="btn btn-success mt-2">💾 Сохранить банки</button>
    `);

    const host = document.getElementById("suppQuickJarsHost");
    const ctrl = attachJarEditorWidget(host, workingState, unit, (st) => {
        workingState = { activeJarIndex: st.activeJarIndex, jars: st.jars };
    });
    document.getElementById("btnSaveSuppQuickJars")?.addEventListener("click", () => {
        if (!window.assertVaultUnlocked()) return;
        const st = ctrl ? ctrl.getState() : workingState;
        if (!AppState.suppJars) AppState.suppJars = {};
        AppState.suppJars[key] = { activeJarIndex: st.activeJarIndex, jars: st.jars.slice() };
        AppState.suppsInventory[key] = st.jars.reduce((s, v) => s + v, 0);
        saveUIState();
        window.closeAppModal();
        window.renderSupps();
        if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        showToast(`✅ ${item.label}: ${st.jars.length} б., всего ${AppState.suppsInventory[key]} ${unit}`);
    });
};

window.applySuppPresetInModal = (presetKey) => {
    const presets = {
        chicken_collagen: { name: "🐔 Коллаген куриный (домашний)", doseMg: 200, doseUnit: "г", dailyDose: 1, unit: "порц", lot: "Домашний холодец (~15–25 г белка, 70–150 ккал)" },
        fish_collagen: { name: "🐟 Коллаген рыбный", doseMg: 10, doseUnit: "г", dailyDose: 1, unit: "порц", lot: "С витамином C" },
        beef_collagen: { name: "🐄 Коллаген телячий", doseMg: 10, doseUnit: "г", dailyDose: 1, unit: "порц", lot: "С витамином C" },
        stark_creatine: { name: "⚡ Stark Creatine", doseMg: 5000, doseUnit: "мг", dailyDose: 1, unit: "порц", lot: "Постоянно (без курса)" },
        ostrovit_mango: { name: "🥭 OstroVit Mango", doseMg: 2600, doseUnit: "мг", dailyDose: 1, unit: "порц", lot: "2600 мг моногидрата / 2288 мг чистого в 3 г" }
    };
    const p = presets[presetKey];
    if (!p) return;
    const setVal = (id, v) => { const el = document.getElementById(id); if (el) el.value = String(v); };
    setVal("suppFormName", p.name);
    setVal("suppFormDoseMg", p.doseMg);
    setVal("suppFormDoseUnit", p.doseUnit);
    setVal("suppFormDailyDose", p.dailyDose);
    setVal("suppFormUnit", p.unit);
    setVal("suppFormLot", p.lot);
    showToast(`⚡ Подставлено: ${p.name}`);
};

window.openAddSupplementModal = () => {
    if (!window.assertVaultUnlocked()) return;
    const initJars = { activeJarIndex: 0, jars: [30] };
    window.openAppModal("➕ Новый БАД / Витамин в стек", `
        <div class="mb-2">
            <div class="text-xs text-muted mb-1">⚡ Быстрый выбор (коллаген / креатин):</div>
            <div class="flex gap-1 flex-wrap" id="suppCollagenPresetsRow">
                <button type="button" class="preset-chip" style="min-height:48px;" onclick="applySuppPresetInModal('chicken_collagen')">🐔 Куриный (домашний)</button>
                <button type="button" class="preset-chip" style="min-height:48px;" onclick="applySuppPresetInModal('fish_collagen')">🐟 Рыбный</button>
                <button type="button" class="preset-chip" style="min-height:48px;" onclick="applySuppPresetInModal('beef_collagen')">🐄 Телячий</button>
                <button type="button" class="preset-chip" style="min-height:48px;" onclick="applySuppPresetInModal('stark_creatine')">⚡ Stark Creatine 5 г</button>
                <button type="button" class="preset-chip" style="min-height:48px;" onclick="applySuppPresetInModal('ostrovit_mango')">🥭 OstroVit Mango</button>
            </div>
        </div>
        ${buildSuppFormHtml({ id: "", label: "", doseMg: "", doseUnit: "мг", dailyDose: 1, unit: "шт", stock: 30, jarState: initJars, expiresAt: "", lot: "" })}
        <button class="btn btn-success mt-2" onclick="saveNewSupplementFromModal()">✅ Добавить в стек</button>
    `);
    const host = document.getElementById("suppFormJarsHost");
    activeSuppFormJarController = attachJarEditorWidget(host, initJars, "шт");
};

window.saveNewSupplementFromModal = () => {
    if (!window.assertVaultUnlocked()) return;
    const rawName = (document.getElementById("suppFormName")?.value || "").trim();
    if (!rawName) return showToast("Укажи название добавки!");

    const doseMg = Math.max(0, Number(document.getElementById("suppFormDoseMg")?.value) || 0);
    const doseUnit = (document.getElementById("suppFormDoseUnit")?.value || "мг").trim();
    const dailyDose = Math.max(1, safeParseInt(document.getElementById("suppFormDailyDose")?.value, 1));
    const jarState = activeSuppFormJarController ? activeSuppFormJarController.getState() : { activeJarIndex: 0, jars: [30] };
    const stock = jarState.jars.reduce((s, v) => s + Math.max(0, Math.round(Number(v) || 0)), 0);
    const unit = (document.getElementById("suppFormUnit")?.value || "шт").trim();
    const expiresAt = (document.getElementById("suppFormExpiresAt")?.value || "").trim();
    const lot = (document.getElementById("suppFormLot")?.value || "").trim();

    const id = "supp_" + Date.now().toString(36);
    const label = /^[^\w\sа-яА-ЯёЁ]/.test(rawName) ? rawName : `💊 ${rawName}`;
    AppState.suppMeta[id] = {
        id,
        label,
        doseMg,
        doseUnit,
        dailyDose,
        unit,
        expiresAt,
        lot,
        archived: false
    };
    AppState.supps[id] = false;
    if (!AppState.suppTakenCounts) AppState.suppTakenCounts = {};
    AppState.suppTakenCounts[id] = 0;
    if (!AppState.suppJars) AppState.suppJars = {};
    AppState.suppJars[id] = { activeJarIndex: jarState.activeJarIndex, jars: jarState.jars.slice() };
    AppState.suppsInventory[id] = stock;
    window.logEvent("supp_added", { id, label, stock, jarsCount: jarState.jars.length, doseMg, doseUnit, dailyDose, expiresAt });
    activeSuppFormJarController = null;
    saveUIState();
    window.closeAppModal();
    window.renderSupps();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(`✅ Добавлено: ${rawName} (${jarState.jars.length} б., ${stock} ${unit})`);
};

window.openEditSupplementModal = (key) => {
    if (!window.assertVaultUnlocked()) return;
    const item = AppState.suppMeta?.[key];
    if (!item) return;
    const jarEntry = ensureSuppJarEntry(key);
    const initJars = { activeJarIndex: jarEntry.activeJarIndex, jars: jarEntry.jars.slice() };
    window.openAppModal(`✏️ Настройка: ${item.label}`, `
        ${buildSuppFormHtml({ ...item, stock: window.getSuppTotalStock(key), jarState: initJars })}
        <div class="grid-2 gap-2 mt-2">
            <button type="button" id="btnArchiveSuppModal" class="btn btn-outline">${item.archived ? "♻️ Из архива" : "📦 В архив"}</button>
            <button type="button" id="btnSaveSuppModal" class="btn btn-success">💾 Сохранить</button>
        </div>
    `);
    const host = document.getElementById("suppFormJarsHost");
    activeSuppFormJarController = attachJarEditorWidget(host, initJars, item.unit || "шт");
    document.getElementById("btnArchiveSuppModal")?.addEventListener("click", () => {
        activeSuppFormJarController = null;
        window.toggleArchiveSupplementDirect(key);
        window.closeAppModal();
    });
    document.getElementById("btnSaveSuppModal")?.addEventListener("click", () => {
        window.saveEditedSupplementFromModal(key);
    });
};

window.saveEditedSupplementFromModal = (key) => {
    if (!window.assertVaultUnlocked()) return;
    const item = AppState.suppMeta?.[key];
    if (!item) return;
    const rawName = (document.getElementById("suppFormName")?.value || "").trim();
    if (!rawName) return showToast("Название не может быть пустым!");

    item.label = rawName;
    item.doseMg = Math.max(0, Number(document.getElementById("suppFormDoseMg")?.value) || 0);
    item.doseUnit = (document.getElementById("suppFormDoseUnit")?.value || "мг").trim();
    item.dailyDose = Math.max(1, safeParseInt(document.getElementById("suppFormDailyDose")?.value, 1));
    item.unit = (document.getElementById("suppFormUnit")?.value || "шт").trim();
    item.expiresAt = (document.getElementById("suppFormExpiresAt")?.value || "").trim();
    item.lot = (document.getElementById("suppFormLot")?.value || "").trim();

    if (activeSuppFormJarController) {
        const jarState = activeSuppFormJarController.getState();
        if (!AppState.suppJars) AppState.suppJars = {};
        AppState.suppJars[key] = { activeJarIndex: jarState.activeJarIndex, jars: jarState.jars.slice() };
        AppState.suppsInventory[key] = jarState.jars.reduce((s, v) => s + v, 0);
    }
    activeSuppFormJarController = null;

    saveUIState();
    window.closeAppModal();
    window.renderSupps();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast(`✅ Сохранено: ${rawName}`);
};

window.toggleArchiveSupplementInModal = (key) => {
    if (!window.assertVaultUnlocked()) return;
    const item = AppState.suppMeta?.[key];
    if (!item) return;
    item.archived = !item.archived;
    if (item.archived) AppState.supps[key] = false;
    saveUIState();
    window.renderSupps();
    window.openSuppsInventoryModal();
};

const activeBulkInvJarControllers = {};

window.openSuppsInventoryModal = () => {
    if (!window.assertVaultUnlocked()) return;
    const meta = AppState.suppMeta || window.DEFAULT_SUPP_META;
    Object.keys(activeBulkInvJarControllers).forEach(k => delete activeBulkInvJarControllers[k]);
    const rows = Object.keys(meta).map(key => {
        const item = meta[key];
        const archText = item.archived ? "♻️ Вернуть" : "📦 В архив";
        const jarEntry = ensureSuppJarEntry(key);
        return `
            <div class="card bg-dark mb-1 supp-inv-row" data-inv-search="${escapeHtml((item.label || key).toLowerCase())}" style="padding:8px;">
                <div class="flex justify-between align-center mb-1 gap-1">
                    <span class="text-xs font-bold">${escapeHtml(item.label)}</span>
                    <button type="button" class="btn btn-outline btn-sm" style="width:auto; min-width:48px; min-height:48px; padding:6px 10px;" data-action="toggle-archive-supp" data-supp-id="${escapeHtml(key)}">${archText}</button>
                </div>
                <div class="mb-1" data-inv-jar-host="${escapeHtml(key)}">
                    ${renderJarEditorMarkup(`data-inv-jars-widget="${escapeHtml(key)}"`, jarEntry, item.unit || "шт")}
                </div>
                <div class="grid-3 gap-1">
                    <div class="input-group">
                        <label style="font-size:10px;">Норма / день</label>
                        <input type="number" min="1" max="20" style="min-height:48px;padding:6px 8px;font-size:13px;" data-inv-daily="${escapeHtml(key)}" value="${item.dailyDose ?? 1}">
                    </div>
                    <div class="input-group">
                        <label style="font-size:10px;">Доза (${escapeHtml(item.doseUnit || "мг")})</label>
                        <input type="number" step="0.1" style="min-height:48px;padding:6px 8px;font-size:13px;" data-inv-mg="${escapeHtml(key)}" value="${item.doseMg ?? 0}">
                    </div>
                    <div class="input-group">
                        <label style="font-size:10px;">Срок (ММ.ГГГГ)</label>
                        <input type="text" style="min-height:48px;padding:6px 8px;font-size:13px;" data-inv-exp="${escapeHtml(key)}" value="${escapeHtml(item.expiresAt || "")}" placeholder="12.2027">
                    </div>
                </div>
                <input type="text" class="mt-1" style="min-height:48px;padding:6px 8px;font-size:12px;" data-inv-lot="${escapeHtml(key)}" value="${escapeHtml(item.lot || "")}" placeholder="Заметка / курс / серия">
            </div>
        `;
    }).join("");

    window.openAppModal("⚙️ Банки, дозы, сроки и архив БАДов", `
        <input type="text" id="suppInvFilterInput" class="mb-2" placeholder="🔍 Поиск по названию..." oninput="filterSuppInventoryModal(this.value)">
        <div id="suppInventoryModalList" class="flex-col gap-1">${rows}</div>
        <button class="btn btn-success mt-2" onclick="saveSuppsInventoryModal()">💾 Сохранить все банки</button>
    `);

    const listEl = document.getElementById("suppInventoryModalList");
    if (listEl) {
        Object.keys(meta).forEach(key => {
            const host = listEl.querySelector(`[data-inv-jar-host="${CSS.escape ? CSS.escape(key) : key}"]`);
            if (host) {
                const jarEntry = ensureSuppJarEntry(key);
                activeBulkInvJarControllers[key] = attachJarEditorWidget(host, jarEntry, meta[key]?.unit || "шт");
            }
        });
        listEl.addEventListener("click", (e) => {
            const btn = e.target.closest("[data-action='toggle-archive-supp']");
            if (btn) window.toggleArchiveSupplementInModal(btn.dataset.suppId);
        });
    }
};

window.filterSuppInventoryModal = (q) => {
    const query = String(q || "").toLowerCase().trim();
    document.querySelectorAll("#suppInventoryModalList .supp-inv-row").forEach(el => {
        const hay = el.dataset.invSearch || "";
        el.style.display = (!query || hay.includes(query)) ? "block" : "none";
    });
};

window.saveSuppsInventoryModal = () => {
    if (!window.assertVaultUnlocked()) return;
    const meta = AppState.suppMeta || window.DEFAULT_SUPP_META;
    if (!AppState.suppJars) AppState.suppJars = {};
    const modalBody = document.getElementById("appModalBody");
    if (modalBody) {
        Object.keys(activeBulkInvJarControllers).forEach(k => {
            const ctrl = activeBulkInvJarControllers[k];
            if (ctrl) {
                const st = ctrl.getState();
                AppState.suppJars[k] = { activeJarIndex: st.activeJarIndex, jars: st.jars.slice() };
                AppState.suppsInventory[k] = st.jars.reduce((s, v) => s + v, 0);
            }
        });
        modalBody.querySelectorAll("input[data-inv-daily]").forEach(inp => {
            const k = inp.dataset.invDaily;
            if (meta[k]) meta[k].dailyDose = Math.max(1, safeParseInt(inp.value, 1));
        });
        modalBody.querySelectorAll("input[data-inv-mg]").forEach(inp => {
            const k = inp.dataset.invMg;
            if (meta[k]) meta[k].doseMg = Math.max(0, Number(inp.value) || 0);
        });
        modalBody.querySelectorAll("input[data-inv-exp]").forEach(inp => {
            const k = inp.dataset.invExp;
            if (meta[k]) meta[k].expiresAt = (inp.value || "").trim();
        });
        modalBody.querySelectorAll("input[data-inv-lot]").forEach(inp => {
            const k = inp.dataset.invLot;
            if (meta[k]) meta[k].lot = (inp.value || "").trim();
        });
    }
    saveUIState();
    window.closeAppModal();
    window.renderSupps();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    showToast("✅ Остатки во всех банках, дозировки и сроки БАДов обновлены!");
};

// --- SOS Protocols (Safe in Lockscreen Mode + Drift-Free NSDR + 432Hz Chime) ---
let breathInterval = null;
let nsdrInterval = null;
let nsdrEndAt = 0;

window.stopAllSosTimers = () => {
    clearInterval(breathInterval);
    breathInterval = null;
    clearInterval(nsdrInterval);
    nsdrInterval = null;
    clearInterval(isoTimerInterval);
    isoTimerInterval = null;
    clearInterval(customIntervalTimer);
    customIntervalTimer = null;
    customTimerState = null;
    if (window.stopSquatPacer) window.stopSquatPacer(true);
    clearTimeout(pvtTimeout);
    pvtTimeout = null;
    pvtState = "idle";
    setNativeKeepScreenOn(false);
    const customSt = document.getElementById("customTimerStatus");
    if (customSt) customSt.innerText = "";

    const circle = document.getElementById("breathSighCircle");
    if (circle) {
        circle.innerText = "ВЗДОХ";
        circle.style.transform = "scale(1)";
        circle.style.background = "var(--primary)";
    }
    const nsdr = document.getElementById("nsdrDisplay");
    if (nsdr) {
        nsdr.style.display = "none";
        nsdr.innerText = "15:00";
    }
    const iso = document.getElementById("isoTimerDisplay");
    if (iso) iso.innerText = "00:00";
};

window.callEmergencyService = (number) => {
    const clean = String(number || "").trim();
    if (clean !== "103" && clean !== "112") return;
    window.haptic([80, 50, 80]);
    if (window.AndroidBridge && window.AndroidBridge.openEmergencyDialer) {
        window.AndroidBridge.openEmergencyDialer(clean);
    } else {
        const a = document.createElement("a");
        a.href = `tel:${clean}`;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
    }
};

function logSosTriggerDedup(type) {
    if (!VaultSession.unlocked) return;
    const nowMs = Date.now();
    const recent = (AppState.events || []).some(e =>
        e && !e.voided &&
        e.type === "sos_trigger" &&
        e.payload?.type === type &&
        e.occurred_at &&
        (nowMs - new Date(e.occurred_at).getTime()) < 10 * 60 * 1000
    );
    if (!recent) window.logEvent("sos_trigger", { type });
}

window.showSosCategory = (category) => {
    window.haptic(30);
    const container = document.getElementById("sosSubContainer");
    const title = document.getElementById("sosSubTitle");
    const buttons = document.getElementById("sosSubButtons");
    const breath = document.getElementById("sosBreathingBlock");

    container.style.display = "flex";
    breath.style.display = "none";
    buttons.innerHTML = "";

    if (category === "panic") {
        window.haptic([150, 80, 150]);
        title.innerText = "🚨 ПАНИКА / ТРЕВОГА";
        title.className = "text-center text-danger";
        breath.style.display = "block";
        logSosTriggerDedup("panic");
    } else if (category === "alcohol") {
        title.innerText = "🍺 АЛКОГОЛЬНЫЙ СРЫВ";
        title.className = "text-center text-warning";
        buttons.innerHTML = `
            <p class="text-xs text-muted text-center">Протокол (если человек в ясном сознании): 500 мл чистой воды + Гавискон (жидкость 10–20 мл) + Янтарная кислота 100 мг + Магний глицинат 400 мг.</p>
            <p class="text-xs text-danger font-bold text-center">🔴 При судорогах, спутанности сознания, многократной рвоте или боли в груди — не жди, жми 103/112 выше!</p>
            <button class="btn btn-outline btn-sm auth-only-control" onclick="addWater(500); showToast('💧 +500мл воды учтено + выпей жидкий Гавискон')">💧 Записать +500мл воды в трекер</button>
            <button class="btn btn-outline btn-sm" onclick="showToast('💊 Янтарная кислота 100мг + Магний 400мг')">💊 Напоминание по фарме</button>
        `;
        logSosTriggerDedup("alcohol");
    } else if (category === "drugs") {
        title.innerText = "💊 ПАВ / ВОССТАНОВЛЕНИЕ";
        title.className = "text-center text-danger";
        buttons.innerHTML = `
            <p class="text-xs text-muted text-center">Протокол (только в ясном сознании): Витамин C 300 мг + Магний глицинат 400 мг + вода маленькими глотками + тишина и покой.</p>
            <p class="text-xs text-danger font-bold text-center">🔴 При судорогах, температуре &gt; 39°C, одышке, боли в груди или потере сознания — срочно звони 103/112! Без сознания уложить на бок, воду/таблетки НЕ давать.</p>
            <button class="btn btn-outline btn-sm" onclick="showToast('🍊 Витамин C 300мг + Магний глицинат + вода')">Сбить нагрузку (памятка)</button>
            <button class="btn btn-outline btn-sm auth-only-control" onclick="addWater(500)">💧 Записать +500мл воды для детокса</button>
        `;
        logSosTriggerDedup("drugs");
    }
};

window.startSighAnimation = () => {
    window.haptic(30);
    const circle = document.getElementById("breathSighCircle");
    if (!circle) return;
    clearInterval(breathInterval);
    let step = 0;
    const tick = () => {
        if (step === 0) {
            circle.innerText = "ВДОХ 1";
            circle.style.transform = "scale(1.05)";
            circle.style.background = "var(--success)";
        } else if (step === 1) {
            circle.innerText = "ДОВДОХ";
            circle.style.transform = "scale(1.22)";
            circle.style.background = "var(--success)";
        } else {
            circle.innerText = "ВЫДОХ...";
            circle.style.transform = "scale(0.72)";
            circle.style.background = "var(--primary)";
        }
        step = (step + 1) % 3;
    };
    tick();
    breathInterval = setInterval(tick, 2000);
};

window.stopSighAnimation = () => {
    clearInterval(breathInterval);
    breathInterval = null;
    const circle = document.getElementById("breathSighCircle");
    if (circle) {
        circle.innerText = "ВЗДОХ";
        circle.style.transform = "scale(1)";
        circle.style.background = "var(--primary)";
    }
};

window.startNSDR = () => {
    window.haptic(30);
    unlockAudioCtx();
    setNativeKeepScreenOn(true);
    const display = document.getElementById("nsdrDisplay");
    if (!display) return;
    display.style.display = "block";
    nsdrEndAt = Date.now() + 15 * 60 * 1000;
    clearInterval(nsdrInterval);
    display.innerText = "15:00";

    nsdrInterval = setInterval(() => {
        const timeLeft = Math.max(0, Math.ceil((nsdrEndAt - Date.now()) / 1000));
        const m = Math.floor(timeLeft / 60);
        const s = timeLeft % 60;
        display.innerText = `${m}:${String(s).padStart(2, "0")}`;
        if (timeLeft <= 0) {
            clearInterval(nsdrInterval);
            nsdrInterval = null;
            setNativeKeepScreenOn(false);
            window.haptic([100, 80, 100]);
            playGentleChime432();
            display.innerText = "ЗАВЕРШЕНО";
            if (VaultSession.unlocked) window.logCnsRecovery();
        }
    }, 250);

    if (VaultSession.unlocked) window.logEvent("nsdr_started", {});
};

document.addEventListener("visibilitychange", () => {
    if (document.hidden) {
        if (pvtState !== "idle") {
            clearTimeout(pvtTimeout);
            pvtTimeout = null;
            pvtState = "idle";
            const btn = document.getElementById("pvtButton");
            const prog = document.getElementById("pvtProgress");
            if (btn) {
                btn.innerText = "⚡ Старт PVT Теста";
                btn.className = "btn btn-primary";
            }
            if (prog) prog.innerText = "Тест прерван (окно скрыто)";
            if (window.updatePvtBaselineUI) window.updatePvtBaselineUI();
        }
        setNativeKeepScreenOn(false);
    }
});

if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", bindPvtButton);
} else {
    bindPvtButton();
}

// --- RAM Audit & Isolated `:vault` 4 GB Stress Diagnostics (Part D + Part J) ---
window.onNativeLowMemoryTrim = (level) => {
    try {
        if (window.wipeGalleryRamCache) window.wipeGalleryRamCache();
        if (window.clearTransientPhotoPayload) window.clearTransientPhotoPayload();
        if (window.refreshRamAuditUI) window.refreshRamAuditUI();
    } catch (_) {}
    return Number(level) || 0;
};

function renderRamAuditInfo(info) {
    const box = document.getElementById("ramAuditStatusBox");
    const badge = document.getElementById("ramAuditPressureBadge");
    if (!box && !badge) return;

    if (!info || info.ok === false) {
        if (badge) {
            badge.innerText = "Веб-режим";
            badge.className = "badge text-xs";
        }
        if (box) {
            box.innerText = "Нативный RAM-аудит доступен только внутри Android APK.";
        }
        return;
    }

    const pressure = String(info.pressure || "OK");
    if (badge) {
        badge.innerText = pressure === "CRITICAL" ? "⚠️ КРИТ. RAM" : (pressure === "PRESSURE" ? "⚡ НАГРУЗКА" : "✅ НОРМА");
        badge.className = "badge text-xs " + (pressure === "CRITICAL" ? "text-danger" : (pressure === "PRESSURE" ? "text-warning" : "text-success"));
    }
    if (box) {
        const tierLabel = info.isLowRamTier ? "Профиль ≤4 ГБ ОЗУ" : "ОЗУ >4 ГБ";
        const jsThumbCount = (typeof window.getGalleryRamCacheCount === "function") ? window.getGalleryRamCacheCount() : 0;
        const vaultLine = (info.vaultBound || Number(info.vaultPid) > 0)
            ? `<div><b>Изоляция :vault:</b> PID ${info.vaultPid || "?"} (${info.isolatedPid ? "отдельный процесс" : "in-proc"}) · PSS ${info.vaultPssMb || 0} МБ · Heap ${info.vaultHeapMb || 0} МБ · Итого PSS: <b>${info.combinedPssMb || info.totalPssMb} МБ</b></div>`
            : `<div><b>Изоляция :vault:</b> ожидание bind IPC... · Итого PSS: <b>${info.totalPssMb} МБ</b></div>`;
        box.innerHTML = [
            `<div><b>Система:</b> свободно ${info.availMemMb} / ${info.totalMemMb} МБ (${info.availPct}%) · ${tierLabel}</div>`,
            `<div><b>UI-процесс (${info.mainPid || "?"}):</b> PSS ${info.totalPssMb} МБ · JVM ${info.usedHeapMb}/${info.maxHeapMb} МБ (${info.heapPct}%) · Native ${info.nativeHeapMb} МБ</div>`,
            vaultLine,
            `<div><b>Кэш / WebView:</b> ${info.cacheKb} КБ (врем. медиа: ${info.tempMediaKb} КБ, файлов: ${info.tempFileCount}) · JS превью: ${jsThumbCount}</div>`,
            `<div class="text-muted mt-1">${window.escapeHtml ? window.escapeHtml(info.hint || "") : (info.hint || "")}</div>`
        ].join("");
    }
}

window.__vtOnVaultProcessStatus = (rawStr) => {
    try {
        const info = JSON.parse(rawStr || "{}");
        if (info && info.ok) renderRamAuditInfo(info);
    } catch (_) {}
};

window.refreshRamAuditUI = () => {
    const box = document.getElementById("ramAuditStatusBox");
    const badge = document.getElementById("ramAuditPressureBadge");
    if (!box && !badge) return;
    let info = null;
    try {
        if (window.AndroidBridge && window.AndroidBridge.getRamAuditJson) {
            info = JSON.parse(window.AndroidBridge.getRamAuditJson() || "{}");
        }
    } catch (_) {}

    renderRamAuditInfo(info);
    if (info && info.ok && window.AndroidBridge && window.AndroidBridge.getVaultProcessStatusAsync) {
        window.AndroidBridge.getVaultProcessStatusAsync("__vtOnVaultProcessStatus");
    }
};

window.runRamCleanupUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (window.wipeGalleryRamCache) window.wipeGalleryRamCache();
    if (window.clearTransientPhotoPayload) window.clearTransientPhotoPayload();
    let res = null;
    try {
        if (window.AndroidBridge && window.AndroidBridge.runRamCleanupNow) {
            res = JSON.parse(window.AndroidBridge.runRamCleanupNow() || "{}");
        }
    } catch (_) {}
    window.refreshRamAuditUI();
    if (res && res.ok) {
        showToast(`🧹 RAM очищен: удалено ${res.deletedFiles || 0} врем. файлов (~${res.freedKb || 0} КБ) + кэш WebView`);
    } else {
        showToast("🧹 JS-кэш превью сброшен");
    }
};

window.__vtOn4GbStressResult = (rawStr) => {
    const btn = document.getElementById("btnRun4GbStressTest");
    const outBox = document.getElementById("ramStressResultBox");
    if (btn) {
        btn.disabled = false;
        btn.innerText = "🧪 Стресс 4 ГБ (:vault)";
    }
    let res = {};
    try {
        res = JSON.parse(rawStr || "{}");
    } catch (_) {}
    if (res.locked) {
        window.assertVaultUnlocked();
        return;
    }
    if (!outBox) return;
    outBox.style.display = "block";
    if (!res.ok) {
        outBox.innerHTML = `<div class="text-danger font-bold">❌ Стресс-тест не завершён: ${window.escapeHtml ? window.escapeHtml(res.error || "ошибка IPC") : (res.error || "ошибка IPC")}</div>`;
        return;
    }
    const pass = String(res.verdict || "").startsWith("PASS");
    const procTag = res.isolatedPid
        ? `:vault PID ${res.pid || "?"} (изолирован от UI ${res.mainPid || "?"})`
        : `in-proc PID ${res.pid || res.mainPid || "?"}`;
    outBox.innerHTML = [
        `<div class="font-bold ${pass ? "text-success" : "text-warning"}">${pass ? "✅" : "⚠️"} ${res.verdict || "DONE"} (${res.roundsPassed || 0}/3 раундов · до ${((res.maxPayloadKb || 0) / 1024).toFixed(0)} МБ)</div>`,
        `<div><b>Процесс:</b> ${procTag} · PBKDF2 40k: ${res.pbkdf2Ms || 0} мс · Всего: ${res.totalMs || 0} мс</div>`,
        `<div><b>Heap :vault:</b> ${res.beforeHeapMb || 0} → пик ${res.peakHeapMb || 0} → после GC ${res.afterHeapMb || 0} МБ (${res.freedCleanly ? "сброшено чисто" : "удержано"})</div>`,
        `<div><b>Итого PSS:</b> UI ${res.mainPssMb || 0} + :vault ${res.vaultPssMb || 0} = <b>${res.combinedPssMb || 0} МБ</b> · Свободно: ${res.availMemMb || 0} МБ (${res.pressure || "OK"})</div>`
    ].join("");
    window.refreshRamAuditUI();
    showToast(pass ? `✅ Стресс 4 ГБ (:vault) пройден за ${res.totalMs} мс` : "⚠️ Стресс-тест завершён с предупреждением");
};

window.run4GbStressTestUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const btn = document.getElementById("btnRun4GbStressTest");
    const outBox = document.getElementById("ramStressResultBox");
    if (!window.AndroidBridge || !window.AndroidBridge.run4GbStressTestAsync) {
        if (outBox) {
            outBox.style.display = "block";
            outBox.innerText = "🧪 Изолированный стресс-тест :vault доступен только внутри Android APK.";
        }
        return showToast("🧪 Доступно внутри Android APK");
    }
    if (btn) {
        btn.disabled = true;
        btn.innerText = "⏳ Идёт стресс 1→3 МБ...";
    }
    if (outBox) {
        outBox.style.display = "block";
        outBox.innerText = "⏳ Прогон PBKDF2 (40k) + GZIP + AES-256-GCM 1→2→3 МБ в :vault...";
    }
    window.AndroidBridge.run4GbStressTestAsync("__vtOn4GbStressResult");
};


