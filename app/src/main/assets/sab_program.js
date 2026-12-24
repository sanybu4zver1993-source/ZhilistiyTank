"use strict";

// 12-недельная программа SAB 5-в-1 + Кавальер (простой живой русский язык, без англицизмов и духоты).
// Новые уникальные ID kav_* не трогают старые записи и пресеты sab_*.
(function () {
    const MEDIA_WEBP_KEYS = new Set([
        "pullup_neutral", "pullup_chinup", "pullup_wide", "pullup_scapular", "pullup_band",
        "dips_triceps", "dips_hold", "knee_raise", "knee_raise_side", "squat_bw",
        "glute_bridge", "rdl", "lunge", "pushup", "floor_press",
        "bicep_curl", "bar_row", "band_row", "plank", "cat_stretch"
    ]);

    // Короткие наглядные SVG-схемы для редкого домашнего инвентаря и 4 ступеней со стулом.
    function buildInlineSvg(svgKey) {
        switch (svgKey) {
            case "kav_pos_1_top":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: верхняя точка со стулом">
                    <rect x="20" y="14" width="180" height="7" rx="3.5" fill="#38bdf8"/>
                    <rect x="128" y="92" width="44" height="6" rx="2" fill="#94a3b8"/><line x1="133" y1="98" x2="133" y2="124" stroke="#64748b" stroke-width="3"/><line x1="167" y1="98" x2="167" y2="124" stroke="#64748b" stroke-width="3"/>
                    <g class="sab-anim-hold-top">
                        <circle cx="110" cy="24" r="10" fill="#e2e8f0"/>
                        <line x1="110" y1="34" x2="110" y2="72" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                        <line x1="94" y1="38" x2="94" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="126" y1="38" x2="126" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="110" y1="72" x2="140" y2="84" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                        <line x1="140" y1="84" x2="146" y2="92" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <text x="14" y="118" fill="#38bdf8" font-size="11" font-weight="700">1. Подбородок выше — замри</text>
                </svg>`;
            case "kav_pos_2_crown":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: макушка у перекладины">
                    <rect x="20" y="14" width="180" height="7" rx="3.5" fill="#38bdf8"/>
                    <rect x="128" y="92" width="44" height="6" rx="2" fill="#94a3b8"/><line x1="133" y1="98" x2="133" y2="124" stroke="#64748b" stroke-width="3"/><line x1="167" y1="98" x2="167" y2="124" stroke="#64748b" stroke-width="3"/>
                    <g class="sab-anim-hold-mid">
                        <circle cx="110" cy="34" r="10" fill="#e2e8f0"/>
                        <line x1="110" y1="44" x2="110" y2="80" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                        <line x1="90" y1="48" x2="90" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="130" y1="48" x2="130" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="110" y1="80" x2="146" y2="92" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <path d="M40 42 L40 24" stroke="#f59e0b" stroke-width="3" marker-end="url(#arr)"/><polygon points="36,27 44,27 40,19" fill="#f59e0b"/>
                    <text x="14" y="118" fill="#38bdf8" font-size="11" font-weight="700">2. Макушка у трубы — локти ~90°</text>
                </svg>`;
            case "kav_pos_3_mid":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: середина, локти согнуты">
                    <rect x="20" y="14" width="180" height="7" rx="3.5" fill="#38bdf8"/>
                    <rect x="128" y="96" width="44" height="6" rx="2" fill="#94a3b8"/><line x1="133" y1="102" x2="133" y2="125" stroke="#64748b" stroke-width="3"/><line x1="167" y1="102" x2="167" y2="125" stroke="#64748b" stroke-width="3"/>
                    <g class="sab-anim-hold-low">
                        <circle cx="110" cy="48" r="10" fill="#e2e8f0"/>
                        <line x1="110" y1="58" x2="110" y2="90" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                        <line x1="88" y1="56" x2="88" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="132" y1="56" x2="132" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="110" y1="90" x2="148" y2="96" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <text x="14" y="118" fill="#38bdf8" font-size="11" font-weight="700">3. Полпути — таз и пресс напряги</text>
                </svg>`;
            case "kav_pos_4_scap":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: плечи вниз, лопатки сведены">
                    <rect x="20" y="14" width="180" height="7" rx="3.5" fill="#38bdf8"/>
                    <g class="sab-anim-scap">
                        <circle cx="110" cy="54" r="10" fill="#e2e8f0"/>
                        <line x1="110" y1="64" x2="110" y2="100" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                        <line x1="92" y1="62" x2="92" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                        <line x1="128" y1="62" x2="128" y2="18" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <path d="M74 52 L74 72" stroke="#22c55e" stroke-width="3"/><polygon points="70,69 78,69 74,77" fill="#22c55e"/>
                    <path d="M146 52 L146 72" stroke="#22c55e" stroke-width="3"/><polygon points="142,69 150,69 146,77" fill="#22c55e"/>
                    <text x="10" y="120" fill="#22c55e" font-size="11" font-weight="700">4. Руки прямые — плечи от ушей вниз</text>
                </svg>`;
            case "cornix":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: кистевой эспандер">
                    <g transform="translate(110,62)">
                        <g class="sab-anim-squeeze-l"><rect x="-38" y="-36" width="14" height="68" rx="6" fill="#38bdf8" transform="rotate(-12 -31 0)"/></g>
                        <g class="sab-anim-squeeze-r"><rect x="24" y="-36" width="14" height="68" rx="6" fill="#38bdf8" transform="rotate(12 31 0)"/></g>
                        <circle cx="0" cy="-32" r="14" fill="none" stroke="#f59e0b" stroke-width="6"/>
                        <text x="-18" y="4" fill="#e2e8f0" font-size="10" font-weight="700">1-2-3</text>
                    </g>
                    <text x="16" y="118" fill="#38bdf8" font-size="11" font-weight="700">Плавно сжал — 2с держи — 3с отпускай</text>
                </svg>`;
            case "extensor":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: резинка паутинка для разгибания пальцев">
                    <g transform="translate(110,58)">
                        <ellipse cx="0" cy="0" rx="34" ry="26" fill="none" stroke="#a855f7" stroke-width="5" class="sab-anim-expand"/>
                        <circle cx="-26" cy="-14" r="6" fill="#e2e8f0"/><circle cx="0" cy="-24" r="6" fill="#e2e8f0"/>
                        <circle cx="26" cy="-14" r="6" fill="#e2e8f0"/><circle cx="-18" cy="18" r="6" fill="#e2e8f0"/>
                        <circle cx="18" cy="18" r="6" fill="#e2e8f0"/>
                    </g>
                    <text x="18" y="118" fill="#c084fc" font-size="11" font-weight="700">Раскрывай пальцы широко и плавно</text>
                </svg>`;
            case "donut":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: кистевое кольцо пончик">
                    <g transform="translate(110,58)">
                        <ellipse cx="0" cy="0" rx="34" ry="30" fill="none" stroke="#22c55e" stroke-width="14" class="sab-anim-donut"/>
                        <path d="M-48 0 L-30 0" stroke="#f59e0b" stroke-width="3"/><path d="M48 0 L30 0" stroke="#f59e0b" stroke-width="3"/>
                    </g>
                    <text x="20" y="118" fill="#22c55e" font-size="11" font-weight="700">Сожми кольцо и просто замри</text>
                </svg>`;
            case "gyroball":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: шар гиробол для кисти">
                    <g transform="translate(110,56)">
                        <circle cx="0" cy="0" r="32" fill="#0f172a" stroke="#38bdf8" stroke-width="4"/>
                        <g class="sab-anim-spin">
                            <ellipse cx="0" cy="0" rx="22" ry="10" fill="none" stroke="#22c55e" stroke-width="4"/>
                            <circle cx="22" cy="0" r="4" fill="#f59e0b"/>
                        </g>
                    </g>
                    <text x="18" y="118" fill="#38bdf8" font-size="11" font-weight="700">Крути кистью по кругу в самом конце</text>
                </svg>`;
            case "wall_sit":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: стульчик у стены">
                    <line x1="60" y1="12" x2="60" y2="108" stroke="#64748b" stroke-width="6"/>
                    <line x1="40" y1="108" x2="180" y2="108" stroke="#475569" stroke-width="3"/>
                    <circle cx="72" cy="34" r="10" fill="#e2e8f0"/>
                    <line x1="72" y1="44" x2="72" y2="76" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                    <line x1="72" y1="76" x2="112" y2="76" stroke="#38bdf8" stroke-width="7" stroke-linecap="round"/>
                    <line x1="112" y1="76" x2="112" y2="105" stroke="#38bdf8" stroke-width="6" stroke-linecap="round"/>
                    <text x="128" y="64" fill="#f59e0b" font-size="11" font-weight="700" class="sab-anim-pulse">ДЕРЖИ</text>
                    <text x="18" y="124" fill="#38bdf8" font-size="11" font-weight="700">Спина к стене, колени 90°, не рыпайся</text>
                </svg>`;
            case "lsit_bent":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: уголок с согнутыми ногами в упоре">
                    <rect x="34" y="54" width="60" height="8" rx="4" fill="#38bdf8"/>
                    <rect x="34" y="18" width="10" height="84" rx="4" fill="#64748b"/>
                    <circle cx="62" cy="24" r="10" fill="#e2e8f0"/>
                    <line x1="62" y1="34" x2="62" y2="74" stroke="#22c55e" stroke-width="7" stroke-linecap="round"/>
                    <g class="sab-anim-tuck">
                        <line x1="62" y1="74" x2="112" y2="64" stroke="#f59e0b" stroke-width="7" stroke-linecap="round"/>
                        <line x1="112" y1="64" x2="122" y2="86" stroke="#f59e0b" stroke-width="6" stroke-linecap="round"/>
                    </g>
                    <text x="16" y="120" fill="#22c55e" font-size="11" font-weight="700">Подкрути таз вперёд и держи колени</text>
                </svg>`;
            case "forearm_hang":
                return `<svg viewBox="0 0 220 130" class="sab-svg" role="img" aria-label="Схема: хват за перекладину для предплечий">
                    <rect x="20" y="22" width="180" height="9" rx="4.5" fill="#38bdf8"/>
                    <g class="sab-anim-scap">
                        <line x1="76" y1="26" x2="76" y2="90" stroke="#e2e8f0" stroke-width="10" stroke-linecap="round"/>
                        <line x1="144" y1="26" x2="144" y2="90" stroke="#e2e8f0" stroke-width="10" stroke-linecap="round"/>
                        <rect x="64" y="16" width="24" height="18" rx="6" fill="#22c55e"/>
                        <rect x="132" y="16" width="24" height="18" rx="6" fill="#22c55e"/>
                    </g>
                    <text x="18" y="118" fill="#22c55e" font-size="11" font-weight="700">Сжимай трубу плотно, мизинец включён</text>
                </svg>`;
            default:
                return "";
        }
    }

    function getPhaseInfo(week) {
        const w = Math.max(1, Math.min(52, Number(week) || 1));
        if (w <= 2) return { code: "m1_12", label: "Месяц 1 (нед. 1–2): старт без насилия", isDeload: false };
        if (w <= 4) return { code: "m1_34", label: "Месяц 1 (нед. 3–4): закрепляем базу", isDeload: false };
        if (w === 5) return { code: "deload5", label: "Разгрузочная неделя (−40% подходов)", isDeload: true };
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
        if (st.splitMode !== "four_day" && st.splitMode !== "eod") st.splitMode = "eod";
        if (!st.customMedia || typeof st.customMedia !== "object") st.customMedia = {};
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
        return st?.splitMode === "four_day" ? "four_day" : "eod";
    }

    function localEpochDayNow() {
        const d = new Date();
        const utc = Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
        return Math.floor(utc / 86400000);
    }

    // Возвращает ключ активного дня: "day_a" | "day_b" | "day_c" | "day_rest"
    function getTodayCycleKey() {
        const split = getSplitMode();
        const dow = new Date().getDay(); // 0=вс, 1=пн, ...
        if (split === "four_day") {
            if (dow === 1) return "day_b"; // Пн — Толчок
            if (dow === 2) return "day_c"; // Вт — Ноги и кор
            if (dow === 4) return "day_a"; // Чт — Тяга и хват
            if (dow === 6) return "day_a"; // Сб — доп. тяга/хват/спина
            return "day_rest";
        }
        let anchor = 0;
        try {
            if (window.AndroidBridge && window.AndroidBridge.getVikaCallConfigJson) {
                const parsed = JSON.parse(window.AndroidBridge.getVikaCallConfigJson() || "{}");
                anchor = Number(parsed.cycleAnchorDayEpoch) || 0;
            }
        } catch (_) {}
        const todayEpoch = localEpochDayNow();
        if (anchor <= 0) anchor = todayEpoch;
        const delta = todayEpoch - anchor;
        const isRest = ((delta % 2) + 2) % 2 !== 0;
        if (isRest) return "day_rest";
        const step = (((Math.floor(delta / 2)) % 3) + 3) % 3;
        return step === 0 ? "day_b" : (step === 1 ? "day_c" : "day_a");
    }

    // Строит полный список дней и упражнений под выбранную неделю и порядок 1→2→3→4 / 4→3→2→1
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
                title: "1. Верхняя точка (подбородок выше трубы)",
                target: deload ? "1–2 раза × 3–5 с удержания" : (isM1Early ? "2 раза × 5 с" : "2–3 раза × 6–8 с"),
                timedSec: 5,
                mediaType: "svg",
                mediaKey: "kav_pos_1_top",
                cue: "Встань на крепкий стул, подтяни грудь к трубе, ноги на стуле как костыль. Мизинец и безымянный сжаты — замри и держи.",
                painSwap: "Если плечо ноет сильнее 2 из 10 — скидывай до лёгкого виса или тяни резинку к животу."
            },
            {
                id: "kav_pos_2_crown",
                title: "2. Макушка у перекладины",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5 с",
                timedSec: 5,
                mediaType: "svg",
                mediaKey: "kav_pos_2_crown",
                cue: "Опустись чуть ниже, чтобы макушка была возле трубы. До потолка 34 см — не дёргай головой вверх!",
                painSwap: "Болит плечо — не терпи, переключись на тягу лёгкой петли/палки."
            },
            {
                id: "kav_pos_3_mid",
                title: "3. Середина (локти примерно 90°)",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5–6 с",
                timedSec: 5,
                mediaType: "svg",
                mediaKey: "kav_pos_3_mid",
                cue: "Не болтайся как сопля — ноги чуть вперёд, пресс и жопу напряги. Спину держи ровной.",
                painSwap: "При боли в плече > 2 из 10 — пропусти и сделай мягкую тягу петли."
            },
            {
                id: "kav_pos_4_scap",
                title: "4. Вис на прямых руках (плечи вниз)",
                target: deload ? "1–2 раза × 8–10 с" : (isM1Early ? "2 раза × 10–15 с" : (isM2 ? "2–3 раза × 20–30 с" : "3 раза × 30–45 с")),
                timedSec: isM3 ? 45 : (isM2 ? 25 : 15),
                mediaType: "svg",
                mediaKey: "kav_pos_4_scap",
                cue: "Висишь на прямых руках, плечи опусти от ушей, сведи лопатки и держи. Не виси мешком!",
                painSwap: "Тянет плечо — слегка подставь ноги на стул и сними часть веса."
            }
        ];
        const orderedChair = orderLabel === "4→3→2→1" ? [...chairPositions].reverse() : chairPositions;

        const dayAExercises = [
            ...orderedChair,
            {
                id: "kav_pullup_par_17",
                title: "Узкий хват за 2 внутренние ручки (ладони друг к другу)",
                target: deload ? "2×1–2 без отказа" : (isM1Early ? "2–3×1–3 чистых или медленно опускаться 2×4–5 с" : (isM1Late ? "3×2–3 без отказа" : (isM2 ? "4×2–3 чистых" : "5–6×2–4 (можно по чуть-чуть в течение дня)"))),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_neutral",
                cue: "Старт со стула без прыжка! Грудь к трубе, локти примерно под 45°, медленно опускайся вниз, не падай камнем.",
                painSwap: "Болит плечо — меняй на медленное опускание с опорой ногой на стул или тягу лёгкой резины."
            },
            {
                id: "kav_pullup_chinup",
                title: "Подтягивания обратным хватом на бицепс (ладони к себе)",
                target: deload ? "1×1–2 легко" : (isM1Early ? "2×1–2 (или медленно вниз 4 с)" : (isM2 ? "2–3×2–3 чистых" : "3×3–4 чистых")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_chinup",
                cue: "Не болтайся как сопля — ноги чуть вперёд, пресс и жопу напряги. Плечи от ушей вниз, подбородок спокойно выше трубы.",
                painSwap: "Тянет плечо — замени на сгибания с гантелями на бицепс."
            },
            ...(isM3 ? [{
                id: "kav_pullup_wide_92",
                title: "Широкий хват 92 см (открыт только при 0 боли)",
                target: deload ? "1×2 легко" : "2×2–3 чистых",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_wide",
                cue: "Только если плечо вообще не ноет! Запас до потолка 34 см — не дёргай головой вверх.",
                painSwap: "Малейшая боль в плече — сразу обратно на узкий хват 17 см!"
            }] : []),
            {
                id: "kav_pullup_band_assist",
                title: "Помощь с резинкой (если сил не хватает)",
                target: deload ? "1×4–5 легко" : "2×4–6 ровно",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_band",
                cue: "Резину вешай только лёгкую на центральный крюк (никаких тяжёлых мешков!). Помощь ровная, без рывков.",
                painSwap: "Если некомфортно — замени на тягу палки или лёгкой петли."
            },
            {
                id: "kav_band_row_finish",
                title: "Добивка: тяга палки / лёгкой петли",
                target: deload ? "1×12 легко" : "2×12–15",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "band_row",
                cue: "Своди лопатки и не задирай плечи. Отличный безопасный вариант, если спина или плечо устали.",
                painSwap: "Можно делать сидя с минимальным натяжением."
            },
            ...(isM2 || isM3 ? [{
                id: "kav_forearm_bar",
                title: "Предплечья на турнике (укрепление хвата)",
                target: deload ? "1×15 с" : "2×20–30 с",
                timedSec: 25,
                mediaType: "svg",
                mediaKey: "forearm_hang",
                cue: "Сжимай перекладину всей ладонью с мизинцем. Ставь строго в самом конце тяги!",
                painSwap: "Устали кисти — скидывай на паутинку."
            }] : []),
            {
                id: "kav_old_bar_row",
                title: "Старая база: тяга гантелей/штанги в наклоне",
                target: deload ? "1×10 легко" : "2×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "bar_row",
                cue: "Спина ровная, тяни к поясу, не дёргай поясницей.",
                painSwap: "Бережёшь спину — оставь только тягу лёгкой петли."
            },
            {
                id: "kav_old_bicep_curl",
                title: "Старая база: бицепс с гантелями",
                target: deload ? "1×10" : "2×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "bicep_curl",
                cue: "Локти прижаты к бокам, не раскачивай корпус.",
                painSwap: "При усталости рук просто пропусти."
            },
            {
                id: "kav_grip_cornix",
                title: "Хват (строго в конце!): кистевой эспандер Корникс ~32 кг",
                target: deload ? "1×12 на руку" : "2×15–20 на руку (1-2-3)",
                timedSec: 0,
                mediaType: "svg",
                mediaKey: "cornix",
                cue: "Делай только после турника! Правая рука чуть легче, без боли в костяшках.",
                painSwap: "Ноет кисть — снизь усилие или отдохни."
            },
            {
                id: "kav_grip_extensor",
                title: "Хват (в конце): резинка паутинка (разгибатели)",
                target: deload ? "2×15" : "3×20–25 на руку",
                timedSec: 0,
                mediaType: "svg",
                mediaKey: "extensor",
                cue: "Раскрывай пальцы широко и плавно — отлично разгружает локти и сухожилия.",
                painSwap: "Безопасное движение — просто уменьши число повторов."
            },
            {
                id: "kav_grip_donut",
                title: "Хват (в конце): кольцо пончик ~30 кг (замри и держи)",
                target: deload ? "2×15 с" : "3×20–30 с (≤2 раз в неделю)",
                timedSec: 25,
                mediaType: "svg",
                mediaKey: "donut",
                cue: "Сжал и просто замри и держи. Не жми максимум каждый день — давай связкам 2–3 дня отдыха.",
                painSwap: "Тянет предплечье — оставь только паутинку."
            },
            ...(isM3 ? [{
                id: "kav_grip_bp_iso",
                title: "Хват для давления: Корникс ~10 кг (замри и держи)",
                target: "4×2 мин по очереди (3 р/нед после замеров)",
                timedSec: 120,
                mediaType: "svg",
                mediaKey: "cornix",
                cue: "Мягкое усилие ~30% (10 кг). Дыши ровно, не задерживай дыхание!",
                painSwap: "Устала кисть — сократи до 60–90 с."
            }] : []),
            {
                id: "kav_grip_gyro",
                title: "Хват (самый финал): шар гиробол",
                target: deload ? "2×45 с" : "3×60–90 с на руку",
                timedSec: 60,
                mediaType: "svg",
                mediaKey: "gyroball",
                cue: "Строго в самом конце тренировки, когда турник уже закрыт!",
                painSwap: "Жжёт кисть раньше времени — останови секундомер и запиши факт."
            }
        ];

        const dayBExercises = [
            {
                id: "kav_old_pushup",
                title: "Отжимания от пола (старая база)",
                target: deload ? "2×8–10 легко" : (isM1Early ? "3×10–12" : "3–4×12–15"),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pushup",
                cue: "Локти под ~45° к корпусу, не разводи в стороны! Тело прямое, пресс напряжён.",
                painSwap: "Болит плечо — ставь руки на диван/стол выше, так легче."
            },
            {
                id: "kav_old_floor_press",
                title: "Жим гантелей лёжа на полу (старая база)",
                target: deload ? "2×8 легко" : "3×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "floor_press",
                cue: "Локти ~45°, пол ограничивает глубину и бережёт плечи. Без рывков!",
                painSwap: "Любой прострел в плече — снижай вес."
            },
            {
                id: "kav_dip_hold",
                title: "Упор на брусьях (просто замри и держи)",
                target: deload ? "2×10–15 с" : (isM1Early ? "2–3×15–20 с" : "3×25–35 с"),
                timedSec: 20,
                mediaType: "svg",
                mediaKey: "kav_pos_4_scap",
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
                cue: "Локти ближе к телу, не проваливайся глубже прямого угла! Никогда не делай обратные отжимания от дивана.",
                painSwap: "Боль в плече > 2 из 10 — сразу стоп! Замени на упор (замри и держи) или жим на полу."
            }] : []),
            {
                id: "kav_old_dips_hold_fallback",
                title: "Запасной упор на брусьях с мягкой осанкой",
                target: "2×15 с",
                timedSec: 15,
                mediaType: "webp",
                mediaKey: "dips_hold",
                cue: "Делай только если плечи спокойны. Дыши ровно, без дрожи и перенапряжения.",
                painSwap: "При боли > 2/10 — полностью пропускай без потери серии."
            }
        ];

        const dayCExercises = [
            {
                id: "kav_old_squat_3313",
                title: "Приседания 3-3-1-3 (старая база)",
                target: deload ? "2×8 плавно" : (isM1Early ? "3×10 до колен" : (isM1Late ? "4×10" : "5×10–12")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "squat_bw",
                cue: "Темп 3 вниз — 3 пауза — 1 вверх — 3 наверху. Без ударов в коленях, дыхание спокойное.",
                painSwap: "Ноет колено — уменьшай глубину и темп, держись за опору."
            },
            {
                id: "kav_old_glute_bridge",
                title: "Ягодичный мост лёжа (старая база)",
                target: deload ? "2×10" : "3×12–15",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "glute_bridge",
                cue: "Поднимай таз, сжимая жопу наверху на 1–2 секунды, поясницу не перегибай.",
                painSwap: "Удобнее двумя ногами — не лезь на одну."
            },
            {
                id: "kav_old_rdl",
                title: "Румынская тяга с гантелями (старая база)",
                target: deload ? "2×8 легко" : "3×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "rdl",
                cue: "Спина строго ровная, таз отводи назад — тяни заднюю поверхность бедра.",
                painSwap: "Поясница устала — снижай вес до нуля или замени на мост."
            },
            {
                id: "kav_old_lunge",
                title: "Выпады на месте (старая база)",
                target: deload ? "1×8 на ногу" : "2×8–10 на ногу",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "lunge",
                cue: "Шаг спокойный, корпус прямой, колено задней ноги не бей об пол.",
                painSwap: "Тянет колено — замени на стульчик у стены."
            },
            {
                id: "kav_old_wall_sit",
                title: "Стульчик у стены (старая база)",
                target: deload ? "2×20 с" : "3×30–45 с",
                timedSec: 30,
                mediaType: "svg",
                mediaKey: "wall_sit",
                cue: "Спина плотно прижата к стене, колени ~90°, просто замри и держи.",
                painSwap: "Если тяжело — присядь чуть выше."
            },
            {
                id: "kav_knee_raise",
                title: "Подъём согнутых коленей в упоре на SAB",
                target: deload ? "2×6 легко" : (isM1Early ? "2–3×8–10" : "3×10–12"),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "knee_raise",
                cue: "Подкрути таз вперёд, как будто задницу под себя поджимаешь, не просто ногами махай! Плечи держи вниз.",
                painSwap: "Безопаснее прямых ног на полу, пока нет снимка спины."
            },
            ...(isM2 || isM3 ? [{
                id: "kav_knee_raise_side",
                title: "Колени влево-вправо (косые мышцы)",
                target: deload ? "1×6 на сторону" : "2×8 на сторону",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "knee_raise_side",
                cue: "Плавно подкручивай таз вбок, без раскачки как маятник.",
                painSwap: "Отдаёт в поясницу — вернись к обычному подъёму коленей."
            }, {
                id: "kav_lsit_bent",
                title: "Уголок с согнутыми ногами в упоре (замри и держи)",
                target: deload ? "1×10 с" : "2×12–20 с",
                timedSec: 15,
                mediaType: "svg",
                mediaKey: "lsit_bent",
                cue: "Подкрути таз вперёд, колени к груди, спина без прогиба — просто замри и держи.",
                painSwap: "Держи столько, сколько выходит без боли в спине."
            }] : []),
            {
                id: "kav_old_plank",
                title: "Планка на локтях (старая база)",
                target: deload ? "2×20 с" : "3×30–45 с",
                timedSec: 35,
                mediaType: "webp",
                mediaKey: "plank",
                cue: "Пресс и жопу напряги, поясницу не проваливай — замри и держи.",
                painSwap: "Устали плечи — стань на колени."
            },
            {
                id: "kav_old_cat_stretch",
                title: "Разминка спины «кошка-собака» + осанка",
                target: "1–2×10 плавных волн",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "cat_stretch",
                cue: "Мягко прогибай и округляй спину с ровным дыханием. Никаких резких хрустов!",
                painSwap: "Делай в самой комфортной амплитуде."
            }
        ];

        const dayRestExercises = [
            {
                id: "kav_rest_walk",
                title: "Спокойная ходьба 15 минут + сон и белок",
                target: "15 мин пешком",
                timedSec: 900,
                mediaType: "svg",
                mediaKey: "kav_pos_4_scap",
                cue: "Сегодня законный отдых! Не лезь на турник, лучше выспись, добери белок и разомни ноги ходьбой.",
                painSwap: "Нет сил идти далеко — просто потянись дома и попей воды."
            },
            {
                id: "kav_rest_posture",
                title: "Лёгкая осанка и «кошка-собака»",
                target: "5 минут спокойно",
                timedSec: 300,
                mediaType: "webp",
                mediaKey: "cat_stretch",
                cue: "Расправь плечи, пару минут подыши ровно, сними напряжение со спины.",
                painSwap: "Отдыхай с чистой совестью."
            }
        ];

        return [
            { key: "day_a", title: `День А — Тяга, Турник и Хват (${orderLabel})`, subtitle: "4 ступени со стулом · подтягивания · добивка · хват строго в конце", exercises: dayAExercises },
            { key: "day_b", title: "День Б — Толчок (грудь, плечи, брусья)", subtitle: "отжимания · жим на полу · упор на брусьях · брусья до 90° при 0 боли", exercises: dayBExercises },
            { key: "day_c", title: "День В — Ноги и Кор", subtitle: "приседания 3-3-1-3 · мост · румынская · стульчик · колени в упоре · планка", exercises: dayCExercises },
            { key: "day_rest", title: "День отдыха — Восстановление", subtitle: "сон · белок 125–150 г · ходьба 15 минут · лёгкая осанка", exercises: dayRestExercises }
        ];
    }

    // Состояние UI (один открытый аккордеон + одна активная покадровая анимация = минимум RAM)
    let openDayKey = null;
    let openExKey = null;
    let frameToggle = false;
    let frameTimerId = null;

    // Общий секундомер тренировки (простой счёт вверх, без авто-отдыха и пищалок)
    let workoutSwRunning = false;
    let workoutSwStartMs = 0;
    let workoutSwElapsedMs = 0;
    let workoutSwTickId = null;

    // Маленький секундомер внутри открытого упражнения
    let exSwRunningId = null;
    let exSwStartMs = 0;
    let exSwElapsedSec = 0;
    let exSwTickId = null;

    function formatClock(secTotal) {
        const s = Math.max(0, Math.floor(secTotal));
        const mm = String(Math.floor(s / 60)).padStart(2, "0");
        const ss = String(s % 60).padStart(2, "0");
        return `${mm}:${ss}`;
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

    function renderMediaHtml(ex) {
        let customUrl = "";
        try {
            if (window.AndroidBridge && window.AndroidBridge.hasExerciseMedia && window.AndroidBridge.hasExerciseMedia(ex.id)) {
                customUrl = window.AndroidBridge.getExerciseMediaUrl(ex.id) || "";
            }
        } catch (_) {}

        let mediaInner = "";
        let badgeTxt = "";
        if (customUrl) {
            const isVideo = /\.(mp4|webm|mov)(\?|$)/i.test(customUrl);
            mediaInner = isVideo
                ? `<video src="${escapeHtml(customUrl)}" autoplay loop muted playsinline class="sab-media-img"></video>`
                : `<img src="${escapeHtml(customUrl)}" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = "Свой файл";
        } else if (ex.mediaType === "webp" && MEDIA_WEBP_KEYS.has(ex.mediaKey)) {
            mediaInner = `<img id="sabActiveFrameImg" data-webp-key="${escapeHtml(ex.mediaKey)}" src="ex/${escapeHtml(ex.mediaKey)}_0.webp" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = "Анимация 2 кадра";
        } else {
            mediaInner = buildInlineSvg(ex.mediaKey);
            badgeTxt = "Схема (можно свой файл)";
        }

        const hasCustom = Boolean(customUrl);
        return `
            <div class="sab-media-box">
                <div class="sab-media-stage">${mediaInner}</div>
                <div class="sab-media-foot">
                    <span class="text-xs text-muted">${badgeTxt}</span>
                    <div class="flex gap-1">
                        <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabPickCustomMedia('${escapeHtml(ex.id)}')">📎 Свой файл</button>
                        ${hasCustom ? `<button type="button" class="btn btn-danger btn-xs sab-touch-btn" onclick="sabClearCustomMedia('${escapeHtml(ex.id)}')" aria-label="Сбросить свой файл">✕</button>` : ""}
                    </div>
                </div>
            </div>
        `;
    }

    function getTodayLogsMap() {
        const st = ensureState();
        if (!st) return {};
        const day = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
        if (!st.logsByDate[day] || typeof st.logsByDate[day] !== "object") {
            st.logsByDate[day] = {};
        }
        return st.logsByDate[day];
    }

    function statusPillHtml(entry) {
        if (!entry || !entry.status) return `<span class="sab-pill sab-pill-empty">ожидает</span>`;
        if (entry.status === "done") return `<span class="sab-pill sab-pill-done">✓ сделано</span>`;
        if (entry.status === "partial") return `<span class="sab-pill sab-pill-part">≈ частично</span>`;
        if (entry.status === "skipped") return `<span class="sab-pill sab-pill-skip">⏭ пропущено</span>`;
        return `<span class="sab-pill sab-pill-empty">ожидает</span>`;
    }

    function updateGlobalStopwatchDom() {
        const el = document.getElementById("sabGlobalSwClock");
        const btn = document.getElementById("sabGlobalSwBtn");
        const totalSec = workoutSwRunning
            ? (workoutSwElapsedMs + (Date.now() - workoutSwStartMs)) / 1000
            : workoutSwElapsedMs / 1000;
        if (el) el.textContent = formatClock(totalSec);
        if (btn) {
            btn.textContent = workoutSwRunning ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку";
            btn.className = workoutSwRunning ? "btn btn-danger btn-sm sab-touch-btn" : "btn btn-success btn-sm sab-touch-btn";
        }
    }

    window.toggleSabGlobalStopwatch = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        window.haptic && window.haptic(25);
        if (!workoutSwRunning) {
            workoutSwRunning = true;
            workoutSwStartMs = Date.now();
            if (workoutSwTickId) clearInterval(workoutSwTickId);
            workoutSwTickId = setInterval(updateGlobalStopwatchDom, 500);
            updateGlobalStopwatchDom();
        } else {
            workoutSwElapsedMs += Date.now() - workoutSwStartMs;
            workoutSwRunning = false;
            if (workoutSwTickId) {
                clearInterval(workoutSwTickId);
                workoutSwTickId = null;
            }
            const durSec = Math.max(1, Math.round(workoutSwElapsedMs / 1000));
            const st = ensureState();
            const day = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
            const activeDayKey = openDayKey || getTodayCycleKey();
            st.sessionLogs.push({
                id: "sess_" + Date.now().toString(36),
                date: day,
                dayKey: activeDayKey,
                week: getCurrentWeek(),
                order: getPullOrderLabel(),
                durationSec: durSec,
                ts: Date.now()
            });
            if (st.sessionLogs.length > 180) st.sessionLogs = st.sessionLogs.slice(-180);
            if (window.logEvent) {
                window.logEvent("workout", {
                    source: "sab_stopwatch",
                    dayKey: activeDayKey,
                    durationSec: durSec,
                    week: getCurrentWeek()
                });
            }
            workoutSwElapsedMs = 0;
            updateGlobalStopwatchDom();
            window.saveUIState && window.saveUIState();
            window.showToast && window.showToast(`✅ Тренировка записана: ${formatClock(durSec)}`);
            window.renderSabProgramUI();
        }
    };

    window.toggleSabExStopwatch = (exId) => {
        const isSameRunning = exSwRunningId === exId;
        if (isSameRunning) {
            exSwElapsedSec += Math.round((Date.now() - exSwStartMs) / 1000);
            stopExStopwatch();
        } else {
            stopExStopwatch();
            exSwRunningId = exId;
            exSwStartMs = Date.now();
            exSwElapsedSec = 0;
            exSwTickId = setInterval(() => {
                const live = exSwElapsedSec + Math.round((Date.now() - exSwStartMs) / 1000);
                const c = document.getElementById(`sabExSwClock_${exId}`);
                if (c) c.textContent = formatClock(live);
                const cp = document.getElementById(`sabExSwCopy_${exId}`);
                if (cp) cp.textContent = `Вписать ${live} с`;
            }, 500);
        }
        const btn = document.getElementById(`sabExSwBtn_${exId}`);
        if (btn) btn.textContent = exSwRunningId === exId ? "⏹ Стоп" : "▶ Старт";
        const c = document.getElementById(`sabExSwClock_${exId}`);
        if (c) c.textContent = formatClock(exSwRunningId === exId ? 0 : exSwElapsedSec);
        const cp = document.getElementById(`sabExSwCopy_${exId}`);
        if (cp) cp.textContent = `Вписать ${exSwElapsedSec} с`;
    };

    window.copySabExSwToFact = (exId) => {
        const live = exSwRunningId === exId
            ? exSwElapsedSec + Math.round((Date.now() - exSwStartMs) / 1000)
            : exSwElapsedSec;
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
        window.renderSabProgramUI();
    };

    function markExerciseStatus(dayKey, exId, status, extraObj) {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        const st = ensureState();
        const logs = getTodayLogsMap();
        const prev = logs[exId];
        logs[exId] = Object.assign({
            status,
            ts: Date.now(),
            dayKey,
            week: getCurrentWeek()
        }, extraObj || {});
        if (window.logEvent) {
            window.logEvent("custom_exercise", {
                source: "sab_kav",
                exerciseId: exId,
                dayKey,
                status,
                fact: extraObj?.fact || "",
                pain: extraObj?.pain ?? null,
                note: extraObj?.note || ""
            });
        }

        // Если закрыли полностью хотя бы первое подтягивание в День А — сдвигаем счётчик для чередования 1→2→3→4 ↔ 4→3→2→1
        if (dayKey === "day_a" && status === "done" && !prev && (exId === "kav_pullup_par_17" || exId === "kav_pos_4_scap" || exId === "kav_pos_1_top")) {
            const alreadyCountedToday = st._lastDayACountedDate === (window.todayKey ? window.todayKey() : "");
            if (!alreadyCountedToday && Object.keys(logs).filter(k => logs[k].dayKey === "day_a" && logs[k].status === "done").length >= 3) {
                st.workoutSessionCount = Number(st.workoutSessionCount || 0) + 1;
                st._lastDayACountedDate = window.todayKey ? window.todayKey() : "";
                window.showToast && window.showToast(`🔥 День А засчитан! Следующий порядок: ${getPullOrderLabel()}`);
            }
        }

        // Авто-переход к следующему упражнению внутри дня
        if (status === "done" || status === "skipped") {
            const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
            const day = days.find(d => d.key === dayKey);
            if (day) {
                const idx = day.exercises.findIndex(e => e.id === exId);
                const next = day.exercises.slice(idx + 1).find(e => !logs[e.id] || logs[e.id].status !== "done");
                openExKey = next ? next.id : null;
            }
        }
        stopExStopwatch();
        window.saveUIState && window.saveUIState();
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

    window.sabSaveCustomFact = (dayKey, exId) => {
        const fact = (document.getElementById(`sabFactText_${exId}`)?.value || "").trim().slice(0, 80);
        const painRaw = document.getElementById(`sabFactPain_${exId}`)?.value;
        const pain = Math.max(0, Math.min(10, Math.round(Number(painRaw) || 0)));
        const note = (document.getElementById(`sabFactNote_${exId}`)?.value || "").trim().slice(0, 140);
        if (!fact) {
            window.showToast && window.showToast("Напиши, сколько реально сделал!");
            return;
        }
        markExerciseStatus(dayKey, exId, "partial", { fact, pain, note });
        if (pain > 2) {
            window.showToast && window.showToast("🩹 Боль в плече > 2! Убираем брусья и полный хват, береги связки!");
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
        st.splitMode = st.splitMode === "four_day" ? "eod" : "four_day";
        openDayKey = getTodayCycleKey();
        window.saveUIState && window.saveUIState();
        window.renderSabProgramUI();
        window.showToast && window.showToast(
            st.splitMode === "four_day" ? "📅 График: 4 дня в неделю (месяц 3+)" : "🔁 График: через день"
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
        window.showToast && window.showToast("↩ Возвращена встроенная анимация/схема");
    };

    window.onExerciseMediaUpdated = (exId) => {
        window.renderSabProgramUI();
        window.showToast && window.showToast(`📎 Файл прикреплён!`);
    };

    // Контекст для «Вика · Тренер» (строго простой русский, без англицизмов!)
    window.getSabProgramTodayContext = () => {
        const st = ensureState();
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
            splitMode: split === "four_day" ? "4 дня в неделю" : "через день",
            pullOrderToday: order,
            todayDayKey: activeDay.key,
            todayDayTitle: activeDay.title,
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
        workoutSwElapsedMs = 0;
        const root = document.getElementById("sabProgramAccordionRoot");
        if (root) root.innerHTML = "";
    };

    window.renderSabProgramUI = () => {
        const root = document.getElementById("sabProgramAccordionRoot");
        if (!root) return;
        const st = ensureState();
        if (!st) return;

        const week = getCurrentWeek();
        const ph = getPhaseInfo(week);
        const order = getPullOrderLabel();
        const split = getSplitMode();
        const todayCycleKey = getTodayCycleKey();
        if (openDayKey === null) {
            openDayKey = todayCycleKey;
        }
        const days = buildProgramDays(week, order);
        const logs = getTodayLogsMap();
        const lastSess = st.sessionLogs.length ? st.sessionLogs[st.sessionLogs.length - 1] : null;
        const lastSessTxt = lastSess ? `Последняя: ${formatClock(lastSess.durationSec)} (${lastSess.date})` : "Пока нет замеров";

        const topBarHtml = `
            <div class="card flex-col gap-2 mb-2" style="border-color:rgba(56,189,248,0.45);">
                <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                    <div class="text-xs font-bold" style="color:#38bdf8;">
                        Неделя ${week} · Цикл: ${split === "four_day" ? "4 дня/нед" : "через день"} · Сегодня: ${escapeHtml(order)}
                    </div>
                    <span class="badge-pill text-xs">${escapeHtml(ph.isDeload ? "Разгрузка −40%" : ph.label.split(":")[0])}</span>
                </div>
                <div class="sab-sw-bar">
                    <div>
                        <div class="text-xs text-muted">Общий секундомер</div>
                        <div id="sabGlobalSwClock" class="sab-sw-clock">${formatClock(workoutSwRunning ? (workoutSwElapsedMs + (Date.now() - workoutSwStartMs)) / 1000 : workoutSwElapsedMs / 1000)}</div>
                    </div>
                    <button type="button" id="sabGlobalSwBtn" class="btn ${workoutSwRunning ? "btn-danger" : "btn-success"} btn-sm sab-touch-btn" onclick="toggleSabGlobalStopwatch()">
                        ${workoutSwRunning ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку"}
                    </button>
                </div>
                <div class="text-xs text-muted">${escapeHtml(lastSessTxt)} · Отдых между подходами строго по самочувствию, без пищалок.</div>
                <div class="grid-2 gap-1">
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabAdjustProgramWeek(-1)">−1 нед</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabAdjustProgramWeek(1)">+1 нед</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabShiftCyclePlusOne()">Сдвинуть +1 день</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabToggleSplitMode()">${split === "four_day" ? "🔁 Через день" : "📅 4 дня в неделю"}</button>
                </div>
            </div>
        `;

        const daysHtml = days.map(day => {
            const isToday = day.key === todayCycleKey;
            const isOpen = openDayKey === day.key;
            const doneCount = day.exercises.filter(e => logs[e.id]?.status === "done" || logs[e.id]?.status === "partial").length;
            const chev = isOpen ? "▾" : "▸";

            let bodyHtml = "";
            if (isOpen) {
                bodyHtml = `<div class="sab-day-body">` + day.exercises.map(ex => {
                    const entry = logs[ex.id] || null;
                    const exOpen = openExKey === ex.id;
                    const exChev = exOpen ? "▾" : "▸";
                    let exBody = "";
                    if (exOpen) {
                        const timedHtml = ex.timedSec > 0 ? `
                            <div class="sab-ex-sw">
                                <span id="sabExSwClock_${escapeHtml(ex.id)}" class="sab-ex-sw-clock">${formatClock(exSwRunningId === ex.id ? exSwElapsedSec + Math.round((Date.now() - exSwStartMs) / 1000) : 0)}</span>
                                <button type="button" id="sabExSwBtn_${escapeHtml(ex.id)}" class="btn btn-outline btn-xs sab-touch-btn" onclick="toggleSabExStopwatch('${escapeHtml(ex.id)}')">${exSwRunningId === ex.id ? "⏹ Стоп" : "▶ Старт"}</button>
                                <button type="button" id="sabExSwCopy_${escapeHtml(ex.id)}" class="btn btn-primary btn-xs sab-touch-btn" onclick="copySabExSwToFact('${escapeHtml(ex.id)}')">Вписать сек</button>
                            </div>
                        ` : "";
                        exBody = `
                            <div class="sab-ex-body">
                                ${renderMediaHtml(ex)}
                                <div class="sab-target-box"><b>Сегодня надо сделать:</b> ${escapeHtml(ex.target)}</div>
                                <div class="text-xs" style="line-height:1.4;">${escapeHtml(ex.cue)}</div>
                                <div class="text-xs text-danger" style="line-height:1.35;"><b>Боль в плече &gt; 2 из 10:</b> ${escapeHtml(ex.painSwap)}</div>
                                ${timedHtml}
                                <div class="sab-btn-stack">
                                    <button type="button" class="btn btn-success btn-sm sab-touch-btn" onclick="sabCompleteExerciseFull('${escapeHtml(day.key)}','${escapeHtml(ex.id)}','${escapeHtml(ex.target.replace(/'/g, ""))}')">✓ Выполнил полностью</button>
                                    <div class="grid-2 gap-1">
                                        <button type="button" class="btn btn-primary btn-xs sab-touch-btn" onclick="sabToggleFactForm('${escapeHtml(ex.id)}')">≈ Сделал по-своему</button>
                                        <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabSkipOrSwapExercise('${escapeHtml(day.key)}','${escapeHtml(ex.id)}','${escapeHtml(ex.painSwap.replace(/'/g, ""))}')">⏭ Пропустил / Заменить</button>
                                    </div>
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
                            <div class="sab-day-title">${chev} ${escapeHtml(day.title)} ${isToday ? `<span class="sab-today-badge">СЕГОДНЯ</span>` : ""}</div>
                            <div class="text-xs text-muted">${escapeHtml(day.subtitle)} · ${doneCount}/${day.exercises.length}</div>
                        </div>
                    </button>
                    ${bodyHtml}
                </div>
            `;
        }).join("");

        root.innerHTML = topBarHtml + `<div class="flex-col gap-2">${daysHtml}</div>`;
        startFrameAnimationForOpenCard();
    };
})();
