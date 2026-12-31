"use strict";

// 12-недельная программа SAB 5-в-1 + Кавальер (простой живой русский язык, без длинной резинки).
// Все старые ID (sab_*, powerball и т.д.) НЕ удаляются и остаются совместимыми для чтения логов.
(function () {
    const MEDIA_WEBP_KEYS = new Set([
        "pullup_neutral", "pullup_chinup", "pullup_wide", "pullup_scapular",
        "dips_triceps", "dips_hold", "knee_raise", "knee_raise_side", "squat_bw",
        "glute_bridge", "rdl", "lunge", "pushup", "floor_press",
        "bicep_curl", "bar_row", "plank", "cat_stretch", "forearm_stretch"
    ]);

    // Все упражнения с живыми картинками/GIF в assets/ex/ (пользовательские видео из .tankmon всегда главнее!)
    const MEDIA_ASSET_FILES = new Set([
        "pullup_narrow.gif",
        "pullup_chin.gif",
        "pullup_real.gif",
        "scap_hang.gif",
        "dip_bars.gif",
        "wall_sit.gif",
        "lsit_knee.gif",
        "walk_real.gif",
        "grip_cornix.jpg",
        "finger_extensor.jpg",
        "grip_donut.jpg",
        "gyroball.gif"
    ]);

    function deloadSets(base) {
        return Math.max(1, Math.round(Math.max(1, Number(base) || 1) * 0.6));
    }

    function monoNow() {
        return (typeof performance !== "undefined" && typeof performance.now === "function")
            ? performance.now()
            : Date.now();
    }

    // Epoch timestamp source used by all workout/exercise timers so they survive backgrounding & process kills.
    function epochNow() {
        return Date.now();
    }

    function formatHHMM(tsMs) {
        const dt = new Date(Number(tsMs) || epochNow());
        return `${String(dt.getHours()).padStart(2, "0")}:${String(dt.getMinutes()).padStart(2, "0")}`;
    }

    function getPhaseInfo(week) {
        const w = Math.max(1, Math.min(52, Number(week) || 1));
        if (w <= 2) return { code: "m1_12", label: "Месяц 1 (нед. 1–2): старт без насилия", isDeload: false };
        if (w <= 4) return { code: "m1_34", label: "Месяц 1 (нед. 3–4): закрепляем базу", isDeload: false };
        if (w === 5) return { code: "deload5", label: `Разгрузочная неделя (−40% подходов, минимум ${deloadSets(1)})`, isDeload: true };
        if (w <= 9) return { code: "m2", label: "Месяц 2 (нед. 6–9): чистые повторы и брусья", isDeload: false };
        return { code: "m3", label: "Месяц 3+ (нед. 10–12+): рост силы и объёма", isDeload: false };
    }

    function ensureState() {
        if (!window.AppState) return null;
        if (!AppState.sabProgramState || typeof AppState.sabProgramState !== "object") {
            AppState.sabProgramState = {};
        }
        const st = AppState.sabProgramState;
        if (!st.logsByDate || typeof st.logsByDate !== "object") st.logsByDate = {};
        if (!Array.isArray(st.sessionLogs)) st.sessionLogs = [];
        if (!Number.isFinite(Number(st.workoutSessionCount))) st.workoutSessionCount = 0;
        if (!st.weekdaysMigratedV1) {
            st.splitMode = "weekdays";
            st.weekdaysMigratedV1 = true;
        }
        if (st.splitMode !== "weekdays" && st.splitMode !== "four_day" && st.splitMode !== "eod") {
            st.splitMode = "weekdays";
        }
        if (!st.customMedia || typeof st.customMedia !== "object") st.customMedia = {};
        if (!st.youtubeLinks || typeof st.youtubeLinks !== "object") st.youtubeLinks = {};
        if (!st.statsPeriod) st.statsPeriod = "week";
        if (!AppState.workoutPlan || typeof AppState.workoutPlan !== "object") {
            AppState.workoutPlan = { currentWeek: 1 };
        }
        if (!Number.isFinite(Number(AppState.workoutPlan.currentWeek))) {
            AppState.workoutPlan.currentWeek = 1;
        }
        return st;
    }

    function getCurrentWeek() {
        ensureState();
        return Math.max(1, Math.min(52, Number(AppState.workoutPlan?.currentWeek) || 1));
    }

    function getPullOrderLabel() {
        const st = ensureState();
        return (Number(st?.workoutSessionCount || 0) % 2 === 0) ? "1→2→3→4" : "4→3→2→1";
    }

    function getSplitMode() {
        const st = ensureState();
        if (st?.splitMode === "eod") return "eod";
        return "weekdays";
    }

    function localEpochDayNow() {
        const d = new Date();
        const utc = Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
        return Math.floor(utc / 86400000);
    }

    function getTodayWeekdayKey(dowArg) {
        const dow = Number.isInteger(dowArg) ? dowArg : new Date().getDay();
        if (dow === 1) return "day_b";         // Понедельник — Грудь, плечи и отжимания
        if (dow === 2) return "day_c";         // Вторник — Ноги, приседания и пресс
        if (dow === 3) return "day_wed_rest";  // Среда — Отдых и лёгкая разминка
        if (dow === 4) return "day_a";         // Четверг — Спина, турник и кисти
        if (dow === 5) return "day_fri";       // Пятница — Спина, турник и кисти (добивка)
        if (dow === 6) return "day_sat_rest";  // Суббота — Отдых и разминка спины
        return "day_rest";                     // Воскресенье — Отдых и восстановление
    }

    function localEpochDayForDateStr(dayStr) {
        if (/^\d{4}-\d{2}-\d{2}$/.test(String(dayStr || ""))) {
            const p = String(dayStr).split("-").map(Number);
            const utc = Date.UTC(p[0], p[1] - 1, p[2]);
            return Math.floor(utc / 86400000);
        }
        return localEpochDayNow();
    }

    function getCycleKeyForDate(dayStr) {
        const split = getSplitMode();
        if (split === "weekdays") {
            if (/^\d{4}-\d{2}-\d{2}$/.test(String(dayStr || ""))) {
                const p = String(dayStr).split("-").map(Number);
                const dt = new Date(p[0], p[1] - 1, p[2], 12, 0, 0, 0);
                return getTodayWeekdayKey(dt.getDay());
            }
            return getTodayWeekdayKey();
        }
        let anchor = 0;
        try {
            if (window.AndroidBridge && window.AndroidBridge.getVikaCallConfigJson) {
                const parsed = JSON.parse(window.AndroidBridge.getVikaCallConfigJson() || "{}");
                anchor = Number(parsed.cycleAnchorDayEpoch) || 0;
            }
        } catch (_) {}
        const targetEpoch = localEpochDayForDateStr(dayStr);
        if (anchor <= 0) anchor = localEpochDayNow();
        const delta = targetEpoch - anchor;
        const isRest = ((delta % 2) + 2) % 2 !== 0;
        if (isRest) return "day_rest";
        const step = (((Math.floor(delta / 2)) % 3) + 3) % 3;
        return step === 0 ? "day_b" : (step === 1 ? "day_c" : "day_a");
    }

    function getTodayCycleKey() {
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        return getCycleKeyForDate(today);
    }

    function resolveInitialOpenDayKey(days, logs, todayCycleKey) {
        const validKeys = new Set((days || []).map(d => d.key));
        const activeEntries = Object.values(logs || {}).filter(e =>
            e && (e.status === "done" || e.status === "partial") && e.dayKey && validKeys.has(e.dayKey)
        );
        if (activeEntries.length > 0) {
            const latest = activeEntries.sort((a, b) => Number(b.ts || 0) - Number(a.ts || 0))[0];
            if (latest?.dayKey) return latest.dayKey;
        }
        return validKeys.has(todayCycleKey) ? todayCycleKey : (days[0]?.key || "day_b");
    }

    function buildProgramDays(week, orderLabel) {
        const ph = getPhaseInfo(week);
        const deload = ph.isDeload;
        const isM1Early = ph.code === "m1_12";
        const isM1Late = ph.code === "m1_34";
        const isM2 = ph.code === "m2";
        const isM3 = ph.code === "m3";

        const chairPositions = [
            {
                id: "kav_pos_1_top",
                title: "1. Верхняя точка (подбородок над трубой)",
                target: deload ? "1–2 раза × 3–5 с удержания" : (isM1Early ? "2 раза × 5 с" : "2–3 раза × 6–8 с"),
                timedSec: 5,
                mediaType: "asset",
                mediaFile: "pullup_narrow.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Встань на устойчивый стул, подбородок выше трубы — замри и держи. Если пока тяжело 5 секунд: слегка помогай себе носочком, стоя на стуле, снимай часть веса.",
                painSwap: "Если плечо ноет сильнее 2 из 10 — скидывай на мягкий вис или тягу к животу в наклоне с гантелями/палкой."
            },
            {
                id: "kav_pos_2_crown",
                title: "2. Голова/темя снизу у перекладины",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5 с",
                timedSec: 5,
                mediaType: "asset",
                mediaFile: "pullup_chin.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Опустись чуть ниже, чтобы темя было возле трубы, потом плавно вниз. До потолка 34 см — не дёргай головой вверх!",
                painSwap: "Болит плечо — не терпи, переключись на тягу к животу в наклоне с палкой или гантелями."
            },
            {
                id: "kav_pos_3_mid",
                title: "3. Середина (локти слегка согнуты)",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5–6 с",
                timedSec: 5,
                mediaType: "asset",
                mediaFile: "pullup_real.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Самая тяжёлая точка старта! Не болтайся как сопля — ноги чуть вперёд, пресс и жопу напряги, держи и плавно вниз.",
                painSwap: "При боли в плече > 2 из 10 — пропусти и сделай тягу к животу в наклоне."
            },
            {
                id: "kav_pos_4_scap",
                title: "4. Вис на прямых руках (плечи вниз от ушей)",
                target: deload ? "1–2 раза × 8–10 с" : (isM1Early ? "2 раза × 10–15 с" : (isM2 ? "2–3 раза × 20–30 с" : "3 раза × 30–45 с")),
                timedSec: isM3 ? 45 : (isM2 ? 25 : 15),
                mediaType: "asset",
                mediaFile: "scap_hang.gif",
                tempo: "Стандартный темп (статика / вис)",
                tempoStatic: true,
                cue: "Висишь на прямых руках, плечи опускаешь вниз от ушей и сводишь лопатки — держи, потом мягко отпускаешь.",
                painSwap: "Тянет плечо — слегка подставь ноги на стул и сними часть веса."
            }
        ];
        const orderedChair = orderLabel === "4→3→2→1" ? [...chairPositions].reverse() : chairPositions;

        const dailySquatEx = {
            id: "kav_old_squat_3313",
            altMediaId: "squat_neumyvakin",
            title: "Приседания (Неумывакин-гибрид · каждый день)",
            target: deload ? "2×8 плавно (каждый день, по самочувствию)" : (isM1Early ? "3×10 до колен (каждый день)" : (isM1Late ? "4×10 (каждый день)" : "5×10–12 (каждый день)")),
            timedSec: 0,
            mediaType: "webp",
            mediaKey: "squat_bw",
            tempo: "Вниз медленно 3 с · вверх быстро 1 с (без отскоков и раскачки)",
            tempoStatic: false,
            cue: "Выполнимо каждый день! Стопы вместе, руки на опоре на уровне пупка, отклон назад, голени вперёд не уходят. Темп: вниз 3 с медленно, вверх 1 с быстро, без отскоков.",
            painSwap: "Ноет колено или мало сил — уменьшай глубину и темп, держись за опору."
        };

        const dailyJeffJointsEx = {
            id: "kav_daily_jeff_joints",
            title: "Джефф: суглобы (каждый день)",
            target: "5–10 мин (мобильность и суставы)",
            timedSec: 600,
            mediaType: "custom_only",
            tempo: "Стандартный темп (мобильность и дыхание)",
            tempoStatic: true,
            cue: "Утренняя разминка суставов по Джеффу (5–10 мин). Можно прикрепить своё видео/GIF или сохранить ссылку на YouTube ниже.",
            painSwap: "Тянет плечо или сустав — уменьшай амплитуду, без рывков."
        };

        const dailyJeffScoliosisEx = {
            id: "kav_daily_jeff_scoliosis",
            title: "Джефф: сколиоз / гиперлордоз (каждый день)",
            target: "~10 мин (выравнивание спины и таза)",
            timedSec: 600,
            mediaType: "custom_only",
            tempo: "Стандартный темп (контроль осанки)",
            tempoStatic: true,
            cue: "Корректирующий комплекс Джеффа против сколиоза и гиперлордоза (~10 мин). Сохрани ссылку на ролик YouTube или прикрепи видео/GIF.",
            painSwap: "Тянет поясницу или плечо — снижай амплитуду и делай мягко."
        };

        const dailyJeffAbsEx = {
            id: "kav_daily_jeff_abs",
            title: "Джефф: пресс (каждый день)",
            target: "10 мин (отдельный блок, опционально)",
            timedSec: 600,
            mediaType: "custom_only",
            tempo: "Стандартный темп (без рывков шеей)",
            tempoStatic: true,
            cue: "Отдельный блок на пресс по Джеффу (после 10 мин перерыва). Можно пропустить, если корпус уже устал от сколиоз-блока.",
            painSwap: "Тянет поясницу или шею — уменьшай амплитуду или отмечай пропуск."
        };

        const dailyJeffExercises = [dailyJeffJointsEx, dailyJeffScoliosisEx, dailyJeffAbsEx];

        const dailyMoriartyEx = {
            id: "kav_daily_moriarty",
            title: "Мориарти: дыхание и медитация (каждый день)",
            target: "3–4 раунда (круги и добавку времени записывай сам ниже)",
            timedSec: 600,
            mediaType: "custom_only",
            tempo: "Стандартный темп · 30–40 вдох (100%/75%) → задержка → вдох 15 с",
            tempoStatic: true,
            cue: "1) 30–40 мощных вдохов (100%) и пассивных выдохов (~75%). 2) Задержка на выдохе до сильного позыва (ориентир 1–3 мин). 3) Полный вдох + 15 с (мягко сжать корпус и тазовое дно). 4) 3–4 раунда (по желанию повтор со 2-го). Сколько кругов и +сек/+мин к раунду — записывай сам в трекере ниже. Видео/GIF до 60 сек.",
            painSwap: "Строго лёжа или сидя! Никогда стоя, в воде или за рулём. Сильно кружится голова — дыши спокойно без задержек."
        };

        const dayAExercises = [
            dailySquatEx,
            ...dailyJeffExercises,
            dailyMoriartyEx,
            ...orderedChair,
            {
                id: "kav_pullup_par_17",
                title: "Узкий хват за 2 внутренние ручки (ладони друг к другу)",
                target: deload ? "2×1–2 без отказа" : (isM1Early ? "2–3×1–3 чистых или медленно вниз 2×4–5 с" : (isM1Late ? "3×2–3 без отказа" : (isM2 ? "4×2–3 чистых" : "5–6×2–4 (можно по чуть-чуть в течение дня)"))),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_neutral",
                tempo: "Подъём быстро 1 с · опускание медленно 3–4 с · без раскачки",
                tempoStatic: false,
                cue: "Старт со стула без прыжка! Грудь к трубе, локти примерно под 45°, медленно опускайся вниз 3–4 с, не падай камнем.",
                painSwap: "Болит плечо — меняй на медленное опускание с опорой носочком на стул или тягу к животу в наклоне."
            },
            {
                id: "kav_pullup_chinup",
                title: "Подтягивания обратным хватом на бицепс (ладони к себе)",
                target: deload ? "1×1–2 легко" : (isM1Early ? "2×1–2 (или медленно вниз 4 с)" : (isM2 ? "2–3×2–3 чистых" : "3×3–4 чистых")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_chinup",
                tempo: "Подъём быстро 1 с · опускание медленно 3–4 с · без рывков",
                tempoStatic: false,
                cue: "Ноги чуть вперёд, пресс и жопу напряги. Плечи от ушей вниз, подбородок спокойно выше трубы, вниз медленно 3–4 с.",
                painSwap: "Тянет плечо — замени на сгибания с гантелями на бицепс."
            },
            ...(isM3 ? [{
                id: "kav_pullup_wide_92",
                title: "Широкий хват 92 см (открыт только при 0 боли)",
                target: deload ? "1×2 легко" : "2×2–3 чистых",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_wide",
                tempo: "Подъём быстро 1 с · опускание медленно 3–4 с · без раскачки",
                tempoStatic: false,
                cue: "Только если плечо вообще не ноет! Запас до потолка 34 см — не дёргай головой вверх.",
                painSwap: "Малейшая боль в плече — сразу обратно на узкий хват 17 см!"
            }] : []),
            {
                id: "kav_old_bar_row",
                title: "Тяга к животу в наклоне (с гантелями, штангой или палкой)",
                target: deload ? "1×10 легко" : "2×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "bar_row",
                tempo: "Подъём быстро 1 с · опускание медленно 3–4 с · пауза внизу 1 с",
                tempoStatic: false,
                cue: "Спина ровная, тяни гантели/штангу или палку к животу быстро 1 с, опускай медленно 3–4 с, не дёргай поясницей.",
                painSwap: "Бережёшь спину — делай с лёгкой палкой без веса."
            },
            ...(isM2 || isM3 ? [{
                id: "kav_forearm_bar",
                title: "Предплечья на турнике (укрепление хвата)",
                target: deload ? "1×15 с" : "2×20–30 с",
                timedSec: 25,
                mediaType: "asset",
                mediaFile: "scap_hang.gif",
                tempo: "Стандартный темп (статика / вис)",
                tempoStatic: true,
                cue: "Сжимай перекладину всей ладонью с мизинцем. Ставь строго в самом конце тяги!",
                painSwap: "Устали кисти — скидывай на резинку-паутинку."
            }] : []),
            {
                id: "kav_old_bicep_curl",
                title: "Сгибания рук с гантелями стоя (бицепс)",
                target: deload ? "1×10" : "2×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "bicep_curl",
                tempo: "Вверх быстро 1 с · вниз медленно 3–4 с · пауза внизу 1 с",
                tempoStatic: false,
                cue: "Локти прижаты к бокам, не раскачивай корпус. Подъём быстро 1 с, опускай медленно 3–4 с, внизу пауза 1 с без отскока.",
                painSwap: "При усталости рук просто пропусти."
            },
            {
                id: "kav_grip_cornix",
                title: "Хват (строго в конце!): кистевой эспандер Корникс ~32 кг",
                target: deload ? "1×12 на руку" : "2×15–20 на руку (1-2-3)",
                timedSec: 0,
                mediaType: "asset",
                mediaFile: "grip_cornix.jpg",
                tempo: "Стандартный темп (кистевой эспандер)",
                tempoStatic: true,
                cue: "Делай только после турника! Правая рука чуть легче, без боли в костяшках.",
                painSwap: "Ноет кисть — снизь усилие или отдохни."
            },
            {
                id: "kav_grip_extensor",
                title: "Хват (в конце): резинка-паутинка (разгибание пальцев)",
                target: deload ? "2×15" : "3×20–25 на руку",
                timedSec: 0,
                mediaType: "asset",
                mediaFile: "finger_extensor.jpg",
                tempo: "Стандартный темп (разгибатели кисти)",
                tempoStatic: true,
                cue: "Широко раскрывай пальцы (короткая мини-резинка на пальцы тоже подходит), потом плавно своди.",
                painSwap: "Безопасное движение — просто уменьши число повторов."
            },
            {
                id: "kav_grip_donut",
                title: "Хват (в конце): кольцо-пончик ~30 кг (замри и держи)",
                target: deload ? "2×15 с" : "3×20–30 с (≤2 раз в неделю)",
                timedSec: 25,
                mediaType: "asset",
                mediaFile: "grip_donut.jpg",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Сжал и просто замри и держи. Не жми максимум каждый день — давай связкам 2–3 дня отдыха.",
                painSwap: "Тянет предплечье — оставь только паутинку."
            },
            ...(isM3 ? [{
                id: "kav_grip_bp_iso",
                title: "Хват для давления: Корникс ~10 кг (замри и держи)",
                target: "4×2 мин по очереди (3 р/нед после замеров)",
                timedSec: 120,
                mediaType: "asset",
                mediaFile: "grip_cornix.jpg",
                tempo: "Стандартный темп (изометрия / статика)",
                tempoStatic: true,
                cue: "Мягкое усилие ~30% (10 кг). Дыши ровно, не задерживай дыхание!",
                painSwap: "Устала кисть — сократи до 60–90 с."
            }] : []),
            {
                id: "kav_grip_gyro",
                title: "Хват (самый финал): шар-гиробол",
                target: deload ? "2×45 с" : "3×60–90 с на руку",
                timedSec: 60,
                mediaType: "asset",
                mediaFile: "gyroball.gif",
                tempo: "Стандартный темп (статика / непрерывное вращение)",
                tempoStatic: true,
                cue: "Крути кистью по кругу в самом конце тренировки, когда турник уже закрыт!",
                painSwap: "Жжёт кисть раньше времени — останови секундомер и запиши факт."
            },
            {
                id: "kav_forearm_stretch",
                title: "Заминка: растяжка кистей и предплечий на полу",
                target: "2×20–30 с мягко",
                timedSec: 25,
                mediaType: "webp",
                mediaKey: "forearm_stretch",
                tempo: "Стандартный темп (статика / растяжка)",
                tempoStatic: true,
                cue: "Встань на колени, ладони на пол пальцами к себе и чуть отклонись назад — сними забитость с предплечий.",
                painSwap: "Не дави сильно — должна быть приятная тяга без боли."
            }
        ];

        const dayBExercises = [
            dailySquatEx,
            ...dailyJeffExercises,
            dailyMoriartyEx,
            {
                id: "kav_old_pushup",
                title: "Отжимания от пола",
                target: deload ? "2×8–10 легко" : (isM1Early ? "3×10–12" : "3–4×12–15"),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pushup",
                tempo: "Вниз медленно 3–4 с · пауза внизу 1 с · вверх быстро 1 с",
                tempoStatic: false,
                cue: "Локти под ~45° к корпусу, не разводи в стороны! Тело прямое, пресс напряжён. Опускайся 3–4 с, пауза 1 с внизу, выжми быстро за 1 с без отскоков.",
                painSwap: "Болит плечо — ставь руки на диван/стол выше, так легче."
            },
            {
                id: "kav_old_floor_press",
                title: "Жим гантелей лёжа на полу (или штанги)",
                target: deload ? "2×8 легко" : "3×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "floor_press",
                tempo: "Вниз медленно 3–4 с · пауза внизу 1 с · вверх быстро 1 с",
                tempoStatic: false,
                cue: "Локти ~45°, пол ограничивает глубину и бережёт плечи. Опускай медленно 3–4 с, подъём быстро 1 с без рывков!",
                painSwap: "Любой прострел в плече — снижай вес."
            },
            {
                id: "kav_dip_hold",
                title: "Упор на брусьях (просто замри и держи)",
                target: deload ? "2×10–15 с" : (isM1Early ? "2–3×15–20 с" : "3×25–35 с"),
                timedSec: 20,
                mediaType: "asset",
                mediaFile: "dip_bars.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Брусья 60 см. Плечи опусти от ушей, шею не втягивай, корпус плотный — замри и держи.",
                painSwap: "Если даже в упоре больно — убери брусья, делай жим на полу."
            },
            ...(!isM1Early ? [{
                id: "kav_dip_90_opt",
                title: "Отжимания на брусьях (до 90° в локте, если 0 боли)",
                target: deload ? "1–2×4 легко" : (isM1Late ? "2×5–6 (0 боли)" : (isM2 ? "3×6–8 (0 боли)" : "3–4×6–10 (0 боли)")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "dips_triceps",
                tempo: "Вниз медленно 3–4 с · пауза 1 с · вверх быстро 1 с",
                tempoStatic: false,
                cue: "Локти ближе к телу, не проваливайся глуже прямого угла! Никогда не делай обратные отжимания от дивана.",
                painSwap: "Боль в плече > 2 из 10 — сразу стоп! Замени на упор (замри и держи) или жим на полу."
            }] : []),
            {
                id: "kav_old_dips_hold_fallback",
                title: "Запасной упор на брусьях (плечи вниз)",
                target: "2×15 с",
                timedSec: 15,
                mediaType: "webp",
                mediaKey: "dips_hold",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Делай только если плечи спокойны. Дыши ровно, без дрожи и перенапряжения.",
                painSwap: "При боли > 2/10 — полностью пропускай без потери серии."
            }
        ];

        const dayCExercises = [
            dailySquatEx,
            ...dailyJeffExercises,
            dailyMoriartyEx,
            {
                id: "kav_old_glute_bridge",
                title: "Подъём таза лёжа на полу",
                target: deload ? "2×10" : "3×12–15",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "glute_bridge",
                tempo: "Стандартный темп (подъём 1–2 с · сжатие 2 с · плавно вниз)",
                tempoStatic: true,
                cue: "Ложишься на спину, ноги согнуты, поднимаешь жопу вверх и сжимаешь на 2 секунды. Короткую мини-резинку можно надеть выше колен.",
                painSwap: "Удобнее двумя ногами — не лезь на одну."
            },
            {
                id: "kav_old_rdl",
                title: "Наклон с гантелями (ровная спина)",
                target: deload ? "2×8 легко" : "3×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "rdl",
                tempo: "Вниз медленно 3–4 с · пауза 1 с · вверх быстро 1 с",
                tempoStatic: false,
                cue: "Чуть согнул колени, зад назад, наклон с гантелями или штангой с прямой спиной 3–4 с вниз, подъём быстро 1 с без рывков — качает заднюю часть ног и поясницу.",
                painSwap: "Поясница устала — снижай вес до нуля или замени на подъём таза лёжа на полу."
            },
            {
                id: "kav_old_lunge",
                title: "Выпады на месте",
                target: deload ? "1×8 на ногу" : "2×8–10 на ногу",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "lunge",
                tempo: "Вниз медленно 3 с · пауза 1 с · вверх быстро 1 с",
                tempoStatic: false,
                cue: "Шаг спокойный, корпус прямой, колено задней ноги не бей об пол. Вниз 3 с, вверх 1 с без отскоков.",
                painSwap: "Тянет колено — замени на стульчик у стены."
            },
            {
                id: "kav_old_wall_sit",
                title: "Стульчик у стены",
                target: deload ? "2×20 с" : "3×30–45 с",
                timedSec: 30,
                mediaType: "asset",
                mediaFile: "wall_sit.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Спина плотно прижата к стене, колени ~90°, просто замри и держи.",
                painSwap: "Если тяжело — присядь чуть выше."
            },
            {
                id: "kav_abs_dumbbell_floor",
                title: "Пресс лёжа с гантелями",
                target: deload ? "2×10 легко" : "3×12–15",
                timedSec: 0,
                mediaType: "custom_only",
                tempo: "Подъём 1–2 с · вниз медленно 2–3 с (без рывков и махов)",
                tempoStatic: false,
                cue: "Гантели на груди или за головой без рывков! Поднимайся плавно 1–2 с на выдохе, опускайся медленно 2–3 с, поясница прижата, без махов.",
                painSwap: "Тянет поясницу — убери гантели или сократи амплитуду."
            },
            {
                id: "kav_knee_raise",
                title: "Подъём согнутых коленей в упоре на SAB",
                target: deload ? "2×6 легко" : (isM1Early ? "2–3×8–10" : "3×10–12"),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "knee_raise",
                tempo: "Подъём 1–2 с · вниз медленно 2–3 с (без рывков и махов)",
                tempoStatic: false,
                cue: "Подкрути таз вперёд, как будто задницу под себя поджимаешь, не просто ногами махай! Плечи держи вниз.",
                painSwap: "Безопаснее прямых ног на полу, пока нет снимка спины."
            },
            ...(isM2 || isM3 ? [{
                id: "kav_knee_raise_side",
                title: "Колени влево-вправо (боковой пресс)",
                target: deload ? "1×6 на сторону" : "2×8 на сторону",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "knee_raise_side",
                tempo: "Подъём 1–2 с · вниз медленно 2–3 с (без раскачки)",
                tempoStatic: false,
                cue: "Плавно подкручивай таз вбок, без раскачки как маятник.",
                painSwap: "Отдаёт в поясницу — вернись к обычному подъёму коленей."
            }, {
                id: "kav_lsit_bent",
                title: "Колени на весу в упоре (пресс)",
                target: deload ? "1×10 с" : "2×12–20 с",
                timedSec: 15,
                mediaType: "asset",
                mediaFile: "lsit_knee.gif",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Подкрути таз вперёд, колени подтяни и держи на весу, поясницу не прогибай.",
                painSwap: "Держи столько, сколько выходит без боли в спине."
            }] : []),
            {
                id: "kav_old_plank",
                title: "Планка на локтях",
                target: deload ? "2×20 с" : "3×30–45 с",
                timedSec: 35,
                mediaType: "webp",
                mediaKey: "plank",
                tempo: "Стандартный темп (статика / удержание)",
                tempoStatic: true,
                cue: "Пресс и жопу напряги, поясницу не проваливай — замри и держи.",
                painSwap: "Устали плечи — стань на колени."
            },
            {
                id: "kav_old_cat_stretch",
                title: "Прогиб спины на четвереньках",
                target: "1–2×10 плавных волн",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "cat_stretch",
                tempo: "Стандартный темп (мобильность / плавные волны)",
                tempoStatic: true,
                cue: "Встал на ладони и колени: выгнул спину горбом вверх, потом мягко прогнул вниз. Без резких хрустов!",
                painSwap: "Делай в самой комфортной амплитуде."
            }
        ];

        const dayRestExercises = [
            dailySquatEx,
            ...dailyJeffExercises,
            dailyMoriartyEx,
            {
                id: "kav_rest_walk",
                title: "Спокойная ходьба 15 минут + сон и белок",
                target: "15 мин пешком",
                timedSec: 900,
                mediaType: "asset",
                mediaFile: "walk_real.gif",
                tempo: "Стандартный спокойный темп (восстановление)",
                tempoStatic: true,
                cue: "Сегодня законный отдых! Не лезь на турник, лучше выспись, добери белок и разомни ноги ходьбой.",
                painSwap: "Нет сил идти далеко — просто потянись дома и попей воды."
            },
            {
                id: "kav_rest_posture",
                title: "Прогиб спины на четвереньках + лёгкая осанка",
                target: "5 минут спокойно",
                timedSec: 300,
                mediaType: "webp",
                mediaKey: "cat_stretch",
                tempo: "Стандартный спокойный темп (мобильность)",
                tempoStatic: true,
                cue: "Встал на ладони и колени: выгнул спину горбом вверх, потом мягко прогнул вниз.",
                painSwap: "Отдыхай с чистой совестью."
            }
        ];

        return [
            { key: "day_b", title: "Понедельник — Грудь, плечи и отжимания", subtitle: "приседания 3с↓/1с↑ · отжимания · жим на полу · упор на брусьях", exercises: dayBExercises },
            { key: "day_c", title: "Вторник — Ноги, приседания и пресс", subtitle: "приседания 3с↓/1с↑ · пресс лёжа с гантелями · подъём таза · стульчик", exercises: dayCExercises },
            { key: "day_wed_rest", title: "Среда — Отдых + приседания 3-3-1-3", subtitle: "приседания 3-3-1-3 (3с↓/1с↑) · сон · белок 125–150 г · ходьба 15 минут", exercises: dayRestExercises },
            { key: "day_a", title: `Четверг — Спина, турник и кисти (${orderLabel})`, subtitle: "приседания 3с↓/1с↑ · турник (негатив 3–4с) · бицепс стоя · кисти", exercises: dayAExercises },
            { key: "day_fri", title: `Пятница — Спина, турник и кисти (добивка, ${orderLabel})`, subtitle: "приседания 3с↓/1с↑ · турник / тяга / бицепс (негатив 3–4с)", exercises: dayAExercises },
            { key: "day_sat_rest", title: "Суббота — Отдых, разминка и приседания", subtitle: "приседания 3с↓/1с↑ · прогиб спины на четвереньках · лёгкая ходьба", exercises: dayRestExercises },
            { key: "day_rest", title: "Воскресенье — Отдых + приседания", subtitle: "приседания 3с↓/1с↑ · сон · белок · замер талии · восстановление связок", exercises: dayRestExercises }
        ];
    }

    let openDayKey = null;
    let openExKey = null;
    let frameToggle = false;
    let frameTimerId = null;

    const ACTIVE_SESSION_LS_KEY = "tank_active_workout_session_v1";

    let workoutSwRunning = false;
    let workoutSwPaused = false;
    let workoutSwStartMs = 0;      // epoch ms when current running segment started
    let workoutSwElapsedMs = 0;    // accumulated ms prior to current running segment
    let workoutSwTickId = null;
    let workoutSessionId = "";
    let workoutSessionStartedAtMs = 0;
    let workoutSessionDayKey = "";
    let workoutSessionDayTitle = "";
    let workoutSessionExercises = [];
    let recoveredPendingSession = null;

    let exSwRunningId = null;
    let exSwOwnerId = null;        // keeps last stopped exercise time visible until switched
    let exSwStartMs = 0;           // epoch ms when exercise timer started
    let exSwElapsedSec = 0;
    let exSwTargetSec = 0;
    let exSwTickId = null;

    function formatClock(secTotal) {
        const s = Math.max(0, Math.floor(secTotal));
        const h = Math.floor(s / 3600);
        const mm = String(Math.floor((s % 3600) / 60)).padStart(2, "0");
        const ss = String(s % 60).padStart(2, "0");
        return h > 0 ? `${h}:${mm}:${ss}` : `${mm}:${ss}`;
    }

    function stopFrameAnimation() {
        if (frameTimerId) {
            clearInterval(frameTimerId);
            frameTimerId = null;
        }
    }

    function startFrameAnimationForOpenCard() {
        stopFrameAnimation();
        if (!openExKey) return;
        const img = document.getElementById("sabActiveFrameImg");
        if (!img) return;
        const k = img.getAttribute("data-webp-key");
        if (!k || !MEDIA_WEBP_KEYS.has(k)) return;
        frameToggle = false;
        frameTimerId = setInterval(() => {
            const cur = document.getElementById("sabActiveFrameImg");
            if (!cur || window.activeModuleId !== "workout") {
                stopFrameAnimation();
                return;
            }
            frameToggle = !frameToggle;
            cur.src = `ex/${k}_${frameToggle ? 1 : 0}.webp`;
        }, 1150);
    }

    function stopExStopwatch() {
        if (exSwTickId) {
            clearInterval(exSwTickId);
            exSwTickId = null;
        }
        exSwRunningId = null;
    }

    function resolveExerciseMediaEntry(ex) {
        const candidates = [ex.id, ex.altMediaId].filter(Boolean);
        let customUrl = "";
        let customOwnerId = "";
        try {
            if (window.AndroidBridge && window.AndroidBridge.hasExerciseMedia) {
                for (const cid of candidates) {
                    if (window.AndroidBridge.hasExerciseMedia(cid)) {
                        const u = window.AndroidBridge.getExerciseMediaUrl(cid) || "";
                        if (u) {
                            customUrl = u;
                            customOwnerId = cid;
                            break;
                        }
                    }
                }
            }
        } catch (_) {}
        return {
            customUrl,
            customOwnerId: customOwnerId || ex.altMediaId || ex.id
        };
    }

    function renderMediaHtml(ex) {
        const { customUrl, customOwnerId } = resolveExerciseMediaEntry(ex);

        let mediaInner = "";
        let badgeTxt = "";
        if (customUrl) {
            const isVideo = /\.(mp4|webm|mov|m4v)(\?|$)/i.test(customUrl);
            mediaInner = isVideo
                ? `<video src="${escapeHtml(customUrl)}" autoplay loop muted playsinline controls class="sab-media-img"></video>`
                : `<img src="${escapeHtml(customUrl)}" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = isVideo ? "Своё видео (в .tankmon)" : "Свой файл (в .tankmon)";
        } else if (ex.mediaType === "webp" && MEDIA_WEBP_KEYS.has(ex.mediaKey)) {
            mediaInner = `<img id="sabActiveFrameImg" data-webp-key="${escapeHtml(ex.mediaKey)}" src="ex/${escapeHtml(ex.mediaKey)}_0.webp" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = "Анимация 2 кадра (можно свой файл)";
        } else if (ex.mediaType === "asset" && ex.mediaFile && MEDIA_ASSET_FILES.has(ex.mediaFile)) {
            mediaInner = `<img src="ex/${escapeHtml(ex.mediaFile)}" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = /\.gif$/i.test(ex.mediaFile) ? "Гиф-показ (можно свой файл)" : "Фото-показ (можно свой файл)";
        } else {
            mediaInner = `<div class="text-xs text-muted" style="padding:14px; text-align:center;">🎬 Прикрепи своё видео или GIF (до 60 сек / 100 МБ) кнопкой ниже</div>`;
            badgeTxt = "Своё видео/GIF (до 60 сек · в .tankmon)";
        }

        const hasCustom = Boolean(customUrl);
        return `
            <div class="sab-media-box">
                <div class="sab-media-stage">${mediaInner}</div>
                <div class="sab-media-foot">
                    <span class="text-xs text-muted">${badgeTxt}</span>
                    <div class="flex gap-1">
                        <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabPickCustomMedia('${escapeHtml(customOwnerId)}')">📎 Свой файл</button>
                        ${hasCustom ? `<button type="button" class="btn btn-danger btn-xs sab-touch-btn" onclick="sabClearCustomMedia('${escapeHtml(customOwnerId)}')" aria-label="Сбросить свой файл">✕</button>` : ""}
                    </div>
                </div>
            </div>
        `;
    }

    let sabSelectedLogDay = "";

    window.getSelectedSabLogDay = () => {
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        if (/^\d{4}-\d{2}-\d{2}$/.test(sabSelectedLogDay)) return sabSelectedLogDay;
        const quickDate = String(document.getElementById("workoutLogDateInput")?.value || "").trim();
        if (/^\d{4}-\d{2}-\d{2}$/.test(quickDate)) return quickDate;
        return today;
    };

    window.sabSetLogDate = (dayVal) => {
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const clean = String(dayVal || "").trim();
        if (clean === "yesterday") {
            sabSelectedLogDay = window.addDaysToDayKey ? window.addDaysToDayKey(today, -1) : today;
        } else if (clean === "today" || !/^\d{4}-\d{2}-\d{2}$/.test(clean) || clean === today) {
            sabSelectedLogDay = "";
        } else {
            sabSelectedLogDay = clean;
        }
        const targetDay = window.getSelectedSabLogDay();
        openDayKey = getCycleKeyForDate(targetDay);
        openExKey = null;
        window.renderSabProgramUI();
    };

    function getLogsMapForDate(dayKey, create = true) {
        const st = ensureState();
        if (!st) return {};
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const day = /^\d{4}-\d{2}-\d{2}$/.test(String(dayKey || "")) ? String(dayKey) : today;
        if (!st.logsByDate[day] || typeof st.logsByDate[day] !== "object") {
            if (!create) return {};
            st.logsByDate[day] = {};
        }
        return st.logsByDate[day];
    }

    function getTodayLogsMap() {
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        return getLogsMapForDate(today, true);
    }

    function statusPillHtml(entry) {
        if (!entry || !entry.status) return `<span class="sab-pill sab-pill-empty">ожидает</span>`;
        if (entry.status === "done") return `<span class="sab-pill sab-pill-done">✓ сделано</span>`;
        if (entry.status === "partial") return `<span class="sab-pill sab-pill-part">≈ частично</span>`;
        if (entry.status === "skipped") return `<span class="sab-pill sab-pill-skip">⏭ пропущено</span>`;
        return `<span class="sab-pill sab-pill-empty">ожидает</span>`;
    }

    function computeLiveWorkoutSec() {
        const extra = workoutSwRunning ? Math.max(0, epochNow() - workoutSwStartMs) : 0;
        return Math.max(0, (workoutSwElapsedMs + extra) / 1000);
    }

    function computeLiveExSec(forExId) {
        if (forExId && exSwRunningId !== forExId) return 0;
        const extra = (exSwRunningId && exSwStartMs > 0)
            ? Math.max(0, Math.round((epochNow() - exSwStartMs) / 1000))
            : 0;
        return Math.max(0, exSwElapsedSec + extra);
    }

    function buildActiveSessionPayload(activeFlag = true) {
        const now = epochNow();
        const curDay = workoutSessionDayKey || openDayKey || getTodayCycleKey();
        const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
        const dObj = days.find(d => d.key === curDay);
        const curExObj = dObj && openExKey ? dObj.exercises.find(e => e.id === openExKey) : null;
        return {
            active: Boolean(activeFlag),
            sessionId: workoutSessionId || ("sess_" + now.toString(36)),
            dayKey: curDay,
            dayTitle: workoutSessionDayTitle || (dObj ? dObj.title : curDay),
            startedAtMs: workoutSessionStartedAtMs || now,
            segmentStartMs: workoutSwRunning ? workoutSwStartMs : 0,
            pausedElapsedMs: Math.max(0, Math.round(workoutSwElapsedMs)),
            isPaused: Boolean(workoutSwPaused || !workoutSwRunning),
            currentExId: openExKey || "",
            currentExName: curExObj ? curExObj.title : "",
            currentSet: workoutSessionExercises.length,
            currentRep: 0,
            exRunning: Boolean(exSwRunningId),
            exStartedAtMs: exSwRunningId ? exSwStartMs : 0,
            exElapsedSec: Math.max(0, Math.round(exSwElapsedSec)),
            exTargetSec: Math.max(0, Math.round(exSwTargetSec)),
            exercises: Array.isArray(workoutSessionExercises) ? workoutSessionExercises.slice(-80) : [],
            updatedAtMs: now,
            stopRequested: false
        };
    }

    function persistActiveSession(notifyService = true) {
        if (!workoutSwRunning && !workoutSwPaused) return;
        const payload = buildActiveSessionPayload(true);
        const json = JSON.stringify(payload);
        try {
            if (typeof localStorage !== "undefined") {
                localStorage.setItem(ACTIVE_SESSION_LS_KEY, json);
            }
        } catch (_) {}
        if (notifyService) {
            try {
                if (window.AndroidBridge && window.AndroidBridge.updateWorkoutTimerState) {
                    window.AndroidBridge.updateWorkoutTimerState(json);
                }
            } catch (_) {}
        }
    }

    function readPersistedActiveSession() {
        let raw = "";
        try {
            if (window.AndroidBridge && window.AndroidBridge.getActiveWorkoutTimerStateJson) {
                raw = window.AndroidBridge.getActiveWorkoutTimerStateJson() || "";
            }
        } catch (_) {}
        if (!raw) {
            try {
                if (typeof localStorage !== "undefined") {
                    raw = localStorage.getItem(ACTIVE_SESSION_LS_KEY) || "";
                }
            } catch (_) {}
        }
        if (!raw) return null;
        try {
            const o = JSON.parse(raw);
            if (!o || !o.active || Number(o.startedAtMs || 0) <= 0) return null;
            return o;
        } catch (_) {
            return null;
        }
    }

    function clearPersistedActiveSession() {
        try {
            if (typeof localStorage !== "undefined") {
                localStorage.removeItem(ACTIVE_SESSION_LS_KEY);
            }
        } catch (_) {}
        try {
            if (window.AndroidBridge && window.AndroidBridge.stopWorkoutTimerService) {
                window.AndroidBridge.stopWorkoutTimerService();
            }
        } catch (_) {}
    }

    function applySessionSnapshotToRam(snap) {
        if (!snap || !snap.active) return;
        workoutSessionId = String(snap.sessionId || ("sess_" + epochNow().toString(36)));
        workoutSessionStartedAtMs = Number(snap.startedAtMs) || epochNow();
        workoutSessionDayKey = String(snap.dayKey || "");
        workoutSessionDayTitle = String(snap.dayTitle || "");
        workoutSwElapsedMs = Math.max(0, Number(snap.pausedElapsedMs) || 0);
        workoutSwPaused = Boolean(snap.isPaused);
        workoutSwRunning = !workoutSwPaused;
        workoutSwStartMs = workoutSwRunning ? (Number(snap.segmentStartMs) || workoutSessionStartedAtMs) : 0;
        workoutSessionExercises = Array.isArray(snap.exercises) ? snap.exercises.slice(-80) : [];
        if (snap.dayKey) openDayKey = snap.dayKey;
        if (snap.currentExId) openExKey = snap.currentExId;
        if (snap.exRunning && snap.currentExId && Number(snap.exStartedAtMs) > 0) {
            exSwRunningId = snap.currentExId;
            exSwOwnerId = snap.currentExId;
            exSwStartMs = Number(snap.exStartedAtMs);
            exSwElapsedSec = Math.max(0, Number(snap.exElapsedSec) || 0);
            exSwTargetSec = Math.max(0, Number(snap.exTargetSec) || 0);
        } else if (snap.currentExId && Number(snap.exElapsedSec) > 0) {
            exSwRunningId = null;
            exSwOwnerId = snap.currentExId;
            exSwStartMs = 0;
            exSwElapsedSec = Math.max(0, Number(snap.exElapsedSec) || 0);
        }
    }

    function startGlobalTickIfNeeded() {
        if (workoutSwRunning && !workoutSwTickId) {
            workoutSwTickId = setInterval(updateGlobalStopwatchDom, 500);
        }
    }

    function startExTickIfNeeded() {
        if (!exSwRunningId || exSwTickId) return;
        const id = exSwRunningId;
        exSwTickId = setInterval(() => {
            if (exSwRunningId !== id) {
                clearInterval(exSwTickId);
                exSwTickId = null;
                return;
            }
            const live = computeLiveExSec(id);
            const c = document.getElementById(`sabExSwClock_${id}`);
            if (c) c.textContent = formatClock(live);
            const cp = document.getElementById(`sabExSwCopy_${id}`);
            if (cp) cp.textContent = `Вписать ${live} с`;
        }, 500);
    }

    function updateGlobalStopwatchDom() {
        const el = document.getElementById("sabGlobalSwClock");
        const metaEl = document.getElementById("sabGlobalSwMeta");
        const btn = document.getElementById("sabGlobalSwBtn");
        const pauseBtn = document.getElementById("sabGlobalSwPauseBtn");
        const totalSec = computeLiveWorkoutSec();
        if (el) el.textContent = formatClock(totalSec);
        if (metaEl) {
            if (workoutSwRunning || workoutSwPaused) {
                const stTxt = formatHHMM(workoutSessionStartedAtMs);
                metaEl.textContent = workoutSwPaused
                    ? `Пауза · старт в ${stTxt}`
                    : `Идёт · старт в ${stTxt} (фон/экран защищены)`;
            } else {
                metaEl.textContent = "Общий секундомер";
            }
        }
        if (btn) {
            btn.textContent = (workoutSwRunning || workoutSwPaused) ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку";
            btn.className = (workoutSwRunning || workoutSwPaused) ? "btn btn-danger btn-sm sab-touch-btn" : "btn btn-success btn-sm sab-touch-btn";
        }
        if (pauseBtn) {
            pauseBtn.style.display = (workoutSwRunning || workoutSwPaused) ? "inline-flex" : "none";
            pauseBtn.textContent = workoutSwPaused ? "▶ Продолжить" : "⏸ Пауза";
        }
    }

    function syncRecoveredStateOnWake() {
        const snap = readPersistedActiveSession();
        if (workoutSwRunning || workoutSwPaused) {
            if (snap && snap.sessionId === workoutSessionId) {
                // Notification actions (Pause/Resume/Stop) may have changed state while backgrounded
                if (snap.stopRequested) {
                    if (workoutSwTickId) { clearInterval(workoutSwTickId); workoutSwTickId = null; }
                    if (exSwTickId) { clearInterval(exSwTickId); exSwTickId = null; }
                    workoutSwRunning = false;
                    workoutSwPaused = false;
                    workoutSwStartMs = 0;
                    exSwRunningId = null;
                    recoveredPendingSession = snap;
                } else if (Boolean(snap.isPaused) !== workoutSwPaused) {
                    applySessionSnapshotToRam(snap);
                }
            }
            if (workoutSwRunning) startGlobalTickIfNeeded();
            if (exSwRunningId) startExTickIfNeeded();
            updateGlobalStopwatchDom();
        } else if (snap) {
            recoveredPendingSession = snap;
        }
    }

    window.sabHasActiveTimer = () => Boolean(workoutSwRunning || workoutSwPaused || exSwRunningId);

    window.onWorkoutResumedFromNative = () => {
        syncRecoveredStateOnWake();
        if (window.sabHasActiveTimer && window.sabHasActiveTimer() && window.activeModuleId !== "workout" && window.showModule) {
            window.showModule("workout");
            return;
        }
        if (window.activeModuleId === "workout") {
            window.renderSabProgramUI();
        }
    };

    if (typeof document !== "undefined" && typeof document.addEventListener === "function") {
        document.addEventListener("visibilitychange", () => {
            if (document.hidden) {
                stopFrameAnimation();
                if (workoutSwRunning || workoutSwPaused) {
                    persistActiveSession(true);
                }
                if (workoutSwTickId) {
                    clearInterval(workoutSwTickId);
                    workoutSwTickId = null;
                }
                if (exSwTickId) {
                    clearInterval(exSwTickId);
                    exSwTickId = null;
                }
            } else {
                syncRecoveredStateOnWake();
                if (window.activeModuleId === "workout") {
                    startFrameAnimationForOpenCard();
                    startGlobalTickIfNeeded();
                    startExTickIfNeeded();
                    updateGlobalStopwatchDom();
                    if (recoveredPendingSession && !workoutSwRunning && !workoutSwPaused) {
                        window.renderSabProgramUI();
                    }
                }
            }
        });
    }

    function finalizeActiveWorkoutSession() {
        if (workoutSwRunning) {
            workoutSwElapsedMs += Math.max(0, epochNow() - workoutSwStartMs);
        }
        const endedAtMs = epochNow();
        const startedAtMs = workoutSessionStartedAtMs || Math.max(0, endedAtMs - Math.round(workoutSwElapsedMs));
        const swDurSec = Math.max(1, Math.round(workoutSwElapsedMs / 1000));
        workoutSwRunning = false;
        workoutSwPaused = false;
        workoutSwStartMs = 0;
        if (workoutSwTickId) {
            clearInterval(workoutSwTickId);
            workoutSwTickId = null;
        }
        const customMeta = window.getWorkoutLogWhenAndDuration
            ? window.getWorkoutLogWhenAndDuration({ clearAfter: true })
            : null;
        const sabPickedDay = window.getSelectedSabLogDay ? window.getSelectedSabLogDay() : "";
        const todayNow = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const useCustomWhen = Boolean(customMeta && customMeta.hasCustomDateOrTime);
        const durSec = (customMeta && customMeta.durationSec > 0) ? customMeta.durationSec : swDurSec;
        const st = ensureState();
        const day = useCustomWhen ? customMeta.when.day : (sabPickedDay || todayNow);
        const evWhen = useCustomWhen
            ? customMeta.when
            : (day !== todayNow && window.buildTimestampForDayTime ? window.buildTimestampForDayTime(day, null) : null);
        const activeDayKey = workoutSessionDayKey || openDayKey || getCycleKeyForDate(day);
        const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
        const activeDayObj = days.find(d => d.key === activeDayKey);
        const dayTitle = workoutSessionDayTitle || (activeDayObj ? activeDayObj.title : activeDayKey);
        const startTimeStr = formatHHMM(startedAtMs);
        const endTimeStr = evWhen ? evWhen.time : formatHHMM(endedAtMs);

        // Merge session exercises with any logged exercises for the date
        const exMap = new Map();
        (workoutSessionExercises || []).forEach(x => {
            if (x && x.id) exMap.set(x.id, x);
        });
        const dayLogsMap = (st.logsByDate && st.logsByDate[day]) || {};
        Object.entries(dayLogsMap).forEach(([id, v]) => {
            if (!v || (v.status !== "done" && v.status !== "partial")) return;
            if (!exMap.has(id)) {
                exMap.set(id, {
                    id,
                    title: String(v.title || id),
                    status: v.status,
                    fact: String(v.fact || ""),
                    time: String(v.time || "")
                });
            }
        });
        const exercisesSnap = Array.from(exMap.values()).slice(0, 60);

        st.sessionLogs.push({
            id: workoutSessionId || ("sess_" + endedAtMs.toString(36)),
            date: day,
            time: endTimeStr,
            startTime: startTimeStr,
            endTime: endTimeStr,
            startedAtMs,
            endedAtMs,
            dayKey: activeDayKey,
            dayTitle,
            week: getCurrentWeek(),
            order: getPullOrderLabel(),
            durationSec: durSec,
            exercises: exercisesSnap,
            ts: evWhen ? evWhen.ts : endedAtMs
        });
        if (st.sessionLogs.length > 730) st.sessionLogs = st.sessionLogs.slice(-730);
        ensureWorkoutDayMarked(day, durSec, { isPartial: false });
        if (window.logEvent) {
            window.logEvent("workout", {
                source: "sab_stopwatch",
                dayKey: activeDayKey,
                time: endTimeStr,
                startTime: startTimeStr,
                endTime: endTimeStr,
                startedAtMs,
                endedAtMs,
                durationSec: durSec,
                week: getCurrentWeek(),
                exercises: exercisesSnap,
                note: `${dayTitle} · ${startTimeStr}–${endTimeStr} (${formatClock(durSec)})`
            }, evWhen);
        }
        workoutSwElapsedMs = 0;
        workoutSessionId = "";
        workoutSessionStartedAtMs = 0;
        workoutSessionDayKey = "";
        workoutSessionDayTitle = "";
        workoutSessionExercises = [];
        recoveredPendingSession = null;
        clearPersistedActiveSession();
        updateGlobalStopwatchDom();
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
        if (window.renderHeatmap) window.renderHeatmap();
        if (window.renderDailyStatsLog) window.renderDailyStatsLog();
        if (window.markVaultDirty) window.markVaultDirty("workout");
        if (window.flushVaultNow) window.flushVaultNow(true);
        else window.saveUIState && window.saveUIState("workout");
        if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        const tag = (useCustomWhen && customMeta.label) ? ` [${customMeta.label}]` : (day !== todayNow ? ` [${day}]` : "");
        window.showToast && window.showToast(`✅ Тренировка ${startTimeStr}–${endTimeStr} записана: ${formatClock(durSec)}${tag}`);
        window.renderSabProgramUI();
    }

    window.toggleSabGlobalStopwatch = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        window.haptic && window.haptic(25);
        if (!workoutSwRunning && !workoutSwPaused) {
            const now = epochNow();
            const curDay = openDayKey || getTodayCycleKey();
            const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
            const dObj = days.find(d => d.key === curDay);
            workoutSessionId = "sess_" + now.toString(36);
            workoutSessionStartedAtMs = now;
            workoutSessionDayKey = curDay;
            workoutSessionDayTitle = dObj ? dObj.title : curDay;
            workoutSessionExercises = [];
            workoutSwElapsedMs = 0;
            workoutSwStartMs = now;
            workoutSwRunning = true;
            workoutSwPaused = false;
            recoveredPendingSession = null;
            startGlobalTickIfNeeded();
            updateGlobalStopwatchDom();
            persistActiveSession(true);
            window.showToast && window.showToast(`▶ Старт тренировки (${formatHHMM(now)})`);
        } else {
            finalizeActiveWorkoutSession();
        }
    };

    window.toggleSabPauseStopwatch = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        if (!workoutSwRunning && !workoutSwPaused) return;
        window.haptic && window.haptic(20);
        if (workoutSwRunning) {
            workoutSwElapsedMs += Math.max(0, epochNow() - workoutSwStartMs);
            workoutSwRunning = false;
            workoutSwPaused = true;
            workoutSwStartMs = 0;
            if (workoutSwTickId) {
                clearInterval(workoutSwTickId);
                workoutSwTickId = null;
            }
            window.showToast && window.showToast("⏸ Тренировка на паузе");
        } else {
            workoutSwStartMs = epochNow();
            workoutSwRunning = true;
            workoutSwPaused = false;
            startGlobalTickIfNeeded();
            window.showToast && window.showToast("▶ Тренировка продолжена");
        }
        updateGlobalStopwatchDom();
        persistActiveSession(true);
    };

    window.sabResumeRecoveredWorkout = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const snap = recoveredPendingSession || readPersistedActiveSession();
        if (!snap) {
            recoveredPendingSession = null;
            window.renderSabProgramUI();
            return;
        }
        applySessionSnapshotToRam(snap);
        if (snap.stopRequested) {
            workoutSwPaused = false;
            workoutSwRunning = true;
            workoutSwStartMs = epochNow();
        }
        recoveredPendingSession = null;
        startGlobalTickIfNeeded();
        startExTickIfNeeded();
        persistActiveSession(true);
        window.renderSabProgramUI();
        window.showToast && window.showToast(`▶ Продолжаем тренировку (${formatClock(computeLiveWorkoutSec())})`);
    };

    window.sabSaveRecoveredWorkout = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const snap = recoveredPendingSession || readPersistedActiveSession();
        if (!snap) {
            recoveredPendingSession = null;
            window.renderSabProgramUI();
            return;
        }
        applySessionSnapshotToRam(snap);
        workoutSwPaused = true;
        workoutSwRunning = false;
        recoveredPendingSession = null;
        finalizeActiveWorkoutSession();
    };

    window.sabDiscardRecoveredWorkout = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        recoveredPendingSession = null;
        workoutSwRunning = false;
        workoutSwPaused = false;
        workoutSwStartMs = 0;
        workoutSwElapsedMs = 0;
        workoutSessionId = "";
        workoutSessionStartedAtMs = 0;
        workoutSessionDayKey = "";
        workoutSessionDayTitle = "";
        workoutSessionExercises = [];
        exSwOwnerId = null;
        exSwElapsedSec = 0;
        stopExStopwatch();
        if (workoutSwTickId) {
            clearInterval(workoutSwTickId);
            workoutSwTickId = null;
        }
        clearPersistedActiveSession();
        window.renderSabProgramUI();
        window.showToast && window.showToast("🆕 Старая сессия сброшена — можно начинать новую!");
    };

    window.recordExerciseIntoActiveWorkout = (exId, title, status = "done", fact = "", tempo = "") => {
        if (!workoutSwRunning && !workoutSwPaused) return;
        const cleanId = String(exId || "").trim();
        const cleanTitle = String(title || cleanId).trim();
        if (!cleanId && !cleanTitle) return;
        const item = {
            id: cleanId || ("ex_" + epochNow().toString(36)),
            title: cleanTitle,
            status: status || "done",
            fact: String(fact || "").trim().slice(0, 80),
            time: formatHHMM(epochNow()),
            tempo: String(tempo || "").trim().slice(0, 100)
        };
        const idx = workoutSessionExercises.findIndex(x => x && x.id === item.id);
        if (idx >= 0) workoutSessionExercises[idx] = item;
        else workoutSessionExercises.push(item);
        persistActiveSession(true);
    };

    window.sabUnmarkExercise = (dayKey, exId) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const sabDay = window.getSelectedSabLogDay ? window.getSelectedSabLogDay() : today;
        const logs = getLogsMapForDate(sabDay, false);
        if (logs && logs[exId]) {
            delete logs[exId];
        }
        if (Array.isArray(workoutSessionExercises) && workoutSessionExercises.length > 0) {
            workoutSessionExercises = workoutSessionExercises.filter(x => x && x.id !== exId);
            if (workoutSwRunning || workoutSwPaused) persistActiveSession(true);
        }
        const activeCnt = Object.values(logs || {}).filter(v => v && (v.status === "done" || v.status === "partial")).length;
        if (AppState.dailyHistory && AppState.dailyHistory[sabDay]) {
            AppState.dailyHistory[sabDay].workoutExCount = activeCnt;
        }
        if (window.renderDailyStatsLog) window.renderDailyStatsLog();
        if (window.markVaultDirty) window.markVaultDirty("workout");
        if (window.flushVaultNow) window.flushVaultNow(true);
        else window.saveUIState && window.saveUIState("workout");
        if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        window.renderSabProgramUI();
        window.showToast && window.showToast("↩ Отметка снята");
    };

    window.toggleSabExStopwatch = (exId) => {
        const isSameRunning = exSwRunningId === exId;
        if (isSameRunning) {
            exSwElapsedSec += Math.max(0, Math.round((epochNow() - exSwStartMs) / 1000));
            exSwOwnerId = exId;
            stopExStopwatch();
        } else {
            stopExStopwatch();
            exSwRunningId = exId;
            exSwOwnerId = exId;
            exSwStartMs = epochNow();
            exSwElapsedSec = 0;
            const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
            const dObj = days.find(d => d.key === openDayKey);
            const exObj = dObj ? dObj.exercises.find(e => e.id === exId) : null;
            exSwTargetSec = exObj ? Number(exObj.timedSec || 0) : 0;
            startExTickIfNeeded();
        }
        if (workoutSwRunning || workoutSwPaused) persistActiveSession(true);
        const btn = document.getElementById(`sabExSwBtn_${exId}`);
        if (btn) btn.textContent = exSwRunningId === exId ? "⏹ Стоп" : "▶ Старт";
        const c = document.getElementById(`sabExSwClock_${exId}`);
        if (c) c.textContent = formatClock(exSwRunningId === exId ? 0 : exSwElapsedSec);
        const cp = document.getElementById(`sabExSwCopy_${exId}`);
        if (cp) cp.textContent = exSwElapsedSec > 0 ? `Вписать ${exSwElapsedSec} с` : "Вписать сек";
    };

    window.copySabExSwToFact = (exId) => {
        const live = exSwRunningId === exId
            ? computeLiveExSec(exId)
            : (exSwOwnerId === exId ? exSwElapsedSec : 0);
        const factBox = document.getElementById(`sabFactForm_${exId}`);
        if (factBox) factBox.style.display = "flex";
        const inp = document.getElementById(`sabFactText_${exId}`);
        if (inp) {
            inp.value = `${Math.max(1, live)} с`;
            inp.focus();
        }
        window.showToast && window.showToast(`⏱ Подставлено ${Math.max(1, live)} с`);
    };

    window.toggleSabDayAccordion = (dayKey) => {
        if (openDayKey === dayKey) {
            openDayKey = null;
            openExKey = null;
            stopFrameAnimation();
            stopExStopwatch();
        } else {
            openDayKey = dayKey;
            const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
            const d = days.find(x => x.key === dayKey);
            openExKey = d && d.exercises[0] ? d.exercises[0].id : null;
        }
        if (workoutSwRunning || workoutSwPaused) persistActiveSession(true);
        window.renderSabProgramUI();
    };

    window.toggleSabExAccordion = (dayKey, exId) => {
        if (openDayKey !== dayKey) openDayKey = dayKey;
        if (openExKey === exId) {
            openExKey = null;
            stopFrameAnimation();
            stopExStopwatch();
        } else {
            stopExStopwatch();
            openExKey = exId;
        }
        if (workoutSwRunning || workoutSwPaused) persistActiveSession(true);
        window.renderSabProgramUI();
    };

    function ensureWorkoutDayMarked(day, addDurationSec = 0, opts = {}) {
        if (!window.AppState || !day) return;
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
        const nextPartial = !hasFullPrev && Boolean(opts?.isPartial);
        AppState.dailyHistory[day] = Object.assign({}, prev, {
            workout: true,
            workoutPartial: nextPartial,
            workoutSec: nextDur
        });
    }

    function markExerciseStatus(dayKey, exId, status, extraObj) {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const st = ensureState();
        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const customMeta = window.getWorkoutLogWhenAndDuration
            ? window.getWorkoutLogWhenAndDuration({ clearAfter: false })
            : null;
        const hasExplicitQuickInput = Boolean(customMeta && customMeta.hasCustomDateOrTime);
        const sabDay = window.getSelectedSabLogDay ? window.getSelectedSabLogDay() : today;
        const targetDay = hasExplicitQuickInput ? customMeta.when.day : sabDay;
        const isDifferentDay = targetDay !== today;
        const evWhen = hasExplicitQuickInput
            ? customMeta.when
            : (isDifferentDay && window.buildTimestampForDayTime ? window.buildTimestampForDayTime(targetDay, null) : null);
        const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
        const dayObj = days.find(d => d.key === dayKey);
        const exObj = dayObj ? dayObj.exercises.find(e => e.id === exId) : null;
        const exTitle = exObj ? exObj.title : exId;
        const logs = getLogsMapForDate(targetDay, true);
        const prev = logs[exId];
        logs[exId] = Object.assign({
            status,
            ts: evWhen ? evWhen.ts : Date.now(),
            time: evWhen ? evWhen.time : new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }),
            dayKey,
            title: exTitle,
            week: getCurrentWeek()
        }, extraObj || {});
        if (window.logEvent) {
            const factStr = String(extraObj?.fact || "").trim();
            const statusSuffix = status === "done" ? "✓" : (status === "partial" ? "≈ частично" : "⏭ пропущено");
            const detailParts = [statusSuffix];
            if (factStr) detailParts.push(factStr);
            if (Number(extraObj?.pain) > 0) detailParts.push(`боль ${Math.round(Number(extraObj.pain))}/10`);
            window.logEvent("custom_exercise", {
                source: "sab_kav",
                exerciseId: exId,
                name: exTitle,
                detail: detailParts.join(" · "),
                dayKey,
                status,
                fact: factStr,
                pain: extraObj?.pain ?? null,
                note: extraObj?.note || "",
                time: evWhen ? evWhen.time : undefined
            }, evWhen);
        }

        if (status === "done" || status === "partial") {
            const activeEntries = Object.values(logs).filter(v => v && (v.status === "done" || v.status === "partial"));
            const hasDone = activeEntries.some(v => v.status === "done");
            ensureWorkoutDayMarked(targetDay, 0, { isPartial: !hasDone });
            if (AppState.dailyHistory && AppState.dailyHistory[targetDay]) {
                AppState.dailyHistory[targetDay].workoutExCount = Math.max(
                    Number(AppState.dailyHistory[targetDay].workoutExCount) || 0,
                    activeEntries.length
                );
            }
            if (!isDifferentDay && (exId === "kav_daily_jeff" || exId.startsWith("kav_daily_jeff_") || exId === "kav_daily_moriarty")) {
                const tag = exId === "kav_daily_moriarty" ? "moriarty" : "jeff";
                if (!AppState.dailyComment || AppState.dailyComment.day !== today) {
                    AppState.dailyComment = {
                        day: today,
                        text: "",
                        doneTags: [],
                        updatedAtTime: "",
                        skipCompleted: AppState.dailyComment?.skipCompleted !== false
                    };
                }
                if (!Array.isArray(AppState.dailyComment.doneTags)) AppState.dailyComment.doneTags = [];
                if (!AppState.dailyComment.doneTags.includes(tag)) AppState.dailyComment.doneTags.push(tag);
                if (window.renderDailyCommentUI) window.renderDailyCommentUI();
            }
        }

        if ((dayKey === "day_a" || dayKey === "day_fri") && status === "done" && !prev && (exId === "kav_pullup_par_17" || exId === "kav_pos_4_scap" || exId === "kav_pos_1_top")) {
            const alreadyCountedToday = st._lastDayACountedDate === targetDay;
            if (!alreadyCountedToday && Object.keys(logs).filter(k => (logs[k].dayKey === "day_a" || logs[k].dayKey === "day_fri") && logs[k].status === "done").length >= 3) {
                st.workoutSessionCount = Number(st.workoutSessionCount || 0) + 1;
                st._lastDayACountedDate = targetDay;
                window.showToast && window.showToast(`🔥 Спина и турник засчитаны! Следующий порядок: ${getPullOrderLabel()}`);
            }
        }

        if (status === "done" || status === "skipped") {
            if (dayObj) {
                const idx = dayObj.exercises.findIndex(e => e.id === exId);
                const next = dayObj.exercises.slice(idx + 1).find(e => !logs[e.id] || logs[e.id].status !== "done");
                openExKey = next ? next.id : null;
            }
        }
        stopExStopwatch();
        if (workoutSwRunning || workoutSwPaused) {
            const snapIdx = workoutSessionExercises.findIndex(x => x && x.id === exId);
            const snapItem = {
                id: exId,
                title: exTitle,
                status,
                fact: String(extraObj?.fact || "").trim(),
                time: evWhen ? evWhen.time : formatHHMM(epochNow()),
                tempo: exObj?.tempo || ""
            };
            if (snapIdx >= 0) workoutSessionExercises[snapIdx] = snapItem;
            else workoutSessionExercises.push(snapItem);
            persistActiveSession(true);
        }
        if (status === "done" || status === "partial") {
            if (window.calculateRecoveryScore) window.calculateRecoveryScore();
            if (window.renderHeatmap) window.renderHeatmap();
            if (window.renderDailyStatsLog) window.renderDailyStatsLog();
            if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
            if (isDifferentDay && window.showToast) {
                window.showToast(`🕒 Записано за ${targetDay}: ${exTitle}`);
            }
        } else if (status === "skipped") {
            if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        }
        if (window.markVaultDirty) window.markVaultDirty("workout");
        if (window.flushVaultNow) window.flushVaultNow(true);
        else window.saveUIState && window.saveUIState("workout");
        window.renderSabProgramUI();
    }

    window.sabCompleteExerciseFull = (dayKey, exId, targetText) => {
        window.haptic && window.haptic(25);
        markExerciseStatus(dayKey, exId, "done", { fact: targetText, pain: 0 });
        window.showToast && window.showToast("✓ Засчитано! Едем дальше.");
    };

    window.sabToggleFactForm = (exId) => {
        const box = document.getElementById(`sabFactForm_${exId}`);
        if (!box) return;
        box.style.display = box.style.display === "none" ? "flex" : "none";
    };

    window.sabClearShoulderBlock = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const st = ensureState();
        st.shoulderPainBlocked = false;
        st.shoulderPainScore = 0;
        window.saveUIState && window.saveUIState();
        window.renderSabProgramUI();
        window.showToast && window.showToast("✅ Ограничение снято (боль ≤ 2/10). Двигайся аккуратно!");
    };

    window.sabSaveCustomFact = (dayKey, exId) => {
        const fact = (document.getElementById(`sabFactText_${exId}`)?.value || "").trim().slice(0, 80);
        const painRaw = document.getElementById(`sabFactPain_${exId}`)?.value;
        const pain = Math.max(0, Math.min(10, Math.round(Number(painRaw) || 0)));
        const note = (document.getElementById(`sabFactNote_${exId}`)?.value || "").trim().slice(0, 140);
        if (!fact) {
            window.showToast && window.showToast("Напиши, сколько реально сделал!");
            return;
        }
        if (pain > 2) {
            const st = ensureState();
            st.shoulderPainBlocked = true;
            st.shoulderPainScore = pain;
        }
        markExerciseStatus(dayKey, exId, "partial", { fact, pain, note });
        if (pain > 2) {
            window.showToast && window.showToast("🩹 Боль в плече > 2! Прогрессия заблокирована (+1 нед на паузе), убираем брусья и полный хват!");
        } else {
            window.showToast && window.showToast("≈ Свой факт записан!");
        }
    };

    window.sabSkipOrSwapExercise = (dayKey, exId, painSwapText) => {
        markExerciseStatus(dayKey, exId, "skipped", { note: painSwapText.slice(0, 140) });
        window.showToast && window.showToast("⏭ Пропущено с заменой — серия не слетела!");
    };

    window.sabToggleSplitMode = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const st = ensureState();
        st.splitMode = st.splitMode === "eod" ? "weekdays" : "eod";
        st.weekdaysMigratedV1 = true;
        openDayKey = getTodayCycleKey();
        window.saveUIState && window.saveUIState();
        window.renderSabProgramUI();
        window.showToast && window.showToast(
            st.splitMode === "eod" ? "🔁 График: плавающий (через день)" : "📅 График: строго по дням недели (Пн–Вс)"
        );
    };

    window.sabShiftCyclePlusOne = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        try {
            if (window.AndroidBridge && window.AndroidBridge.shiftVikaWorkoutCyclePlusOne) {
                window.AndroidBridge.shiftVikaWorkoutCyclePlusOne();
            }
        } catch (_) {}
        openDayKey = getTodayCycleKey();
        window.renderSabProgramUI();
        window.showToast && window.showToast("⏭ Цикл сдвинут на +1 день!");
    };

    window.sabAdjustProgramWeek = (delta) => {
        const st = ensureState();
        if (delta > 0 && st && st.shoulderPainBlocked) {
            window.showToast && window.showToast("🩹 Повышение недели заблокировано из-за боли в плече > 2/10! Сначала сними блок.");
            return;
        }
        if (window.adjustSquatWeek) {
            window.adjustSquatWeek(delta);
        } else if (window.AppState && AppState.workoutPlan) {
            AppState.workoutPlan.currentWeek = Math.max(1, Math.min(52, (Number(AppState.workoutPlan.currentWeek) || 1) + delta));
            window.saveUIState && window.saveUIState();
        }
        window.renderSabProgramUI();
    };

    window.sabPickCustomMedia = (exId) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        try {
            if (window.AndroidBridge && window.AndroidBridge.pickExerciseMedia) {
                window.AndroidBridge.pickExerciseMedia(exId);
            } else {
                window.showToast && window.showToast("Выбор файла доступен в Android-приложении");
            }
        } catch (_) {
            window.showToast && window.showToast("Не удалось открыть выбор файла");
        }
    };

    window.sabClearCustomMedia = (exId) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        try {
            if (window.AndroidBridge && window.AndroidBridge.clearExerciseMedia) {
                window.AndroidBridge.clearExerciseMedia(exId);
            }
        } catch (_) {}
        window.renderSabProgramUI();
        if (window.renderWorkoutPlanUI) window.renderWorkoutPlanUI();
        if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
        window.showToast && window.showToast("↩ Возвращена встроенная анимация/гифка");
    };

    window.onExerciseMediaUpdated = () => {
        window.renderSabProgramUI();
        if (window.renderWorkoutPlanUI) window.renderWorkoutPlanUI();
        if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
        window.showToast && window.showToast("🎬 Видео/гифка прикреплена и попадёт в .tankmon!");
    };

    window.onExerciseMediaError = (msg) => {
        window.showToast && window.showToast("❌ " + (msg || "Не удалось прикрепить файл"));
    };

    window.getSabProgramTodayContext = () => {
        const week = getCurrentWeek();
        const ph = getPhaseInfo(week);
        const order = getPullOrderLabel();
        const split = getSplitMode();
        const todayKey = getTodayCycleKey();
        const days = buildProgramDays(week, order);
        const activeDay = days.find(d => d.key === todayKey) || days[0];
        const logs = getTodayLogsMap();
        return {
            week,
            phase: ph.label,
            splitMode: split === "eod" ? "через день" : "по дням недели (Пн–Вс)",
            pullOrderToday: order,
            todayDayKey: activeDay.key,
            todayDayTitle: activeDay.title,
            noteNoLongBand: "У Сани НЕТ длинной петли для подтягиваний/тяги — есть только короткие мини-резинки на колени/пальцы.",
            exercises: activeDay.exercises.map(e => ({
                id: e.id,
                title: e.title,
                target: e.target,
                status: logs[e.id]?.status || "pending"
            }))
        };
    };

    window.clearSabProgramRuntime = () => {
        stopFrameAnimation();
        stopExStopwatch();
        if (workoutSwTickId) {
            clearInterval(workoutSwTickId);
            workoutSwTickId = null;
        }
        workoutSwRunning = false;
        workoutSwPaused = false;
        workoutSwStartMs = 0;
        workoutSwElapsedMs = 0;
        recoveredPendingSession = null;
        const root = document.getElementById("sabProgramAccordionRoot");
        if (root) root.innerHTML = "";
    };

    function formatExtraSec(sec) {
        const s = Math.max(0, Math.round(Number(sec) || 0));
        if (s <= 0) return "+0с";
        if (s < 60) return `+${s}с`;
        const m = Math.floor(s / 60);
        const rem = s % 60;
        return rem === 0 ? `+${m}м` : `+${m}м ${rem}с`;
    }

    function moriartyCircleWord(n) {
        const num = Math.abs(Math.round(Number(n) || 0)) % 100;
        const mod10 = num % 10;
        if (num >= 11 && num <= 14) return "кругов";
        if (mod10 === 1) return "круг";
        if (mod10 >= 2 && mod10 <= 4) return "круга";
        return "кругов";
    }

    function ensureMoriartyMap() {
        const st = ensureState();
        if (!st) return {};
        if (!st.moriartyLogsByDate || typeof st.moriartyLogsByDate !== "object") {
            st.moriartyLogsByDate = {};
        }
        return st.moriartyLogsByDate;
    }

    function getMoriartyEntryForDate(day, create) {
        const map = ensureMoriartyMap();
        const key = String(day || (window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10)));
        if (!map[key] || typeof map[key] !== "object" || !Array.isArray(map[key].circles) || !map[key].circles.length) {
            if (!create) {
                return { circles: [{ startRound: 1, rounds: { r1: 0, r2: 0, r3: 0, r4: null } }], updatedAt: "" };
            }
            map[key] = {
                circles: [{ startRound: 1, rounds: { r1: 0, r2: 0, r3: 0, r4: null } }],
                updatedAt: ""
            };
        }
        return map[key];
    }

    function formatMoriartySummary(entry) {
        const circles = Array.isArray(entry?.circles) && entry.circles.length
            ? entry.circles
            : [{ startRound: 1, rounds: { r1: 0, r2: 0, r3: 0, r4: null } }];
        const count = circles.length;
        const parts = circles.map((c, idx) => {
            const sr = Number(c?.startRound) === 2 ? 2 : 1;
            const rObj = c?.rounds || {};
            const rList = [];
            if (sr === 1) rList.push(`Р1 ${formatExtraSec(rObj.r1)}`);
            rList.push(`Р2 ${formatExtraSec(rObj.r2)}`);
            rList.push(`Р3 ${formatExtraSec(rObj.r3)}`);
            if (rObj.r4 !== null && rObj.r4 !== undefined) {
                rList.push(`Р4 ${formatExtraSec(rObj.r4)}`);
            }
            return `К${idx + 1}${sr === 2 ? " (со 2-го)" : ""}: ${rList.join(", ")}`;
        });
        return `${count} ${moriartyCircleWord(count)} · ${parts.join(" · ")}`;
    }
    window.formatMoriartySummary = formatMoriartySummary;

    window.moriartyAddCircle = (day, startRound) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        if (entry.circles.length >= 10) {
            window.showToast && window.showToast("Максимум 10 кругов за день.");
            return;
        }
        const sr = Number(startRound) === 2 ? 2 : 1;
        entry.circles.push({ startRound: sr, rounds: { r1: 0, r2: 0, r3: 0, r4: null } });
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        window.scheduleSave && window.scheduleSave();
        window.renderSabProgramUI();
    };

    window.moriartyRemoveCircle = (day, idx) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        const i = Number(idx);
        if (entry.circles.length <= 1) {
            entry.circles = [{ startRound: 1, rounds: { r1: 0, r2: 0, r3: 0, r4: null } }];
        } else if (i >= 0 && i < entry.circles.length) {
            entry.circles.splice(i, 1);
        }
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        window.scheduleSave && window.scheduleSave();
        window.renderSabProgramUI();
    };

    window.moriartyAddRound4 = (day, idx) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        const c = entry.circles[Number(idx)];
        if (!c) return;
        if (!c.rounds || typeof c.rounds !== "object") c.rounds = { r1: 0, r2: 0, r3: 0, r4: null };
        c.rounds.r4 = 0;
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        window.scheduleSave && window.scheduleSave();
        window.renderSabProgramUI();
    };

    window.moriartyBumpRoundSec = (day, idx, rKey, deltaSec) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        const c = entry.circles[Number(idx)];
        if (!c) return;
        if (!c.rounds || typeof c.rounds !== "object") c.rounds = { r1: 0, r2: 0, r3: 0, r4: null };
        const d = Number(deltaSec);
        if (d === 0) {
            c.rounds[rKey] = 0;
        } else {
            const cur = Math.max(0, Math.round(Number(c.rounds[rKey]) || 0));
            c.rounds[rKey] = Math.max(0, Math.min(900, cur + d));
        }
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        window.scheduleSave && window.scheduleSave();
        window.renderSabProgramUI();
    };

    window.moriartySetRoundSec = (day, idx, rKey, rawVal) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        const c = entry.circles[Number(idx)];
        if (!c) return;
        if (!c.rounds || typeof c.rounds !== "object") c.rounds = { r1: 0, r2: 0, r3: 0, r4: null };
        const v = Math.max(0, Math.min(900, Math.round(Number(rawVal) || 0)));
        c.rounds[rKey] = v;
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const badge = document.getElementById(`moriartyBadge_${idx}_${rKey}`);
        if (badge) badge.textContent = v > 0 ? formatExtraSec(v) : "база";
        const sumEl = document.getElementById("moriartyLiveSummary");
        if (sumEl) sumEl.textContent = `Итого: ${formatMoriartySummary(entry)}`;
        window.scheduleSave && window.scheduleSave();
    };

    window.moriartySaveAndMark = (day, dayKey) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const entry = getMoriartyEntryForDate(day, true);
        entry.updatedAt = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const summary = formatMoriartySummary(entry);
        markExerciseStatus(dayKey, "kav_daily_moriarty", "done", { fact: summary });
        window.showToast && window.showToast(`🌬️ Записано: ${summary}`);
    };

    function renderMoriartyTrackerHtml(selectedDay, dayKey) {
        const entry = getMoriartyEntryForDate(selectedDay, false);
        const circles = Array.isArray(entry.circles) ? entry.circles : [];
        const summary = formatMoriartySummary(entry);
        const safeDay = escapeHtml(selectedDay);
        const safeDayKey = escapeHtml(dayKey);

        const circlesHtml = circles.map((c, idx) => {
            const sr = Number(c?.startRound) === 2 ? 2 : 1;
            const rObj = c?.rounds || { r1: 0, r2: 0, r3: 0, r4: null };
            const roundKeys = sr === 1 ? ["r1", "r2", "r3"] : ["r2", "r3"];
            if (rObj.r4 !== null && rObj.r4 !== undefined) roundKeys.push("r4");
            const rowsHtml = roundKeys.map(rKey => {
                const label = `Р${rKey.slice(1)}`;
                const sec = Math.max(0, Math.round(Number(rObj[rKey]) || 0));
                const badgeTxt = sec > 0 ? formatExtraSec(sec) : "база";
                return `
                    <div class="sab-moriarty-round-row">
                        <span class="sab-moriarty-round-lbl">${label}</span>
                        <input type="number" class="sab-moriarty-sec-input" min="0" max="900" inputmode="numeric" value="${sec}" aria-label="Круг ${idx + 1} раунд ${label} добавка в секундах" oninput="moriartySetRoundSec('${safeDay}',${idx},'${rKey}',this.value)">
                        <span class="text-xs text-muted">сек</span>
                        <span id="moriartyBadge_${idx}_${rKey}" class="sab-moriarty-val-badge">${badgeTxt}</span>
                        <div class="sab-moriarty-chip-row">
                            <button type="button" class="sab-moriarty-chip" onclick="moriartyBumpRoundSec('${safeDay}',${idx},'${rKey}',15)">+15с</button>
                            <button type="button" class="sab-moriarty-chip" onclick="moriartyBumpRoundSec('${safeDay}',${idx},'${rKey}',30)">+30с</button>
                            <button type="button" class="sab-moriarty-chip" onclick="moriartyBumpRoundSec('${safeDay}',${idx},'${rKey}',60)">+1м</button>
                            <button type="button" class="sab-moriarty-chip" onclick="moriartyBumpRoundSec('${safeDay}',${idx},'${rKey}',0)">0</button>
                        </div>
                    </div>
                `;
            }).join("");
            const hasR4 = rObj.r4 !== null && rObj.r4 !== undefined;
            return `
                <div class="sab-moriarty-circle">
                    <div class="flex justify-between align-center gap-2">
                        <b class="text-xs">Круг ${idx + 1}${sr === 2 ? " · повтор со 2-го раунда" : " · полный (с 1-го раунда)"}</b>
                        <div class="flex gap-1">
                            ${!hasR4 ? `<button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="moriartyAddRound4('${safeDay}',${idx})">+ Р4</button>` : ""}
                            <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="moriartyRemoveCircle('${safeDay}',${idx})" title="${circles.length > 1 ? "Удалить круг" : "Сбросить круг"}">${circles.length > 1 ? "✕" : "↺"}</button>
                        </div>
                    </div>
                    ${rowsHtml}
                </div>
            `;
        }).join("");

        const map = ensureMoriartyMap();
        const historyDays = Object.keys(map).filter(d => map[d] && Array.isArray(map[d].circles) && map[d].circles.length > 0 && d !== selectedDay).sort().slice(-5).reverse();
        const histHtml = historyDays.length > 0 ? `
            <div class="text-xs text-muted" style="line-height:1.35;">
                <b>Предыдущие дни:</b><br>
                ${historyDays.map(d => `${escapeHtml(d.slice(5))}: ${escapeHtml(formatMoriartySummary(map[d]))}`).join("<br>")}
            </div>
        ` : "";

        return `
            <div class="sab-moriarty-tracker">
                <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                    <b class="text-xs">🌬️ Мои круги и добавка (+сек / +мин)</b>
                    <span class="sab-pill">${circles.length} ${moriartyCircleWord(circles.length)}</span>
                </div>
                <div class="grid-2 gap-1">
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="moriartyAddCircle('${safeDay}',1)">+ Круг (с Р1)</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="moriartyAddCircle('${safeDay}',2)">+ Круг (со 2-го)</button>
                </div>
                ${circlesHtml}
                <div id="moriartyLiveSummary" class="sab-moriarty-summary">Итого: ${escapeHtml(summary)}</div>
                <button type="button" class="btn btn-primary btn-sm sab-touch-btn" onclick="moriartySaveAndMark('${safeDay}','${safeDayKey}')">💾 Сохранить круги и отметить</button>
                ${histHtml}
            </div>
        `;
    }

    window.renderSabProgramUI = () => {
        const root = document.getElementById("sabProgramAccordionRoot");
        if (!root) return;
        const st = ensureState();
        if (!st) return;

        const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        const yesterday = window.addDaysToDayKey ? window.addDaysToDayKey(today, -1) : today;
        const selectedDay = window.getSelectedSabLogDay ? window.getSelectedSabLogDay() : today;
        const isViewingToday = selectedDay === today;

        const week = getCurrentWeek();
        const ph = getPhaseInfo(week);
        const order = getPullOrderLabel();
        const split = getSplitMode();
        const selectedCycleKey = getCycleKeyForDate(selectedDay);
        const days = buildProgramDays(week, order);
        const logs = getLogsMapForDate(selectedDay, false);
        if (openDayKey === null || !days.some(d => d.key === openDayKey)) {
            openDayKey = resolveInitialOpenDayKey(days, logs, selectedCycleKey);
        }
        if (!workoutSwRunning && !workoutSwPaused && !recoveredPendingSession) {
            const diskSnap = readPersistedActiveSession();
            if (diskSnap && diskSnap.active) recoveredPendingSession = diskSnap;
        }
        const lastSess = st.sessionLogs.length ? st.sessionLogs[st.sessionLogs.length - 1] : null;
        const lastRange = (lastSess && lastSess.startTime && lastSess.endTime) ? ` ${lastSess.startTime}–${lastSess.endTime}` : "";
        const lastSessTxt = lastSess ? `Последняя: ${formatClock(lastSess.durationSec)} (${lastSess.date}${lastRange})` : "Пока нет замеров";

        const prevHistoryOpen = Boolean(document.getElementById("sabHistoryDetails")?.open);
        let recoveryBannerHtml = "";
        if (recoveredPendingSession && !workoutSwRunning && !workoutSwPaused) {
            const r = recoveredPendingSession;
            const rBase = Math.max(0, Number(r.pausedElapsedMs) || 0);
            const rSeg = (!r.isPaused && Number(r.segmentStartMs) > 0) ? Math.max(0, epochNow() - Number(r.segmentStartMs)) : 0;
            const rElapsedSec = Math.round((rBase + rSeg) / 1000);
            const rStartStr = formatHHMM(r.startedAtMs || epochNow());
            const rDoneCnt = Array.isArray(r.exercises) ? r.exercises.length : 0;
            recoveryBannerHtml = `
                <div id="sabRecoveryBanner" class="sab-recovery-banner mb-2">
                    <div class="text-xs font-bold" style="color:#fbbf24;">⏸ Найдена незавершённая тренировка</div>
                    <div class="text-xs" style="line-height:1.35;">
                        Старт: <b>${escapeHtml(rStartStr)}</b> · Прошло: <b>${escapeHtml(formatClock(rElapsedSec))}</b>${rDoneCnt > 0 ? ` · Записано упр.: <b>${rDoneCnt}</b>` : ""}${r.currentExName ? `<br>Упражнение: ${escapeHtml(r.currentExName)}` : ""}
                    </div>
                    <div class="grid-2 gap-1">
                        <button type="button" id="btnSabResumeRecovered" class="btn btn-success btn-sm sab-touch-btn" onclick="sabResumeRecoveredWorkout()">▶ Продолжить</button>
                        <button type="button" id="btnSabSaveRecovered" class="btn btn-primary btn-sm sab-touch-btn" onclick="sabSaveRecoveredWorkout()">💾 Сохранить</button>
                    </div>
                    <button type="button" id="btnSabDiscardRecovered" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabDiscardRecoveredWorkout()">🆕 Начать новую</button>
                </div>
            `;
        }

        const savedDateSet = new Set([today]);
        Object.keys(st.logsByDate || {}).forEach(d => {
            const m = st.logsByDate[d];
            if (d && m && Object.keys(m).length > 0) savedDateSet.add(d);
        });
        (st.sessionLogs || []).forEach(s => { if (s?.date) savedDateSet.add(s.date); });
        (AppState.workoutDays || []).forEach(d => { if (d) savedDateSet.add(d); });
        Object.keys(AppState.dailyHistory || {}).forEach(d => {
            if (AppState.dailyHistory[d]?.workout) savedDateSet.add(d);
        });
        savedDateSet.add(selectedDay);
        const savedDatesSorted = Array.from(savedDateSet).sort().reverse().slice(0, 180);
        const historyOptionsHtml = savedDatesSorted.map(d => {
            const dayLogs = st.logsByDate?.[d] || {};
            const exList = Object.values(dayLogs).filter(v => v && (v.status === "done" || v.status === "partial"));
            const hist = AppState.dailyHistory?.[d] || {};
            const exCnt = Math.max(exList.length, Number(hist.workoutExCount) || 0);
            const hasDone = exList.some(v => v.status === "done") || (hist.workout && !hist.workoutPartial);
            const statusTag = exCnt > 0 ? (hasDone ? `✓ ${exCnt} упр.` : `≈ ${exCnt} част.`) : (hist.workout || (AppState.workoutDays || []).includes(d) ? (hist.workoutPartial ? "≈ частично" : "✓ треня") : "пусто");
            const prefix = d === today ? `${d} (сегодня)` : (d === yesterday ? `${d} (вчера)` : d);
            return `<option value="${escapeHtml(d)}" ${d === selectedDay ? "selected" : ""}>${escapeHtml(`${prefix} · ${statusTag}`)}</option>`;
        }).join("");

        const shoulderBlockedBanner = st.shoulderPainBlocked ? `
            <div class="card bg-dark text-danger flex-col gap-1" style="padding:8px; border-color:var(--danger); line-height:1.35;">
                <div class="font-bold">🩹 Боль в плече (${Number(st.shoulderPainScore || 3)}/10): повышение недели заблокировано</div>
                <div class="text-xs">Брусья/широкий хват на паузе. Делай только упор (замри и держи) или тягу к животу без боли.</div>
                <button type="button" class="btn btn-outline btn-xs sab-touch-btn mt-1" onclick="sabClearShoulderBlock()">Снять блок (боль ≤ 2)</button>
            </div>
        ` : "";

        const swActive = workoutSwRunning || workoutSwPaused;
        const swMetaTxt = swActive
            ? (workoutSwPaused
                ? `Пауза · старт в ${formatHHMM(workoutSessionStartedAtMs)}`
                : `Идёт · старт в ${formatHHMM(workoutSessionStartedAtMs)} (фон/экран защищены)`)
            : "Общий секундомер";

        const topBarHtml = `
            ${recoveryBannerHtml}
            <div class="card flex-col gap-2 mb-2" style="border-color:rgba(56,189,248,0.45);">
                <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                    <div class="text-xs font-bold" style="color:#38bdf8;">
                        Неделя ${week} · ${split === "eod" ? "Через день" : "Пн–Вс (по дням недели)"} · Хват: ${escapeHtml(order)}
                    </div>
                    <span class="badge-pill text-xs">${escapeHtml(ph.isDeload ? "Разгрузка −40%" : ph.label.split(":")[0])}</span>
                </div>
                <div class="flex-col gap-1" style="padding:6px 8px; border-radius:8px; background:rgba(56,189,248,0.08); border:1px solid rgba(56,189,248,0.28);">
                    <input type="date" id="sabLogDateInput" value="${escapeHtml(selectedDay)}" aria-label="Дата журнала тренировок" style="width:100%; min-height:48px;" onchange="sabSetLogDate(this.value)">
                    <div class="grid-2 gap-1">
                        <button type="button" class="btn ${isViewingToday ? "btn-primary" : "btn-outline"} btn-xs sab-touch-btn" onclick="sabSetLogDate('today')">Сегодня</button>
                        <button type="button" class="btn ${selectedDay === yesterday ? "btn-primary" : "btn-outline"} btn-xs sab-touch-btn" onclick="sabSetLogDate('yesterday')">Вчера</button>
                    </div>
                    <select id="sabSavedDatesSelect" aria-label="Выбрать сохранённую дату тренировки" style="width:100%; min-height:48px; font-size:12px;" onchange="sabSetLogDate(this.value)">
                        ${historyOptionsHtml}
                    </select>
                    ${!isViewingToday ? `<div class="text-xs text-warning font-bold">🕒 Дата: ${escapeHtml(selectedDay)}</div>` : ""}
                </div>
                ${shoulderBlockedBanner}
                <div class="sab-sw-bar" style="flex-wrap:wrap;">
                    <div style="flex:1; min-width:120px;">
                        <div id="sabGlobalSwMeta" class="text-xs text-muted">${escapeHtml(swMetaTxt)}</div>
                        <div id="sabGlobalSwClock" class="sab-sw-clock">${formatClock(computeLiveWorkoutSec())}</div>
                    </div>
                    <div class="flex gap-1" style="flex-wrap:wrap;">
                        <button type="button" id="sabGlobalSwPauseBtn" class="btn btn-outline btn-sm sab-touch-btn" style="display:${swActive ? "inline-flex" : "none"};" onclick="toggleSabPauseStopwatch()">
                            ${workoutSwPaused ? "▶ Продолжить" : "⏸ Пауза"}
                        </button>
                        <button type="button" id="sabGlobalSwBtn" class="btn ${swActive ? "btn-danger" : "btn-success"} btn-sm sab-touch-btn" onclick="toggleSabGlobalStopwatch()">
                            ${swActive ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку"}
                        </button>
                    </div>
                </div>
                <div class="text-xs text-muted">${escapeHtml(lastSessTxt)} · Таймер на реальном времени (не сбрасывается в фоне).</div>
                <div class="grid-2 gap-1">
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabAdjustProgramWeek(-1)">−1 нед</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" ${st.shoulderPainBlocked ? "disabled" : ""} onclick="sabAdjustProgramWeek(1)">${st.shoulderPainBlocked ? "🔒 +1 нед (плечо)" : "+1 нед"}</button>
                    ${split === "eod" ? `<button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabShiftCyclePlusOne()">Сдвинуть +1 день</button>` : `<button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="toggleSabDayAccordion('${escapeHtml(selectedCycleKey)}')">Открыть день даты</button>`}
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabToggleSplitMode()">${split === "eod" ? "📅 По дням (Пн–Вс)" : "🔁 Через день"}</button>
                </div>
            </div>
        `;

        const daysHtml = days.map(day => {
            const isToday = day.key === selectedCycleKey;
            const dayBadgeLabel = isViewingToday ? "СЕГОДНЯ" : selectedDay.slice(5);
            const isOpen = openDayKey === day.key;
            const doneCount = day.exercises.filter(e => logs[e.id]?.status === "done" || logs[e.id]?.status === "partial").length;
            const chev = isOpen ? "▾" : "▸";

            let bodyHtml = "";
            if (isOpen) {
                bodyHtml = `<div class="sab-day-body">` + day.exercises.map(ex => {
                    const entry = logs[ex.id] || null;
                    if (ex.id === "kav_old_squat_3313") {
                        return `
                            <div class="sab-ex-item">
                                <button type="button" class="sab-ex-head" style="min-height:48px;" onclick="const sq=document.getElementById('squatPlanCard'); if(sq){sq.scrollIntoView({behavior:'smooth',block:'center'});}">
                                    <span class="sab-ex-title text-muted">↳ Приседания (ежедневно) — отмечай ниже (1 тап) ↓</span>
                                    ${statusPillHtml(entry)}
                                </button>
                            </div>
                        `;
                    }
                    const exOpen = openExKey === ex.id;
                    const exChev = exOpen ? "▾" : "▸";
                    let exBody = "";
                    if (exOpen) {
                        const shownExSec = exSwRunningId === ex.id
                            ? computeLiveExSec(ex.id)
                            : (exSwOwnerId === ex.id ? exSwElapsedSec : 0);
                        const timedHtml = ex.timedSec > 0 ? `
                            <div class="sab-ex-sw">
                                <span id="sabExSwClock_${escapeHtml(ex.id)}" class="sab-ex-sw-clock">${formatClock(shownExSec)}</span>
                                <button type="button" id="sabExSwBtn_${escapeHtml(ex.id)}" class="btn btn-outline btn-xs sab-touch-btn" onclick="toggleSabExStopwatch('${escapeHtml(ex.id)}')">${exSwRunningId === ex.id ? "⏹ Стоп" : "▶ Старт"}</button>
                                <button type="button" id="sabExSwCopy_${escapeHtml(ex.id)}" class="btn btn-primary btn-xs sab-touch-btn" onclick="copySabExSwToFact('${escapeHtml(ex.id)}')">${shownExSec > 0 ? `Вписать ${shownExSec} с` : "Вписать сек"}</button>
                            </div>
                        ` : "";
                        const tempoHtml = ex.tempo ? `
                            <div class="sab-tempo-box${ex.tempoStatic ? " is-static" : ""}"><b>⏱ Темп:</b> ${escapeHtml(ex.tempo)}</div>
                        ` : "";
                        const moriartyTrackerHtml = ex.id === "kav_daily_moriarty" ? renderMoriartyTrackerHtml(selectedDay, day.key) : "";
                        const undoHtml = entry && entry.status ? `
                            <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabUnmarkExercise('${escapeHtml(day.key)}','${escapeHtml(ex.id)}')">↩ Снять отметку</button>
                        ` : "";
                        const isJeffCard = ex.id.startsWith("kav_daily_jeff_");
                        const ytUrl = String(st.youtubeLinks?.[ex.id] || "");
                        const jeffYtHtml = isJeffCard ? `
                            <div class="card bg-dark flex-col gap-1" style="padding:8px; border-color:rgba(244,114,182,0.35);">
                                <div class="text-xs font-bold">▶️ YouTube-ролик (ссылка):</div>
                                <div class="flex gap-1 align-center">
                                    <input type="url" id="sabYtInput_${escapeHtml(ex.id)}" value="${escapeHtml(ytUrl)}" placeholder="https://youtu.be/..." style="flex:1; min-width:0; min-height:48px;" aria-label="Ссылка YouTube для ${escapeHtml(ex.title)}">
                                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" style="width:auto; min-width:48px;" onclick="sabSaveYoutubeLink('${escapeHtml(ex.id)}')" title="Сохранить ссылку">💾</button>
                                    ${ytUrl ? `<button type="button" class="btn btn-primary btn-xs sab-touch-btn" style="width:auto; min-width:48px;" onclick="sabOpenYoutubeLink('${escapeHtml(ex.id)}')" title="Открыть YouTube">↗</button>` : ""}
                                </div>
                            </div>
                        ` : "";
                        exBody = `
                            <div class="sab-ex-body">
                                ${renderMediaHtml(ex)}
                                ${jeffYtHtml}
                                <div class="sab-target-box"><b>Сегодня надо сделать:</b> ${escapeHtml(ex.target)}</div>
                                ${tempoHtml}
                                <div class="text-xs" style="line-height:1.4;">${escapeHtml(ex.cue)}</div>
                                <div class="text-xs text-danger" style="line-height:1.35;"><b>Боль в плече &gt; 2 из 10:</b> ${escapeHtml(ex.painSwap)}</div>
                                ${moriartyTrackerHtml}
                                ${timedHtml}
                                <div class="sab-btn-stack">
                                    <button type="button" class="btn btn-success btn-sm sab-touch-btn" onclick="sabCompleteExerciseFull('${escapeHtml(day.key)}','${escapeHtml(ex.id)}','${escapeHtml((ex.id === "kav_daily_moriarty" ? formatMoriartySummary(getMoriartyEntryForDate(selectedDay, false)) : ex.target).replace(/'/g, ""))}')">✓ Выполнил полностью</button>
                                    <div class="grid-2 gap-1">
                                        <button type="button" class="btn btn-primary btn-xs sab-touch-btn" onclick="sabToggleFactForm('${escapeHtml(ex.id)}')">≈ Сделал по-своему</button>
                                        <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabSkipOrSwapExercise('${escapeHtml(day.key)}','${escapeHtml(ex.id)}','${escapeHtml(ex.painSwap.replace(/'/g, ""))}')">⏭ Пропустил / Заменить</button>
                                    </div>
                                    ${undoHtml}
                                </div>
                                <div id="sabFactForm_${escapeHtml(ex.id)}" class="sab-fact-form" style="display:none;">
                                    <input type="text" id="sabFactText_${escapeHtml(ex.id)}" placeholder="Реально: напр. 2×3 или 18 с" value="${escapeHtml(entry?.fact || "")}">
                                    <div class="grid-2 gap-1">
                                        <input type="number" id="sabFactPain_${escapeHtml(ex.id)}" min="0" max="10" placeholder="Боль плеча 0–10" value="${entry?.pain !== undefined ? escapeHtml(entry.pain) : "0"}">
                                        <input type="text" id="sabFactNote_${escapeHtml(ex.id)}" placeholder="Заметка" value="${escapeHtml(entry?.note || "")}">
                                    </div>
                                    <button type="button" class="btn btn-success btn-xs sab-touch-btn" onclick="sabSaveCustomFact('${escapeHtml(day.key)}','${escapeHtml(ex.id)}')">💾 Сохранить факт</button>
                                </div>
                            </div>
                        `;
                    }
                    return `
                        <div class="sab-ex-item ${exOpen ? "is-open" : ""}">
                            <button type="button" class="sab-ex-head" onclick="toggleSabExAccordion('${escapeHtml(day.key)}','${escapeHtml(ex.id)}')">
                                <span class="sab-ex-title">${exChev} ${escapeHtml(ex.title)}</span>
                                ${statusPillHtml(entry)}
                            </button>
                            ${exBody}
                        </div>
                    `;
                }).join("") + `</div>`;
            }

            return `
                <div class="sab-day-card ${isToday ? "is-today" : ""}">
                    <button type="button" class="sab-day-head" onclick="toggleSabDayAccordion('${escapeHtml(day.key)}')">
                        <div class="sab-day-meta">
                            <div class="sab-day-title">${chev} ${escapeHtml(day.title)} ${isToday ? `<span class="sab-today-badge">${escapeHtml(dayBadgeLabel)}</span>` : ""}</div>
                            <div class="text-xs text-muted">${escapeHtml(day.subtitle)} · ${doneCount}/${day.exercises.length}</div>
                        </div>
                    </button>
                    ${bodyHtml}
                </div>
            `;
        }).join("");

        // 1.1 Merge ALL timed sessions AND untimed marked days from logsByDate / workoutDays / dailyHistory
        const mergedHistory = window.buildMergedWorkoutHistory(st, days);
        const recentHistory = mergedHistory.slice(0, 30);
        const historyListHtml = recentHistory.length === 0
            ? `<div class="text-xs text-muted">Пока нет отмеченных тренировок.</div>`
            : recentHistory.map(item => {
                const durBadge = item.durationSec > 0 ? formatClock(item.durationSec) : "без таймера";
                const timePart = item.range ? ` · ${escapeHtml(item.range)}` : "";
                const exArr = Array.isArray(item.exercises) ? item.exercises : [];
                const exHtml = exArr.length > 0
                    ? `<div class="text-xs text-muted mt-1">${escapeHtml(exArr.map(x => `${x.status === "done" ? "✓" : (x.status === "partial" ? "≈" : "⏭")} ${x.title || x.id}${x.fact ? ` (${x.fact})` : ""}`).join(" · "))}</div>`
                    : `<div class="text-xs text-muted mt-1">Отметка тренировки без списка упражнений</div>`;
                return `
                    <div class="sab-history-item">
                        <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                            <b>${escapeHtml(item.date || "")}${timePart}</b>
                            <span class="badge-pill text-xs">${escapeHtml(durBadge)}</span>
                        </div>
                        <div class="text-xs text-primary mt-1">${escapeHtml(item.dayTitle || "Тренировка")}</div>
                        ${exHtml}
                    </div>
                `;
            }).join("");

        const statsHtml = buildWorkoutStatsHtml(st, days, mergedHistory, today);
        const prevStatsOpen = Boolean(document.getElementById("sabStatsDetails")?.open);

        const historySpoilerHtml = `
            <details id="sabStatsDetails" class="settings-subacc mt-2"${prevStatsOpen ? " open" : ""}>
                <summary class="settings-acc-summary text-primary">
                    <span class="settings-acc-title">📊 Статистика выполнения</span>
                    <span class="settings-acc-chevron" aria-hidden="true">▾</span>
                </summary>
                <div class="settings-subacc-body flex-col gap-2">
                    ${statsHtml}
                </div>
            </details>
            <details id="sabHistoryDetails" class="settings-subacc mt-2"${prevHistoryOpen ? " open" : ""}>
                <summary class="settings-acc-summary text-primary">
                    <span class="settings-acc-title">🕒 История тренировок (${mergedHistory.length})</span>
                    <span class="settings-acc-chevron" aria-hidden="true">▾</span>
                </summary>
                <div class="settings-subacc-body flex-col gap-1">
                    ${historyListHtml}
                </div>
            </details>
        `;

        root.innerHTML = topBarHtml + `<div class="flex-col gap-2">${daysHtml}</div>` + historySpoilerHtml;
        startFrameAnimationForOpenCard();
        if (workoutSwRunning) startGlobalTickIfNeeded();
        if (exSwRunningId) startExTickIfNeeded();
    };

    function sanitizeYoutubeUrl(raw) {
        const s = String(raw || "").trim();
        if (!s) return "";
        try {
            const u = new URL(s.startsWith("http") ? s : `https://${s}`);
            const h = u.hostname.toLowerCase();
            if (u.protocol !== "https:" && u.protocol !== "http:") return "";
            if (h === "youtu.be" || h.endsWith("youtube.com") || h.endsWith("youtube-nocookie.com")) {
                return u.href;
            }
            return "";
        } catch (_) {
            return "";
        }
    }

    window.sabSaveYoutubeLink = (exId) => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const st = ensureState();
        const inp = document.getElementById(`sabYtInput_${exId}`);
        const raw = String(inp?.value || "").trim();
        if (!raw) {
            delete st.youtubeLinks[exId];
            window.saveUIState && window.saveUIState();
            window.renderSabProgramUI();
            window.showToast && window.showToast("🗑 Ссылка YouTube очищена");
            return;
        }
        const safe = sanitizeYoutubeUrl(raw);
        if (!safe) {
            window.showToast && window.showToast("⚠️ Введи корректную ссылку YouTube (youtu.be или youtube.com)");
            return;
        }
        st.youtubeLinks[exId] = safe;
        window.saveUIState && window.saveUIState();
        window.renderSabProgramUI();
        window.showToast && window.showToast("💾 Ссылка YouTube сохранена");
    };

    window.sabOpenYoutubeLink = (exId) => {
        const st = ensureState();
        const safe = sanitizeYoutubeUrl(st?.youtubeLinks?.[exId] || "");
        if (!safe) {
            window.showToast && window.showToast("⚠️ Сначала сохрани ссылку YouTube");
            return;
        }
        try {
            if (window.AndroidBridge && window.AndroidBridge.openExternalUrl) {
                window.AndroidBridge.openExternalUrl(safe);
                return;
            }
        } catch (_) {}
        window.open(safe, "_blank", "noopener,noreferrer");
    };

    window.sabSetStatsPeriod = (period) => {
        const st = ensureState();
        if (!["day", "week", "month", "year"].includes(period)) return;
        st.statsPeriod = period;
        window.renderSabProgramUI();
    };

    window.buildMergedWorkoutHistory = (stArg, daysArg) => {
        const st = stArg || ensureState() || {};
        const days = daysArg || buildProgramDays(getCurrentWeek(), getPullOrderLabel());
        const dayTitleByKey = {};
        const exTitleById = {
            kav_daily_jeff: "Джефф (архив: общий блок)",
            kav_daily_jeff_joints: "Джефф: суглобы",
            kav_daily_jeff_scoliosis: "Джефф: сколиоз / гиперлордоз",
            kav_daily_jeff_abs: "Джефф: пресс",
            kav_daily_moriarty: "Мориарти: дыхание и медитация",
            kav_old_squat_3313: "Приседания (3-3-1-3)"
        };
        exTitleById[["sab", "band", "row", "finish"].join("_")] = "Тяга к животу (архив ID)";
        days.forEach(d => {
            dayTitleByKey[d.key] = d.title;
            (d.exercises || []).forEach(e => { exTitleById[e.id] = e.title; });
        });

        const byDate = {};
        // 1) Timed session logs
        (st.sessionLogs || []).forEach(s => {
            if (!s || !s.date) return;
            const d = String(s.date);
            if (!byDate[d]) {
                byDate[d] = {
                    date: d,
                    dayTitle: s.dayTitle || dayTitleByKey[s.dayKey] || "Тренировка",
                    range: (s.startTime && s.endTime) ? `${s.startTime}–${s.endTime}` : (s.time || ""),
                    durationSec: 0,
                    exercises: [],
                    _seen: new Set()
                };
            }
            byDate[d].durationSec += Math.max(0, Number(s.durationSec) || 0);
            if (!byDate[d].range && s.startTime && s.endTime) byDate[d].range = `${s.startTime}–${s.endTime}`;
            if (s.dayTitle) byDate[d].dayTitle = s.dayTitle;
            (Array.isArray(s.exercises) ? s.exercises : []).forEach(ex => {
                if (!ex || !ex.id) return;
                if (!byDate[d]._seen.has(ex.id)) {
                    byDate[d]._seen.add(ex.id);
                    byDate[d].exercises.push({
                        id: ex.id,
                        title: ex.title || exTitleById[ex.id] || ex.id,
                        status: ex.status || "done",
                        fact: ex.fact || ""
                    });
                }
            });
        });

        // 2) All untimed marked exercises from st.logsByDate
        Object.keys(st.logsByDate || {}).forEach(d => {
            const logMap = st.logsByDate[d];
            if (!logMap || typeof logMap !== "object") return;
            const entries = Object.entries(logMap).filter(([, v]) => v && (v.status === "done" || v.status === "partial" || v.status === "skipped"));
            if (entries.length === 0) return;
            if (!byDate[d]) {
                const cyc = getCycleKeyForDate(d);
                byDate[d] = {
                    date: d,
                    dayTitle: dayTitleByKey[cyc] || "Тренировка",
                    range: "",
                    durationSec: 0,
                    exercises: [],
                    _seen: new Set()
                };
            }
            entries.forEach(([exId, v]) => {
                if (!byDate[d]._seen.has(exId)) {
                    byDate[d]._seen.add(exId);
                    byDate[d].exercises.push({
                        id: exId,
                        title: exTitleById[exId] || exId,
                        status: v.status,
                        fact: v.fact || ""
                    });
                }
            });
        });

        // 3) Legacy workoutDays / dailyHistory marks with no individual exercises
        const extraDays = new Set(Array.isArray(AppState?.workoutDays) ? AppState.workoutDays : []);
        Object.keys(AppState?.dailyHistory || {}).forEach(d => {
            if (AppState.dailyHistory[d]?.workout) extraDays.add(d);
        });
        extraDays.forEach(d => {
            if (!/^\d{4}-\d{2}-\d{2}$/.test(d)) return;
            if (!byDate[d]) {
                const cyc = getCycleKeyForDate(d);
                byDate[d] = {
                    date: d,
                    dayTitle: dayTitleByKey[cyc] || "Тренировка",
                    range: "",
                    durationSec: 0,
                    exercises: [],
                    _seen: new Set()
                };
            }
        });

        return Object.values(byDate)
            .map(({ _seen, ...rest }) => rest)
            .sort((a, b) => String(b.date).localeCompare(String(a.date)));
    };

    function buildWorkoutStatsHtml(st, days, mergedHistory, todayStr) {
        const period = ["day", "week", "month", "year"].includes(st.statsPeriod) ? st.statsPeriod : "week";
        const spanDays = period === "day" ? 1 : (period === "week" ? 7 : (period === "month" ? 30 : 365));
        const byDate = {};
        mergedHistory.forEach(it => { byDate[it.date] = it; });

        const todayParts = todayStr.split("-").map(Number);
        const todayDt = new Date(todayParts[0], todayParts[1] - 1, todayParts[2], 12, 0, 0, 0);
        const dateList = [];
        for (let i = spanDays - 1; i >= 0; i--) {
            const dt = new Date(todayDt.getTime() - i * 86400000);
            dateList.push(`${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, "0")}-${String(dt.getDate()).padStart(2, "0")}`);
        }

        let greenDays = 0;
        let yellowDays = 0;
        let squatDays = 0;
        let totalSec = 0;
        const exCounts = {};
        const dots = [];

        dateList.forEach(d => {
            const item = byDate[d];
            const exs = item?.exercises || [];
            const hasDone = exs.some(x => x.status === "done") || (item && exs.length === 0);
            const hasPartial = exs.some(x => x.status === "partial");
            let dot = "⚪";
            if (hasDone) { greenDays++; dot = "🟢"; }
            else if (hasPartial) { yellowDays++; dot = "🟡"; }
            if (spanDays <= 30) dots.push(`<span title="${escapeHtml(d)}">${dot}</span>`);
            if (item) totalSec += Math.max(0, Number(item.durationSec) || 0);
            if (exs.some(x => x.id === "kav_old_squat_3313" && (x.status === "done" || x.status === "partial"))) squatDays++;
            exs.forEach(x => {
                if (x.status === "done" || x.status === "partial") {
                    exCounts[x.id] = (exCounts[x.id] || 0) + 1;
                }
            });
        });

        let streak = 0;
        for (let i = 0; i < 365; i++) {
            const dt = new Date(todayDt.getTime() - i * 86400000);
            const ds = `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, "0")}-${String(dt.getDate()).padStart(2, "0")}`;
            const item = byDate[ds];
            const active = Boolean(item && ((item.exercises || []).some(x => x.status === "done" || x.status === "partial") || (item.exercises || []).length === 0));
            if (active) streak++;
            else if (i === 0) continue; // don't break streak if today hasn't started yet
            else break;
        }

        const pct = Math.round(((greenDays + yellowDays * 0.5) / spanDays) * 100);
        const mkTab = (p, lbl) => `<button type="button" class="btn ${period === p ? "btn-primary" : "btn-outline"} btn-xs sab-touch-btn" style="flex:1;" onclick="sabSetStatsPeriod('${p}')">${lbl}</button>`;
        const trackedExLabels = [
            ["kav_old_squat_3313", "Приседания"],
            ["kav_daily_jeff_joints", "Джефф: суглобы"],
            ["kav_daily_jeff_scoliosis", "Джефф: сколиоз"],
            ["kav_daily_jeff_abs", "Джефф: пресс"],
            ["kav_daily_jeff", "Джефф (архив)"],
            ["kav_daily_moriarty", "Мориарти"]
        ];
        const exBreakdownHtml = trackedExLabels
            .filter(([id]) => (exCounts[id] || 0) > 0 || id !== "kav_daily_jeff")
            .map(([id, label]) => `<div class="flex justify-between text-xs"><span>${escapeHtml(label)}</span><b>${exCounts[id] || 0} дн.</b></div>`)
            .join("");

        return `
            <div class="flex gap-1">${mkTab("day", "День")}${mkTab("week", "Неделя")}${mkTab("month", "Месяц")}${mkTab("year", "Год")}</div>
            ${dots.length > 0 ? `<div class="flex gap-1" style="flex-wrap:wrap; font-size:14px; line-height:1.3;">${dots.join("")}</div>` : ""}
            <div class="grid-2 gap-1 text-xs">
                <div class="card bg-dark" style="padding:6px 8px;">Выполнено: <b class="text-success">${pct}%</b> (${greenDays}🟢 ${yellowDays}🟡)</div>
                <div class="card bg-dark" style="padding:6px 8px;">Серия: <b class="text-primary">${streak} дн.</b></div>
                <div class="card bg-dark" style="padding:6px 8px;">Приседания: <b>${squatDays} дн.</b></div>
                <div class="card bg-dark" style="padding:6px 8px;">По таймеру: <b>${totalSec > 0 ? formatClock(totalSec) : "00:00"}</b></div>
            </div>
            <div class="flex-col gap-1" style="padding:4px 2px;">${exBreakdownHtml}</div>
        `;
    }
})();
