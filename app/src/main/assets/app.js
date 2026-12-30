"use strict";

window.haptic = (pattern) => {
    try {
        if (navigator.vibrate) navigator.vibrate(pattern);
    } catch (_) {}
};

window.safeParseInt = (val, fallback = 0) => {
    const res = parseInt(val, 10);
    return isNaN(res) ? fallback : res;
};

window.dayKeyFromDate = (dt) => {
    const d = dt instanceof Date ? dt : new Date(dt);
    if (isNaN(d.getTime())) return "";
    const y = d.getFullYear();
    const m = String(d.getMonth() + 1).padStart(2, "0");
    const day = String(d.getDate()).padStart(2, "0");
    return `${y}-${m}-${day}`;
};

window.todayKey = () => window.dayKeyFromDate(new Date());

window.localDayKey = (e) => {
    if (!e) return "";
    if (e.day && /^\d{4}-\d{2}-\d{2}$/.test(e.day)) return e.day;
    if (e.occurred_at) {
        const d = new Date(e.occurred_at);
        if (!isNaN(d.getTime())) return window.dayKeyFromDate(d);
    }
    return "";
};

window.addDaysToDayKey = (dayStr, deltaDays) => {
    const parts = String(dayStr || "").split("-").map(Number);
    if (parts.length !== 3) return window.todayKey();
    const dt = new Date(parts[0], parts[1] - 1, parts[2] + deltaDays, 12, 0, 0, 0);
    return window.dayKeyFromDate(dt);
};

window.escapeHtml = (s) => String(s)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");

window.showToast = (msg, opts) => {
    const existing = document.getElementById("vtActiveToast");
    if (existing) existing.remove();
    const isBottom = opts === "bottom" || Boolean(opts && typeof opts === "object" && opts.position === "bottom");
    const posCss = isBottom
        ? "top:auto;bottom:calc(env(safe-area-inset-bottom, 0px) + 76px);"
        : "top:calc(env(safe-area-inset-top, 0px) + 58px);bottom:auto;";
    const t = document.createElement("div");
    t.id = "vtActiveToast";
    t.innerText = msg;
    t.style.cssText = `position:fixed;${posCss}left:50%;transform:translateX(-50%);background:rgba(187,134,252,0.96);color:#000;padding:9px 15px;border-radius:10px;font-weight:700;font-size:12.5px;line-height:1.3;z-index:10000;box-shadow:0 6px 18px rgba(0,0,0,0.65);text-align:center;max-width:min(92vw, 380px);pointer-events:none;word-break:break-word;`;
    document.body.appendChild(t);
    window.haptic(25);
    setTimeout(() => { if (t.parentNode) t.remove(); }, 2500);
};

window.openAccordionsForElement = (target) => {
    const el = typeof target === "string" ? document.getElementById(target) : target;
    if (!el) return null;
    let node = el;
    while (node && node !== document.body) {
        if (node.tagName === "DETAILS" && !node.open) {
            node.open = true;
        }
        node = node.parentElement;
    }
    return el;
};

window.pasteInputFromClipboardUI = async (inputId, afterFn) => {
    const el = document.getElementById(inputId);
    if (!el) return;
    let txt = "";
    try {
        if (window.AndroidBridge && window.AndroidBridge.readTextFromClipboard) {
            txt = String(window.AndroidBridge.readTextFromClipboard() || "").trim();
        }
    } catch (_) {}
    if (!txt && navigator.clipboard && navigator.clipboard.readText) {
        try {
            txt = String((await navigator.clipboard.readText()) || "").trim();
        } catch (_) {}
    }
    if (!txt) {
        window.openAccordionsForElement(el);
        el.focus();
        return showToast("📋 Буфер обмена пуст — вставь вручную через удержание в поле");
    }
    el.value = txt;
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
    if (typeof afterFn === "function") {
        try { afterFn(txt); } catch (_) {}
    }
    showToast("📋 Ключ вставлен из буфера!");
};

window.openAppModal = (title, htmlContent) => {
    const modal = document.getElementById("appModal");
    document.getElementById("appModalTitle").innerText = title;
    document.getElementById("appModalBody").innerHTML = htmlContent;
    modal.classList.add("open");
};

window.closeAppModal = () => {
    const modal = document.getElementById("appModal");
    modal.classList.remove("open");
    document.getElementById("appModalBody").innerHTML = "";
};

window.DEFAULT_SUPP_META = {
    mag: { id: "mag", label: "💊 Магний глицинат", doseMg: 400, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    taurine: { id: "taurine", label: "⚡ Таурин", doseMg: 1000, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    creatine: { id: "creatine", label: "🏋️ Креатин моногидрат", doseMg: 5000, doseUnit: "мг", dailyDose: 1, unit: "порц", expiresAt: "", lot: "", archived: false },
    omega: { id: "omega", label: "🐟 Omega-3", doseMg: 1000, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    d3: { id: "d3", label: "☀️ Витамин D3", doseMg: 5000, doseUnit: "МЕ", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    k2: { id: "k2", label: "🦴 Витамин K2 (MK-7)", doseMg: 100, doseUnit: "мкг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    multi: { id: "multi", label: "💊 Мультивитамины", doseMg: 1, doseUnit: "табл", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    b2: { id: "b2", label: "💊 Витамин B2", doseMg: 100, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    c300: { id: "c300", label: "🍊 Витамин C", doseMg: 300, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    gaviscon: { id: "gaviscon", label: "🧴 Гавискон (жидкость)", doseMg: 15, doseUnit: "мл", dailyDose: 1, unit: "доз", expiresAt: "", lot: "", archived: false },
    succinic: { id: "succinic", label: "💊 Янтарная кислота", doseMg: 50, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false },
    collagen_chicken: { id: "collagen_chicken", label: "🐔 Коллаген куриный", doseMg: 10, doseUnit: "г", dailyDose: 1, unit: "порц", expiresAt: "", lot: "Домашний холодец (~200 г/день)", archived: false },
    collagen_fish: { id: "collagen_fish", label: "🐟 Коллаген рыбный", doseMg: 10, doseUnit: "г", dailyDose: 1, unit: "порц", expiresAt: "", lot: "", archived: false },
    collagen_beef: { id: "collagen_beef", label: "🐄 Коллаген телячий", doseMg: 10, doseUnit: "г", dailyDose: 1, unit: "порц", expiresAt: "", lot: "", archived: false }
};

window.DEFAULT_SQUAT_PLAN_TEXT = `ПРИСЕДАНИЯ: ПЛАН

ТЕХНИКА
- Стопы вместе
- Руки на опоре на уровне пупка, руки прямые, отклон назад
- Приседать только коленями
- Голени вперёд не уходят
- Спина прямая

ТЕМП (каждый повтор — без отскоков и раскачки)
- Вниз: медленно 3 с (негатив)
- Вверх: быстро/взрывно 1 с (без рывка и раскачки)
- Общее правило: негатив 3–4 с · пауза внизу 1–2 с (где применимо) · подъём 1 с

ДНИ: Каждый день (выполнимо каждый день, можно делать и по чуть-чуть)
Отдых между подходами 2 мин

НЕДЕЛЯ 1
- 3 подхода по 10 · Полглубины
НЕДЕЛЯ 2
- 4 подхода по 10 · Полглубины
НЕДЕЛЯ 3
- 4 подхода по 10 · До уровня колен
НЕДЕЛЯ 4
- 5 подходов по 10 · До уровня колен

ДАЛЬШЕ (с 5-й недели)
- Довести до 5×12, затем добавлять отягощение (рюкзак +5 кг) или полную глубину без потери техники и темпа (вниз 3 с, вверх 1 с).

ПРАВИЛА
- При ЦНС ≤ 20 или боли в коленях — разгрузочная неделя (чуть скинь подходы, дай мышцам выдохнуть).
- Дыхание: плавный вдох вниз, спокойный выдох вверх, без рывков.`;

window.DEFAULT_WEEKLY_WORKOUT_TEXT = `Пн: Приседания (вниз 3с / вверх 1с) + Грудь, плечи и отжимания — отжимания (вниз 3–4с · пауза 1с · вверх 1с), жим гантелей на полу (вниз 3–4с · вверх 1с, локти ~45°) + [SAB 5-в-1] упор на брусьях (статика, стандартный темп) 2–3×15–20с + опц. брусья до 90° (вниз 3–4с · вверх 1с, при 0 боли!)
Вт: Приседания (вниз 3с / вверх 1с) + Ноги, пресс и осанка — пресс лёжа с гантелями (подъём 1–2с · вниз 2–3с), вытяжение, эспандер/шар-гиробол (стандартный темп) + [SAB 5-в-1] подъём коленей в упоре 2–3×8–10 (подкрути таз вперёд!)
Ср: Приседания (вниз 3с / вверх 1с) + Отдых/разминка — подъём таза лёжа на полу, стульчик у стены (статика), ходьба 15 мин
Чт: Приседания (вниз 3с / вверх 1с) + Спина, турник и кисти — [SAB 5-в-1] узкий хват (17 см, вниз 3–4с), обратный хват на бицепс, вис (статика) 3×10–15с, тяга гантелей к животу (вниз 3–4с · вверх 1с); хват: Корникс ~32кг, паутинка, пончик ~30кг, шар-гиробол (стандартный темп)
Пт: Приседания (вниз 3с / вверх 1с) + Спина и руки — тяга гантелей/штанги (вниз 3–4с · вверх 1с), бицепс стоя (вверх 1с · вниз 3–4с · пауза 1с), предплечья
Сб: Приседания (вниз 3с / вверх 1с) + Мобильность и хват — прогиб спины на четвереньках (стандартный темп) + эспандер и шар-гиробол
Вс: Приседания (вниз 3с / вверх 1с) + Итоги — замер талии, сон и восстановление ЦНС (раз в 4 нед — максимумы SAB)`;

window.SAB_EQUIPMENT_INFO = {
    id: "eq_sab_5in1_v2",
    name: "Турник-брусья-пресс SAB 5-в-1 (В2)",
    status: "installed",
    statusLabel: "Установлено (24.12.2026)",
    shoppingItem: "Турник на стену",
    shoppingDone: true,
    mountedIn: "Бетонная стена",
    barHeightCm: 215,
    ceilingHeightCm: 249,
    ceilingClearanceCm: 34,
    reachCm: 48,
    barLengthCm: 92,
    barDiameterMm: 26,
    barNeopreneDiameterMm: 34,
    parallelGripCm: 17,
    dipsWidthCm: 60,
    dipsReachCm: 75,
    pads: "Адаптивная спинка и подлокотники",
    centerHookWarning: "Центральный крюк — НЕ под тяжёлый боксёрский мешок! Длинной резинки нет (только короткие мини-резинки на колени/пальцы).",
    userProfile: "33 года · 173 см · ~98 кг с креатином (~93 кг сухой) · цель 82 кг · травма плеча · нет снимка позвоночника"
};

window.SAB_PRESET_EXERCISES = [
    {
        id: "sab_pullup_par_17",
        name: "SAB: Узкий хват за 2 внутренние ручки (ладони друг к другу)",
        sets: 3,
        reps: "1–3 (или медленно вниз 2×4–5с)",
        note: "ЧТ (основной, щадящий плечу). Старт со стула БЕЗ прыжка: медленно опускайся вниз, не падай камнем. Позже 5–6×2–3 (можно по чуть-чуть в течение дня). Висишь на прямых руках, плечи опусти от ушей, ноги чуть вперёд, пресс и жопу напряги, мизинец+безымянный сжать."
    },
    {
        id: "sab_pullup_chinup",
        name: "SAB: Подтягивания обратным хватом на бицепс (ладони к себе)",
        sets: 2,
        reps: "1–2 (или медленно вниз 2×4с)",
        note: "ЧТ (ладони к себе, бицепс). Старт со стула БЕЗ прыжка, до потолка +34 см — без рывка головой, плечи от ушей вниз."
    },
    {
        id: "sab_pullup_wide_locked",
        name: "SAB: Прямой широкий хват (92 см) — ЗАКРЫТ",
        sets: 1,
        reps: "ТОЛЬКО при 0 боли",
        note: "Не делать на старте! Открыть позже только при 0 боли в плече. Тянуть плавно до подбородка (34 см до потолка)."
    },
    {
        id: "sab_hang_active",
        name: "SAB: Вис на прямых руках (плечи вниз от ушей)",
        sets: 3,
        reps: "10–15с",
        note: "ЧТ (после подтягиваний). Висишь на прямых руках, плечи опусти от ушей, сведи лопатки и держи. Цель: 20–30с за 8 недель, дальше 45с."
    },
    {
        id: "sab_band_row_finish",
        name: "Тяга к животу в наклоне (гантели / палка)",
        sets: 2,
        reps: "12–15",
        hidden: true,
        note: "ЧТ (добивка после подтягиваний). Длинной резинки нет (старый ID sab_band_row_finish сохранён для чтения прошлых логов) — делай тягу к животу в наклоне с гантелями или палкой."
    },
    {
        id: "sab_dip_hold",
        name: "SAB: Упор на брусьях (просто замри и держи)",
        sets: 3,
        reps: "15–20с",
        note: "ПН (грудь, плечи и отжимания). Ширина 60 см, вылет 75 см. Плечи опусти от ушей. Безопасно при боли в плече > 2 из 10."
    },
    {
        id: "sab_dip_90_opt",
        name: "SAB: Отжимания на брусьях (до 90° в локте, если 0 боли)",
        sets: 3,
        reps: "5–8",
        note: "ПН (грудь, плечи и отжимания). ⚠️ Делать ТОЛЬКО при 0 боли в плече! Локти ближе к корпусу. При боли > 2 из 10 — только упор или жим на полу."
    },
    {
        id: "sab_knee_raise",
        name: "SAB: Подъём согнутых коленей в упоре",
        sets: 3,
        reps: "8–10",
        note: "ВТ (ноги, приседания и пресс). Подкрути таз вперёд, как будто задницу под себя поджимаешь, не просто ногами махай! Безопаснее прямых ног, пока нет снимка спины."
    },
    {
        id: "sab_lsit_bent_prog",
        name: "SAB: Колени на весу в упоре (пресс)",
        sets: 2,
        reps: "10–20с",
        note: "ВТ (после уверенных подъёмов коленей). Подкрути таз вперёд, поясницу не прогибай, просто замри и держи."
    },
    {
        id: "sab_grip_cornix",
        name: "Хват (после SAB): Cornix ~32 кг (1-2-3)",
        sets: 2,
        reps: "15–20 / руку",
        note: "ЧТ строго ПОСЛЕ турника! Темп 1-2-3 (или ножницы 32 кг: 3–4×15–20). Правая рука на ступень легче, без боли в костяшках."
    },
    {
        id: "sab_grip_extensor",
        name: "Хват (после SAB): Паутинка (разгибатели)",
        sets: 3,
        reps: "20–25 / руку",
        note: "ЧТ (блок хвата 5–8 мин после турника)."
    },
    {
        id: "sab_grip_donut",
        name: "Хват (после SAB): Пончик ~30 кг (статика)",
        sets: 3,
        reps: "20–30с",
        note: "ЧТ (после турника). Максимальный хват не чаще 2 раз/нед с паузой 2–3 дня."
    },
    {
        id: "sab_grip_bp_iso",
        name: "Изометрия для давления: Cornix ~30% (~10 кг)",
        sets: 4,
        reps: "2 мин по очереди",
        note: "3 раза/нед ПОСЛЕ замеров давления."
    },
    {
        id: "sab_grip_gyro",
        name: "Хват (в конце): Гиробол",
        sets: 3,
        reps: "60–90с / руку",
        note: "ЧТ строго в самом конце блока хвата!"
    },
    {
        id: "sab_squat_daily",
        name: "Приседания (Неумывакин-гибрид · каждый день)",
        sets: 3,
        reps: "10 (вниз 3с · вверх 1с)",
        note: "Каждый день! Темп: вниз медленно 3с, вверх быстро 1с, без отскоков и раскачки. Стопы вместе, руки на опоре, отклон назад."
    },
    {
        id: "dyn_bicep_curl_standing",
        name: "Сгибания рук с гантелями стоя",
        sets: 3,
        reps: "10–12 (вверх 1с · вниз 3–4с · пауза 1с)",
        note: "Темп: вверх быстро 1с, вниз медленно 3–4с, внизу пауза 1с. Локти прижаты, без раскачки и рывков."
    },
    {
        id: "dyn_abs_dumbbell_floor",
        name: "Пресс лёжа с гантелями",
        sets: 3,
        reps: "12–15 (подъём 1–2с · вниз 2–3с)",
        note: "Темп: подъём 1–2с, вниз медленно 2–3с, без рывков и махов."
    },
    {
        id: "dyn_barbell_base",
        name: "Упражнения со штангой (база)",
        sets: 3,
        reps: "8–10 (вниз 3–4с · вверх 1с)",
        note: "Темп: вниз медленно 3–4с, пауза 1–2с внизу (где применимо), вверх быстро 1с, без рывков."
    },
    {
        id: "kav_daily_jeff",
        name: "Джефф: суглобы + сколиоз + пресс (каждый день)",
        sets: 2,
        reps: "10м + 10м",
        note: "Стандартный темп (мобильность/дыхание). Суглобы + против сколиоза (пресс отдельно пока опционально — уже нагружается в сколиоз-блоке). Видео/GIF до 60 сек."
    },
    {
        id: "kav_daily_moriarty",
        name: "Мориарти: дыхание и медитация (каждый день)",
        sets: 3,
        reps: "3–4 раунда · +15с",
        note: "PDF Мориарти: 1) 30–40 мощных вдохов (100%) и пассивных выдохов (~75%). 2) Задержка на выдохе до позыва (обычно 1–3 мин; база 30с/1м/1м30с). 3) Вдох + 15 с (сжать корпус/тазовое дно). 4) 3–4 раунда (или повтор со 2-го). Круги и добавку +сек/+мин к каждому раунду отмечаешь сам. Только лёжа/сидя, не в воде!"
    }
];

window.SAB_MAX_TARGETS = [
    { key: "pullups_par", label: "Подтягивания параллельным (17 см)", unit: "раз" },
    { key: "hang_sec", label: "Вис активный (SAB)", unit: "сек" },
    { key: "dip_hold_sec", label: "Упор на брусьях (статика)", unit: "сек" },
    { key: "dips_90", label: "Отжимания на брусьях ≤90° (0 боли)", unit: "раз" },
    { key: "knee_raises", label: "Подъём коленей в упоре SAB", unit: "раз" }
];

window.DEFAULT_GEMINI_CASCADE = [
    "gemini-4-hydrogen",
    "gemini-3.8-flash",
    "gemini-3.7-flash",
    "gemini-3.6-flash",
    "gemini-3.5-flash",
    "gemini-3-flash-preview",
    "gemma-4-31b-it",
    "gemma-4-26b-a4b-it",
    "gemini-3.1-flash-lite-preview",
    "gemini-3.5-flash-lite",
    "gemini-flash-lite-latest"
];

function createDefaultState() {
    return {
        food: { totalB: 0, totalF: 0, totalU: 0, totalKcal: 0 },
        todayFoodItems: [],
        photoMealsLog: [],
        water: 0,
        waterSettings: {
            enabled: true,
            intervalMin: 0,
            sipMl: 25
        },
        supps: {
            mag: false, taurine: false, creatine: false, omega: false, d3: false, k2: false,
            multi: false, b2: false, c300: false, gaviscon: false, succinic: false,
            collagen_chicken: false, collagen_fish: false, collagen_beef: false
        },
        suppTakenTimes: {},
        suppTakenCounts: {},
        suppsInventory: {
            mag: 30, taurine: 60, creatine: 60, omega: 30, d3: 30, k2: 30,
            multi: 30, b2: 30, c300: 30, gaviscon: 20, succinic: 30,
            collagen_chicken: 30, collagen_fish: 30, collagen_beef: 30
        },
        suppJars: {},
        suppMeta: JSON.parse(JSON.stringify(window.DEFAULT_SUPP_META)),
        caffeineDoses: [],
        workoutDays: [],
        customExercises: [],
        customTimerConfig: {
            name: "Свой подход",
            workSec: 45,
            restSec: 60,
            rounds: 3
        },
        workoutPlan: {
            currentWeek: 1,
            squatPlanText: window.DEFAULT_SQUAT_PLAN_TEXT,
            weeklyScheduleText: window.DEFAULT_WEEKLY_WORKOUT_TEXT
        },
        equipmentList: [JSON.parse(JSON.stringify(window.SAB_EQUIPMENT_INFO))],
        sabMaxRecords: [],
        sabProgramState: {
            splitMode: "weekdays",
            weekdaysMigratedV1: true,
            workoutSessionCount: 0,
            logsByDate: {},
            moriartyLogsByDate: {},
            sessionLogs: [],
            customMedia: {}
        },
        sleepLogs: [],
        pvtHistory: [],
        dailyHistory: {},
        bodyBattery: 85,
        events: [],
        dailyChatLog: {
            day: window.todayKey(),
            trainer: [],
            photographer: []
        },
        avatars: {
            trainerCustom: "",
            trainerDesc: "Кибер-жена Вика: брюнетка с высоким хвостом, неоновый визор у уха и стильная тёмно-фиолетовая техно-куртка",
            visionCustom: "",
            visionDesc: "Вика (сервис разбора еды): кибер-ассистент с голографическим сканером КБЖУ и порций",
            userCustom: "",
            userDesc: "Атлет: тренируется по плану, следит за ЦНС, режимом и суставами",
            shareAvatarWithAi: true
        },
        dossierGallery: [],
        coachRewardGallery: [],
        shownRewardIds: [],
        galleryAiPolicy: {
            autoArchiveMeals: true,
            weeklyPhysiqueDigest: false,
            weeklyMealDigest: false,
            neverSendToCloudAi: false,
            lastWeeklyPhysiqueAt: 0,
            lastWeeklyMealAt: 0
        },
        lastResetDate: window.todayKey(),
        dailyComment: {
            day: window.todayKey(),
            text: "",
            doneTags: [],
            updatedAtTime: "",
            skipCompleted: true
        },
        i18nLang: window.TankI18n ? window.TankI18n.getLanguage() : "ru",
        onboardingDone: false,
        dossier: {
            year: "",
            blood: "",
            height: "173",
            weight: "101",
            waist: "109",
            chest: "",
            biceps: "",
            allergies: "",
            conditions: "3-местный сколиоз, правая кисть, травма плеча, колени, рефлюкс в ремиссии ~1 год",
            goal: "fat_loss",
            waterNorm: 2650,
            region: "",
            cityLat: null,
            cityLon: null,
            cityCountry: "",
            cityCountryCode: "",
            cityTimezone: "",
            cityAdmin1: "",
            fullText: "Досье v4.0: куриный коллаген (старт 06.12.2026 = день 16 на 21.12.2026; 200 г/день — +15–25 г неполноценного белка и ~70–150 ккал без верхнего жира). Опорно-двигательный аппарат: 3-местный сколиоз, правая кисть, травма плеча (локти ~45°), колени. ЖКТ: рефлюкс в ремиссии ~1 год. Цель на сушке при домашней активности: 125–150 г полноценного белка и ~1900–2100 ккал."
        },
        longMemory: { summary: "", updatedAt: 0 },
        savedWeeklyDigests: { meal: null, physique: null },
        customMoods: [],
        apiKeys: {
            trainerKey: "",
            hasTrainerKey: false,
            trainerKeyMasked: "",
            trainerBackupKey: "",
            hasTrainerBackupKey: false,
            trainerBackupKeyMasked: "",
            trainerCustomUrl: "",
            trainerCustomKey: "",
            hasTrainerCustomKey: false,
            trainerCustomKeyMasked: "",
            trainerCustomModel: "",
            trainerModel: "gemini-4-hydrogen",
            trainerModels: window.DEFAULT_GEMINI_CASCADE.slice(),
            visionKey: "",
            hasVisionKey: false,
            visionKeyMasked: "",
            visionBackupKey: "",
            hasVisionBackupKey: false,
            visionBackupKeyMasked: "",
            visionCustomUrl: "",
            visionCustomKey: "",
            hasVisionCustomKey: false,
            visionCustomKeyMasked: "",
            visionCustomModel: "",
            visionModel: "gemini-4-hydrogen",
            visionModels: window.DEFAULT_GEMINI_CASCADE.slice(),
            thinkingLevel: "MEDIUM",
            visionThinkingLevel: "MEDIUM",
            trainerStyle: "cheeky_wife",
            visionStyle: "cheeky_wife",
            syncAiStyles: true,
            nextDnsHost: "",
            orbotSocksEnabled: false,
            alertsInUaToken: "",
            hasAlertsInUaToken: false,
            alertsInUaTokenMasked: "",
            aiPool: [],
            cascadeMigratedV4: true,
            cascadeMigratedV5: true
        },
        coachPush: {
            enabled: false,
            aiEnabled: true,
            lockscreenVisible: false,
            scheduleMode: "full_day",
            rewardDelaySec: 150,
            rewardSendCaptionToAi: true
        },
        cnsTriggers: ["Дроны", "Тревога", "Новости", "Недосып", "Тяж. тренировка"],
        privacy: {
            hideDossierPrivateFromAi: false,
            flagSecureEnabled: true,
            hideMediaPreviewInNotif: false,
            stealthFacadeEnabled: true,
            backgroundAutoLockSec: 180
        },
        macros: [],
        activePots: { green: null, white: null },
        customPotIngredients: {},
        potTare: { green: 0, white: 0 },
        potRecipes: { green: null, white: null },
        blackoutBackup: { rawText: "", rawSavedAtMs: 0, source: "", clearedExplicitly: false },
        lastBriefing: null,
        foodEditErrors: 0
    };
}

window.createDefaultState = createDefaultState;
window.AppState = createDefaultState();

window.VaultSession = {
    unlocked: false,
    slot: 0,
    gen: 0
};

let saveTimer = null;
let alertPollInterval = null;
let lastAirAlertActive = null;
let airAlertState = "OFFLINE_UNKNOWN"; // "OFFLINE_UNKNOWN" | "ACTIVE" | "CLEAR_CONFIRMED" | "STALE"
let lastAirAlertBeforeOffline = null;
let lastSyncedVaultJson = null;
let pendingVaultSaves = [];
let queuedNativeWaterAckIds = [];

window.stripApiSecretsForBrowserFallback = (stateObj) => {
    try {
        const clone = JSON.parse(JSON.stringify(stateObj || {}));
        if (clone.apiKeys && typeof clone.apiKeys === "object") {
            [
                "trainerKey", "trainerBackupKey", "trainerCustomKey",
                "visionKey", "visionBackupKey", "visionCustomKey",
                "alertsInUaToken", "aiPoolJson"
            ].forEach(f => { delete clone.apiKeys[f]; });
            if (Array.isArray(clone.apiKeys.aiPool)) {
                clone.apiKeys.aiPool = clone.apiKeys.aiPool.map(p => {
                    if (!p || typeof p !== "object") return p;
                    const cp = Object.assign({}, p);
                    delete cp.apiKey;
                    return cp;
                });
            }
        }
        return JSON.stringify(clone);
    } catch (_) {
        return "{}";
    }
};

window.markVaultSynced = (payloadStr) => {
    lastSyncedVaultJson = typeof payloadStr === "string" ? payloadStr : null;
    if (lastSyncedVaultJson === null) {
        pendingVaultSaves = [];
        queuedNativeWaterAckIds = [];
    }
};

window.assertVaultUnlocked = () => {
    if (!VaultSession.unlocked) {
        showToast("🔒 Сейф заблокирован");
        return false;
    }
    return true;
};

function safePlainAssign(target, src) {
    if (!src || typeof src !== "object" || Array.isArray(src)) return target;
    for (const k of Object.keys(src)) {
        if (k === "__proto__" || k === "constructor" || k === "prototype") continue;
        target[k] = src[k];
    }
    return target;
}

function finiteOr(val, fallback) {
    const n = Number(val);
    return Number.isFinite(n) ? n : fallback;
}

window.mergeStateWithDefaults = (rawObj) => {
    const def = createDefaultState();
    const safeRaw = (rawObj && typeof rawObj === "object" && !Array.isArray(rawObj)) ? rawObj : {};
    const merged = safePlainAssign(Object.assign({}, def), safeRaw);

    const rawFood = safePlainAssign(Object.assign({}, def.food), merged.food);
    merged.food = {
        totalB: Math.max(0, finiteOr(rawFood.totalB, 0)),
        totalF: Math.max(0, finiteOr(rawFood.totalF, 0)),
        totalU: Math.max(0, finiteOr(rawFood.totalU, 0)),
        totalKcal: Math.max(0, finiteOr(rawFood.totalKcal, 0))
    };
    merged.water = Math.max(0, finiteOr(merged.water, 0));
    merged.bodyBattery = Math.max(5, Math.min(100, Math.round(finiteOr(merged.bodyBattery, 85))));
    merged.foodEditErrors = Math.max(0, Math.round(finiteOr(merged.foodEditErrors, 0)));

    merged.supps = safePlainAssign(Object.assign({}, def.supps), merged.supps);
    merged.suppTakenTimes = safePlainAssign({}, merged.suppTakenTimes);
    merged.suppTakenCounts = safePlainAssign({}, merged.suppTakenCounts);
    Object.keys(merged.supps).forEach(k => {
        if (merged.supps[k] && !(Number(merged.suppTakenCounts[k]) > 0)) {
            merged.suppTakenCounts[k] = 1;
        }
    });
    merged.suppsInventory = safePlainAssign(Object.assign({}, def.suppsInventory), merged.suppsInventory);
    Object.keys(merged.suppsInventory).forEach(k => {
        merged.suppsInventory[k] = Math.max(0, Math.round(finiteOr(merged.suppsInventory[k], 0)));
    });

    const mergedMeta = Object.assign({}, def.suppMeta);
    if (safeRaw.suppMeta && typeof safeRaw.suppMeta === "object" && !Array.isArray(safeRaw.suppMeta)) {
        for (const k of Object.keys(safeRaw.suppMeta)) {
            if (k === "__proto__" || k === "constructor" || k === "prototype") continue;
            const baseItem = mergedMeta[k] || { id: k, label: k, doseMg: 0, doseUnit: "мг", dailyDose: 1, unit: "шт", expiresAt: "", lot: "", archived: false };
            const item = safePlainAssign(Object.assign({}, baseItem), safeRaw.suppMeta[k]);
            item.doseMg = Math.max(0, finiteOr(item.doseMg, baseItem.doseMg || 0));
            item.doseUnit = String(item.doseUnit || baseItem.doseUnit || "мг").trim() || "мг";
            item.dailyDose = Math.max(1, Math.min(20, Math.round(finiteOr(item.dailyDose, baseItem.dailyDose || 1))));
            item.unit = String(item.unit || baseItem.unit || "шт").trim() || "шт";
            item.expiresAt = String(item.expiresAt || "").trim();
            item.lot = String(item.lot || "").trim();
            item.archived = Boolean(item.archived);
            mergedMeta[k] = item;
        }
    }
    if (mergedMeta.d3) {
        const oldD3Lbl = String(mergedMeta.d3.label || "");
        if (oldD3Lbl.includes("K2") || oldD3Lbl === "D3 + K2-MK7") {
            mergedMeta.d3.label = def.suppMeta.d3.label;
        }
    }
    if (!mergedMeta.k2) {
        mergedMeta.k2 = JSON.parse(JSON.stringify(def.suppMeta.k2));
    }
    if (!Object.prototype.hasOwnProperty.call(merged.supps, "k2")) {
        merged.supps.k2 = false;
    }
    if (!Object.prototype.hasOwnProperty.call(merged.suppsInventory, "k2")) {
        merged.suppsInventory.k2 = 30;
    }
    // Migrate legacy combined `collagen` into 3 separate bottles without losing saved stock/expiry/taken state
    const legacyCollagenMeta = mergedMeta.collagen;
    const legacyCollagenTaken = Boolean(merged.supps.collagen);
    const legacyCollagenInv = Object.prototype.hasOwnProperty.call(merged.suppsInventory, "collagen")
        ? merged.suppsInventory.collagen
        : undefined;
    const legacyCollagenCount = merged.suppTakenCounts && merged.suppTakenCounts.collagen !== undefined
        ? merged.suppTakenCounts.collagen
        : undefined;
    const legacyCollagenTime = merged.suppTakenTimes && merged.suppTakenTimes.collagen
        ? merged.suppTakenTimes.collagen
        : undefined;

    ["collagen_chicken", "collagen_fish", "collagen_beef"].forEach(cid => {
        if (!mergedMeta[cid]) {
            mergedMeta[cid] = JSON.parse(JSON.stringify(def.suppMeta[cid]));
            if (cid === "collagen_chicken" && legacyCollagenMeta) {
                mergedMeta[cid].doseMg = finiteOr(legacyCollagenMeta.doseMg, mergedMeta[cid].doseMg);
                mergedMeta[cid].dailyDose = Math.max(1, Math.round(finiteOr(legacyCollagenMeta.dailyDose, 1)));
                if (legacyCollagenMeta.expiresAt) mergedMeta[cid].expiresAt = String(legacyCollagenMeta.expiresAt);
                if (legacyCollagenMeta.lot) mergedMeta[cid].lot = String(legacyCollagenMeta.lot);
                mergedMeta[cid].archived = Boolean(legacyCollagenMeta.archived);
            }
        }
        if (!Object.prototype.hasOwnProperty.call(merged.supps, cid)) {
            merged.supps[cid] = cid === "collagen_chicken" ? legacyCollagenTaken : false;
        }
        if (!Object.prototype.hasOwnProperty.call(merged.suppsInventory, cid)) {
            merged.suppsInventory[cid] = (cid === "collagen_chicken" && legacyCollagenInv !== undefined)
                ? legacyCollagenInv
                : 30;
        }
        if (cid === "collagen_chicken") {
            if (merged.suppTakenCounts && merged.suppTakenCounts[cid] === undefined && legacyCollagenCount !== undefined) {
                merged.suppTakenCounts[cid] = legacyCollagenCount;
            }
            if (merged.suppTakenTimes && !merged.suppTakenTimes[cid] && legacyCollagenTime) {
                merged.suppTakenTimes[cid] = legacyCollagenTime;
            }
        }
    });
    if (mergedMeta.collagen) delete mergedMeta.collagen;
    if (Object.prototype.hasOwnProperty.call(merged.supps, "collagen")) delete merged.supps.collagen;
    if (Object.prototype.hasOwnProperty.call(merged.suppsInventory, "collagen")) delete merged.suppsInventory.collagen;
    if (merged.suppTakenCounts && Object.prototype.hasOwnProperty.call(merged.suppTakenCounts, "collagen")) delete merged.suppTakenCounts.collagen;
    if (merged.suppTakenTimes && Object.prototype.hasOwnProperty.call(merged.suppTakenTimes, "collagen")) delete merged.suppTakenTimes.collagen;
    if (mergedMeta.gaviscon) {
        const oldLbl = String(mergedMeta.gaviscon.label || "");
        if (oldLbl.includes("💊 Гавискон") || oldLbl === "Гавискон 10ml") {
            mergedMeta.gaviscon.label = def.suppMeta.gaviscon.label;
        }
        if (!mergedMeta.gaviscon.unit || mergedMeta.gaviscon.unit === "шт") {
            mergedMeta.gaviscon.unit = "доз";
        }
    }
    merged.suppMeta = mergedMeta;

    // Normalize per-vitamin multi-jar storage (suppJars) and keep suppsInventory synced to jar sum
    const rawJars = (safeRaw.suppJars && typeof safeRaw.suppJars === "object" && !Array.isArray(safeRaw.suppJars))
        ? safeRaw.suppJars
        : {};
    const normalizedJars = {};
    const allSuppKeys = new Set([...Object.keys(mergedMeta), ...Object.keys(merged.suppsInventory || {}), ...Object.keys(rawJars)]);
    allSuppKeys.forEach(k => {
        if (!k || k === "__proto__" || k === "constructor" || k === "prototype") return;
        const rawEntry = rawJars[k];
        let jarsArr = [];
        let activeIdx = 0;
        if (rawEntry && typeof rawEntry === "object" && Array.isArray(rawEntry.jars) && rawEntry.jars.length > 0) {
            jarsArr = rawEntry.jars.slice(0, 20).map(v => Math.max(0, Math.round(finiteOr(v, 0))));
            activeIdx = Math.max(0, Math.min(jarsArr.length - 1, Math.round(finiteOr(rawEntry.activeJarIndex, 0))));
        } else {
            const fallbackQty = Math.max(0, Math.round(finiteOr(merged.suppsInventory?.[k], 30)));
            jarsArr = [fallbackQty];
            activeIdx = 0;
        }
        normalizedJars[k] = { activeJarIndex: activeIdx, jars: jarsArr };
        merged.suppsInventory[k] = jarsArr.reduce((s, v) => s + v, 0);
    });
    merged.suppJars = normalizedJars;

    merged.dossier = safePlainAssign(Object.assign({}, def.dossier), merged.dossier);
    merged.dossier.waist = String(merged.dossier.waist || "").trim().slice(0, 20);
    merged.dossier.chest = String(merged.dossier.chest || "").trim().slice(0, 20);
    merged.dossier.biceps = String(merged.dossier.biceps || "").trim().slice(0, 20);
    merged.dossier.waterNorm = Math.max(500, Math.round(finiteOr(merged.dossier.waterNorm, 3000)));
    if (merged.dossier.region === "Чернігівська область") merged.dossier.region = "Чернигов";
    const presetCity = window.TankCities ? window.TankCities.findPresetByKey(merged.dossier.region) : null;
    const rawLat = merged.dossier.cityLat;
    const rawLon = merged.dossier.cityLon;
    merged.dossier.cityLat = (rawLat !== null && rawLat !== "" && Number.isFinite(Number(rawLat))) ? Number(rawLat) : (presetCity ? presetCity.lat : null);
    merged.dossier.cityLon = (rawLon !== null && rawLon !== "" && Number.isFinite(Number(rawLon))) ? Number(rawLon) : (presetCity ? presetCity.lon : null);
    merged.dossier.cityCountry = String(merged.dossier.cityCountry || (presetCity ? presetCity.country : "")).trim();
    merged.dossier.cityCountryCode = String(merged.dossier.cityCountryCode || (presetCity ? presetCity.countryCode : "")).trim().toUpperCase();
    merged.dossier.cityTimezone = String(merged.dossier.cityTimezone || (presetCity ? presetCity.timezone : "")).trim();
    merged.dossier.cityAdmin1 = String(merged.dossier.cityAdmin1 || (presetCity ? presetCity.admin1 : "")).trim();

    if (window.TankI18n) {
        let pendingOverride = "";
        try {
            pendingOverride = String(localStorage.getItem("vt_lang_pending_override") || "").trim();
        } catch (_) {}
        const candidateLang = pendingOverride && window.TankI18n.LANGUAGES.some(l => l.code === pendingOverride)
            ? pendingOverride
            : String(safeRaw.i18nLang || "ru").trim();
        merged.i18nLang = window.TankI18n.LANGUAGES.some(l => l.code === candidateLang) ? candidateLang : "ru";
    } else {
        merged.i18nLang = String(safeRaw.i18nLang || "ru").trim() || "ru";
    }
    const defWaterCfg = { enabled: true, intervalMin: 0, sipMl: 25 };
    merged.waterSettings = safePlainAssign(defWaterCfg, safeRaw.waterSettings);
    merged.waterSettings.enabled = merged.waterSettings.enabled !== false;
    merged.waterSettings.intervalMin = Math.max(0, Math.min(240, safeParseInt(merged.waterSettings.intervalMin, 0)));
    merged.waterSettings.sipMl = Math.max(15, Math.min(40, safeParseInt(merged.waterSettings.sipMl, 25)));
    const looksConfiguredLegacy = Boolean(
        (Array.isArray(safeRaw.events) && safeRaw.events.length > 0) ||
        (safeRaw.dossier && (safeRaw.dossier.region || safeRaw.dossier.weight || safeRaw.dossier.height))
    );
    merged.onboardingDone = safeRaw.onboardingDone !== undefined
        ? Boolean(safeRaw.onboardingDone)
        : looksConfiguredLegacy;

    const cleanModelList = (list) => (Array.isArray(list) ? list : [])
        .map(m => String(m || "").replace(/^models\//, "").trim())
        .filter(m => m && !/transcribe|nano-banana|tts|embedding|imagen|veo|robotics|native-audio|computer-use|^gemini-2\.5-pro$/i.test(m));
    const rawApiKeys = (safeRaw.apiKeys && typeof safeRaw.apiKeys === "object" && !Array.isArray(safeRaw.apiKeys)) ? safeRaw.apiKeys : {};
    const wasMigratedV5 = rawApiKeys.cascadeMigratedV5 === true;

    merged.apiKeys = safePlainAssign(Object.assign({}, def.apiKeys), rawApiKeys);
    merged.apiKeys.hasTrainerKey = Boolean(rawApiKeys.hasTrainerKey || (rawApiKeys.trainerKey || "").trim());
    merged.apiKeys.trainerKeyMasked = String(rawApiKeys.trainerKeyMasked || "");
    merged.apiKeys.hasTrainerBackupKey = Boolean(rawApiKeys.hasTrainerBackupKey || (rawApiKeys.trainerBackupKey || "").trim());
    merged.apiKeys.trainerBackupKeyMasked = String(rawApiKeys.trainerBackupKeyMasked || "");
    merged.apiKeys.hasTrainerCustomKey = Boolean(rawApiKeys.hasTrainerCustomKey || (rawApiKeys.trainerCustomKey || "").trim());
    merged.apiKeys.trainerCustomKeyMasked = String(rawApiKeys.trainerCustomKeyMasked || "");
    merged.apiKeys.trainerCustomUrl = String(rawApiKeys.trainerCustomUrl || "").trim();
    merged.apiKeys.trainerCustomModel = String(rawApiKeys.trainerCustomModel || "").trim();
    merged.apiKeys.hasVisionKey = Boolean(rawApiKeys.hasVisionKey || (rawApiKeys.visionKey || "").trim());
    merged.apiKeys.visionKeyMasked = String(rawApiKeys.visionKeyMasked || "");
    merged.apiKeys.hasVisionBackupKey = Boolean(rawApiKeys.hasVisionBackupKey || (rawApiKeys.visionBackupKey || "").trim());
    merged.apiKeys.visionBackupKeyMasked = String(rawApiKeys.visionBackupKeyMasked || "");
    merged.apiKeys.hasVisionCustomKey = Boolean(rawApiKeys.hasVisionCustomKey || (rawApiKeys.visionCustomKey || "").trim());
    merged.apiKeys.visionCustomKeyMasked = String(rawApiKeys.visionCustomKeyMasked || "");
    merged.apiKeys.visionCustomUrl = String(rawApiKeys.visionCustomUrl || "").trim();
    merged.apiKeys.visionCustomModel = String(rawApiKeys.visionCustomModel || "").trim();
    merged.apiKeys.hasAlertsInUaToken = Boolean(rawApiKeys.hasAlertsInUaToken || (rawApiKeys.alertsInUaToken || "").trim());
    merged.apiKeys.alertsInUaTokenMasked = String(rawApiKeys.alertsInUaTokenMasked || "");
    const rawPool = Array.isArray(rawApiKeys.aiPool) ? rawApiKeys.aiPool : [];
    merged.apiKeys.aiPool = rawPool
        .filter(p => p && typeof p === "object" && !Array.isArray(p) && String(p.id || "").trim())
        .slice(0, 24)
        .map(p => ({
            id: String(p.id || "").trim(),
            label: String(p.label || "").trim().slice(0, 60),
            provider: String(p.provider || "openai_compat").trim(),
            endpointUrl: String(p.endpointUrl || "").trim(),
            apiKey: (window.AndroidBridge && window.AndroidBridge.updateNativeSecret) ? "" : String(p.apiKey || "").trim(),
            hasKey: Boolean(p.hasKey || (p.apiKey || "").trim()),
            apiKeyMasked: String(p.apiKeyMasked || ""),
            modelId: String(p.modelId || "").trim(),
            enabled: p.enabled !== false,
            priority: Number.isFinite(Number(p.priority)) ? Number(p.priority) : 10,
            roles: Array.isArray(p.roles) ? p.roles.map(r => String(r || "").trim()).filter(Boolean) : ["trainer_chat"],
            thinkingDisabled: Boolean(p.thinkingDisabled),
            allowLoopback: Boolean(p.allowLoopback),
            supportsVision: Boolean(p.supportsVision)
        }));
    delete merged.apiKeys.aiPoolJson;
    if (window.AndroidBridge && window.AndroidBridge.updateNativeSecret) {
        merged.apiKeys.trainerKey = "";
        merged.apiKeys.trainerBackupKey = "";
        merged.apiKeys.trainerCustomKey = "";
        merged.apiKeys.visionKey = "";
        merged.apiKeys.visionBackupKey = "";
        merged.apiKeys.visionCustomKey = "";
        merged.apiKeys.alertsInUaToken = "";
    }
    merged.apiKeys.trainerModels = cleanModelList(merged.apiKeys.trainerModels);
    merged.apiKeys.visionModels = cleanModelList(merged.apiKeys.visionModels);

    if (!wasMigratedV5) {
        const mergeOrdered = (existing) => {
            const base = def.apiKeys.trainerModels.slice();
            (existing || []).forEach(m => { if (!base.includes(m)) base.push(m); });
            return base;
        };
        merged.apiKeys.trainerModels = mergeOrdered(merged.apiKeys.trainerModels);
        merged.apiKeys.visionModels = mergeOrdered(merged.apiKeys.visionModels);
        merged.apiKeys.trainerModel = def.apiKeys.trainerModel;
        merged.apiKeys.visionModel = def.apiKeys.visionModel;
        merged.apiKeys.thinkingLevel = "MEDIUM";
        merged.apiKeys.visionThinkingLevel = "MEDIUM";
    } else {
        if (merged.apiKeys.trainerModels.length === 0) merged.apiKeys.trainerModels = def.apiKeys.trainerModels.slice();
        if (merged.apiKeys.visionModels.length === 0) merged.apiKeys.visionModels = def.apiKeys.visionModels.slice();
        if (!merged.apiKeys.trainerModel) merged.apiKeys.trainerModel = def.apiKeys.trainerModel;
        if (!merged.apiKeys.visionModel) merged.apiKeys.visionModel = def.apiKeys.visionModel;
    }
    merged.apiKeys.trainerStyle = String(merged.apiKeys.trainerStyle || "cheeky_wife");
    merged.apiKeys.visionStyle = String(merged.apiKeys.visionStyle || merged.apiKeys.trainerStyle || "cheeky_wife");
    merged.apiKeys.syncAiStyles = merged.apiKeys.syncAiStyles !== false;
    merged.apiKeys.orbotSocksEnabled = Boolean(merged.apiKeys.orbotSocksEnabled);
    merged.apiKeys.cascadeMigratedV4 = true;
    merged.apiKeys.cascadeMigratedV5 = true;

    const today = window.todayKey();
    const yesterday = window.addDaysToDayKey ? window.addDaysToDayKey(today, -1) : today;
    const chatRetentionMs = 48 * 60 * 60 * 1000;
    const nowMs = Date.now();
    const rawDailyChat = (safeRaw.dailyChatLog && typeof safeRaw.dailyChatLog === "object") ? safeRaw.dailyChatLog : {};
    const keepRecentChatItem = (m) => {
        if (!m || typeof m !== "object") return false;
        if (Number.isFinite(Number(m.ts))) return (nowMs - Number(m.ts)) <= chatRetentionMs;
        return rawDailyChat.day === today || rawDailyChat.day === yesterday;
    };
    merged.dailyChatLog = {
        day: today,
        trainer: Array.isArray(rawDailyChat.trainer) ? rawDailyChat.trainer.filter(keepRecentChatItem).slice(-100) : [],
        photographer: Array.isArray(rawDailyChat.photographer) ? rawDailyChat.photographer.filter(keepRecentChatItem).slice(-80) : []
    };

    merged.avatars = safePlainAssign(Object.assign({}, def.avatars), safeRaw.avatars);
    merged.avatars.trainerCustom = String(merged.avatars.trainerCustom || "");
    merged.avatars.trainerDesc = String(merged.avatars.trainerDesc || def.avatars.trainerDesc).slice(0, 2500);
    merged.avatars.visionCustom = String(merged.avatars.visionCustom || "");
    merged.avatars.visionDesc = String(merged.avatars.visionDesc || def.avatars.visionDesc).slice(0, 2500);
    merged.avatars.userCustom = String(merged.avatars.userCustom || "");
    merged.avatars.userDesc = String(merged.avatars.userDesc || def.avatars.userDesc).slice(0, 2500);
    merged.avatars.shareAvatarWithAi = merged.avatars.shareAvatarWithAi !== false;

    merged.dossierGallery = Array.isArray(safeRaw.dossierGallery)
        ? safeRaw.dossierGallery.filter(g => g && typeof g === "object" && typeof g.id === "string" && g.id.length > 0).slice(-250)
        : [];
    merged.coachRewardGallery = Array.isArray(safeRaw.coachRewardGallery)
        ? safeRaw.coachRewardGallery
            .filter(r => r && typeof r === "object" && typeof r.id === "string" && r.id.length > 0)
            .slice(-60)
            .map(r => ({
                id: String(r.id),
                role: r.role === "vision" ? "vision" : "trainer",
                tags: Array.isArray(r.tags) ? r.tags.slice(0, 8).map(t => String(t)) : [],
                note: String(r.note || "").slice(0, 220),
                ts: Math.max(0, finiteOr(r.ts, Date.now()))
            }))
        : [];
    merged.shownRewardIds = Array.isArray(safeRaw.shownRewardIds)
        ? safeRaw.shownRewardIds.filter(id => typeof id === "string" && id.trim().length > 0).slice(-120)
        : [];
    const rawDc = (safeRaw.dailyComment && typeof safeRaw.dailyComment === "object" && !Array.isArray(safeRaw.dailyComment))
        ? safeRaw.dailyComment
        : {};
    const rawDcDay = /^\d{4}-\d{2}-\d{2}$/.test(String(rawDc.day || "")) ? String(rawDc.day) : today;
    const normDcTags = Array.isArray(rawDc.doneTags)
        ? Array.from(new Set(
            rawDc.doneTags
                .map(t => String(t || "").trim())
                .map(t => t === "buteyko" ? "moriarty" : t)
                .filter(Boolean)
        )).slice(0, 32)
        : [];
    merged.dailyComment = {
        day: rawDcDay,
        text: String(rawDc.text || "").slice(0, 1500),
        doneTags: normDcTags,
        updatedAtTime: String(rawDc.updatedAtTime || "").slice(0, 16),
        skipCompleted: rawDc.skipCompleted !== false
    };
    const rawPol = (safeRaw.galleryAiPolicy && typeof safeRaw.galleryAiPolicy === "object") ? safeRaw.galleryAiPolicy : {};
    merged.galleryAiPolicy = {
        autoArchiveMeals: rawPol.autoArchiveMeals !== false,
        weeklyPhysiqueDigest: Boolean(rawPol.weeklyPhysiqueDigest ?? rawPol.weeklyPhysiqueEnabled),
        weeklyMealDigest: Boolean(rawPol.weeklyMealDigest ?? rawPol.weeklyMealDigestEnabled),
        neverSendToCloudAi: Boolean(rawPol.neverSendToCloudAi),
        lastWeeklyPhysiqueAt: Math.max(0, finiteOr(rawPol.lastWeeklyPhysiqueAt ?? rawPol.lastPhysiqueCheckTs, 0)),
        lastWeeklyMealAt: Math.max(0, finiteOr(rawPol.lastWeeklyMealAt ?? rawPol.lastMealDigestTs, 0))
    };

    merged.coachPush = safePlainAssign(Object.assign({}, def.coachPush), merged.coachPush);
    merged.coachPush.enabled = Boolean(merged.coachPush.enabled);
    merged.coachPush.aiEnabled = merged.coachPush.aiEnabled !== false;
    merged.coachPush.lockscreenVisible = Boolean(merged.coachPush.lockscreenVisible);
    merged.coachPush.scheduleMode = merged.coachPush.scheduleMode === "sparse_3h" ? "sparse_3h" : "full_day";
    merged.coachPush.rewardDelaySec = Math.max(15, Math.min(3600, Math.round(finiteOr(merged.coachPush.rewardDelaySec, 150))));
    merged.coachPush.rewardSendCaptionToAi = merged.coachPush.rewardSendCaptionToAi !== false;

    merged.workoutPlan = safePlainAssign(Object.assign({}, def.workoutPlan), merged.workoutPlan);
    merged.workoutPlan.currentWeek = Math.max(1, Math.min(52, Math.round(finiteOr(merged.workoutPlan.currentWeek, 1))));
    if (!String(merged.workoutPlan.squatPlanText || "").trim()) {
        merged.workoutPlan.squatPlanText = def.workoutPlan.squatPlanText;
    } else {
        merged.workoutPlan.squatPlanText = String(merged.workoutPlan.squatPlanText)
            .replace(/3-1-3-1/g, "3-3-1-3")
            .replace(
                /ТЕМП \(каждый повтор\)\s*\n-\s*Вниз 3 с\s*\n-\s*Пауза внизу 3 с\s*\n-\s*Вверх 1 с \(без рывка\)\s*\n-\s*Пауза вверху 3 с/g,
                "ТЕМП (каждый повтор — без отскоков и раскачки)\n- Вниз: медленно 3 с (негатив)\n- Вверх: быстро/взрывно 1 с (без рывка и раскачки)\n- Общее правило: негатив 3–4 с · пауза внизу 1–2 с (где применимо) · подъём 1 с"
            )
            .replace(/ДНИ:\s*Пн,\s*Ср,\s*Пт/gi, "ДНИ: Каждый день (выполнимо каждый день, можно делать и по чуть-чуть)")
            .replace(/ЦНС \(Body Battery\) ≤ 20/g, "ЦНС ≤ 20")
            .replace(/Body Battery ≤ 20/g, "ЦНС ≤ 20");
    }
    const prevWeekly = String(merged.workoutPlan.weeklyScheduleText || "").trim();
    if (!prevWeekly || prevWeekly.startsWith("Пн: Приседания Неумывакина (темп 3-3-1-3) + кор")) {
        merged.workoutPlan.weeklyScheduleText = def.workoutPlan.weeklyScheduleText;
    } else {
        merged.workoutPlan.weeklyScheduleText = prevWeekly
            .replace(/ТОЛЧОК\s*—\s*грудь и плечи/gi, "Грудь, плечи и отжимания")
            .replace(/НОГИ И КОР/gi, "Ноги, приседания и пресс")
            .replace(/ТЯГА И ХВАТ/gi, "Спина, турник и кисти")
            .replace(/ТОЛЧОК/gi, "Грудь, плечи и отжимания")
            .replace(/старый кор/gi, "старый блок на пресс");
    }
    if (!Array.isArray(merged.customExercises)) {
        merged.customExercises = [];
    } else {
        merged.customExercises = merged.customExercises
            .filter(ex => ex && typeof ex === "object" && String(ex.name || "").trim())
            .slice(0, 60)
            .map(ex => ({
                id: String(ex.id || ("ex_" + Math.random().toString(36).slice(2, 8))),
                name: String(ex.name).trim().slice(0, 100),
                sets: Math.max(1, Math.min(30, Math.round(finiteOr(ex.sets, 3)))),
                reps: String(ex.reps || "10").trim().slice(0, 48),
                note: String(ex.note || "").trim().slice(0, 420)
            }));
    }
    if (!merged.dailyJeffMoriartySeededV1) {
        const dailySeedItems = [
            {
                id: "kav_daily_jeff",
                name: "Джефф: суглобы + сколиоз + пресс (каждый день)",
                sets: 2,
                reps: "10м + 10м",
                note: "Каждый день! Суглобы + против сколиоза (пресс отдельно пока опционально — уже нагружается в сколиоз-блоке)."
            },
            {
                id: "kav_daily_moriarty",
                name: "Мориарти: дыхание и медитация (каждый день)",
                sets: 3,
                reps: "3–4 раунда · +15с",
                note: "PDF Мориарти: 1) 30–40 мощных вдохов (100%) и пассивных выдохов (~75%). 2) Задержка на выдохе до позыва (обычно 1–3 мин; база 30с/1м/1м30с). 3) Вдох + 15 с (сжать корпус/тазовое дно). 4) 3–4 раунда (или повтор со 2-го). Круги и добавку +сек/+мин к каждому раунду отмечаешь сам. Только лёжа/сидя, не в воде!"
            }
        ];
        const existingCustomIds = new Set(merged.customExercises.map(x => String(x?.id || "")));
        dailySeedItems.forEach(item => {
            if (!existingCustomIds.has(item.id)) {
                merged.customExercises.push(item);
                existingCustomIds.add(item.id);
            }
        });
        merged.dailyJeffMoriartySeededV1 = true;
    }
    if (!merged.moriartyPdfDetailsSyncedV1 || !merged.moriartyPdfDetailsSyncedV2) {
        const mItem = merged.customExercises.find(x => x && x.id === "kav_daily_moriarty");
        if (mItem) {
            const oldNote = String(mItem.note || "").trim();
            const isDefaultPlaceholder = !oldNote
                || oldNote.startsWith("Каждый день! После паузы 20 мин")
                || oldNote.startsWith("Стандартный спокойный темп (дыхание/медитация). После паузы")
                || oldNote.includes("сейчас 2 круга, цель 3 круга");
            if (isDefaultPlaceholder) {
                mItem.sets = 3;
                mItem.reps = "3–4 раунда · +15с";
                mItem.note = "PDF Мориарти: 1) 30–40 мощных вдохов (100%) и пассивных выдохов (~75%). 2) Задержка на выдохе до позыва (обычно 1–3 мин; база 30с/1м/1м30с). 3) Вдох + 15 с (сжать корпус/тазовое дно). 4) 3–4 раунда (или повтор со 2-го). Круги и добавку +сек/+мин к каждому раунду отмечаешь сам. Только лёжа/сидя, не в воде!";
            }
        }
        merged.moriartyPdfDetailsSyncedV1 = true;
        merged.moriartyPdfDetailsSyncedV2 = true;
    }
    if (!Array.isArray(merged.equipmentList) || merged.equipmentList.length === 0) {
        merged.equipmentList = [JSON.parse(JSON.stringify(window.SAB_EQUIPMENT_INFO))];
    } else if (!merged.equipmentList.some(item => item && item.id === "eq_sab_5in1_v2")) {
        merged.equipmentList.unshift(JSON.parse(JSON.stringify(window.SAB_EQUIPMENT_INFO)));
    }
    if (!Array.isArray(merged.sabMaxRecords)) {
        merged.sabMaxRecords = [];
    } else {
        merged.sabMaxRecords = merged.sabMaxRecords
            .filter(r => r && typeof r === "object" && r.date)
            .slice(-60);
    }
    if (!merged.sabProgramState || typeof merged.sabProgramState !== "object") {
        merged.sabProgramState = JSON.parse(JSON.stringify(def.sabProgramState));
    } else {
        if (!merged.sabProgramState.weekdaysMigratedV1) {
            merged.sabProgramState.splitMode = "weekdays";
            merged.sabProgramState.weekdaysMigratedV1 = true;
        }
        if (merged.sabProgramState.splitMode !== "weekdays" && merged.sabProgramState.splitMode !== "four_day" && merged.sabProgramState.splitMode !== "eod") {
            merged.sabProgramState.splitMode = "weekdays";
        }
        if (!Number.isFinite(Number(merged.sabProgramState.workoutSessionCount))) merged.sabProgramState.workoutSessionCount = 0;
        if (!merged.sabProgramState.logsByDate || typeof merged.sabProgramState.logsByDate !== "object") merged.sabProgramState.logsByDate = {};
        if (!merged.sabProgramState.moriartyLogsByDate || typeof merged.sabProgramState.moriartyLogsByDate !== "object") merged.sabProgramState.moriartyLogsByDate = {};
        if (!Array.isArray(merged.sabProgramState.sessionLogs)) merged.sabProgramState.sessionLogs = [];
        if (!merged.sabProgramState.customMedia || typeof merged.sabProgramState.customMedia !== "object") merged.sabProgramState.customMedia = {};
    }
    const rawTimerCfg = safePlainAssign(Object.assign({}, def.customTimerConfig), merged.customTimerConfig);
    merged.customTimerConfig = {
        name: String(rawTimerCfg.name || "Свой подход").trim().slice(0, 50) || "Свой подход",
        workSec: Math.max(5, Math.min(3600, Math.round(finiteOr(rawTimerCfg.workSec, 45)))),
        restSec: Math.max(0, Math.min(600, Math.round(finiteOr(rawTimerCfg.restSec, 60)))),
        rounds: Math.max(1, Math.min(30, Math.round(finiteOr(rawTimerCfg.rounds, 3))))
    };

    merged.privacy = safePlainAssign(Object.assign({}, def.privacy), merged.privacy);
    merged.privacy.hideDossierPrivateFromAi = Boolean(merged.privacy.hideDossierPrivateFromAi);
    merged.privacy.flagSecureEnabled = merged.privacy.flagSecureEnabled !== false;
    merged.privacy.hideMediaPreviewInNotif = Boolean(merged.privacy.hideMediaPreviewInNotif);
    merged.privacy.stealthFacadeEnabled = merged.privacy.stealthFacadeEnabled !== false;
    const rawAutoSec = Number(merged.privacy.backgroundAutoLockSec);
    merged.privacy.backgroundAutoLockSec = Number.isFinite(rawAutoSec)
        ? Math.max(0, Math.min(3600, Math.round(rawAutoSec)))
        : 180;

    merged.activePots = safePlainAssign(Object.assign({}, def.activePots), merged.activePots);
    const rawTare = safePlainAssign(Object.assign({}, def.potTare), merged.potTare);
    merged.potTare = {
        green: Math.max(0, finiteOr(rawTare.green, 0)),
        white: Math.max(0, finiteOr(rawTare.white, 0))
    };
    merged.potRecipes = safePlainAssign(Object.assign({}, def.potRecipes), merged.potRecipes);
    merged.customPotIngredients = safePlainAssign({}, merged.customPotIngredients);
    merged.dailyHistory = safePlainAssign({}, merged.dailyHistory);

    if (!Array.isArray(merged.events)) merged.events = [];
    if (!Array.isArray(merged.photoMealsLog)) merged.photoMealsLog = [];
    if (!Array.isArray(merged.sleepLogs)) merged.sleepLogs = [];
    if (!Array.isArray(merged.workoutDays)) merged.workoutDays = [];
    if (!Array.isArray(merged.caffeineDoses)) merged.caffeineDoses = [];
    if (!Array.isArray(merged.todayFoodItems)) merged.todayFoodItems = [];
    if (!Array.isArray(merged.pvtHistory)) merged.pvtHistory = [];
    if (!Array.isArray(merged.macros)) merged.macros = [];
    if (!Array.isArray(merged.cnsTriggers)) merged.cnsTriggers = def.cnsTriggers;
    if (!Array.isArray(merged.customMoods)) merged.customMoods = [];
    else {
        merged.customMoods = merged.customMoods
            .map(m => String(m || "").trim().slice(0, 48))
            .filter(Boolean)
            .slice(-20);
    }
    const rawLm = (safeRaw.longMemory && typeof safeRaw.longMemory === "object") ? safeRaw.longMemory : {};
    merged.longMemory = {
        summary: String(rawLm.summary || "").slice(0, 2400),
        updatedAt: Math.max(0, finiteOr(rawLm.updatedAt, 0))
    };
    const rawSw = (safeRaw.savedWeeklyDigests && typeof safeRaw.savedWeeklyDigests === "object") ? safeRaw.savedWeeklyDigests : {};
    const normDigest = (d) => (d && typeof d === "object" && String(d.text || "").trim())
        ? { text: String(d.text).slice(0, 6000), ts: Math.max(0, finiteOr(d.ts, 0)), source: String(d.source || "").slice(0, 80), count: Math.max(0, finiteOr(d.count, 0)) }
        : null;
    merged.savedWeeklyDigests = {
        meal: normDigest(rawSw.meal),
        physique: normDigest(rawSw.physique)
    };
    const rawBo = (safeRaw.blackoutBackup && typeof safeRaw.blackoutBackup === "object") ? safeRaw.blackoutBackup : {};
    merged.blackoutBackup = {
        rawText: String(rawBo.rawText || "").slice(0, 6000),
        rawSavedAtMs: Math.max(0, finiteOr(rawBo.rawSavedAtMs, 0)),
        source: String(rawBo.source || "").slice(0, 40),
        clearedExplicitly: Boolean(rawBo.clearedExplicitly)
    };
    const rawBr = (safeRaw.lastBriefing && typeof safeRaw.lastBriefing === "object" && !Array.isArray(safeRaw.lastBriefing)) ? safeRaw.lastBriefing : null;
    merged.lastBriefing = (rawBr && String(rawBr.text || "").trim())
        ? {
            mode: ["morning", "workout", "blackout", "evening"].includes(String(rawBr.mode || "")) ? String(rawBr.mode) : "morning",
            text: String(rawBr.text).slice(0, 1200),
            ts: Math.max(0, finiteOr(rawBr.ts, 0)),
            source: String(rawBr.source || "").slice(0, 80)
        }
        : null;
    if (window.reconcileWorkoutHistoryFromState) {
        window.reconcileWorkoutHistoryFromState(merged);
    }
    return merged;
};

let vaultOverflowWarned = false;
let __lastCompactionAtMs = 0;
let __compactionDirty = false;
window.markVaultCompactionDirty = () => { __compactionDirty = true; };

window.recomputeDay = (dayKey) => {
    if (!dayKey || !/^\d{4}-\d{2}-\d{2}$/.test(dayKey)) return;
    if (!AppState.dailyHistory) AppState.dailyHistory = {};

    const allEventsForDay = (AppState.events || []).filter(e => e && window.localDayKey(e) === dayKey);
    const activeEvents = allEventsForDay.filter(e => !e.voided);
    const hasAnyFoodEvents = allEventsForDay.some(e => e.type === "food");
    const activeFoodEvents = activeEvents.filter(e => e.type === "food");

    let kcal = 0, b = 0, f = 0, u = 0;
    const foodItemsRebuilt = [];
    activeFoodEvents.forEach(e => {
        const p = e.payload || {};
        const ek = Math.max(0, Math.round(Number(p.Kcal) || 0));
        const eb = Math.max(0, Math.round(Number(p.B) || 0));
        const ef = Math.max(0, Math.round(Number(p.F) || 0));
        const eu = Math.max(0, Math.round(Number(p.U) || 0));
        kcal += ek;
        b += eb;
        f += ef;
        u += eu;
        foodItemsRebuilt.push({
            eventId: e.id || "",
            name: String(p.name || "Еда"),
            b: eb,
            f: ef,
            u: eu,
            k: ek,
            note: String(p.note || ""),
            time: p.time || new Date(e.occurred_at || Date.now()).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })
        });
    });

    const today = window.todayKey();
    if (dayKey === today && hasAnyFoodEvents) {
        AppState.food = { totalB: b, totalF: f, totalU: u, totalKcal: kcal };
        AppState.todayFoodItems = foodItemsRebuilt;
    }

    const cur = AppState.dailyHistory[dayKey] || {};
    if (hasAnyFoodEvents) {
        AppState.dailyHistory[dayKey] = Object.assign({}, cur, { kcal, b, f, u });
    } else if (dayKey === today) {
        AppState.dailyHistory[dayKey] = Object.assign({}, cur, {
            kcal: Math.round(AppState.food?.totalKcal || 0),
            b: Math.round(AppState.food?.totalB || 0),
            f: Math.round(AppState.food?.totalF || 0),
            u: Math.round(AppState.food?.totalU || 0)
        });
    }
};

function normalizeSuppItemsList(rawList) {
    if (!Array.isArray(rawList)) return [];
    const byKey = new Map();
    rawList.forEach(item => {
        if (!item || typeof item !== "object") return;
        const label = String(item.label || item.key || "").trim().slice(0, 100);
        const key = String(item.key || label).trim().slice(0, 64);
        const count = Math.max(0, Math.round(Number(item.count) || 0));
        if (!key || !label || count <= 0) return;
        const prev = byKey.get(key);
        const time = String(item.time || prev?.time || "").trim().slice(0, 16);
        const doseMg = Math.max(0, Number(item.doseMg ?? prev?.doseMg) || 0);
        const doseUnit = String(item.doseUnit || prev?.doseUnit || "мг").trim().slice(0, 16);
        if (prev) {
            prev.count += count;
            if (item.time) prev.time = time;
        } else {
            byKey.set(key, { key, label, count, time, doseMg, doseUnit });
        }
    });
    return Array.from(byKey.values());
}

function mergeSuppItemsLists(existingList, newList) {
    const a = normalizeSuppItemsList(existingList);
    const b = normalizeSuppItemsList(newList);
    const merged = new Map();
    a.forEach(it => merged.set(it.key, { ...it }));
    b.forEach(it => {
        const cur = merged.get(it.key);
        if (!cur) {
            merged.set(it.key, { ...it });
        } else {
            cur.count = Math.max(cur.count, it.count);
            if (it.label) cur.label = it.label;
            if (it.time) cur.time = it.time;
            if (it.doseMg > 0) cur.doseMg = it.doseMg;
            if (it.doseUnit) cur.doseUnit = it.doseUnit;
        }
    });
    return Array.from(merged.values());
}

function collectSuppItemsFromEvents(eventsList) {
    const byKey = new Map();
    (eventsList || []).forEach(e => {
        if (!e || e.voided || e.type !== "supp_taken") return;
        const p = e.payload || {};
        const label = String(p.label || p.key || "БАД").trim().slice(0, 100);
        const key = String(p.key || label).trim().slice(0, 64);
        const count = Math.max(1, Math.round(Number(p.count) || 1));
        const time = String(p.time || new Date(e.occurred_at || Date.now()).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })).trim().slice(0, 16);
        const metaItem = AppState.suppMeta?.[key];
        const doseMg = Math.max(0, Number(p.doseMg ?? metaItem?.doseMg) || 0);
        const doseUnit = String(p.doseUnit || metaItem?.doseUnit || "мг").trim().slice(0, 16);
        const prev = byKey.get(key);
        if (prev) {
            prev.count += count;
            if (time) prev.time = time;
            if (label && prev.label === prev.key) prev.label = label;
        } else {
            byKey.set(key, { key, label, count, time, doseMg, doseUnit });
        }
    });
    return Array.from(byKey.values());
}

function collectSuppItemsFromLiveState() {
    const meta = AppState.suppMeta || {};
    const counts = AppState.suppTakenCounts || {};
    const times = AppState.suppTakenTimes || {};
    const checked = AppState.supps || {};
    const keys = new Set([...Object.keys(counts), ...Object.keys(checked)]);
    const out = [];
    keys.forEach(k => {
        const item = meta[k];
        const daily = Math.max(1, Math.round(Number(item?.dailyDose) || 1));
        const cnt = counts[k] !== undefined
            ? Math.max(0, Math.round(Number(counts[k]) || 0))
            : (checked[k] ? daily : 0);
        if (cnt <= 0) return;
        out.push({
            key: k,
            label: String(item?.label || k).trim().slice(0, 100),
            count: cnt,
            time: String(times[k] || "").trim().slice(0, 16),
            doseMg: Math.max(0, Number(item?.doseMg) || 0),
            doseUnit: String(item?.doseUnit || "мг").trim().slice(0, 16)
        });
    });
    return out;
}

window.collectSuppSummaryForDay = (dayKey) => {
    if (!dayKey || !/^\d{4}-\d{2}-\d{2}$/.test(dayKey)) {
        return { totalCount: 0, items: [] };
    }
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const dayEvents = (AppState.events || []).filter(
        e => e && !e.voided && e.type === "supp_taken" && window.localDayKey(e) === dayKey
    );
    const fromEvents = collectSuppItemsFromEvents(dayEvents);
    const hist = (AppState.dailyHistory && AppState.dailyHistory[dayKey]) || {};
    const fromHist = normalizeSuppItemsList(hist.suppItems);
    let items = dayKey === today
        ? mergeSuppItemsLists(fromEvents, collectSuppItemsFromLiveState())
        : (fromEvents.length > 0 ? mergeSuppItemsLists(fromHist, fromEvents) : fromHist);
    const itemsSum = items.reduce((s, it) => s + Math.max(0, it.count), 0);
    const totalCount = Math.max(itemsSum, Math.max(0, Math.round(Number(hist.suppsCount) || 0)));
    return { totalCount, items };
};

window.syncSuppDailyHistorySnapshot = (dayKey) => {
    if (!dayKey || !/^\d{4}-\d{2}-\d{2}$/.test(dayKey)) return;
    if (!AppState.dailyHistory || typeof AppState.dailyHistory !== "object") {
        AppState.dailyHistory = {};
    }
    const today = window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10);
    const allDaySuppEvents = (AppState.events || []).filter(
        e => e && e.type === "supp_taken" && window.localDayKey(e) === dayKey
    );
    const activeDayEvents = allDaySuppEvents.filter(e => !e.voided);
    const fromEvents = collectSuppItemsFromEvents(activeDayEvents);
    const cur = AppState.dailyHistory[dayKey] || {};
    const items = dayKey === today
        ? mergeSuppItemsLists(fromEvents, collectSuppItemsFromLiveState())
        : (allDaySuppEvents.length > 0 ? fromEvents : normalizeSuppItemsList(cur.suppItems));
    const suppsCount = items.reduce((s, it) => s + Math.max(0, it.count), 0);
    AppState.dailyHistory[dayKey] = Object.assign({}, cur, {
        suppsCount,
        suppItems: items
    });
};

function archiveEventsIntoDailyHistory(eventsList) {
    if (!Array.isArray(eventsList) || eventsList.length === 0) return;
    if (!AppState.dailyHistory) AppState.dailyHistory = {};
    const perDay = {};

    eventsList.forEach(e => {
        if (!e || !e.type || e.voided) return;
        const day = window.localDayKey(e);
        if (!day || !/^\d{4}-\d{2}-\d{2}$/.test(day)) return;
        if (!perDay[day]) {
            perDay[day] = {
                water: 0, kcal: 0, b: 0, f: 0, u: 0,
                hasFoodEv: false,
                suppsCount: 0, suppEvents: [], caffeineMg: 0, stressCount: 0,
                sosCount: 0, workout: false, workoutFull: false, workoutPartial: false,
                workoutSec: 0, workoutExCount: 0, sleepHrs: 0,
                weight: null, lastMood: "", pvtMedianMs: null
            };
        }
        const d = perDay[day];
        const p = e.payload || {};
        if (e.type === "water") {
            d.water += Math.max(0, Number(p.ml) || 0);
        } else if (e.type === "food") {
            d.hasFoodEv = true;
            d.kcal += Math.max(0, Number(p.Kcal) || 0);
            d.b += Math.max(0, Number(p.B) || 0);
            d.f += Math.max(0, Number(p.F) || 0);
            d.u += Math.max(0, Number(p.U) || 0);
        } else if (e.type === "supp_taken") {
            d.suppsCount += Math.max(1, Math.round(Number(p.count) || 1));
            d.suppEvents.push(e);
        } else if (e.type === "caffeine") {
            d.caffeineMg += Math.max(0, Number(p.mg) || 0);
        } else if (e.type === "stress") {
            d.stressCount += 1;
        } else if (e.type === "sos_trigger") {
            d.sosCount += 1;
        } else if (e.type === "workout") {
            d.workout = true;
            if (p.partial) d.workoutPartial = true;
            else d.workoutFull = true;
            d.workoutSec += Math.max(0, Math.round(Number(p.durationSec) || 0));
        } else if (e.type === "custom_exercise") {
            if (p.status !== "skipped") {
                d.workoutExCount += 1;
                d.workout = true;
                if (p.status === "partial") d.workoutPartial = true;
                else d.workoutFull = true;
            }
        } else if (e.type === "isometric_rep") {
            d.workout = true;
            d.workoutPartial = true;
            d.workoutExCount += 1;
        } else if (e.type === "sleep") {
            d.sleepHrs += Math.max(0, Number(p.hrs) || 0);
        } else if (e.type === "weight" && Number(p.weightKg) > 0) {
            d.weight = Number(p.weightKg);
        } else if (e.type === "mood" && p.mood) {
            d.lastMood = String(p.mood);
        } else if (e.type === "pvt_series" && Number.isFinite(Number(p.medianMs))) {
            d.pvtMedianMs = Number(p.medianMs);
        }
    });

    Object.keys(perDay).forEach(day => {
        const cur = AppState.dailyHistory[day] || {};
        const d = perDay[day];
        const archivedSuppItems = mergeSuppItemsLists(cur.suppItems, collectSuppItemsFromEvents(d.suppEvents));
        const itemsSum = archivedSuppItems.reduce((s, it) => s + Math.max(0, it.count), 0);
        const hasFull = Boolean(d.workoutFull || (cur.workout && !cur.workoutPartial));
        const hasPartial = Boolean(!hasFull && (d.workoutPartial || cur.workoutPartial));
        const mergedDay = {
            ...cur,
            water: Math.max(cur.water || 0, Math.round(d.water)),
            kcal: d.hasFoodEv ? Math.round(d.kcal) : (cur.kcal || 0),
            b: d.hasFoodEv ? Math.round(d.b) : (cur.b || 0),
            f: d.hasFoodEv ? Math.round(d.f) : (cur.f || 0),
            u: d.hasFoodEv ? Math.round(d.u) : (cur.u || 0),
            suppsCount: Math.max(cur.suppsCount || 0, d.suppsCount, itemsSum),
            suppItems: archivedSuppItems,
            caffeineMg: Math.max(cur.caffeineMg || 0, Math.round(d.caffeineMg)),
            stressCount: Math.max(cur.stressCount || 0, d.stressCount),
            sosCount: Math.max(cur.sosCount || 0, d.sosCount),
            workout: Boolean(cur.workout || d.workout),
            workoutPartial: hasPartial,
            workoutSec: Math.max(Number(cur.workoutSec) || 0, Math.round(d.workoutSec || 0)),
            workoutExCount: Math.max(Number(cur.workoutExCount) || 0, Math.round(d.workoutExCount || 0))
        };
        if (d.sleepHrs > 0) mergedDay.sleepHrs = Math.max(cur.sleepHrs || 0, Math.round(d.sleepHrs * 10) / 10);
        if (d.weight !== null) mergedDay.weight = d.weight;
        if (d.lastMood) mergedDay.lastMood = d.lastMood;
        if (d.pvtMedianMs !== null) mergedDay.pvtMedianMs = d.pvtMedianMs;
        AppState.dailyHistory[day] = mergedDay;
    });
}

window.reconcileWorkoutHistoryFromState = (st = AppState) => {
    if (!st || typeof st !== "object") return;
    if (!Array.isArray(st.workoutDays)) st.workoutDays = [];
    if (!st.dailyHistory || typeof st.dailyHistory !== "object") st.dailyHistory = {};
    const woSet = new Set(st.workoutDays.filter(d => /^\d{4}-\d{2}-\d{2}$/.test(String(d || ""))));

    const markDay = (day, { exCount = 0, sec = 0, isPartial = false, isFull = false } = {}) => {
        if (!day || !/^\d{4}-\d{2}-\d{2}$/.test(day)) return;
        woSet.add(day);
        const cur = st.dailyHistory[day] || {};
        const nextFull = Boolean(isFull || (cur.workout && !cur.workoutPartial));
        const nextPartial = Boolean(!nextFull && (isPartial || cur.workoutPartial));
        st.dailyHistory[day] = Object.assign({}, cur, {
            workout: true,
            workoutPartial: nextPartial,
            workoutSec: Math.max(Number(cur.workoutSec) || 0, Math.round(Number(sec) || 0)),
            workoutExCount: Math.max(Number(cur.workoutExCount) || 0, Math.round(Number(exCount) || 0))
        });
    };

    const logsByDate = st.sabProgramState?.logsByDate || {};
    Object.keys(logsByDate).forEach(day => {
        const entries = Object.values(logsByDate[day] || {});
        const doneEntries = entries.filter(x => x && x.status === "done");
        const partEntries = entries.filter(x => x && x.status === "partial");
        const total = doneEntries.length + partEntries.length;
        if (total > 0) {
            markDay(day, {
                exCount: total,
                isPartial: doneEntries.length === 0 && partEntries.length > 0,
                isFull: doneEntries.length > 0
            });
        }
    });

    (st.sabProgramState?.sessionLogs || []).forEach(s => {
        if (s && s.date) {
            markDay(s.date, { sec: s.durationSec || 0, isFull: true });
        }
    });

    (st.events || []).forEach(e => {
        if (!e || e.voided) return;
        const d = window.localDayKey ? window.localDayKey(e) : (e.day || "");
        if (!d) return;
        if (e.type === "workout") {
            markDay(d, {
                sec: e.payload?.durationSec || 0,
                isPartial: Boolean(e.payload?.partial),
                isFull: !e.payload?.partial
            });
        } else if (e.type === "custom_exercise" && e.payload?.status !== "skipped") {
            markDay(d, {
                exCount: 1,
                isPartial: e.payload?.status === "partial",
                isFull: e.payload?.status !== "partial"
            });
        } else if (e.type === "isometric_rep") {
            markDay(d, { exCount: 1, isPartial: true });
        }
    });

    st.workoutDays = Array.from(woSet).sort();
};

window.compactAppState = () => {
    const nowDt = new Date();
    const d365 = new Date(nowDt.getFullYear(), nowDt.getMonth(), nowDt.getDate() - 365, 12, 0, 0, 0);
    const d1100 = new Date(nowDt.getFullYear(), nowDt.getMonth(), nowDt.getDate() - 1100, 12, 0, 0, 0);
    const cutoff365Ms = d365.getTime();
    const minDay1100 = window.dayKeyFromDate(d1100);

    if (Array.isArray(AppState.events)) {
        const sorted = [...AppState.events].sort((a, b) => {
            const ta = a.occurred_at ? new Date(a.occurred_at).getTime() : 0;
            const tb = b.occurred_at ? new Date(b.occurred_at).getTime() : 0;
            return ta - tb;
        });

        const todayStr = window.todayKey();
        let firstKeepIdx = sorted.findIndex(e => !e.occurred_at || new Date(e.occurred_at).getTime() >= cutoff365Ms);
        if (firstKeepIdx === -1) firstKeepIdx = sorted.length;
        if (sorted.length - firstKeepIdx > 5000) {
            firstKeepIdx = sorted.length - 5000;
        }
        // Align firstKeepIdx cleanly on a full local calendar day boundary so one day is never split
        if (firstKeepIdx > 0 && firstKeepIdx < sorted.length) {
            const boundaryDay = window.localDayKey(sorted[firstKeepIdx]);
            const prevDay = window.localDayKey(sorted[firstKeepIdx - 1]);
            if (boundaryDay && prevDay === boundaryDay) {
                if (boundaryDay === todayStr) {
                    while (firstKeepIdx > 0 && window.localDayKey(sorted[firstKeepIdx - 1]) === todayStr) {
                        firstKeepIdx--;
                    }
                } else {
                    while (firstKeepIdx < sorted.length && window.localDayKey(sorted[firstKeepIdx]) === boundaryDay) {
                        firstKeepIdx++;
                    }
                }
            }
        }

        if (firstKeepIdx > 0) {
            archiveEventsIntoDailyHistory(sorted.slice(0, firstKeepIdx));
        }
        AppState.events = sorted.slice(firstKeepIdx);
    }

    if (Array.isArray(AppState.pvtHistory)) {
        const recentPvt = [];
        AppState.pvtHistory.forEach(p => {
            if (!p.ts || p.ts >= cutoff365Ms) {
                recentPvt.push(p);
            } else if (p.date) {
                AppState.dailyHistory[p.date] = Object.assign({}, AppState.dailyHistory[p.date] || {}, { pvtMedianMs: p.medianMs });
            }
        });
        AppState.pvtHistory = recentPvt.slice(-1000);
    }

    if (Array.isArray(AppState.sleepLogs)) {
        AppState.sleepLogs = AppState.sleepLogs.filter(s => !s.date || s.date >= minDay1100).slice(-1100);
    }

    if (Array.isArray(AppState.workoutDays)) {
        AppState.workoutDays = Array.from(new Set(AppState.workoutDays.filter(d => d && d >= minDay1100))).sort();
    }

    if (AppState.dailyHistory) {
        Object.keys(AppState.dailyHistory).forEach(day => {
            if (day < minDay1100) delete AppState.dailyHistory[day];
        });
    }

    // Anti-amnesia long-term factual memory digest
    try {
        const histDays = Object.keys(AppState.dailyHistory || {}).sort();
        const recentKeys = histDays.slice(-30);
        let kcalSum = 0, kcalN = 0, slpSum = 0, slpN = 0, woCount = 0;
        let wFirst = null, wLast = null;
        recentKeys.forEach(dk => {
            const r = AppState.dailyHistory[dk];
            if (!r) return;
            if (Number(r.kcal) > 0) { kcalSum += Number(r.kcal); kcalN++; }
            if (Number(r.sleepHrs) > 0) { slpSum += Number(r.sleepHrs); slpN++; }
            if (r.workout) woCount++;
            if (Number(r.weight) > 0) {
                if (wFirst === null) wFirst = Number(r.weight);
                wLast = Number(r.weight);
            }
        });
        const spanText = histDays.length > 0 ? `${histDays[0]}..${histDays[histDays.length - 1]} (${histDays.length} дн.)` : "нет архива";
        const parts = [`Архив: ${spanText}`];
        if (kcalN > 0) parts.push(`ср.ккал(30д): ${Math.round(kcalSum / kcalN)}`);
        if (slpN > 0) parts.push(`ср.сон(30д): ${(slpSum / slpN).toFixed(1)}ч`);
        if (woCount > 0) parts.push(`трен.(30д): ${woCount}`);
        if (wFirst !== null && wLast !== null) parts.push(`вес(30д): ${wFirst}→${wLast}кг`);
        const prevChatArch = (AppState.longMemory && AppState.longMemory.chatHighlights) ? String(AppState.longMemory.chatHighlights) : "";
        const mergedSummary = [parts.join(" | "), prevChatArch].filter(Boolean).join("\n").slice(0, 1800);
        AppState.longMemory = Object.assign({}, AppState.longMemory || {}, {
            summary: mergedSummary,
            updatedAt: Date.now()
        });
    } catch (_) {}

    // Scrub ALL inline base64 / data:image blobs from regular AppState containers (media belongs strictly in VaultGalleryManager by ID)
    try {
        const isInlineImage = (val) => typeof val === "string" && (val.startsWith("data:image/") || val.length > 2048);
        if (AppState.avatars && typeof AppState.avatars === "object") {
            ["trainerCustom", "visionCustom", "userCustom"].forEach(k => {
                if (typeof AppState.avatars[k] === "string" && AppState.avatars[k].startsWith("data:image/") && AppState.avatars[k].length > 98304) {
                    AppState.avatars[k] = "";
                }
            });
        }
        ["photoMealsLog", "dossierGallery", "coachRewardGallery"].forEach(arrKey => {
            if (Array.isArray(AppState[arrKey])) {
                AppState[arrKey].forEach(item => {
                    if (item && typeof item === "object") {
                        if (isInlineImage(item.dataUrl)) delete item.dataUrl;
                        if (isInlineImage(item.base64)) delete item.base64;
                        if (isInlineImage(item.thumbDataUrl)) delete item.thumbDataUrl;
                        if (isInlineImage(item.previewBase64)) delete item.previewBase64;
                    }
                });
            }
        });
    } catch (_) {}

    __lastCompactionAtMs = Date.now();
    __compactionDirty = false;
};

window.__dirtyVaultSections = new Set();
window.markVaultDirty = (section = "general") => {
    window.__dirtyVaultSections.add(String(section || "general"));
};

window.flushVaultNow = (force = false) => {
    if (!VaultSession.unlocked) return;
    if (saveTimer) {
        clearTimeout(saveTimer);
        saveTimer = null;
    }
    if (window.syncDailyCommentDraftBeforeFlush) {
        window.syncDailyCommentDraftBeforeFlush();
    }
    const eventsLen = Array.isArray(AppState.events) ? AppState.events.length : 0;
    const dueByAge = (Date.now() - __lastCompactionAtMs) >= 300000;
    if (force || eventsLen > 4500 || (__compactionDirty && dueByAge)) {
        window.compactAppState();
    }
    const hasWaterAckBatch = queuedNativeWaterAckIds.length > 0;
    const payload = JSON.stringify(AppState);
    window.__dirtyVaultSections.clear();
    const inFlightSame = pendingVaultSaves.length > 0 && pendingVaultSaves[pendingVaultSaves.length - 1]?.payload === payload;
    if (!force && !hasWaterAckBatch && ((lastSyncedVaultJson !== null && payload === lastSyncedVaultJson) || inFlightSame)) {
        return;
    }
    if (window.AndroidBridge && window.AndroidBridge.saveVaultStateAsync) {
        const batchWaterAckIds = queuedNativeWaterAckIds.slice();
        queuedNativeWaterAckIds = [];
        pendingVaultSaves.push({
            slot: VaultSession.slot,
            gen: VaultSession.gen,
            payload,
            waterAckIds: batchWaterAckIds
        });
        if (pendingVaultSaves.length > 8) {
            const dropped = pendingVaultSaves.shift();
            if (dropped && Array.isArray(dropped.waterAckIds) && dropped.waterAckIds.length > 0) {
                const merged = new Set([...dropped.waterAckIds, ...queuedNativeWaterAckIds]);
                queuedNativeWaterAckIds = Array.from(merged);
            }
        }
        try {
            try {
            window.AndroidBridge.saveVaultStateAsync(payload, "onVaultSaveAck");
        } catch (_) {
            const failed = pendingVaultSaves.pop();
            if (failed && Array.isArray(failed.waterAckIds) && failed.waterAckIds.length > 0) {
                const merged = new Set([...failed.waterAckIds, ...queuedNativeWaterAckIds]);
                queuedNativeWaterAckIds = Array.from(merged);
            }
            lastSyncedVaultJson = null;
        }
        } catch (_) {
            const failed = pendingVaultSaves.pop();
            if (failed && Array.isArray(failed.waterAckIds) && failed.waterAckIds.length > 0) {
                const merged = new Set([...failed.waterAckIds, ...queuedNativeWaterAckIds]);
                queuedNativeWaterAckIds = Array.from(merged);
            }
            lastSyncedVaultJson = null;
        }
    } else {
        try {
            const safePayload = window.stripApiSecretsForBrowserFallback(AppState);
            sessionStorage.setItem(`vt_fallback_slot_${VaultSession.slot}`, safePayload);
            lastSyncedVaultJson = payload;
            queuedNativeWaterAckIds = [];
        } catch (_) {}
    }
    if (AppState.coachPush?.enabled && window.syncCoachPushToNative) {
        window.syncCoachPushToNative(true);
    }
};

window.updateVaultUsageUI = (overrideRes = null) => {
    const txtEl = document.getElementById("vaultStorageText");
    const barEl = document.getElementById("vaultStorageBar");
    if (!txtEl && !barEl) return;

    let info = overrideRes;
    if (!info && window.AndroidBridge && window.AndroidBridge.getVaultUsageStatus) {
        try {
            info = JSON.parse(window.AndroidBridge.getVaultUsageStatus() || "{}");
        } catch (_) {}
    }

    const stegoHintEl = document.getElementById("stegoVaultUsageHint");

    if (!info || info.unlocked === false || !Number.isFinite(Number(info.usedBytes))) {
        if (txtEl) txtEl.innerText = "Веб-режим / локальный кэш";
        if (barEl) {
            barEl.style.width = "0%";
            barEl.style.background = "var(--success)";
        }
        if (stegoHintEl) {
            stegoHintEl.innerText = "Сейф: — · Всё сохраняется одним зашифрованным файлом .tankmon";
            stegoHintEl.className = "text-xs text-muted";
        }
        return;
    }

    const usedBytes = Number(info.usedBytes) || 0;
    const usedKb = Math.max(1, Math.round(usedBytes / 1024));
    const capKb = Math.max(1, Math.round((Number(info.capacityBytes) || (2000 * 1024)) / 1024));
    const pct = Math.max(0, Math.min(100, Math.round(Number(info.usagePct) || 0)));

    if (txtEl) {
        txtEl.innerText = `${usedKb} / ${capKb} КБ (${pct}%)`;
        txtEl.className = "text-xs font-bold " + (pct >= 80 ? "text-danger" : (pct >= 55 ? "text-warning" : "text-success"));
    }
    if (barEl) {
        barEl.style.width = `${Math.max(2, pct)}%`;
        barEl.style.background = pct >= 80 ? "var(--danger)" : (pct >= 55 ? "var(--warning)" : "var(--success)");
    }
    if (stegoHintEl) {
        stegoHintEl.innerText = `Сейф: ${usedKb} / ${capKb} КБ · всё сохраняется одним файлом .tankmon`;
        stegoHintEl.className = "text-xs " + (pct >= 80 ? "text-warning" : "text-success");
    }
};

window.onVaultSaveAck = (resStr) => {
    const ackEntry = pendingVaultSaves.length > 0 ? pendingVaultSaves.shift() : null;
    const restoreWaterAckBatch = () => {
        if (ackEntry && Array.isArray(ackEntry.waterAckIds) && ackEntry.waterAckIds.length > 0) {
            const merged = new Set([...ackEntry.waterAckIds, ...queuedNativeWaterAckIds]);
            queuedNativeWaterAckIds = Array.from(merged);
        }
    };
    try {
        const res = JSON.parse(resStr);
        if (res.status === "LOCKED") {
            lastSyncedVaultJson = null;
            pendingVaultSaves = [];
            queuedNativeWaterAckIds = [];
            window.lockToStealth(true);
        } else if (res.status === "OVERFLOW") {
            lastSyncedVaultJson = null;
            restoreWaterAckBatch();
            showToast("⚠️ Сейф превысил 2 МБ! Экспортируй .tankmon бэкап и почисти старые логи.");
        } else if (res.status === "ERROR") {
            lastSyncedVaultJson = null;
            restoreWaterAckBatch();
            showToast("⚠️ Ошибка записи сейфа — проверь свободное место!");
        } else if (res.status === "OK") {
            const resGen = Number(res.sessionGen);
            const genMatches = !Number.isFinite(resGen) || !ackEntry || resGen === ackEntry.gen;
            if (VaultSession.unlocked && ackEntry && genMatches && ackEntry.slot === VaultSession.slot) {
                lastSyncedVaultJson = ackEntry.payload;
                if (ackEntry.slot === 0 && Array.isArray(ackEntry.waterAckIds) && ackEntry.waterAckIds.length > 0 &&
                    window.AndroidBridge && window.AndroidBridge.ackWaterQueue) {
                    const today = window.todayKey();
                    const authoritativeToday = (AppState.lastResetDate === today) ? (AppState.water || 0) : 0;
                    window.AndroidBridge.ackWaterQueue(JSON.stringify(ackEntry.waterAckIds), authoritativeToday);
                }
            } else {
                restoreWaterAckBatch();
            }
            if (window.updateVaultUsageUI) window.updateVaultUsageUI(res);
            if (Number(res.usagePct) >= 75 && !vaultOverflowWarned) {
                vaultOverflowWarned = true;
                showToast(`⚠️ Сейф заполнен на ${res.usagePct}%. Рекомендуется .tankmon бэкап.`);
            }
        }
    } catch (_) {
        restoreWaterAckBatch();
    }
};

window.saveUIState = (section = "ui") => {
    if (!VaultSession.unlocked) return;
    if (window.markVaultDirty) window.markVaultDirty(section);
    if (saveTimer) clearTimeout(saveTimer);
    saveTimer = setTimeout(() => {
        window.flushVaultNow();
    }, 900);
};

window.addEventListener("pagehide", () => {
    window.flushVaultNow();
});

function archiveCommentEntryIntoDailyHistory(dc) {
    if (!dc || typeof dc !== "object") return;
    const dcDay = /^\d{4}-\d{2}-\d{2}$/.test(String(dc.day || "")) ? String(dc.day) : "";
    if (!dcDay) return;
    const txt = String(dc.text || "").trim().slice(0, 1500);
    const tags = Array.isArray(dc.doneTags)
        ? Array.from(new Set(dc.doneTags.map(t => String(t || "").trim()).filter(Boolean))).slice(0, 32)
        : [];
    if (!txt && tags.length === 0) return;
    if (!AppState.dailyHistory || typeof AppState.dailyHistory !== "object") AppState.dailyHistory = {};
    const curDayObj = AppState.dailyHistory[dcDay] || {};
    const prevComment = (curDayObj.comment && typeof curDayObj.comment === "object") ? curDayObj.comment : {};
    const prevTags = Array.isArray(prevComment.doneTags) ? prevComment.doneTags : [];
    const mergedTags = Array.from(new Set([...prevTags, ...tags])).slice(0, 32);
    const prevText = String(prevComment.text || "").trim();
    const mergedText = txt
        ? (prevText && prevText !== txt && !prevText.includes(txt) && !txt.includes(prevText) ? `${prevText}\n${txt}`.slice(0, 1500) : (txt.length >= prevText.length ? txt : prevText))
        : prevText;
    AppState.dailyHistory[dcDay] = Object.assign({}, curDayObj, {
        comment: {
            text: mergedText,
            doneTags: mergedTags,
            updatedAtTime: String(dc.updatedAtTime || prevComment.updatedAtTime || "").slice(0, 16)
        }
    });
}
window.archiveCommentEntryIntoDailyHistory = archiveCommentEntryIntoDailyHistory;

window.checkDailyReset = () => {
    const today = window.todayKey();
    const chatRetentionMs = 48 * 60 * 60 * 1000;
    const nowMs = Date.now();
    const pruneChatList = (arr, limit) => (Array.isArray(arr) ? arr : [])
        .filter(m => m && (!Number.isFinite(Number(m.ts)) || (nowMs - Number(m.ts)) <= chatRetentionMs))
        .slice(-limit);

    if (AppState.lastResetDate && AppState.lastResetDate !== today) {
        const prevDay = AppState.lastResetDate;
        const prevAllEvents = (AppState.events || []).filter(e => window.localDayKey(e) === prevDay);
        const prevHasFoodEv = prevAllEvents.some(e => e.type === "food");
        archiveEventsIntoDailyHistory(prevAllEvents);
        archiveCommentEntryIntoDailyHistory(AppState.dailyComment);

        const prevHist = AppState.dailyHistory[prevDay] || {};
        const prevSuppItemsMerged = mergeSuppItemsLists(prevHist.suppItems, collectSuppItemsFromLiveState());
        const suppsItemsSum = prevSuppItemsMerged.reduce((s, it) => s + Math.max(0, it.count), 0);
        const suppsCountsSum = Object.values(AppState.suppTakenCounts || {}).reduce((s, c) => s + Math.max(0, Math.round(Number(c) || 0)), 0);
        const suppsCheckedCount = Math.max(suppsItemsSum, suppsCountsSum, Object.values(AppState.supps || {}).filter(Boolean).length);
        AppState.dailyHistory[prevDay] = Object.assign({}, prevHist, {
            bb: AppState.bodyBattery,
            water: Math.max((prevHist.water || 0), (AppState.water || 0)),
            kcal: prevHasFoodEv ? (prevHist.kcal || 0) : Math.round(AppState.food?.totalKcal || 0),
            b: prevHasFoodEv ? (prevHist.b || 0) : Math.round(AppState.food?.totalB || 0),
            f: prevHasFoodEv ? (prevHist.f || 0) : Math.round(AppState.food?.totalF || 0),
            u: prevHasFoodEv ? (prevHist.u || 0) : Math.round(AppState.food?.totalU || 0),
            suppsCount: Math.max(prevHist.suppsCount || 0, suppsCheckedCount),
            suppItems: prevSuppItemsMerged,
            workout: Boolean(prevHist.workout || (AppState.workoutDays || []).includes(prevDay))
        });

        AppState.food = { totalB: 0, totalF: 0, totalU: 0, totalKcal: 0 };
        AppState.todayFoodItems = [];
        AppState.water = 0;
        for (const k in AppState.supps) AppState.supps[k] = false;
        AppState.suppTakenTimes = {};
        AppState.suppTakenCounts = {};
        AppState.dailyChatLog = {
            day: today,
            trainer: pruneChatList(AppState.dailyChatLog?.trainer, 100),
            photographer: pruneChatList(AppState.dailyChatLog?.photographer, 80)
        };
        const prevSkipPref = AppState.dailyComment?.skipCompleted !== false;
        AppState.dailyComment = {
            day: today,
            text: "",
            doneTags: [],
            updatedAtTime: "",
            skipCompleted: prevSkipPref
        };
        AppState.lastResetDate = today;
        window.compactAppState();
        saveUIState();
    } else {
        if (!AppState.dailyChatLog || AppState.dailyChatLog.day !== today) {
            AppState.dailyChatLog = {
                day: today,
                trainer: pruneChatList(AppState.dailyChatLog?.trainer, 100),
                photographer: pruneChatList(AppState.dailyChatLog?.photographer, 80)
            };
        }
        if (!AppState.dailyComment || AppState.dailyComment.day !== today) {
            if (AppState.dailyComment && AppState.dailyComment.day) {
                archiveCommentEntryIntoDailyHistory(AppState.dailyComment);
            }
            const prevSkipPref = AppState.dailyComment?.skipCompleted !== false;
            AppState.dailyComment = {
                day: today,
                text: "",
                doneTags: [],
                updatedAtTime: "",
                skipCompleted: prevSkipPref
            };
        }
    }
};

window.syncVoiceLogsFromNative = () => {
    if (!VaultSession.unlocked || VaultSession.slot !== 0) return;
    if (!window.AndroidBridge || !window.AndroidBridge.peekVoiceLogQueue) return;
    try {
        const pending = JSON.parse(window.AndroidBridge.peekVoiceLogQueue() || "[]");
        if (!Array.isArray(pending) || pending.length === 0) return;
        const today = window.todayKey();
        const knownIds = new Set(
            (AppState.events || [])
                .filter(e => e && e.type === "voice_log" && e.payload && e.payload.nativeId)
                .map(e => e.payload.nativeId)
        );
        const ackIds = [];
        let dirty = false;
        pending.forEach(item => {
            if (!item || !item.id) return;
            if (!knownIds.has(item.id)) {
                const evtDay = item.day || today;
                if (evtDay === today) {
                    if (!AppState.dailyComment || AppState.dailyComment.day !== today) {
                        const prevSkipPref = AppState.dailyComment?.skipCompleted !== false;
                        AppState.dailyComment = { day: today, text: "", doneTags: [], updatedAtTime: "", skipCompleted: prevSkipPref };
                    }
                    const prevTags = Array.isArray(AppState.dailyComment.doneTags) ? AppState.dailyComment.doneTags : [];
                    const addTags = Array.isArray(item.tags) ? item.tags : [];
                    AppState.dailyComment.doneTags = Array.from(new Set([...prevTags, ...addTags]));
                    const note = String(item.note || "").trim();
                    if (note && !String(AppState.dailyComment.text || "").includes(note)) {
                        AppState.dailyComment.text = (AppState.dailyComment.text ? (AppState.dailyComment.text + "\n") : "") + note;
                        AppState.dailyComment.text = AppState.dailyComment.text.slice(-1500);
                    }
                    AppState.dailyComment.updatedAtTime = item.hhmm || "";
                }
                AppState.events.push({
                    id: "evt_vc_" + item.id,
                    type: "voice_log",
                    occurred_at: new Date(item.ts || Date.now()).toISOString(),
                    day: evtDay,
                    payload: {
                        nativeId: item.id,
                        tags: Array.isArray(item.tags) ? item.tags : [],
                        labels: Array.isArray(item.labels) ? item.labels : [],
                        waterMl: Number(item.waterMl || 0),
                        note: String(item.note || "").slice(0, 240)
                    }
                });
                dirty = true;
            }
            ackIds.push(item.id);
        });
        if (window.AndroidBridge.ackVoiceLogQueue && ackIds.length > 0) {
            window.AndroidBridge.ackVoiceLogQueue(JSON.stringify(ackIds));
        }
        if (dirty && window.flushVaultNow) {
            window.flushVaultNow(true);
        }
    } catch (_) {}
};

window.hydrateAllUI = () => {
    vaultOverflowWarned = false;
    if (window.startLiveHeaderClock) window.startLiveHeaderClock();
    // 1. Roll over previous day BEFORE draining QuickSettings tile events
    window.checkDailyReset();
    // 2. Reconcile today's food totals against non-voided events (single source of truth)
    window.recomputeDay(window.todayKey());
    // 3. Drain queued QuickSettings water events and voice-call action logs
    if (window.syncWaterFromNative) window.syncWaterFromNative();
    if (window.syncVoiceLogsFromNative) window.syncVoiceLogsFromNative();

    if (window.TankI18n) {
        const chosenLang = (AppState.i18nLang && window.TankI18n.LANGUAGES.some(l => l.code === AppState.i18nLang))
            ? AppState.i18nLang
            : "ru";
        let hadPendingOverride = false;
        try {
            hadPendingOverride = Boolean(localStorage.getItem("vt_lang_pending_override"));
            localStorage.removeItem("vt_lang_pending_override");
        } catch (_) {}
        window.TankI18n.setLanguage(chosenLang, hadPendingOverride);
    }
    if (window.hydrateWaterHydrationUI) window.hydrateWaterHydrationUI();
    if (window.syncWaterHydrationToNative) window.syncWaterHydrationToNative();
    if (window.populatePresetCitySelect) window.populatePresetCitySelect();
    if (window.loadDossierUI) window.loadDossierUI();
    if (window.renderQuickFoodCatalog) window.renderQuickFoodCatalog();
    if (window.updateFoodUI) window.updateFoodUI();
    if (window.initVoiceFoodButton) window.initVoiceFoodButton();
    if (window.renderTriggerChips) window.renderTriggerChips();
    if (window.renderMoodChips) window.renderMoodChips();
    if (window.renderSupps) window.renderSupps();
    if (window.updateCaffeineUI) window.updateCaffeineUI();
    if (window.calculateRecoveryScore) window.calculateRecoveryScore();
    if (window.renderHeatmap) window.renderHeatmap();
    if (window.renderWorkoutPlanUI) window.renderWorkoutPlanUI();
    if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
    if (window.renderSabCardUI) window.renderSabCardUI();
    if (window.renderPhaseEngineCardUI) window.renderPhaseEngineCardUI();
    if (window.loadApiKeysUI) window.loadApiKeysUI();
    if (window.renderAiPoolUI) window.renderAiPoolUI();
    if (window.renderAiAvatarsUI) window.renderAiAvatarsUI();
    if (window.syncCoachNotificationAvatarToNative) window.syncCoachNotificationAvatarToNative();
    if (window.renderDossierGalleryUI) window.renderDossierGalleryUI();
    if (window.renderGallerySelectionBar) window.renderGallerySelectionBar();
    if (window.renderRewardGalleryUI) window.renderRewardGalleryUI();
    if (window.restoreTodayChatsFromState) window.restoreTodayChatsFromState();
    if (window.drainNativeCoachMessages) window.drainNativeCoachMessages(true);
    if (window.restoreLastPhotographerResultFromState) window.restoreLastPhotographerResultFromState();
    if (window.loadCoachPushSettingsUI) window.loadCoachPushSettingsUI();
    if (window.loadVikaCallUI) window.loadVikaCallUI();
    if (window.loadSecurityPrivacyUI) window.loadSecurityPrivacyUI();
    if (window.updatePvtBaselineUI) window.updatePvtBaselineUI();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.updateVaultUsageUI) window.updateVaultUsageUI();
    if (window.refreshRamAuditUI) window.refreshRamAuditUI();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    if (window.maybeRunWeeklyGalleryDigests) window.maybeRunWeeklyGalleryDigests();
    try {
        if (VaultSession.slot === 0 && window.AndroidBridge?.getBlackoutStateJson && window.AndroidBridge?.ingestBlackoutText) {
            const boNative = JSON.parse(window.AndroidBridge.getBlackoutStateJson() || "{}");
            const boBk = AppState.blackoutBackup;
            const nativeRaw = String(boNative.rawText || "").trim();
            const nativeTs = Number(boNative.rawSavedAtMs || boNative.updatedAtMs || 0);
            const bkTs = Number(boBk?.rawSavedAtMs || 0);
            if (boBk && boBk.clearedExplicitly && nativeRaw && bkTs > nativeTs) {
                if (window.AndroidBridge?.clearBlackoutSchedule) {
                    window.AndroidBridge.clearBlackoutSchedule();
                }
            } else if (boBk && boBk.rawText && !boBk.clearedExplicitly && (!nativeRaw || bkTs > nativeTs)) {
                window.AndroidBridge.ingestBlackoutText(boBk.rawText, boBk.source || "vault_restore");
            }
        }
    } catch (_) {}
    if (window.refreshBlackoutUI) window.refreshBlackoutUI(false);
    if (window.renderLastBriefingUI) window.renderLastBriefingUI();
    if (window.renderDailyCommentUI) window.renderDailyCommentUI(true);
    if (window.refreshAutomationStatusUI) window.refreshAutomationStatusUI();
    if (window.renderQuickMacrosUI) window.renderQuickMacrosUI();

    if (window.renderPhotographerSessionLogUI) window.renderPhotographerSessionLogUI();
    if (window.updateCaffeineDrinkPreview) window.updateCaffeineDrinkPreview();
    if (window.recalcSleepHoursFromTimes) window.recalcSleepHoursFromTimes(false);

    window.refreshAirAlerts(false);
    window.refreshWeather(false);
    window.refreshGeomagnetic(false);
    if (window.maybeOpenOnboardingWizard) window.maybeOpenOnboardingWizard(false);

    if (window.consumePendingDeepLinksAfterUnlock) {
        window.consumePendingDeepLinksAfterUnlock();
    }

    if (!alertPollInterval) {
        alertPollInterval = setInterval(() => {
            if (VaultSession.unlocked && !document.hidden) {
                if (window.isBlackoutEconomyMode && window.isBlackoutEconomyMode()) {
                    const nowTs = Date.now();
                    if ((nowTs - (window.__lastEconomyPollMs || 0)) < 5 * 60 * 1000) {
                        return;
                    }
                    window.__lastEconomyPollMs = nowTs;
                }
                window.refreshAirAlerts(false);
                window.refreshWeather(false);
                window.refreshGeomagnetic(false);
            }
        }, 45000);
    }
};

window.consumePendingDeepLinksAfterUnlock = () => {
    try {
        const pendingMod = window.AndroidBridge?.consumePendingOpenModule?.();
        if (pendingMod && String(pendingMod).trim() && window.showModule) {
            window.showModule(String(pendingMod).trim());
        }
    } catch (_) {}
    try {
        const pendingRw = window.AndroidBridge?.consumePendingOpenRewardId?.();
        const cleanRw = String(pendingRw || "").trim();
        if (cleanRw && VaultSession.unlocked && VaultSession.slot === 0 && window.onNativeOpenReward) {
            setTimeout(() => window.onNativeOpenReward(cleanRw, 0), 160);
        }
    } catch (_) {}
};

window.onNativeDeepLinkModule = (mod) => {
    const clean = String(mod || "").trim();
    if (!clean) return;
    if (VaultSession.unlocked && window.showModule) {
        window.showModule(clean);
    }
};

window.onNativeOpenReward = (rewardId, attempt = 0) => {
    const clean = String(rewardId || "").trim();
    if (!clean) return;
    if (!VaultSession.unlocked || VaultSession.slot !== 0) return;
    if (typeof window.openRewardViewerModal === "function") {
        window.openRewardViewerModal(clean);
        return;
    }
    if (attempt < 6) {
        setTimeout(() => window.onNativeOpenReward(clean, attempt + 1), 150);
    }
};

window.getDeviceBatterySnapshot = () => {
    try {
        if (window.AndroidBridge && window.AndroidBridge.getDeviceBatteryJson) {
            const d = JSON.parse(window.AndroidBridge.getDeviceBatteryJson() || "{}");
            if (d && d.ok) return d;
        }
    } catch (_) {}
    return null;
};

window.isBlackoutEconomyMode = () => {
    const bo = window.lastBlackoutSnapshot;
    const bat = window.getDeviceBatterySnapshot();
    if (bat && typeof bat.blackoutEconomy === "boolean") return bat.blackoutEconomy;
    const isBo = bo && bo.status === "BLACKOUT_NOW";
    return Boolean(isBo && bat && bat.levelPct >= 0 && bat.levelPct < 20 && !bat.isCharging);
};

window.applySecurityPrivacyToNative = () => {
    if (!VaultSession.unlocked) return;
    const p = AppState.privacy || {};
    const flagSecure = p.flagSecureEnabled !== false;
    const autoLockSec = Number.isFinite(Number(p.backgroundAutoLockSec)) ? Number(p.backgroundAutoLockSec) : 180;
    if (window.AndroidBridge && window.AndroidBridge.setPrivacySecurityPolicy) {
        window.AndroidBridge.setPrivacySecurityPolicy(Boolean(flagSecure), autoLockSec);
    }
};

window.loadSecurityPrivacyUI = () => {
    const p = AppState.privacy || {};
    const flagEl = document.getElementById("settingFlagSecure");
    if (flagEl) flagEl.checked = p.flagSecureEnabled !== false;
    const hideNotifEl = document.getElementById("settingHideMediaPreviewNotif");
    if (hideNotifEl) hideNotifEl.checked = Boolean(p.hideMediaPreviewInNotif);
    const facadeOn = p.stealthFacadeEnabled !== false;
    const facadeEl = document.getElementById("settingStealthFacade");
    if (facadeEl) facadeEl.checked = facadeOn;
    localStorage.setItem("vt_stealth_facade_ui", facadeOn ? "1" : "0");
    if (window.applyStealthFacadeAppearance) window.applyStealthFacadeAppearance();
    const autoEl = document.getElementById("settingBgAutoLock");
    if (autoEl) autoEl.value = String(Number.isFinite(Number(p.backgroundAutoLockSec)) ? Number(p.backgroundAutoLockSec) : 180);
    window.applySecurityPrivacyToNative();
    if (window.updateAppVersionBadgeUI) window.updateAppVersionBadgeUI();
    if (window.loadSecurityCodesSettingsUI) window.loadSecurityCodesSettingsUI();
};

window.updateSecurityPrivacySettings = () => {
    if (!window.assertVaultUnlocked()) {
        window.loadSecurityPrivacyUI();
        return;
    }
    if (!AppState.privacy) AppState.privacy = {};
    const flagEl = document.getElementById("settingFlagSecure");
    const hideNotifEl = document.getElementById("settingHideMediaPreviewNotif");
    const facadeEl = document.getElementById("settingStealthFacade");
    const autoEl = document.getElementById("settingBgAutoLock");
    if (flagEl) AppState.privacy.flagSecureEnabled = Boolean(flagEl.checked);
    if (hideNotifEl) AppState.privacy.hideMediaPreviewInNotif = Boolean(hideNotifEl.checked);
    if (facadeEl) {
        AppState.privacy.stealthFacadeEnabled = Boolean(facadeEl.checked);
        localStorage.setItem("vt_stealth_facade_ui", facadeEl.checked ? "1" : "0");
        if (window.applyStealthFacadeAppearance) window.applyStealthFacadeAppearance();
    }
    if (autoEl) AppState.privacy.backgroundAutoLockSec = Math.max(0, safeParseInt(autoEl.value, 180));
    window.applySecurityPrivacyToNative();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    saveUIState();
    showToast("🛡 Настройки защиты экрана обновлены");
};

window.getDynamicBuildVersionTag = () => {
    try {
        if (window.AndroidBridge?.getApkIntegrityReportJson) {
            const rep = JSON.parse(window.AndroidBridge.getApkIntegrityReportJson() || "{}");
            if (rep && rep.ok && !rep.locked) {
                const ver = String(rep.versionName || "4.2").trim() || "4.2";
                const base = ver.startsWith("v") ? ver : `v${ver}`;
                return rep.isDebugBuild ? `${base}-debug` : `${base}-release`;
            }
        }
    } catch (_) {}
    return "v4.2";
};

window.updateAppVersionBadgeUI = () => {
    const el = document.getElementById("appVersionBadge");
    if (!el) return;
    el.innerText = `Дневник ${window.getDynamicBuildVersionTag()}`;
};

window.refreshApkIntegrityUI = () => {
    window.updateAppVersionBadgeUI();
    const box = document.getElementById("apkIntegrityStatusBox");
    if (!box) return;
    if (!window.AndroidBridge?.getApkIntegrityReportJson) {
        box.innerHTML = `<span class="text-muted">ℹ️ Проверка подписи APK доступна внутри Android-приложения.</span>`;
        return;
    }
    try {
        const rep = JSON.parse(window.AndroidBridge.getApkIntegrityReportJson() || "{}");
        if (rep.locked || !rep.ok) {
            box.innerHTML = `<span class="text-muted">🔒 Разблокируй сейф для проверки целостности APK.</span>`;
            return;
        }
        const esc = window.escapeHtml || (s => String(s ?? ""));
        let badge = `<span class="text-success font-bold">✅ Подпись и APK чистые (${esc(rep.statusCode || "OK")})</span>`;
        if (!rep.integrityOk) {
            badge = `<span class="text-danger font-bold">🚨 ВНИМАНИЕ: НАРУШЕНИЕ ЦЕЛОСТНОСТИ (${esc(rep.statusCode || "TAMPER")})!</span>`;
        } else if (rep.isDebugBuild) {
            badge = `<span class="text-warning font-bold">🛠 Debug-сборка (подпись зафиксирована · R8/ProGuard в Release APK)</span>`;
        }
        const macLabel = rep.pinMacStatus === "verified"
            ? `<span class="text-success">KeyStore HMAC ОК</span>`
            : rep.pinMacStatus === "tampered"
                ? `<span class="text-danger">HMAC НЕ СОВПАЛ!</span>`
                : `<span class="text-muted">${esc(rep.pinMacStatus || "—")}</span>`;
        const r8Label = rep.r8Obfuscated
            ? `<span class="text-success">R8 обфускация активна</span>`
            : `<span class="text-muted">Debug (без R8)</span>`;
        const dbgLabel = rep.isDebuggerConnected
            ? `<span class="text-danger">Отладчик подключён!</span>`
            : `<span class="text-success">Отладчик: нет</span>`;

        box.innerHTML = [
            badge,
            `📦 Пакет: <b>${esc(rep.packageName || "")}</b> ${esc(window.getDynamicBuildVersionTag())} (${esc(rep.versionCode || 1)})${rep.apkSizeMb ? ` · ${esc(rep.apkSizeMb)} МБ` : ""}`,
            `🔑 SHA-256 подписи: <code>${esc(rep.signingCertShort || "—")}</code> · ${macLabel}`,
            `🛡 ${r8Label} · ${dbgLabel} · ${esc(rep.installerPackage || "sideload")}`,
            `📋 Контур: AES-256 Vault + allowBackup=false + HTTPS-only (кроме 127.0.0.1)`
        ].join("<br>");

        if (!rep.integrityOk && window.showToast) {
            showToast("🚨 Проверка APK выявила подмену подписи или отладчик!", true);
        }
    } catch (e) {
        box.innerHTML = `<span class="text-danger">Ошибка аудита APK: ${e.message}</span>`;
    }
};

window.pinApkSignatureBaselineUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (!window.AndroidBridge?.pinApkSignatureBaseline) {
        return showToast("Доступно только в Android APK");
    }
    try {
        const res = JSON.parse(window.AndroidBridge.pinApkSignatureBaseline() || "{}");
        if (res.ok && res.pinUpdated) {
            window.refreshApkIntegrityUI();
            showToast("📌 Эталон SHA-256 подписи APK обновлён в KeyStore");
        } else {
            showToast("⚠️ Не удалось закрепить подпись: " + (res.error || "нет сертификата"));
        }
    } catch (e) {
        showToast("❌ " + e.message);
    }
};

window.wipeRuntimeSensitiveDom = () => {
    if (alertPollInterval) {
        clearInterval(alertPollInterval);
        alertPollInterval = null;
    }
    airAlertState = "OFFLINE_UNKNOWN";
    lastAirAlertBeforeOffline = null;
    lastAirAlertActive = null;
    lastWeatherFetchMs = 0;
    lastWeatherCity = "";
    lastWeatherSummary = "";
    lastWeatherSummaryHtml = "";
    lastWeatherDetailHtml = "";
    lastWeatherSnapshot = null;
    lastUvBadgeText = "";
    lastUvBadgeClass = "";
    lastSolarDetailHtml = "";
    lastGeomagFetchMs = 0;
    lastGeomagBadgeText = "";
    lastGeomagBadgeClass = "";
    lastGeomagDetailHtml = "";
    lastGeomagSnapshot = null;
    lastAirQualityFetchMs = 0;
    lastAirQualityCity = "";
    lastAirQualityBadgeText = "";
    lastAirQualityBadgeClass = "";
    lastAirQualityDetailHtml = "";
    lastAirQualitySnapshot = null;
    if (window.resetVikaQuipRotation) window.resetVikaQuipRotation();
    if (window.clearSabProgramRuntime) window.clearSabProgramRuntime();
    window.lastBlackoutSnapshot = null;
    lastSyncedVaultJson = null;
    pendingVaultSaves = [];
    queuedNativeWaterAckIds = [];
    if (window.wipeGalleryRamCache) window.wipeGalleryRamCache();
    if (window.clearTransientPhotoPayload) window.clearTransientPhotoPayload();
    if (window.__dirtyVaultSections) window.__dirtyVaultSections.clear();
    if (window.TankI18n && window.TankI18n.resetToNeutral) {
        window.TankI18n.resetToNeutral();
    } else {
        try {
            localStorage.setItem("vt_lang", "ru");
            localStorage.removeItem("vt_lang_pending_override");
        } catch (_) {}
    }
    try {
        sessionStorage.removeItem("vt_fallback_slot_0");
        sessionStorage.removeItem("vt_fallback_slot_1");
    } catch (_) {}
    if (window.clearAiRuntimeState) {
        window.clearAiRuntimeState();
    } else if (window.clearPhotoMemory) {
        window.clearPhotoMemory();
    }
    const fields = [
        "foodName", "foodB", "foodF", "foodU", "foodKcal", "smartFoodInput",
        "photoContextInput", "photoFoodNameInput", "photoFoodB", "photoFoodF", "photoFoodU", "photoFoodKcal", "photoManualNoteInput",
        "dossierYear", "dossierBlood", "dossierHeight", "dossierWeight", "dossierAllergies", "dossierConditions", "dossierFullText",
        "dossierUserDesc", "galleryWeightInput", "galleryNoteInput",
        "chatInput",
        "oldCurrentPin", "newCurrentPin",
        "geminiTrainerKey", "geminiTrainerBackupKey", "trainerCustomUrl", "trainerCustomKey", "trainerCustomModel",
        "geminiVisionKey", "geminiVisionBackupKey", "visionCustomUrl", "visionCustomKey", "visionCustomModel",
        "nextDnsHostInput", "alertsInUaToken",
        "customWaterInput", "customCaffeineInput", "quickFoodSearchInput", "quickFoodGramsInput",
        "customExName", "customExSets", "customExReps", "customExNote",
        "customTimerName", "customTimerWorkSec", "customTimerRestSec", "customTimerRounds",
        "squatPlanTextarea", "weeklyWorkoutTextarea",
        "blackoutInputText", "termuxScriptPathInput", "termuxScriptArgsInput", "macroTitleInput", "macroPayloadInput",
        "citySearchInput", "wizCitySearchInput", "wizHeightInput", "wizWeightInput", "wizWaterNormInput", "monolithPassInput",
        "rewardPhotoNoteInput", "dailyUserCommentInput",
        "aiPoolEditId", "aiPoolLabelInput", "aiPoolUrlInput", "aiPoolKeyInput", "aiPoolModelInput", "aiPoolPriorityInput",
        "vikaCallerLabelInput", "vikaTestPhraseInput",
        "dossierWaist", "dossierChest", "dossierBiceps", "photoFollowUpInput", "sleepBedTime", "sleepWakeTime",
        "setupRealPinConfirm", "secCodesRealPinInput", "secCodesDecoyInput", "secCodesPanicInput", "secCodesSosInput", "secCodeTestInput"
    ];
    fields.forEach(id => {
        const el = document.getElementById(id);
        if (el) el.value = "";
    });
    const cafServEl = document.getElementById("cafDrinkServings");
    if (cafServEl) cafServEl.value = "1";
    const cafSugarEl = document.getElementById("cafSugarTsp");
    if (cafSugarEl) cafSugarEl.value = "0";

    const clearHtmlIds = [
        "chatHistory", "qrOutput", "hrvResult", "todayFoodList", "todayWaterLog",
        "suppsContainer", "quickSuppsList", "cnsInsightsList", "dailyStatsSummary", "dailyStatsTimeline",
        "dashMoodChips", "cnsMoodChips", "potCalculator", "appModalBody", "sosSubTitle",
        "sosSubButtons", "foodImageStatus", "photoStatusBox", "photoLocalMlBox", "photoAiComment", "photoUncertainBox",
        "photoItemsBreakdown", "photoFoodTitle", "photoWeightRange", "geminiTestStatus",
        "trainerModelsHint", "visionModelsHint",
        "trainerKeyStatusHint", "trainerBackupKeyStatusHint", "trainerCustomKeyHint",
        "visionModuleKeyWarning", "visionKeyStatusHint", "visionBackupKeyStatusHint", "visionCustomKeyHint",
        "alertsTokenStatusHint",
        "smartFoodPreview", "quickFoodResults", "quickFoodUnitChips", "quickFoodCalcPreview", "activePotsQuickBar",
        "customExercisesList", "customTimerStatus", "pvtSeriesBadge",
        "pvtBaselineInfo", "airAlertDetail", "meteoDetailBox", "geomagDetailBox", "airQualityDetailBox", "smartComfortDetailBox", "vikaWaterQuipBox", "heatmapGrid",
        "foodKcalTargetHint", "bTarget", "fTarget", "uTarget", "progress30dSummary",
        "cnsChartStatsLine", "vaultStorageText", "coachPushStatusText", "chatPhotoAttachBar",
        "suppsDailySummaryBar", "dossierGalleryGrid", "galleryIntegrityStatus", "rewardGalleryGrid", "dailyDoneChips",
        "blackoutDetailBox", "blackoutAiWindowHint", "automationCapabilitiesBox", "automationTokenDisplay", "macrosListContainer",
        "citySearchResults", "wizCitySearchResults", "activeCityTimezoneHint", "wizActiveCityBadge", "tankgalStatusBox", "monolithStatusBox",
        "aiPoolListBox", "vikaClipsListBox", "vikaRedialBanner", "galleryPostureResultBox", "gallerySelectSummary",
        "photoSessionLogBox", "workoutOverloadHintBox", "apkIntegrityStatusBox", "keyRingRamBadge", "secCodeTestResultBox",
        "sabMaxRecordsList", "sabShoulderAlertBox"
    ];
    clearHtmlIds.forEach(id => {
        const el = document.getElementById(id);
        if (el) el.innerHTML = "";
    });
    ["gallerySelectionBar", "galleryPostureResultBox", "vikaRedialBanner", "workoutOverloadHintBox"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.style.display = "none";
    });
    const stegoHint = document.getElementById("stegoVaultUsageHint");
    if (stegoHint) stegoHint.innerText = "Сейф: — · Всё сохраняется одним зашифрованным файлом .tankmon";
    if (window.clearGallerySelectionUI) window.clearGallerySelectionUI(true);
    const dcBadge = document.getElementById("dailyCommentStatusBadge");
    if (dcBadge) {
        dcBadge.innerText = "Сегодня: пусто";
        dcBadge.className = "badge-pill text-xs";
    }
    window.lastOfflineParsedFoodMeta = null;
    const wizModal = document.getElementById("onboardingWizardModal");
    if (wizModal) wizModal.classList.remove("open");
    const chatAttachEl = document.getElementById("chatPhotoAttachBar");
    if (chatAttachEl) chatAttachEl.style.display = "none";
    const squatPacerEl = document.getElementById("squatPacerDisplay");
    if (squatPacerEl) squatPacerEl.innerText = "ГОТОВ · 3с↓ / 1с↑";
    const kpBadge = document.getElementById("kpStatusBadge");
    if (kpBadge) {
        kpBadge.innerText = "🧲 Бури: —";
        kpBadge.className = "";
    }
    const boBadge = document.getElementById("blackoutStatusBadge");
    if (boBadge) {
        boBadge.innerText = "⚡ Свет: —";
        boBadge.className = "";
    }
    const autoNotifCb = document.getElementById("autoBlackoutNotifToggle");
    if (autoNotifCb) autoNotifCb.checked = false;
    const proDet = document.getElementById("proIntegrationsDetails");
    if (proDet) proDet.open = false;
    document.querySelectorAll("details.settings-acc, details.settings-subacc").forEach(det => {
        det.open = (det.id === "vikaSlotsDetails");
    });
    ["foodKcalBar", "bBar", "fBar", "uBar", "vaultStorageBar"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.style.width = "0%";
    });
    ["trainerHeaderAvatarImg", "settingsTrainerAvatarImg"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.src = "avatars/avatar_trainer.jpg";
    });
    ["visionHeaderAvatarImg", "photoResultAvatarImg", "settingsVisionAvatarImg"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.src = "avatars/avatar_photographer.jpg";
    });
    const userAvEl = document.getElementById("dossierUserAvatarImg");
    if (userAvEl && window.DEFAULT_USER_AVATAR_SVG) {
        userAvEl.src = window.DEFAULT_USER_AVATAR_SVG;
    }
    const privCb = document.getElementById("hidePrivateDossierFromAi");
    if (privCb) privCb.checked = false;
    const secFlagCb = document.getElementById("settingFlagSecure");
    if (secFlagCb) secFlagCb.checked = true;
    const stealthCb = document.getElementById("settingStealthFacade");
    if (stealthCb) stealthCb.checked = window.isStealthFacadeUiEnabled ? window.isStealthFacadeUiEnabled() : true;
    const bgAutoEl = document.getElementById("settingBgAutoLock");
    if (bgAutoEl) bgAutoEl.value = "180";
    ["galleryAutoArchiveMealsToggle", "galleryWeeklyPhysiqueToggle", "galleryWeeklyMealToggle", "galleryNeverCloudToggle"].forEach(id => {
        const cb = document.getElementById(id);
        if (cb) cb.checked = id === "galleryAutoArchiveMealsToggle";
    });

    const hideIds = [
        "qrOutput", "hrvResult", "photoPreviewWrap", "photoLocalMlBox",
        "photoResultCard", "photoUncertainBox", "potCalculator", "sosSubContainer", "nsdrDisplay",
        "smartFoodPreview", "citySearchResults", "wizCitySearchResults"
    ];
    hideIds.forEach(id => {
        const el = document.getElementById(id);
        if (el) el.style.display = "none";
    });
    const previewImg = document.getElementById("photoPreviewImg");
    if (previewImg) previewImg.removeAttribute("src");
    if (window.clearSabProgramRuntime) window.clearSabProgramRuntime();
};

window.activeModuleId = "dashboard";

window.showModule = (id) => {
    if (document.body.classList.contains("lockscreen-sos-mode") && id !== "sos") return;
    const target = document.getElementById(`module-${id}`);
    if (!target) return;
    window.activeModuleId = id;
    window.__tankLastAppOpenMs = Date.now();
    const isImmersiveChat = id === "chat" || id === "photographer";
    document.body.classList.toggle("chat-immersive-mode", isImmersiveChat);
    if (isImmersiveChat) {
        document.body.classList.remove("header-compact");
    } else if (window.syncHeaderCompactForScroll) {
        window.syncHeaderCompactForScroll();
    }
    document.querySelectorAll(".module").forEach(el => el.classList.remove("active"));
    target.classList.add("active");
    document.querySelectorAll(".nav-btn").forEach(btn => {
        btn.classList.toggle("active-nav", btn.getAttribute("data-mod") === id);
    });
    if (id === "dashboard" && window.renderNextCoachTimesBadge) {
        window.renderNextCoachTimesBadge();
    }
    if (id === "sleep" && window.renderCnsDashboard) {
        const bedEl = document.getElementById("sleepBedTime");
        const wakeEl = document.getElementById("sleepWakeTime");
        if (bedEl && !bedEl.value) bedEl.value = "23:30";
        if (wakeEl && !wakeEl.value) wakeEl.value = "07:00";
        if (window.recalcSleepHoursFromTimes) window.recalcSleepHoursFromTimes(false);
        setTimeout(() => {
            window.renderCnsDashboard();
            if (window.renderCnsInsights) window.renderCnsInsights();
            if (window.renderDailyStatsLog) window.renderDailyStatsLog();
        }, 50);
    }
    if (id === "nutrition" && window.renderQuickFoodCatalog) {
        window.renderQuickFoodCatalog();
    }
    if (id === "water" && window.rotateVikaWaterQuipUI) {
        window.rotateVikaWaterQuipUI("water", false);
    }
    if (id === "workout") {
        const sabWtEl = document.getElementById("sabCardWeightVal");
        if (sabWtEl) {
            const w = Number(AppState.dossier?.weight);
            sabWtEl.innerText = Number.isFinite(w) && w > 0 ? `${w.toFixed(w % 1 === 0 ? 0 : 1)} кг` : "— кг";
        }
        if (window.renderSabProgramUI) window.renderSabProgramUI();
        if (window.updateWorkoutUI) window.updateWorkoutUI();
        if (window.renderPhaseEngineCardUI) window.renderPhaseEngineCardUI();
    }
    if (id === "biometrics") {
        if (window.resetStalePvtUi) window.resetStalePvtUi();
        if (window.bindPvtButton) window.bindPvtButton();
        if (window.updatePvtBaselineUI) window.updatePvtBaselineUI();
    }
    if (id === "pharma" && window.onSuppLogDateChanged) {
        window.onSuppLogDateChanged();
    }
    if (id === "dossier") {
        if (window.renderDossierGalleryUI) window.renderDossierGalleryUI();
        if (window.renderRewardGalleryUI) window.renderRewardGalleryUI();
    }
    if (id === "chat" || id === "photographer") {
        if (window.loadApiKeysUI) window.loadApiKeysUI();
        if (id === "photographer" && window.renderPhotographerSessionLogUI) {
            window.renderPhotographerSessionLogUI();
        }
        setTimeout(() => {
            const box = document.getElementById(id === "chat" ? "chatHistory" : "photoSessionLogBox");
            if (box) box.scrollTop = box.scrollHeight;
        }, 40);
    }
    if (id === "settings") {
        if (window.refreshExactAlarmStatus) window.refreshExactAlarmStatus();
        if (window.updateVaultUsageUI) window.updateVaultUsageUI();
        if (window.refreshRamAuditUI) window.refreshRamAuditUI();
        if (window.loadApiKeysUI) window.loadApiKeysUI();
        if (window.refreshApkIntegrityUI) window.refreshApkIntegrityUI();
    }
};

window.handleHardwareBack = () => {
    if (document.body.classList.contains("lockscreen-sos-mode")) {
        if (window.exitLockscreenSOS) window.exitLockscreenSOS();
        return "HANDLED";
    }
    if (!VaultSession.unlocked) {
        return "MINIMIZE";
    }
    const wizModal = document.getElementById("onboardingWizardModal");
    if (wizModal && wizModal.classList.contains("open")) {
        wizModal.classList.remove("open");
        return "HANDLED";
    }
    const photoChatModal = document.getElementById("unifiedPhotoChatModal");
    if (photoChatModal && photoChatModal.classList.contains("open")) {
        photoChatModal.classList.remove("open");
        return "HANDLED";
    }
    const modal = document.getElementById("appModal");
    if (modal && modal.classList.contains("open")) {
        window.closeAppModal();
        return "HANDLED";
    }
    const potCalc = document.getElementById("potCalculator");
    if (window.activeModuleId === "nutrition" && potCalc && potCalc.style.display !== "none") {
        potCalc.style.display = "none";
        return "HANDLED";
    }
    if (window.activeModuleId !== "dashboard") {
        window.showModule("dashboard");
        return "HANDLED";
    }
    return "MINIMIZE";
};

window.buildTimestampForDayTime = (dateStr = null, timeStr = null) => {
    const now = new Date();
    let y = now.getFullYear();
    let m = now.getMonth() + 1;
    let d = now.getDate();

    if (typeof dateStr === "string") {
        const cleanDate = dateStr.trim().toLowerCase();
        if (cleanDate === "сегодня" || cleanDate === "today") {
            y = now.getFullYear();
            m = now.getMonth() + 1;
            d = now.getDate();
        } else if (cleanDate === "вчера" || cleanDate === "yesterday") {
            const dtPrev = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
            y = dtPrev.getFullYear();
            m = dtPrev.getMonth() + 1;
            d = dtPrev.getDate();
        } else if (cleanDate === "позавчера") {
            const dtPrev2 = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 2);
            y = dtPrev2.getFullYear();
            m = dtPrev2.getMonth() + 1;
            d = dtPrev2.getDate();
        } else if (/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
            const parts = cleanDate.split("-").map(Number);
            const test = new Date(parts[0], parts[1] - 1, parts[2]);
            if (!isNaN(test.getTime())) {
                y = test.getFullYear();
                m = test.getMonth() + 1;
                d = test.getDate();
            }
        }
    }

    let hh = now.getHours();
    let mm = now.getMinutes();
    if (typeof timeStr === "string" && /^\d{1,2}:\d{2}/.test(timeStr.trim())) {
        const tParts = timeStr.trim().split(":").map(Number);
        if (tParts[0] >= 0 && tParts[0] <= 23 && tParts[1] >= 0 && tParts[1] <= 59) {
            hh = tParts[0];
            mm = tParts[1];
        }
    }

    const dt = new Date(y, m - 1, d, hh, mm, 0, 0);
    const day = `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, "0")}-${String(dt.getDate()).padStart(2, "0")}`;
    const time = `${String(dt.getHours()).padStart(2, "0")}:${String(dt.getMinutes()).padStart(2, "0")}`;
    return { day, time, ts: dt.getTime(), iso: dt.toISOString() };
};

window.logEvent = (type, payload, customWhen = null) => {
    if (!VaultSession.unlocked) return null;
    if (!AppState.events) AppState.events = [];
    const when = (customWhen && customWhen.iso && customWhen.day)
        ? customWhen
        : { iso: new Date().toISOString(), day: window.todayKey() };
    const ev = {
        id: "evt_" + Date.now() + "_" + Math.floor(Math.random() * 10000),
        type,
        occurred_at: when.iso,
        day: when.day,
        tzo: -new Date().getTimezoneOffset(),
        payload: payload || {}
    };
    AppState.events.push(ev);
    __compactionDirty = true;
    if (AppState.events.length > 5200) {
        window.compactAppState();
    }
    if (window.activeModuleId === "sleep" && window.renderDailyStatsLog) {
        window.renderDailyStatsLog();
    }
    saveUIState();
    return ev;
};

// --- Dossier ---
window.saveDossier = () => {
    if (!window.assertVaultUnlocked()) return;
    const prevDossier = AppState.dossier || {};
    const prevWeight = String(prevDossier.weight || "").trim();
    const nextWeight = String(document.getElementById("dossierWeight").value || "").trim();
    const regionVal = String(document.getElementById("dossierRegion").value || "").trim();
    const presetCity = window.TankCities ? window.TankCities.findPresetByKey(regionVal) : null;
    const sameCityAsBefore = regionVal && regionVal === String(prevDossier.region || "").trim();

    AppState.dossier = {
        year: document.getElementById("dossierYear").value,
        blood: document.getElementById("dossierBlood").value,
        height: document.getElementById("dossierHeight").value,
        weight: nextWeight,
        waist: (document.getElementById("dossierWaist")?.value || "").trim().slice(0, 20),
        chest: (document.getElementById("dossierChest")?.value || "").trim().slice(0, 20),
        biceps: (document.getElementById("dossierBiceps")?.value || "").trim().slice(0, 20),
        allergies: document.getElementById("dossierAllergies").value,
        conditions: document.getElementById("dossierConditions").value,
        goal: document.getElementById("dossierGoal").value,
        waterNorm: Math.max(500, safeParseInt(document.getElementById("dossierWaterNorm").value, 3000)),
        region: regionVal,
        cityLat: presetCity ? presetCity.lat : (sameCityAsBefore ? prevDossier.cityLat : null),
        cityLon: presetCity ? presetCity.lon : (sameCityAsBefore ? prevDossier.cityLon : null),
        cityCountry: presetCity ? presetCity.country : (sameCityAsBefore ? (prevDossier.cityCountry || "") : ""),
        cityCountryCode: presetCity ? presetCity.countryCode : (sameCityAsBefore ? (prevDossier.cityCountryCode || "") : ""),
        cityTimezone: presetCity ? presetCity.timezone : (sameCityAsBefore ? (prevDossier.cityTimezone || "") : ""),
        cityAdmin1: presetCity ? presetCity.admin1 : (sameCityAsBefore ? (prevDossier.cityAdmin1 || "") : ""),
        fullText: (document.getElementById("dossierFullText")?.value || "").trim()
    };
    const parsedW = parseFloat(nextWeight.replace(",", "."));
    if (nextWeight && nextWeight !== prevWeight && Number.isFinite(parsedW) && parsedW >= 30 && parsedW <= 250) {
        window.logEvent("weight", { weightKg: Math.round(parsedW * 10) / 10, source: "dossier" });
    }
    if (window.updateActiveCityHints) window.updateActiveCityHints();
    if (window.flushVaultNow) window.flushVaultNow(); else saveUIState();
    window.syncWaterFromNative(true);
    if (window.updateFoodUI) window.updateFoodUI();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    if (window.activeModuleId === "sleep" && window.renderCnsDashboard) window.renderCnsDashboard();
    showToast("Досье сохранено!");
};

window.computeScientificWaterNormMl = (weightKg, goal = "cut") => {
    const cleanGoal = String(goal || "cut").toLowerCase().trim();
    const mlPerKg = cleanGoal === "cut" ? 34 : (cleanGoal === "bulk" ? 32 : 30);
    const w = parseFloat(String(weightKg || "").replace(",", "."));
    if (!Number.isFinite(w) || w < 35 || w > 250) {
        return cleanGoal === "cut" ? 3000 : 2700;
    }
    return Math.max(1800, Math.min(4800, Math.round((w * mlPerKg) / 50) * 50));
};

window.autoCalcWaterNormFromWeight = () => {
    if (!window.assertVaultUnlocked()) return;
    const rawW = (document.getElementById("dossierWeight")?.value || AppState.dossier?.weight || "").replace(",", ".");
    const w = parseFloat(rawW);
    if (!Number.isFinite(w) || w < 30 || w > 250) {
        return showToast("Сначала введи свой реальный вес (кг) в Досье!");
    }
    const goal = String(document.getElementById("dossierGoal")?.value || AppState.dossier?.goal || "cut");
    const normMl = window.computeScientificWaterNormMl(w, goal);
    const normEl = document.getElementById("dossierWaterNorm");
    if (normEl) normEl.value = String(normMl);
    window.saveDossier();
    const rate = goal === "cut" ? 34 : (goal === "bulk" ? 32 : 30);
    showToast(`💧 Норма: ${normMl} мл/сутки (${Math.round(w)} кг × ${rate} мл)`);
};

window.calcScientificWaterNormUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const w = parseFloat(String(AppState.dossier?.weight || document.getElementById("dossierWeight")?.value || "").replace(",", "."));
    const goal = String(AppState.dossier?.goal || document.getElementById("dossierGoal")?.value || "cut");
    const normMl = window.computeScientificWaterNormMl(w, goal);
    if (!AppState.dossier) AppState.dossier = {};
    AppState.dossier.waterNorm = normMl;
    const normEl = document.getElementById("dossierWaterNorm");
    if (normEl) normEl.value = String(normMl);
    window.syncWaterFromNative(true);
    window.syncWaterHydrationToNative();
    saveUIState();
    if (!Number.isFinite(w) || w < 35) {
        showToast(`💧 Базовая цель: ${normMl} мл. Уточни вес в Досье!`);
    } else {
        showToast(`💧 Цель по воде: ${normMl} мл/сутки`);
    }
};

window.loadDossierUI = () => {
    const d = AppState.dossier || {};
    document.getElementById("dossierYear").value = d.year || "";
    const bloodVal = String(d.blood || "").trim();
    const bloodInp = document.getElementById("dossierBlood");
    const bloodSel = document.getElementById("dossierBloodPresetSelect");
    if (bloodInp) bloodInp.value = bloodVal;
    if (bloodSel) {
        const hasPreset = Array.from(bloodSel.options).some(o => o.value === bloodVal && bloodVal !== "__custom__");
        if (!bloodVal) {
            bloodSel.value = "";
            if (bloodInp) bloodInp.style.display = "none";
        } else if (hasPreset) {
            bloodSel.value = bloodVal;
            if (bloodInp) bloodInp.style.display = "none";
        } else {
            bloodSel.value = "__custom__";
            if (bloodInp) bloodInp.style.display = "block";
        }
    }
    document.getElementById("dossierHeight").value = d.height || "";
    document.getElementById("dossierWeight").value = d.weight || "";
    if (document.getElementById("dossierWaist")) document.getElementById("dossierWaist").value = d.waist || "";
    if (document.getElementById("dossierChest")) document.getElementById("dossierChest").value = d.chest || "";
    if (document.getElementById("dossierBiceps")) document.getElementById("dossierBiceps").value = d.biceps || "";
    document.getElementById("dossierAllergies").value = d.allergies || "";
    document.getElementById("dossierConditions").value = d.conditions || "";
    document.getElementById("dossierGoal").value = d.goal || "maintenance";
    document.getElementById("dossierWaterNorm").value = d.waterNorm || 3000;
    if (window.populatePresetCitySelect) window.populatePresetCitySelect();
    document.getElementById("dossierRegion").value = d.region || "";
    const fullEl = document.getElementById("dossierFullText");
    if (fullEl) fullEl.value = d.fullText || "";
    if (window.updateActiveCityHints) window.updateActiveCityHints();
};

// --- Water & Native Tile Sync ---
window.getWaterNorm = () => (AppState.dossier && AppState.dossier.waterNorm) ? AppState.dossier.waterNorm : 3000;

window.hydrateWaterHydrationUI = () => {
    const ws = AppState.waterSettings || { enabled: true, intervalMin: 0, sipMl: 25 };
    const toggle = document.getElementById("waterReminderEnabledToggle");
    const sel = document.getElementById("waterReminderIntervalSelect");
    if (toggle) toggle.checked = ws.enabled !== false;
    if (sel) sel.value = String(ws.intervalMin || 0);
};

window.syncWaterHydrationToNative = () => {
    if (!VaultSession.unlocked || VaultSession.slot !== 0) return;
    if (!window.AndroidBridge || !window.AndroidBridge.configureWaterHydration) return;
    try {
        const w = parseFloat(String(AppState.dossier?.weight || "0").replace(",", ".")) || 0;
        const goal = String(AppState.dossier?.goal || "cut");
        const norm = window.getWaterNorm();
        const ws = AppState.waterSettings || { enabled: true, intervalMin: 0 };
        window.AndroidBridge.configureWaterHydration(
            Number.isFinite(w) ? w : 0,
            goal,
            norm,
            safeParseInt(ws.intervalMin, 0),
            ws.enabled !== false
        );
    } catch (_) {}
};

window.onWaterReminderConfigChanged = () => {
    if (!window.assertVaultUnlocked()) return;
    const toggle = document.getElementById("waterReminderEnabledToggle");
    const sel = document.getElementById("waterReminderIntervalSelect");
    AppState.waterSettings = Object.assign({}, AppState.waterSettings || {}, {
        enabled: toggle ? Boolean(toggle.checked) : true,
        intervalMin: sel ? Math.max(0, safeParseInt(sel.value, 0)) : 0,
        sipMl: 25
    });
    window.syncWaterHydrationToNative();
    saveUIState();
    showToast(AppState.waterSettings.enabled
        ? "💧 Оффлайн-пиналка воды включена (тихие часы 22:30–08:30)"
        : "🔕 Напоминания по воде выключены");
};

window.testWaterSipPingUI = () => {
    if (!window.assertVaultUnlocked()) return;
    window.syncWaterHydrationToNative();
    if (window.AndroidBridge && window.AndroidBridge.testWaterSipNotification) {
        const ok = window.AndroidBridge.testWaterSipNotification();
        showToast(ok
            ? "💧 Уведомление со звуком капли отправлено в шторку!"
            : "⚠️ Разреши уведомления для приложения в настройках Android");
    } else {
        showToast("🔊 Тест капли воды (на устройстве прозвучит tank_water_drop.wav)");
    }
};

const VIKA_WATER_QUIPS = [
    "Саня, ебани 10 глотков, нахуй, только не обрыгайся!",
    "Тормозни, тигр, залей в бак 10 глотков — не сохни как таранка!",
    "Мега Пупсик, хуярь воды, мозги на сухую скрипят!",
    "10 глотков, бля, и погнали дальше — креатин сам себя не промоет!",
    "Пей, Саня, пей — почки тебе потом спасибо скажут, а я в щёчку чмокну!",
    "Завязывай тупить в экран, 10 глотков воды живо!",
    "В организме засуха, нахуй! Опрокинь полстакана прямо щас!",
    "Котёнок, водичка сама себя не выпьет — делай 10 хороших глотков!",
    "Не пизди, что не хочется — 10 глотков по-братски, потом жми дальше!",
    "Глотай, сладкий, это всего лишь вода — не сдохнешь, зато башка прояснится!",
    "Слей паузу в горло: 10 глотков, и плечи выпрями, не сутулься!",
    "Саня, бак пустеет! Долей воды, а то кровь как кисель станет!"
];

const VIKA_POSTURE_QUIPS = [
    "Распрями горб, тигр! Плечи вниз от ушей, макушку вверх — не сиди знаком вопроса!",
    "Эй, красавчик, лопатки слегка сведи, хватит спину в бублик сворачивать!",
    "Мега Пупсик, выпрямись нахуй! Твой позвоночник не для позы креветки рождён!"
];

const VIKA_SCREEN_BREAK_QUIPS = [
    "Оторвись от кода на пару минут! Посмотри вдаль, моргни и сделай 10 глотков воды!",
    "Глаза не казённые, бля — вынырни из экрана на 2 минуты, разомни шею и залей воды!",
    "Пауза, танк! Встань, расправь плечи, попей воды — баги без тебя не убегут!"
];

const VIKA_CREATINE_WATER_QUIPS = [
    "Поел или бахнул креатин? Долей 10 глотков воды, нахуй — мышцам и почкам нужен нормальный поток!",
    "Креатин воду любит как я тебя — не жадничай, опрокинь полстакана сверху!"
];

const _vikaQuipLastIdx = Object.create(null);

function pickNonRepeatingQuip(pool, key) {
    if (!Array.isArray(pool) || pool.length === 0) return "";
    if (pool.length === 1) return pool[0];
    const prev = Object.prototype.hasOwnProperty.call(_vikaQuipLastIdx, key) ? _vikaQuipLastIdx[key] : -1;
    let idx = Math.floor(Math.random() * pool.length);
    if (idx === prev) {
        idx = (prev + 1 + Math.floor(Math.random() * (pool.length - 1))) % pool.length;
    }
    _vikaQuipLastIdx[key] = idx;
    return pool[idx];
}

window.VIKA_WATER_QUIPS = VIKA_WATER_QUIPS;
window.VIKA_POSTURE_QUIPS = VIKA_POSTURE_QUIPS;
window.VIKA_SCREEN_BREAK_QUIPS = VIKA_SCREEN_BREAK_QUIPS;
window.VIKA_CREATINE_WATER_QUIPS = VIKA_CREATINE_WATER_QUIPS;

window.resetVikaQuipRotation = () => {
    Object.keys(_vikaQuipLastIdx).forEach(k => delete _vikaQuipLastIdx[k]);
};

window.getRandomVikaWaterQuip = (includeCreatine = false) => {
    const pool = includeCreatine ? VIKA_WATER_QUIPS.concat(VIKA_CREATINE_WATER_QUIPS) : VIKA_WATER_QUIPS;
    return pickNonRepeatingQuip(pool, includeCreatine ? "water_creatine" : "water");
};

window.getRandomVikaPostureQuip = () => pickNonRepeatingQuip(VIKA_POSTURE_QUIPS, "posture");
window.getRandomVikaScreenBreakQuip = () => pickNonRepeatingQuip(VIKA_SCREEN_BREAK_QUIPS, "break");
window.getRandomVikaCreatineWaterQuip = () => pickNonRepeatingQuip(VIKA_CREATINE_WATER_QUIPS, "creatine");

window.rotateVikaWaterQuipUI = (kind = "water", forceToast = false) => {
    if (!VaultSession.unlocked) return "";
    let text = "";
    let prefix = "💧 ";
    if (kind === "posture") {
        text = window.getRandomVikaPostureQuip();
        prefix = "🦴 ";
    } else if (kind === "break") {
        text = window.getRandomVikaScreenBreakQuip();
        prefix = "👀 ";
    } else if (kind === "creatine") {
        text = window.getRandomVikaCreatineWaterQuip();
        prefix = "🧪 ";
    } else {
        text = window.getRandomVikaWaterQuip(false);
        prefix = "💦 ";
    }
    const box = document.getElementById("vikaWaterQuipBox");
    if (box) box.innerText = `${prefix}${text}`;
    if (forceToast && text) showToast(`${prefix}${text}`, "bottom");
    return text;
};

window.addWater = (ml) => {
    if (!window.assertVaultUnlocked()) return;
    window.checkDailyReset();
    window.haptic(30);
    AppState.water += ml;
    window.logEvent("water", { ml });
    window.syncWaterFromNative(true);
    window.syncWaterHydrationToNative();
    const quip = window.rotateVikaWaterQuipUI("water", false);
    if (quip) showToast(`+${ml} мл · ${quip}`, "bottom");
    saveUIState();
};

window.addCustomWater = () => {
    if (!window.assertVaultUnlocked()) return;
    const input = document.getElementById("customWaterInput");
    const raw = safeParseInt(input.value, 0);
    if (raw > 0) {
        window.addWater(raw);
        input.value = "";
    } else {
        showToast("Укажи объём в мл");
    }
};

window.syncWaterFromNative = (pushOnly = false) => {
    if (!pushOnly && VaultSession.unlocked && window.checkDailyReset) {
        window.checkDailyReset();
    }
    if (!pushOnly && VaultSession.unlocked && VaultSession.slot === 0 && window.AndroidBridge && window.AndroidBridge.peekWaterQueue) {
        try {
            const rawQueue = window.AndroidBridge.peekWaterQueue();
            const pending = JSON.parse(rawQueue || "[]");
            if (Array.isArray(pending) && pending.length > 0) {
                const knownIds = new Set(
                    (AppState.events || [])
                        .filter(e => e.type === "water" && e.payload && e.payload.nativeId)
                        .map(e => e.payload.nativeId)
                );
                const ackIds = [];
                const today = window.todayKey();
                pending.forEach(evt => {
                    if (!knownIds.has(evt.id)) {
                        const evtDay = evt.day || today;
                        const delta = evt.deltaMl || 0;
                        if (evtDay === today) {
                            AppState.water += delta;
                        } else {
                            AppState.dailyHistory[evtDay] = Object.assign({}, AppState.dailyHistory[evtDay] || {}, {
                                water: (AppState.dailyHistory[evtDay]?.water || 0) + delta
                            });
                        }
                        AppState.events.push({
                            id: "evt_tile_" + evt.id,
                            type: "water",
                            occurred_at: new Date(evt.ts || Date.now()).toISOString(),
                            day: evtDay,
                            payload: { ml: delta, source: "qs_tile", nativeId: evt.id }
                        });
                    }
                    ackIds.push(evt.id);
                });
                const mergedAck = new Set([...queuedNativeWaterAckIds, ...ackIds]);
                queuedNativeWaterAckIds = Array.from(mergedAck);
                if (window.AndroidBridge && window.AndroidBridge.saveVaultStateAsync) {
                    window.flushVaultNow(true);
                } else {
                    const authoritativeToday = (AppState.lastResetDate === today) ? (AppState.water || 0) : 0;
                    if (window.AndroidBridge.ackWaterQueue) {
                        window.AndroidBridge.ackWaterQueue(JSON.stringify(queuedNativeWaterAckIds), authoritativeToday);
                    }
                    queuedNativeWaterAckIds = [];
                    saveUIState();
                }
            } else if (window.AndroidBridge.ackWaterQueue && queuedNativeWaterAckIds.length === 0) {
                const authoritativeToday = (AppState.lastResetDate === todayKey()) ? (AppState.water || 0) : 0;
                window.AndroidBridge.ackWaterQueue("[]", authoritativeToday);
            }
        } catch (_) {}
    } else if (pushOnly && VaultSession.unlocked && VaultSession.slot === 0 && window.AndroidBridge && window.AndroidBridge.ackWaterQueue) {
        try {
            const authoritativeToday = (AppState.lastResetDate === todayKey()) ? (AppState.water || 0) : 0;
            window.AndroidBridge.ackWaterQueue("[]", authoritativeToday);
        } catch (_) {}
    }

    const norm = window.getWaterNorm();
    const remMl = Math.max(0, norm - AppState.water);

    if (document.getElementById("waterNormLabel")) document.getElementById("waterNormLabel").innerText = norm;
    if (document.getElementById("waterNormDisplay")) document.getElementById("waterNormDisplay").innerText = norm;
    if (document.getElementById("waterLevel")) document.getElementById("waterLevel").innerText = AppState.water;
    if (document.getElementById("waterRemainingSummary")) {
        document.getElementById("waterRemainingSummary").innerText = remMl > 0
            ? `Осталось: ${remMl} мл`
            : `✅ Цель закрыта (${AppState.water} мл)!`;
    }
    if (document.getElementById("waterBar")) {
        const pct = Math.min(100, (AppState.water / norm) * 100);
        document.getElementById("waterBar").style.width = pct + "%";
    }
    if (window.hydrateWaterHydrationUI) window.hydrateWaterHydrationUI();
    if (window.renderTodayWaterLog) window.renderTodayWaterLog();
    const qBox = document.getElementById("vikaWaterQuipBox");
    if (VaultSession.unlocked && qBox && !qBox.innerText.trim() && window.rotateVikaWaterQuipUI) {
        window.rotateVikaWaterQuipUI("water", false);
    }
};

function bindTimelineDelDelegation(el) {
    if (!el || el.dataset.delDelegated) return;
    el.dataset.delDelegated = "1";
    el.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-del-event-id]");
        if (!btn) return;
        const evId = btn.dataset.delEventId || "";
        if (evId) window.deleteTimelineEvent(evId);
    });
}

window.deleteTimelineEvent = (eventId) => {
    if (!window.assertVaultUnlocked()) return;
    if (!eventId) return;
    const ev = (AppState.events || []).find(e => e && e.id === eventId && !e.voided);
    if (!ev) return;

    const today = window.todayKey();
    const evDay = window.localDayKey(ev) || today;
    ev.voided = true;

    if (ev.type === "food") {
        window.recomputeDay(evDay);
        if (window.updateFoodUI) window.updateFoodUI();
    } else if (ev.type === "water") {
        const ml = Math.max(0, Number(ev.payload?.ml) || 0);
        if (evDay === today && AppState.lastResetDate === today) {
            AppState.water = Math.max(0, (AppState.water || 0) - ml);
        } else if (AppState.dailyHistory && AppState.dailyHistory[evDay]) {
            AppState.dailyHistory[evDay].water = Math.max(0, (AppState.dailyHistory[evDay].water || 0) - ml);
        }
        window.syncWaterFromNative(true);
    } else if (ev.type === "caffeine") {
        const evTs = ev.occurred_at ? new Date(ev.occurred_at).getTime() : 0;
        const mg = Number(ev.payload?.mg) || 0;
        if (Array.isArray(AppState.caffeineDoses) && AppState.caffeineDoses.length > 0) {
            let bestIdx = -1;
            let bestDiff = Infinity;
            AppState.caffeineDoses.forEach((d, idx) => {
                if (Number(d.amount) !== mg) return;
                const diff = Math.abs((Number(d.time) || 0) - evTs);
                if (diff < 120000 && diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = idx;
                }
            });
            if (bestIdx >= 0) AppState.caffeineDoses.splice(bestIdx, 1);
        }
        if (window.updateCaffeineUI) window.updateCaffeineUI();
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
    } else if (ev.type === "sleep") {
        const evTs = ev.occurred_at ? new Date(ev.occurred_at).getTime() : 0;
        const hrs = Number(ev.payload?.hrs) || 0;
        if (Array.isArray(AppState.sleepLogs) && AppState.sleepLogs.length > 0) {
            let bestIdx = -1;
            let bestDiff = Infinity;
            AppState.sleepLogs.forEach((s, idx) => {
                if (s.date !== evDay || Math.abs((Number(s.hrs) || 0) - hrs) > 0.05) return;
                const diff = Math.abs((Number(s.ts) || 0) - evTs);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = idx;
                }
            });
            if (bestIdx >= 0) AppState.sleepLogs.splice(bestIdx, 1);
        }
        if (AppState.dailyHistory && AppState.dailyHistory[evDay]) {
            const remHrs = (AppState.sleepLogs || [])
                .filter(s => s.date === evDay)
                .reduce((sum, s) => sum + (Number(s.hrs) || 0), 0);
            AppState.dailyHistory[evDay].sleepHrs = Math.round(remHrs * 10) / 10;
        }
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
    } else if (ev.type === "workout") {
        const stillHasWorkout = (AppState.events || []).some(
            e => e && !e.voided && e.type === "workout" && window.localDayKey(e) === evDay
        );
        if (!stillHasWorkout) {
            if (Array.isArray(AppState.workoutDays)) {
                AppState.workoutDays = AppState.workoutDays.filter(d => d !== evDay);
            }
            if (AppState.dailyHistory && AppState.dailyHistory[evDay]) {
                AppState.dailyHistory[evDay].workout = false;
            }
        }
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
        if (window.renderHeatmap) window.renderHeatmap();
    } else if (ev.type === "supp_taken") {
        const key = ev.payload?.key;
        const cnt = Math.max(1, Math.round(Number(ev.payload?.count) || 1));
        if (key) {
            if (window.adjustSuppJarStock) {
                window.adjustSuppJarStock(key, cnt);
            } else if (AppState.suppsInventory && Number.isFinite(Number(AppState.suppsInventory[key]))) {
                AppState.suppsInventory[key] += cnt;
            }
        }
        if (evDay === today && key) {
            if (!AppState.suppTakenCounts) AppState.suppTakenCounts = {};
            const curC = Math.max(0, Number(AppState.suppTakenCounts[key]) || (AppState.supps?.[key] ? 1 : 0));
            const remEvCount = (AppState.events || [])
                .filter(e => e && !e.voided && e.type === "supp_taken" && window.localDayKey(e) === today && e.payload?.key === key)
                .reduce((s, e) => s + Math.max(1, Math.round(Number(e.payload?.count) || 1)), 0);
            const nextC = remEvCount > 0 ? remEvCount : Math.max(0, curC - cnt);
            AppState.suppTakenCounts[key] = nextC;
            if (AppState.supps && Object.prototype.hasOwnProperty.call(AppState.supps, key)) {
                AppState.supps[key] = nextC > 0;
            }
            if (nextC <= 0 && AppState.suppTakenTimes) delete AppState.suppTakenTimes[key];
        }
        if (window.syncSuppDailyHistorySnapshot) {
            window.syncSuppDailyHistorySnapshot(evDay);
        }
        if (window.renderSupps) window.renderSupps();
    } else if (ev.type === "stress" || ev.type === "cns_recovery") {
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
    } else if (ev.type === "mood") {
        if (AppState.dailyHistory && AppState.dailyHistory[evDay]) {
            const remMoods = (AppState.events || []).filter(
                e => e && !e.voided && e.type === "mood" && window.localDayKey(e) === evDay && e.payload?.mood
            );
            if (remMoods.length > 0) {
                AppState.dailyHistory[evDay].lastMood = String(remMoods[remMoods.length - 1].payload.mood);
            } else {
                delete AppState.dailyHistory[evDay].lastMood;
            }
        }
        if (window.renderMoodChips) window.renderMoodChips();
    } else if (ev.type === "weight") {
        const remDayWeights = (AppState.events || []).filter(
            e => e && !e.voided && e.type === "weight" && window.localDayKey(e) === evDay && Number(e.payload?.weightKg) > 0
        );
        if (AppState.dailyHistory && AppState.dailyHistory[evDay]) {
            if (remDayWeights.length > 0) {
                AppState.dailyHistory[evDay].weight = Number(remDayWeights[remDayWeights.length - 1].payload.weightKg);
            } else {
                delete AppState.dailyHistory[evDay].weight;
            }
        }
        const allValidWeights = (AppState.events || [])
            .filter(e => e && !e.voided && e.type === "weight" && Number(e.payload?.weightKg) > 0)
            .sort((a, b) => new Date(a.occurred_at || 0).getTime() - new Date(b.occurred_at || 0).getTime());
        if (allValidWeights.length > 0) {
            if (!AppState.dossier) AppState.dossier = {};
            AppState.dossier.weight = String(allValidWeights[allValidWeights.length - 1].payload.weightKg);
        }
        if (window.loadDossierUI) window.loadDossierUI();
        if (window.updateFoodUI) window.updateFoodUI();
    } else if (ev.type === "pvt_series") {
        const evTs = ev.occurred_at ? new Date(ev.occurred_at).getTime() : 0;
        if (Array.isArray(AppState.pvtHistory)) {
            let bestIdx = -1;
            let bestDiff = Infinity;
            AppState.pvtHistory.forEach((p, idx) => {
                if (p.date !== evDay) return;
                const diff = Math.abs((Number(p.ts) || 0) - evTs);
                if (diff < 120000 && diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = idx;
                }
            });
            if (bestIdx >= 0) AppState.pvtHistory.splice(bestIdx, 1);
        }
        if (window.calculateRecoveryScore) window.calculateRecoveryScore();
        if (window.updatePvtBaselineUI) window.updatePvtBaselineUI();
    }

    if (window.renderTodayWaterLog) window.renderTodayWaterLog();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    if (window.renderCnsDashboard) window.renderCnsDashboard();
    if (window.renderCnsInsights) window.renderCnsInsights();
    saveUIState();
    showToast("🗑 Запись удалена");
};

window.renderTodayWaterLog = () => {
    const box = document.getElementById("todayWaterLog");
    if (!box) return;
    bindTimelineDelDelegation(box);
    const today = window.todayKey();
    const entries = (AppState.events || [])
        .filter(e => e && !e.voided && e.type === "water" && window.localDayKey(e) === today)
        .sort((a, b) => new Date(a.occurred_at).getTime() - new Date(b.occurred_at).getTime());

    if (entries.length === 0) {
        box.innerHTML = "<span class='text-muted'>Записей воды за сегодня пока нет</span>";
        return;
    }
    box.innerHTML = "<strong class='text-main'>💧 По часам сегодня:</strong>" +
        entries.slice(-14).reverse().map(e => {
            const tm = e.payload?.time || new Date(e.occurred_at).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
            const src = e.payload?.source === "trainer_ai" ? " · Тренер" : (e.payload?.source === "qs_tile" ? " · Шторка" : "");
            return `<div class="flex justify-between align-center gap-2" style="padding:2px 0;">
                <span style="flex:1; min-width:0; overflow-wrap:anywhere; word-break:break-word; line-height:1.35;">• [${escapeHtml(tm)}] <b>+${Math.round(e.payload?.ml || 0)} мл</b>${escapeHtml(src)}</span>
                <button type="button" class="timeline-del-btn" title="Удалить запись" data-del-event-id="${escapeHtml(e.id || "")}">✖</button>
            </div>`;
        }).join("");
};

window.renderDailyStatsLog = () => {
    const sel = document.getElementById("statsDaySelect");
    const sumEl = document.getElementById("dailyStatsSummary");
    const listEl = document.getElementById("dailyStatsTimeline");
    if (!sel || !sumEl || !listEl) return;
    bindTimelineDelDelegation(listEl);

    const today = window.todayKey();
    const daySet = new Set([today]);
    (AppState.events || []).forEach(e => {
        if (!e || e.voided) return;
        const d = window.localDayKey(e);
        if (d) daySet.add(d);
    });
    (AppState.sleepLogs || []).forEach(s => { if (s.date) daySet.add(s.date); });
    (AppState.workoutDays || []).forEach(d => { if (d) daySet.add(d); });
    Object.keys(AppState.sabProgramState?.logsByDate || {}).forEach(d => {
        const m = AppState.sabProgramState.logsByDate[d];
        if (d && m && Object.keys(m).length > 0) daySet.add(d);
    });
    (AppState.sabProgramState?.sessionLogs || []).forEach(s => { if (s?.date) daySet.add(s.date); });
    Object.keys(AppState.dailyHistory || {}).forEach(d => { if (d) daySet.add(d); });
    if (AppState.dailyComment?.day && /^\d{4}-\d{2}-\d{2}$/.test(AppState.dailyComment.day)) {
        daySet.add(AppState.dailyComment.day);
    }

    const days = Array.from(daySet).sort().reverse().slice(0, 1100);
    const prevSelected = sel.value;
    const chosenDay = days.includes(prevSelected) ? prevSelected : today;

    sel.innerHTML = days.map(d => {
        const label = d === today ? `${d} (сегодня)` : d;
        return `<option value="${escapeHtml(d)}" ${d === chosenDay ? "selected" : ""}>${escapeHtml(label)}</option>`;
    }).join("");
    sel.value = chosenDay;

    const dayAllEvents = (AppState.events || []).filter(e => e && window.localDayKey(e) === chosenDay);
    const dayEvents = dayAllEvents
        .filter(e => !e.voided)
        .sort((a, b) => new Date(a.occurred_at).getTime() - new Date(b.occurred_at).getTime());

    const hist = (AppState.dailyHistory && AppState.dailyHistory[chosenDay]) || {};
    const waterEventsSum = dayEvents.filter(e => e.type === "water").reduce((s, e) => s + (Number(e.payload?.ml) || 0), 0);
    const waterTotal = chosenDay === today ? (AppState.water || 0) : Math.max(waterEventsSum, hist.water || 0);

    const hasFoodEventsForDay = dayAllEvents.some(e => e.type === "food");
    const foodEvents = dayEvents.filter(e => e.type === "food");
    const foodKcalEvents = foodEvents.reduce((s, e) => s + (Number(e.payload?.Kcal) || 0), 0);
    const foodB = chosenDay === today
        ? (AppState.food?.totalB || 0)
        : (hasFoodEventsForDay ? foodEvents.reduce((s, e) => s + (Number(e.payload?.B) || 0), 0) : (hist.b || 0));
    const foodF = chosenDay === today
        ? (AppState.food?.totalF || 0)
        : (hasFoodEventsForDay ? foodEvents.reduce((s, e) => s + (Number(e.payload?.F) || 0), 0) : (hist.f || 0));
    const foodU = chosenDay === today
        ? (AppState.food?.totalU || 0)
        : (hasFoodEventsForDay ? foodEvents.reduce((s, e) => s + (Number(e.payload?.U) || 0), 0) : (hist.u || 0));
    const foodTotalKcal = chosenDay === today
        ? (AppState.food?.totalKcal || 0)
        : (hasFoodEventsForDay ? foodKcalEvents : (hist.kcal || 0));

    const suppSummary = window.collectSuppSummaryForDay ? window.collectSuppSummaryForDay(chosenDay) : { totalCount: 0, items: [] };
    const suppEventsCountSum = dayEvents.filter(e => e.type === "supp_taken").reduce((s, e) => s + Math.max(1, Math.round(Number(e.payload?.count) || 1)), 0);
    const liveTakenSum = Object.values(AppState.suppTakenCounts || {}).reduce((s, c) => s + Math.max(0, Math.round(Number(c) || 0)), 0);
    const checkedSuppsFallback = Object.values(AppState.supps || {}).filter(Boolean).length;
    const suppsCount = chosenDay === today
        ? Math.max(suppSummary.totalCount, suppEventsCountSum, liveTakenSum, checkedSuppsFallback)
        : Math.max(suppSummary.totalCount, suppEventsCountSum, hist.suppsCount || 0);
    const suppNamesSummary = suppSummary.items.length > 0
        ? suppSummary.items.map(it => `${it.label}${it.count > 1 ? ` ×${it.count}` : ""}${it.time ? ` (${it.time})` : ""}`).join(", ")
        : "";
    const sleepHrsLogs = (AppState.sleepLogs || []).filter(s => s.date === chosenDay).reduce((s, x) => s + (Number(x.hrs) || 0), 0);
    const sleepHrs = sleepHrsLogs > 0 ? sleepHrsLogs : (hist.sleepHrs || 0);
    const sabDayLogsObj = (AppState.sabProgramState?.logsByDate && AppState.sabProgramState.logsByDate[chosenDay]) || {};
    const sabActiveEntries = Object.values(sabDayLogsObj).filter(x => x && (x.status === "done" || x.status === "partial"));
    const sabDaySessions = (AppState.sabProgramState?.sessionLogs || []).filter(s => s && s.date === chosenDay);
    const evWorkoutSec = dayEvents.filter(e => e.type === "workout").reduce((s, e) => s + Math.max(0, Math.round(Number(e.payload?.durationSec) || 0)), 0);
    const sabSessSec = sabDaySessions.reduce((s, x) => s + Math.max(0, Math.round(Number(x.durationSec) || 0)), 0);
    const workoutSecTotal = Math.max(evWorkoutSec, sabSessSec, Math.round(Number(hist.workoutSec) || 0));
    const evExCount = dayEvents.filter(e => e.type === "custom_exercise" && e.payload?.status !== "skipped").length;
    const workoutExCount = Math.max(sabActiveEntries.length, evExCount, Math.round(Number(hist.workoutExCount) || 0));
    const hadWorkout = (AppState.workoutDays || []).includes(chosenDay) ||
        dayEvents.some(e => e.type === "workout") ||
        sabActiveEntries.length > 0 ||
        sabDaySessions.length > 0 ||
        workoutExCount > 0 ||
        Boolean(hist.workout);

    const fmtDurShort = (sec) => {
        const s = Math.max(0, Math.round(Number(sec) || 0));
        if (s <= 0) return "";
        const m = Math.floor(s / 60);
        const r = s % 60;
        return m > 0 ? `${m} мин${r > 0 ? ` ${r} с` : ""}` : `${r} с`;
    };
    const woDetails = [];
    if (workoutSecTotal > 0) woDetails.push(fmtDurShort(workoutSecTotal));
    if (workoutExCount > 0) woDetails.push(`${workoutExCount} упр.`);
    const sabHasDone = sabActiveEntries.some(x => x.status === "done");
    const sabHasOnlyPart = sabActiveEntries.length > 0 && !sabHasDone;
    const isPartialDay = Boolean(hadWorkout && ((hist.workoutPartial && !sabHasDone) || sabHasOnlyPart) && !dayEvents.some(e => e.type === "workout" && !e.payload?.partial));
    const workoutPrefix = isPartialDay ? "≈ Частично" : "Да";
    const workoutSummaryLabel = hadWorkout
        ? (woDetails.length > 0 ? `${workoutPrefix} (${woDetails.join(" · ")})` : workoutPrefix)
        : "Нет";

    const dayCommentObj = chosenDay === today
        ? (AppState.dailyComment?.day === today ? AppState.dailyComment : null)
        : (hist.comment || null);
    const commentTagsArr = Array.isArray(dayCommentObj?.doneTags) ? dayCommentObj.doneTags : [];
    const commentTextStr = String(dayCommentObj?.text || "").trim();
    const commentLabelsMap = { wake: "☀️ Встал", water: "💧 Вода", mikulin: "🦵 Микулин", collagen: "💊 Коллаген+C", shower: "🚿 Душ 20м", breakfast: "🍳 Завтрак", lunch: "🍗 Обед", dinner: "🥗 Ужин", jeff: "🦴 Джефф", moriarty: "🌬️ Мориарти", workout: "🏋️ Треня" };
    const commentTagsLine = commentTagsArr.map(t => commentLabelsMap[t] || t).join(", ");
    const sabExLines = Object.entries(sabDayLogsObj || {})
        .filter(([, v]) => v && (v.status === "done" || v.status === "partial"))
        .map(([k, v]) => {
            const stTag = v.status === "done" ? "✓" : "≈";
            const nm = String(v.title || k);
            const factPart = v.fact ? ` (${v.fact})` : "";
            return `${stTag} ${nm}${factPart}`;
        });

    const moodEvents = dayEvents.filter(e => e.type === "mood");
    const lastMood = moodEvents.length > 0 ? moodEvents[moodEvents.length - 1].payload?.mood : (hist.lastMood || "");

    const sabSessionLines = sabDaySessions.map(s => {
        const range = (s.startTime && s.endTime) ? `${s.startTime}–${s.endTime}` : (s.time || "");
        const durTxt = Number(s.durationSec) > 0 ? fmtDurShort(s.durationSec) : "";
        const exList = Array.isArray(s.exercises) ? s.exercises : [];
        const exSummary = exList.length > 0
            ? " · " + exList.map(x => `${x.title || x.id}${x.fact ? ` (${x.fact})` : ""}`).join(", ")
            : "";
        return `${range ? `[${range}] ` : ""}${durTxt || "тренировка"}${s.dayTitle ? ` · ${s.dayTitle}` : ""}${exSummary}`;
    });

    sumEl.innerHTML = `
        <div class="card bg-dark" style="padding:8px;">
            <div>💧 Вода: <b>${Math.round(waterTotal)} мл</b> · 🍗 Еда: <b>${Math.round(foodTotalKcal)} ккал</b> (Б:${Math.round(foodB)} Ж:${Math.round(foodF)} У:${Math.round(foodU)})</div>
            <div class="mt-1">💊 БАДы/витамины: <b>${suppsCount}</b> · 🛌 Сон: <b>${sleepHrs > 0 ? sleepHrs + " ч" : "—"}</b> · 🏋️ Трен: <b>${escapeHtml(workoutSummaryLabel)}</b>${lastMood ? ` · 🎭 <b>${escapeHtml(lastMood)}</b>` : ""}</div>
            ${suppNamesSummary ? `<div class="mt-1 text-xs text-muted">💊 Принято за ${escapeHtml(chosenDay)}: <span class="text-main">${escapeHtml(suppNamesSummary)}</span></div>` : ""}
            ${(commentTagsLine || commentTextStr) ? `<div class="mt-1 text-xs text-muted">📝 Этапы/заметка: ${commentTagsLine ? `<span class="text-main">${escapeHtml(commentTagsLine)}</span>` : ""}${commentTagsLine && commentTextStr ? " · " : ""}${commentTextStr ? `<span>${escapeHtml(commentTextStr.slice(0, 180))}</span>` : ""}</div>` : ""}
            ${sabSessionLines.length > 0 ? `<div class="mt-1 text-xs text-muted">⏱ Сессии (${sabSessionLines.length}): <span class="text-main">${escapeHtml(sabSessionLines.join(" | "))}</span></div>` : ""}
            ${sabExLines.length > 0 ? `<div class="mt-1 text-xs text-muted">🏗️ Программа (${sabExLines.length}): <span class="text-main">${escapeHtml(sabExLines.join(" · "))}</span></div>` : ""}
        </div>
    `;

    if (dayEvents.length === 0) {
        const archivedNotes = [];
        if (suppNamesSummary) archivedNotes.push(`💊 Витамины/БАДы: ${suppNamesSummary}`);
        if (hadWorkout) archivedNotes.push(`🏋️ Тренировка: ${workoutSummaryLabel}`);
        sabSessionLines.forEach(line => archivedNotes.push(`⏱ ${line}`));
        sabExLines.forEach(line => archivedNotes.push(`🏗️ ${line}`));
        if (commentTagsLine || commentTextStr) {
            archivedNotes.push(`📝 Этапы: ${[commentTagsLine, commentTextStr].filter(Boolean).join(" · ")}`);
        }
        listEl.innerHTML = archivedNotes.length > 0
            ? archivedNotes.map(line => `<div class="text-xs text-muted" style="padding:2px 0;">• ${escapeHtml(line)}</div>`).join("")
            : `<div class="text-muted">За ${escapeHtml(chosenDay)} пока нет подробных событий с отметкой времени.</div>`;
        return;
    }

    listEl.innerHTML = dayEvents.map(e => {
        const tm = e.payload?.time || new Date(e.occurred_at).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const byAi = e.payload?.source === "trainer_ai" ? " <span class='badge-pill'>Тренер</span>" : "";
        let desc = "";
        if (e.type === "water") {
            desc = `💧 Вода: +${Math.round(e.payload?.ml || 0)} мл`;
        } else if (e.type === "food") {
            const notePart = e.payload?.note ? ` · <i>${escapeHtml(e.payload.note)}</i>` : "";
            desc = `🍗 ${escapeHtml(e.payload?.name || "Еда")} — ${Math.round(e.payload?.Kcal || 0)} ккал (Б:${Math.round(e.payload?.B || 0)} Ж:${Math.round(e.payload?.F || 0)} У:${Math.round(e.payload?.U || 0)})${notePart}`;
        } else if (e.type === "supp_taken") {
            const sCnt = Math.max(1, Math.round(Number(e.payload?.count) || 1));
            const sDoseVal = Number(e.payload?.doseMg) || 0;
            const sDoseUnit = String(e.payload?.doseUnit || "мг").trim();
            const doseSuffix = sDoseVal > 0 ? ` (${Math.round(sDoseVal * sCnt)} ${escapeHtml(sDoseUnit)})` : "";
            desc = `💊 ${escapeHtml(e.payload?.label || e.payload?.key || "БАД")}${sCnt > 1 ? ` ×${sCnt}` : ""}${doseSuffix}`;
        } else if (e.type === "caffeine") {
            desc = `☕ Кофеин: +${Math.round(e.payload?.mg || 0)} мг`;
        } else if (e.type === "sleep") {
            desc = `🛌 Сон: ${e.payload?.hrs || 0} ч (кач. ${e.payload?.quality || "—"}/5)${e.payload?.note ? " · " + escapeHtml(e.payload.note) : ""}`;
        } else if (e.type === "workout") {
            const rangePart = (e.payload?.startTime && e.payload?.endTime) ? ` [${e.payload.startTime}–${e.payload.endTime}]` : "";
            const durTxt = Number(e.payload?.durationSec) > 0 && !String(e.payload?.note || "").includes(":")
                ? ` (${fmtDurShort(e.payload.durationSec)})`
                : "";
            const exArr = Array.isArray(e.payload?.exercises) ? e.payload.exercises : [];
            const exTxt = exArr.length > 0
                ? `<div class="text-xs text-muted mt-1">${escapeHtml(exArr.map(x => `${x.status === "done" ? "✓" : (x.status === "partial" ? "≈" : "•")} ${x.title || x.id}${x.fact ? ` (${x.fact})` : ""}`).join(" · "))}</div>`
                : "";
            desc = `🏋️ Тренировка${escapeHtml(rangePart)}${e.payload?.note ? ": " + escapeHtml(e.payload.note) : ""}${escapeHtml(durTxt)}${exTxt}`;
        } else if (e.type === "stress") {
            desc = `⚡ Стресс: ${escapeHtml(e.payload?.trigger || "триггер")}`;
        } else if (e.type === "mood") {
            desc = `🎭 Настроение: ${escapeHtml(e.payload?.mood || "отмечено")}`;
        } else if (e.type === "weight") {
            desc = `⚖️ Вес: ${escapeHtml(String(e.payload?.weightKg || ""))} кг`;
        } else if (e.type === "cns_recovery") {
            desc = `🧘 Восстановление ЦНС (NSDR/отдых)`;
        } else if (e.type === "pvt_series") {
            desc = `🧬 PVT тест: медиана ${Math.round(e.payload?.medianMs || 0)} мс`;
        } else if (e.type === "custom_exercise") {
            const exName = e.payload?.name || e.payload?.exerciseId || "Упражнение";
            const exDet = e.payload?.detail || e.payload?.fact || (e.payload?.status === "partial" ? "≈ частично" : (e.payload?.status === "skipped" ? "⏭ пропущено" : ""));
            desc = `💪 Упражнение: ${escapeHtml(exName)}${exDet ? " (" + escapeHtml(exDet) + ")" : ""}`;
        } else if (e.type === "isometric_done") {
            desc = `⏱ Таймер: ${escapeHtml(e.payload?.label || e.payload?.type || "интервал")} (${Math.round(e.payload?.expected || 0)}с)`;
        } else if (e.type === "sos_trigger") {
            desc = `🆘 SOS протокол: ${escapeHtml(e.payload?.type || "")}`;
        } else {
            return "";
        }
        return `<div class="p-2 card bg-dark flex justify-between align-center gap-2" style="padding:6px 8px;">
            <span style="flex:1; min-width:0; overflow-wrap:anywhere; word-break:break-word; line-height:1.35;"><span class="text-primary font-bold">[${escapeHtml(tm)}]</span> ${desc}${byAi}</span>
            <button type="button" class="timeline-del-btn" title="Удалить запись" data-del-event-id="${escapeHtml(e.id || "")}">✖</button>
        </div>`;
    }).filter(Boolean).join("");
};

// --- Food Totals (Single Source of Truth + Soft-Delete) ---
window.commitFoodEntry = ({ name, b, f, u, kcal, note = "", extraMeta = null, customWhen = null }) => {
    if (!window.assertVaultUnlocked()) return false;
    window.lastCommittedFoodEventId = "";
    window.checkDailyReset();
    window.haptic(30);
    const cleanNote = String(note || "").trim();
    const cleanName = (name || (cleanNote ? cleanNote.slice(0, 60) : "Еда")).trim() || "Еда";
    const pb = Math.max(0, safeParseInt(b, 0));
    const pf = Math.max(0, safeParseInt(f, 0));
    const pu = Math.max(0, safeParseInt(u, 0));
    const pk = Math.max(0, safeParseInt(kcal, 0));

    if (pk === 0 && pb === 0 && pf === 0 && pu === 0) {
        showToast("Введи калории или БЖУ!");
        return false;
    }

    if (window.lastAiFoodPrediction !== null && Math.abs(pk - window.lastAiFoodPrediction) > 50) {
        AppState.foodEditErrors = (AppState.foodEditErrors || 0) + 1;
    }
    window.lastAiFoodPrediction = null;

    const today = window.todayKey();
    const validWhen = (customWhen && customWhen.day && customWhen.iso) ? customWhen : null;
    const targetDay = validWhen ? validWhen.day : today;
    const isToday = targetDay === today;
    const timeStr = (validWhen && validWhen.time)
        ? validWhen.time
        : new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
    const payload = { name: cleanName, B: pb, F: pf, U: pu, Kcal: pk, note: cleanNote, time: timeStr };
    if (extraMeta && typeof extraMeta === "object") {
        if (extraMeta.source) payload.source = String(extraMeta.source);
        if (extraMeta.gramsEst) payload.gramsEst = Math.round(Number(extraMeta.gramsEst) || 0);
        if (extraMeta.gramsMin) payload.gramsMin = Math.round(Number(extraMeta.gramsMin) || 0);
        if (extraMeta.gramsMax) payload.gramsMax = Math.round(Number(extraMeta.gramsMax) || 0);
        if (Array.isArray(extraMeta.items) && extraMeta.items.length > 0) payload.items = extraMeta.items.slice(0, 10);
        if (extraMeta.photographerVerdict) payload.photographerVerdict = String(extraMeta.photographerVerdict).slice(0, 320);
    }
    const ev = window.logEvent("food", payload, validWhen);
    window.lastCommittedFoodEventId = ev?.id || "";

    if (isToday) {
        AppState.food.totalB += pb;
        AppState.food.totalF += pf;
        AppState.food.totalU += pu;
        AppState.food.totalKcal += pk;
        AppState.todayFoodItems.push({
            eventId: ev?.id || "",
            name: cleanName,
            b: pb,
            f: pf,
            u: pu,
            k: pk,
            note: cleanNote,
            time: timeStr
        });
    }

    window.recomputeDay(targetDay);
    if (!extraMeta?.skipPotDeduction) {
        if (extraMeta && Array.isArray(extraMeta.potDeductions) && extraMeta.potDeductions.length > 0 && window.deductActivePotByType) {
            extraMeta.potDeductions.forEach(d => {
                if (d && d.potType && d.grams > 0) {
                    window.deductActivePotByType(d.potType, d.grams, false);
                }
            });
        } else if (extraMeta && extraMeta.potType && extraMeta.gramsEst > 0 && window.deductActivePotByType) {
            window.deductActivePotByType(extraMeta.potType, extraMeta.gramsEst, false);
        } else if (window.deductActivePotMatchingFood) {
            window.deductActivePotMatchingFood(cleanName, extraMeta?.gramsEst || 0, pk);
        }
    }
    window.updateFoodUI();
    if (!isToday && window.renderDailyStatsLog) window.renderDailyStatsLog();
    saveUIState();
    if (!extraMeta?.silentToast) {
        const whenTag = isToday ? "" : ` (${targetDay.slice(5)} ${timeStr})`;
        showToast(`✅ Добавлено: ${cleanName} (+${pk} ккал)${whenTag}`);
    }
    return true;
};

window.saveHybridFood = () => {
    const meta = window.lastOfflineParsedFoodMeta || null;
    const ok = window.commitFoodEntry({
        name: document.getElementById("foodName").value,
        b: document.getElementById("foodB").value,
        f: document.getElementById("foodF").value,
        u: document.getElementById("foodU").value,
        kcal: document.getElementById("foodKcal").value,
        extraMeta: meta
    });
    if (!ok) return;
    window.lastOfflineParsedFoodMeta = null;

    ["smartFoodInput", "foodName", "foodB", "foodF", "foodU", "foodKcal"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.value = "";
    });
    const prevEl = document.getElementById("smartFoodPreview");
    if (prevEl) {
        prevEl.style.display = "none";
        prevEl.innerHTML = "";
    }
    const imgStat = document.getElementById("foodImageStatus");
    if (imgStat) imgStat.innerText = "";
};

window.resetBJU = () => {
    if (!window.assertVaultUnlocked()) return;
    const today = window.todayKey();
    (AppState.events || []).forEach(e => {
        if (e && e.type === "food" && window.localDayKey(e) === today) {
            e.voided = true;
        }
    });
    AppState.food = { totalB: 0, totalF: 0, totalU: 0, totalKcal: 0 };
    AppState.todayFoodItems = [];
    if (!AppState.dailyHistory) AppState.dailyHistory = {};
    AppState.dailyHistory[today] = Object.assign({}, AppState.dailyHistory[today] || {}, { kcal: 0, b: 0, f: 0, u: 0 });
    window.recomputeDay(today);
    window.updateFoodUI();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    saveUIState();
    showToast("Счётчик еды за сегодня обнулён");
};

window.deleteFoodEntry = (eventId, legacyIdx = -1) => {
    if (!window.assertVaultUnlocked()) return;
    const today = window.todayKey();
    let changed = false;
    let targetDay = today;
    if (eventId) {
        const target = (AppState.events || []).find(e => e && e.id === eventId && e.type === "food" && !e.voided);
        if (target) {
            target.voided = true;
            if (target.day) targetDay = target.day;
            changed = true;
        }
    }
    if (!changed && Array.isArray(AppState.todayFoodItems) && legacyIdx >= 0 && legacyIdx < AppState.todayFoodItems.length) {
        const removed = AppState.todayFoodItems.splice(legacyIdx, 1)[0];
        if (removed) {
            AppState.food.totalB = Math.max(0, (AppState.food.totalB || 0) - (removed.b || 0));
            AppState.food.totalF = Math.max(0, (AppState.food.totalF || 0) - (removed.f || 0));
            AppState.food.totalU = Math.max(0, (AppState.food.totalU || 0) - (removed.u || 0));
            AppState.food.totalKcal = Math.max(0, (AppState.food.totalKcal || 0) - (removed.k || 0));
            changed = true;
        }
    }
    if (!changed) return;
    window.recomputeDay(targetDay);
    window.updateFoodUI();
    if (window.renderDailyStatsLog) window.renderDailyStatsLog();
    saveUIState();
    showToast("🗑 Запись удалена");
};

window.computeMacroTargets = () => {
    const d = AppState.dossier || {};
    const wRaw = parseFloat(String(d.weight || "").replace(",", "."));
    const hRaw = parseFloat(String(d.height || "").replace(",", "."));
    const yRaw = parseInt(d.year, 10);
    const curYear = new Date().getFullYear();

    const weight = (Number.isFinite(wRaw) && wRaw >= 35 && wRaw <= 220) ? wRaw : 75;
    const height = (Number.isFinite(hRaw) && hRaw >= 130 && hRaw <= 230) ? hRaw : 178;
    const age = (Number.isFinite(yRaw) && yRaw >= 1930 && yRaw <= curYear - 12) ? (curYear - yRaw) : 32;
    const isEstimated = !(Number.isFinite(wRaw) && wRaw >= 35 && Number.isFinite(hRaw) && hRaw >= 130);

    const goal = d.goal || "maintenance";
    const refIdealKg = Math.round(Math.pow(height / 100, 2) * 24.5);
    const isCuttingOverweight = goal === "fat_loss" && weight > refIdealKg + 5;
    const proteinBaseKg = isCuttingOverweight
        ? Math.min(weight, Math.max(refIdealKg, Math.round(weight * 0.72)))
        : weight;

    const bmr = 10 * weight + 6.25 * height - 5 * age + 5;
    const activityMult = goal === "fat_loss" ? 1.25 : 1.4;
    let tdee = Math.round(bmr * activityMult);
    if (goal === "fat_loss") tdee -= 450;
    else if (goal === "muscle_gain") tdee += 300;
    else if (goal === "rehab") tdee += 100;

    const kcal = Math.max(1500, Math.round(tdee / 10) * 10);
    const b = Math.round(proteinBaseKg * (goal === "fat_loss" ? 1.9 : (goal === "muscle_gain" ? 1.9 : 1.7)));
    const f = Math.round(proteinBaseKg * (goal === "fat_loss" ? 0.85 : 0.9));
    const u = Math.round(Math.max(180, kcal - b * 4 - f * 9) / 4);
    const bMin = Math.round(proteinBaseKg * 1.7);
    const bMax = Math.round(proteinBaseKg * 2.05);

    return {
        kcal,
        b,
        f,
        u,
        bMin,
        bMax,
        proteinBaseKg,
        goal,
        isEstimated,
        collagenNote: "куриный коллаген 200 г/день = +15–25 г неполноценного белка и ~70–150 ккал без верхнего жира"
    };
};

window.applyFoodPreset = (name, b, f, u, k) => {
    window.haptic(25);
    window.lastOfflineParsedFoodMeta = null;
    const nameEl = document.getElementById("foodName");
    if (nameEl) nameEl.value = name;
    document.getElementById("foodB").value = b;
    document.getElementById("foodF").value = f;
    document.getElementById("foodU").value = u;
    document.getElementById("foodKcal").value = k;
    const prevEl = document.getElementById("smartFoodPreview");
    if (prevEl) {
        prevEl.style.display = "none";
        prevEl.innerHTML = "";
    }
    const manualDet = document.getElementById("manualFoodFieldsDetails");
    if (manualDet) manualDet.open = true;
    if (window.openAccordionsForElement && nameEl) window.openAccordionsForElement(nameEl);
    if (nameEl && nameEl.scrollIntoView) {
        try { nameEl.scrollIntoView({ behavior: "smooth", block: "center" }); } catch (_) {}
    }
    const hostCard = nameEl ? nameEl.closest(".card") : null;
    if (hostCard) {
        hostCard.classList.remove("flash-highlight");
        void hostCard.offsetWidth;
        hostCard.classList.add("flash-highlight");
    }
    showToast(`✅ Подставлено: ${name} (${k} ккал)`);
};

function bindTodayFoodListDelegation(list) {
    if (!list || list.dataset.delegated) return;
    list.dataset.delegated = "1";
    list.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-del-food-idx]");
        if (!btn) return;
        const evId = btn.dataset.delFoodId || "";
        const idx = safeParseInt(btn.dataset.delFoodIdx, -1);
        window.deleteFoodEntry(evId, idx);
    });
}

window.updateFoodUI = () => {
    const b = Math.round(AppState.food.totalB || 0);
    const f = Math.round(AppState.food.totalF || 0);
    const u = Math.round(AppState.food.totalU || 0);
    const k = Math.round(AppState.food.totalKcal || 0);
    const t = window.computeMacroTargets();

    document.getElementById("bCount").innerText = `${b}г`;
    document.getElementById("fCount").innerText = `${f}г`;
    document.getElementById("uCount").innerText = `${u}г`;
    document.getElementById("foodTotalKcal").innerText = `${k} / ${t.kcal} ккал`;

    const hintEl = document.getElementById("foodKcalTargetHint");
    if (hintEl) {
        const rem = t.kcal - k;
        const goalNames = { maintenance: "Поддержание", fat_loss: "Сушка", muscle_gain: "Масса", rehab: "ЦНС" };
        const estMark = t.isEstimated ? " · заполни вес/рост в Досье" : "";
        hintEl.innerText = rem >= 0
            ? `Цель (${goalNames[t.goal] || t.goal}): осталось ~${rem} ккал${estMark}`
            : `Цель (${goalNames[t.goal] || t.goal}): +${Math.abs(rem)} ккал сверх нормы${estMark}`;
    }

    const setBar = (barId, targetId, cur, max, unit = "г") => {
        const bar = document.getElementById(barId);
        if (bar) bar.style.width = `${Math.min(100, Math.round((cur / Math.max(1, max)) * 100))}%`;
        const tgt = document.getElementById(targetId);
        if (tgt) tgt.innerText = `/ ${max}${unit}`;
    };
    const kBar = document.getElementById("foodKcalBar");
    if (kBar) {
        const pct = Math.min(100, Math.round((k / Math.max(1, t.kcal)) * 100));
        kBar.style.width = `${pct}%`;
        kBar.style.background = k > t.kcal * 1.15 ? "var(--danger)" : "var(--primary)";
    }
    setBar("bBar", "bTarget", b, t.b);
    setBar("fBar", "fTarget", f, t.f);
    setBar("uBar", "uTarget", u, t.u);

    const list = document.getElementById("todayFoodList");
    if (list) {
        bindTodayFoodListDelegation(list);
        const items = AppState.todayFoodItems || [];
        if (items.length === 0) {
            list.innerHTML = "<span class='text-muted'>Записей за сегодня пока нет</span>";
        } else {
            const startIdx = Math.max(0, items.length - 12);
            list.innerHTML = items.slice(startIdx).reverse().map((i, revPos) => {
                const realIdx = items.length - 1 - revPos;
                const noteHtml = i.note ? ` · <i>${escapeHtml(i.note)}</i>` : "";
                return `<div class="flex justify-between align-center gap-2" style="padding:2px 0;">
                    <span style="flex:1; min-width:0; overflow-wrap:anywhere; word-break:break-word; line-height:1.35;">• [${escapeHtml(i.time || "")}] <b>${escapeHtml(i.name)}</b> — ${i.k} ккал (Б:${i.b} Ж:${i.f} У:${i.u})${noteHtml}</span>
                    <button type="button" class="timeline-del-btn" title="Удалить запись" data-del-food-id="${escapeHtml(i.eventId || "")}" data-del-food-idx="${realIdx}">✖</button>
                </div>`;
            }).join("");
        }
    }
    if (window.renderActivePotsQuickBar) window.renderActivePotsQuickBar();
};

// --- Chernihiv Air Raid Alerts & Weather ---
const CITY_MAP = {
    "Чернигов": {
        coords: [51.5190, 31.3195],
        oblast: "Чернігівська область",
        raionUid: "140",
        matchKw: "черніг",
        sirenCommunityNames: [
            "чернігівська територіальна громада",
            "чернігівська міська територіальна громада",
            "м. чернігів"
        ],
        sirenDistrictNames: ["чернігівський район"],
        sirenStateNames: ["чернігівська область"]
    },
    "Киев": {
        coords: [50.4501, 30.5234],
        oblast: "м. Київ",
        raionUid: "31",
        matchKw: "київ",
        sirenCommunityNames: ["м. київ"],
        sirenDistrictNames: [],
        sirenStateNames: ["м. київ"]
    },
    "Сумы": {
        coords: [50.9077, 34.7981],
        oblast: "Сумська область",
        raionUid: "",
        matchKw: "сум",
        sirenCommunityNames: ["сумська територіальна громада", "м. суми"],
        sirenDistrictNames: ["сумський район"],
        sirenStateNames: ["сумська область"]
    },
    "Харьков": {
        coords: [49.9935, 36.2304],
        oblast: "Харківська область",
        raionUid: "",
        matchKw: "харків",
        sirenCommunityNames: ["харківська територіальна громада", "м. харків"],
        sirenDistrictNames: ["харківський район"],
        sirenStateNames: ["харківська область"]
    },
    "Днепр": {
        coords: [48.4647, 35.0462],
        oblast: "Дніпропетровська область",
        raionUid: "",
        matchKw: "дніпр",
        sirenCommunityNames: ["дніпровська територіальна громада", "м. дніпро"],
        sirenDistrictNames: ["дніпровський район"],
        sirenStateNames: ["дніпропетровська область"]
    },
    "Одесса": {
        coords: [46.4825, 30.7233],
        oblast: "Одеська область",
        raionUid: "",
        matchKw: "одес",
        sirenCommunityNames: ["одеська територіальна громада", "м. одеса"],
        sirenDistrictNames: ["одеський район"],
        sirenStateNames: ["одеська область"]
    },
    "Львов": {
        coords: [49.8397, 24.0297],
        oblast: "Львівська область",
        raionUid: "",
        matchKw: "львів",
        sirenCommunityNames: ["львівська територіальна громада", "м. львів"],
        sirenDistrictNames: ["львівський район"],
        sirenStateNames: ["львівська область"]
    }
};

const SIREN_THREAT_LABELS = {
    AIR: "Воздушная тревога",
    ARTILLERY: "Угроза артобстрела",
    URBAN_FIGHTS: "Уличные бои",
    CHEMICAL: "Хим. угроза",
    NUCLEAR: "Радиац. угроза",
    INFO: "Предупреждение",
    DRONE: "Угроза БПЛА",
    DRONES: "Угроза БПЛА"
};

const ALERTS_IN_UA_TYPE_LABELS = {
    air_raid: "Воздушная тревога",
    artillery_shelling: "Угроза артобстрела",
    urban_fights: "Уличные бои",
    chemical: "Хим. угроза",
    nuclear: "Радиац. угроза",
    drone: "Угроза БПЛА",
    drones: "Угроза БПЛА"
};

function formatAlertTimestamp(raw) {
    if (!raw) return new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
    const normalized = String(raw).trim().replace(" ", "T");
    const d = new Date(normalized);
    if (!isNaN(d.getTime())) {
        return d.toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }) +
            " · " + d.toLocaleDateString("ru-RU", { day: "2-digit", month: "2-digit" });
    }
    return String(raw);
}

function getCityInfo() {
    const d = AppState.dossier || {};
    const key = String(d.region || "").trim();
    if (!key) {
        return { hasCity: false, cityName: "", coords: null, isUkraine: false, timezone: "auto" };
    }
    const legacy = CITY_MAP[key];
    const preset = window.TankCities ? window.TankCities.findPresetByKey(key) : null;

    let coords = null;
    if (Number.isFinite(Number(d.cityLat)) && Number.isFinite(Number(d.cityLon)) && d.cityLat !== null && d.cityLon !== null) {
        coords = [Number(d.cityLat), Number(d.cityLon)];
    } else if (legacy && Array.isArray(legacy.coords)) {
        coords = legacy.coords;
    } else if (preset) {
        coords = [preset.lat, preset.lon];
    }

    if (!coords) {
        return { hasCity: false, cityName: "", coords: null, isUkraine: false, timezone: "auto" };
    }

    const countryCode = String(d.cityCountryCode || (preset ? preset.countryCode : (legacy ? "UA" : ""))).toUpperCase();
    const country = String(d.cityCountry || (preset ? preset.country : (legacy ? "Украина" : ""))).trim();
    const timezone = String(d.cityTimezone || (preset ? preset.timezone : (legacy ? "Europe/Kyiv" : "auto"))).trim() || "auto";
    const admin1 = String(d.cityAdmin1 || (preset ? preset.admin1 : "")).trim();
    const isUkraine = countryCode === "UA" || Boolean(legacy);

    if (legacy) {
        return { hasCity: true, cityName: key, country, countryCode: "UA", timezone, isUkraine: true, ...legacy, coords };
    }
    if (isUkraine) {
        const ob = window.TankCities ? window.TankCities.guessUaOblast(key, admin1) : null;
        const kw = key.toLowerCase().slice(0, 5);
        return {
            hasCity: true,
            cityName: key,
            country: country || "Украина",
            countryCode: "UA",
            timezone,
            isUkraine: true,
            coords,
            oblast: ob ? ob.oblast : admin1,
            raionUid: "",
            matchKw: kw,
            sirenCommunityNames: [key.toLowerCase(), `м. ${key.toLowerCase()}`],
            sirenDistrictNames: [],
            sirenStateNames: ob ? [ob.stateLower, ob.stateAlt].filter(Boolean) : []
        };
    }
    return {
        hasCity: true,
        cityName: key,
        country,
        countryCode,
        timezone,
        admin1,
        isUkraine: false,
        coords
    };
}

let citySearchTargetScope = "dossier";
let lastOfflineCityMatches = [];

window.populatePresetCitySelect = () => {
    const sel = document.getElementById("dossierRegion");
    if (!sel) return;
    const list = window.TankCities ? window.TankCities.PRESET_CITIES : [];
    const curRegion = String(AppState.dossier?.region || "").trim();
    const opts = [`<option value="">🌍 Не выбран (укажи город)</option>`];
    list.forEach(c => {
        opts.push(`<option value="${escapeHtml(c.key)}">${escapeHtml(c.label)} (${escapeHtml(c.countryCode)})</option>`);
    });
    if (curRegion && !list.some(c => c.key === curRegion)) {
        const extraCountry = AppState.dossier?.cityCountry ? ` (${AppState.dossier.cityCountry})` : "";
        opts.push(`<option value="${escapeHtml(curRegion)}">📍 ${escapeHtml(curRegion)}${escapeHtml(extraCountry)}</option>`);
    }
    sel.innerHTML = opts.join("");
    sel.value = curRegion;
};

window.updateActiveCityHints = () => {
    const city = getCityInfo();
    const hintText = city.hasCity
        ? `📍 ${city.cityName}${city.country ? ` · ${city.country}` : ""} · 🕒 ${city.timezone || "auto"}${city.isUkraine ? " · 🚨 UA Radar ON" : " · 🌍 Global Meteo"}`
        : "🕒 Город не выбран";
    const dHint = document.getElementById("activeCityTimezoneHint");
    if (dHint) dHint.innerText = hintText;
    const wBadge = document.getElementById("wizActiveCityBadge");
    if (wBadge) wBadge.innerText = hintText;
};

window.selectGlobalCityUI = (cityObj, saveNow = true) => {
    if (!cityObj || !cityObj.key) return;
    if (!AppState.dossier) AppState.dossier = {};
    AppState.dossier.region = String(cityObj.key).trim();
    AppState.dossier.cityLat = Number(cityObj.lat);
    AppState.dossier.cityLon = Number(cityObj.lon);
    AppState.dossier.cityCountry = String(cityObj.country || "");
    AppState.dossier.cityCountryCode = String(cityObj.countryCode || "").toUpperCase();
    AppState.dossier.cityTimezone = String(cityObj.timezone || "auto");
    AppState.dossier.cityAdmin1 = String(cityObj.admin1 || "");

    window.populatePresetCitySelect();
    const regSel = document.getElementById("dossierRegion");
    if (regSel) regSel.value = AppState.dossier.region;
    ["citySearchResults", "wizCitySearchResults"].forEach(id => {
        const box = document.getElementById(id);
        if (box) {
            box.innerHTML = "";
            box.style.display = "none";
        }
    });
    window.updateActiveCityHints();
    if (saveNow) {
        if (window.flushVaultNow) window.flushVaultNow(); else if (window.saveUIState) window.saveUIState();
        if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    }
    lastWeatherCity = "";
    lastWeatherFetchMs = 0;
    window.refreshAirAlerts(true);
    window.refreshWeather(true);
    showToast(`📍 ${AppState.dossier.region} (${AppState.dossier.cityTimezone})`);
};

window.onPresetCitySelectChanged = (key) => {
    const clean = String(key || "").trim();
    if (!clean) {
        if (AppState.dossier) {
            AppState.dossier.region = "";
            AppState.dossier.cityLat = null;
            AppState.dossier.cityLon = null;
            AppState.dossier.cityCountry = "";
            AppState.dossier.cityCountryCode = "";
            AppState.dossier.cityTimezone = "";
            AppState.dossier.cityAdmin1 = "";
        }
        window.saveDossier();
        window.refreshAirAlerts(true);
        window.refreshWeather(true);
        return;
    }
    const preset = window.TankCities ? window.TankCities.findPresetByKey(clean) : null;
    if (preset) {
        window.selectGlobalCityUI(preset, true);
    } else {
        window.saveDossier();
        window.refreshAirAlerts(true);
        window.refreshWeather(true);
    }
};

function renderCitySearchResults(targetId, items, noteHtml = "") {
    const box = document.getElementById(targetId);
    if (!box) return;
    if ((!items || items.length === 0) && !noteHtml) {
        box.style.display = "none";
        box.innerHTML = "";
        return;
    }
    box.style.display = "flex";
    const header = noteHtml ? `<div class="text-xs text-muted" style="padding:2px 4px;">${noteHtml}</div>` : "";
    const rows = (items || []).map((c, idx) => {
        const badge = c.countryCode === "UA" ? "🇺🇦 UA" : (c.countryCode || "🌍");
        return `<button type="button" class="city-result-item" data-city-idx="${idx}">
            <div>
                <div class="text-sm font-bold">${escapeHtml(c.label || c.key)}</div>
                <div class="text-xs text-muted">${escapeHtml(c.timezone || "auto")} · ${Number(c.lat).toFixed(2)}, ${Number(c.lon).toFixed(2)}</div>
            </div>
            <span class="badge-pill">${escapeHtml(badge)}</span>
        </button>`;
    }).join("");
    box.innerHTML = header + rows;
    box.querySelectorAll("[data-city-idx]").forEach(btn => {
        btn.addEventListener("click", () => {
            const idx = Number(btn.getAttribute("data-city-idx"));
            const chosen = items[idx];
            if (chosen) window.selectGlobalCityUI(chosen, true);
        });
    });
}

window.searchCitiesUI = (scope = "dossier") => {
    if (!window.assertVaultUnlocked()) return;
    citySearchTargetScope = scope === "wiz" ? "wiz" : "dossier";
    const inputId = citySearchTargetScope === "wiz" ? "wizCitySearchInput" : "citySearchInput";
    const resultId = citySearchTargetScope === "wiz" ? "wizCitySearchResults" : "citySearchResults";
    const q = (document.getElementById(inputId)?.value || "").trim();

    const offlineMatches = window.TankCities ? window.TankCities.searchOffline(q) : [];
    lastOfflineCityMatches = offlineMatches;
    if (q.length < 2) {
        renderCitySearchResults(resultId, offlineMatches, "Оффлайн-база городов (введи от 2 букв для глобального поиска)");
        return;
    }
    renderCitySearchResults(resultId, offlineMatches, "⏳ Поиск по всей планете (Open-Meteo Geocoding)...");
    const lang = window.TankI18n ? window.TankI18n.getLanguage() : "en";
    if (window.AndroidBridge && window.AndroidBridge.searchGlobalCitiesAsync) {
        window.AndroidBridge.searchGlobalCitiesAsync(q, lang, "onGlobalCitiesSearchLoaded");
    } else {
        fetch(`https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(q)}&count=12&language=${encodeURIComponent(lang.split("-")[0] || "en")}&format=json`)
            .then(r => r.text())
            .then(body => window.onGlobalCitiesSearchLoaded(JSON.stringify({ ok: true, body })))
            .catch(() => window.onGlobalCitiesSearchLoaded(JSON.stringify({ ok: false })));
    }
};

window.onGlobalCitiesSearchLoaded = (wrapperStr) => {
    if (!VaultSession.unlocked) return;
    const resultId = citySearchTargetScope === "wiz" ? "wizCitySearchResults" : "citySearchResults";
    try {
        const wrapper = JSON.parse(wrapperStr);
        if (wrapper.locked || (wrapper.sessionGen !== undefined && wrapper.sessionGen !== VaultSession.gen)) return;
        const onlineList = (wrapper.ok && wrapper.body && window.TankCities)
            ? window.TankCities.normalizeGeocodingResults(wrapper.body)
            : [];
        const combined = [...lastOfflineCityMatches];
        onlineList.forEach(item => {
            const dup = combined.some(x =>
                x.key.toLowerCase() === item.key.toLowerCase() &&
                Math.abs(Number(x.lat) - Number(item.lat)) < 0.25 &&
                Math.abs(Number(x.lon) - Number(item.lon)) < 0.25
            );
            if (!dup) combined.push(item);
        });
        const note = combined.length > 0
            ? (onlineList.length > 0 ? "🌍 Найдены города (онлайн + оффлайн):" : "📦 Оффлайн-совпадения:")
            : "❌ Город не найден. Попробуй латиницей или крупный город рядом.";
        renderCitySearchResults(resultId, combined.slice(0, 14), note);
    } catch (_) {
        renderCitySearchResults(resultId, lastOfflineCityMatches, "📦 Оффлайн-совпадения:");
    }
};

window.refreshAirAlerts = (manual = false) => {
    if (!VaultSession.unlocked) return;
    const city = getCityInfo();
    const pill = document.getElementById("airAlertStatus");
    const detail = document.getElementById("airAlertDetail");
    if (!city.hasCity) {
        if (pill) {
            pill.className = "alert-pill";
            pill.innerText = window.t ? window.t("radar_pick_city", "📡 Город?") : "📡 Город?";
        }
        if (detail) {
            detail.innerHTML = `<span class="text-muted">Выбери город в <b>🗃 Досье → Город / Регион</b>, чтобы включить радар тревог.</span>`;
        }
        return;
    }
    if (!city.isUkraine) {
        airAlertState = "CLEAR_CONFIRMED";
        lastAirAlertBeforeOffline = false;
        lastAirAlertActive = false;
        if (pill) {
            pill.className = "alert-pill alert-safe";
            pill.innerText = window.t ? window.t("radar_intl_pill", "🌍 Мир (без UA)") : "🌍 Мир (без UA)";
        }
        if (detail) {
            const loc = [city.cityName, city.country].filter(Boolean).join(", ");
            const intlText = window.t ? window.t("radar_intl_detail") : "Международный режим: радар воздушных тревог работает для городов Украины.";
            detail.innerHTML = `<span class="text-success font-bold">🌍 ${escapeHtml(loc)} (${escapeHtml(city.timezone || "auto")})</span><br><span class="text-xs text-muted">${escapeHtml(intlText)}</span>`;
        }
        return;
    }
    const cbName = "onAirAlertsLoaded";
    if (manual) {
        if (pill) pill.innerText = "📡 Опрос...";
        if (detail) detail.innerHTML = `<span class="text-primary">🔄 Опрос радаров тревог...</span>`;
    }
    const hasNativeAlerts = Boolean(window.AndroidBridge && window.AndroidBridge.fetchAirAlertsAsync);
    const token = hasNativeAlerts
        ? (AppState.apiKeys?.hasAlertsInUaToken ? "__NATIVE_ALERTS_TOKEN__" : "")
        : ((AppState.apiKeys && AppState.apiKeys.alertsInUaToken) || "");

    if (hasNativeAlerts) {
        window.AndroidBridge.fetchAirAlertsAsync(token, cbName);
    } else {
        fetch("https://siren.pp.ua/api/v3/alerts")
            .then(r => {
                if (!r.ok) throw new Error(`HTTP ${r.status}`);
                return r.text();
            })
            .then(body => window[cbName](JSON.stringify({ ok: true, source: "siren.pp.ua", body })))
            .catch(() => {
                fetch("https://ubilling.net.ua/aerialalerts/")
                    .then(r => r.text())
                    .then(body => window[cbName](JSON.stringify({ ok: true, source: "ubilling.net.ua", body })))
                    .catch(err => window[cbName](JSON.stringify({ ok: false, error: err.message })));
            });
    }
};

window.onAirAlertsLoaded = (wrapperStr) => {
    if (!VaultSession.unlocked) return;
    const pill = document.getElementById("airAlertStatus");
    const detail = document.getElementById("airAlertDetail");
    try {
        const wrapper = JSON.parse(wrapperStr);
        if (wrapper.locked || (wrapper.sessionGen !== undefined && wrapper.sessionGen !== VaultSession.gen)) return;
        if (!wrapper.ok) throw new Error(wrapper.error || `HTTP ${wrapper.status}`);
        const data = JSON.parse(wrapper.body);
        if (
            data &&
            typeof data === "object" &&
            !Array.isArray(data) &&
            data.error &&
            !Array.isArray(data.alerts) &&
            !Array.isArray(data.activeAlerts) &&
            !data.states &&
            !data.state
        ) {
            throw new Error(String(data.error));
        }
        const city = getCityInfo();
        if (!city.hasCity) return;

        let isActive = false;
        let scopeLabel = `${city.cityName} (обл.)`;
        let changed = "—";
        let threatText = "";
        let extraNote = wrapper.note ? String(wrapper.note) : "";
        let sourceTag = wrapper.source || "";

        if (sourceTag === "alerts.in.ua" || Array.isArray(data.alerts)) {
            // alerts.in.ua v1 format (city/raion/hromada/oblast precision)
            sourceTag = sourceTag || "alerts.in.ua";
            const matched = (data.alerts || []).filter(a => {
                const title = String(a.location_title || "").toLowerCase();
                const uid = String(a.location_uid || "");
                return (city.raionUid && uid === city.raionUid) ||
                    title.includes(city.matchKw);
            });
            const localMatch = matched.find(a => String(a.location_type || "").toLowerCase() !== "oblast");
            const chosen = localMatch || matched[0];
            isActive = Boolean(chosen);
            if (chosen) {
                const locType = String(chosen.location_type || "").toLowerCase();
                scopeLabel = locType === "oblast" ? `${city.cityName} (область)` : `г. ${city.cityName}`;
                const alertType = String(chosen.alert_type || "").toLowerCase();
                if (alertType) threatText = ALERTS_IN_UA_TYPE_LABELS[alertType] || alertType;
                changed = formatAlertTimestamp(chosen.started_at);
            } else {
                scopeLabel = `г. ${city.cityName}`;
                changed = formatAlertTimestamp(null);
            }
        } else if (sourceTag === "siren.pp.ua" || Array.isArray(data) || Array.isArray(data.activeAlerts)) {
            // siren.pp.ua / ukrainealarm v3 format (supports both flat top-level & nested state.activeAlerts[])
            sourceTag = "siren.pp.ua";
            const entries = Array.isArray(data) ? data : (data.activeAlerts || []);
            const idx = (wrapper.regionsIndex && wrapper.regionsIndex[city.cityName]) || {};

            const activeEntries = entries.filter(e => {
                if (!e) return false;
                if (Array.isArray(e.activeAlerts)) return e.activeAlerts.length > 0;
                return e.active !== false;
            });

            // Flatten top-level entries AND nested activeAlerts items that specify their own regionId/regionName
            const flatNodes = [];
            activeEntries.forEach(e => {
                flatNodes.push(e);
                if (Array.isArray(e.activeAlerts)) {
                    e.activeAlerts.forEach(sub => {
                        if (sub && (sub.regionId || sub.regionName || sub.regionType)) {
                            flatNodes.push(sub);
                        }
                    });
                }
            });

            const matchCommunity = e => {
                const rid = String(e.regionId || "");
                const rname = String(e.regionName || "").toLowerCase().trim();
                return (idx.communityId && rid === String(idx.communityId)) ||
                    city.sirenCommunityNames.includes(rname);
            };
            const matchDistrict = e => {
                const rid = String(e.regionId || "");
                const rname = String(e.regionName || "").toLowerCase().trim();
                return (idx.districtId && rid === String(idx.districtId)) ||
                    city.sirenDistrictNames.includes(rname);
            };
            const matchState = e => {
                const rid = String(e.regionId || "");
                const rname = String(e.regionName || "").toLowerCase().trim();
                return (idx.stateId && rid === String(idx.stateId)) ||
                    city.sirenStateNames.includes(rname);
            };

            const commHit = flatNodes.find(matchCommunity);
            const distHit = !commHit ? flatNodes.find(matchDistrict) : null;
            const stateHit = (!commHit && !distHit) ? activeEntries.find(matchState) : null;

            const stateSubAlerts = stateHit && Array.isArray(stateHit.activeAlerts) ? stateHit.activeAlerts : [];
            const stateWideAlert = Boolean(stateHit) && (
                stateSubAlerts.length === 0 ||
                stateSubAlerts.some(a => {
                    const rt = String(a.regionType || "").toLowerCase();
                    return !rt || rt === "state" || rt === "oblast" ||
                        String(a.regionId || "") === String(stateHit.regionId || "");
                })
            );

            const hit = commHit || distHit || (stateWideAlert ? stateHit : null);
            if (hit) {
                isActive = true;
                scopeLabel = commHit
                    ? `г. ${city.cityName} (громада)`
                    : (distHit ? `${city.cityName} / р-н` : `${city.cityName} (вся область)`);
                const sub = Array.isArray(hit.activeAlerts) && hit.activeAlerts.length > 0 ? hit.activeAlerts : [hit];
                const rawTypes = sub.map(a => {
                    const key = String(a.type || "").toUpperCase();
                    return SIREN_THREAT_LABELS[key] || a.type;
                }).filter(Boolean);
                const uniqTypes = Array.from(new Set(rawTypes));
                if (uniqTypes.length > 0) threatText = uniqTypes.join(", ");
                changed = formatAlertTimestamp(sub[0]?.lastUpdate || sub[0]?.lastUpdateDate || hit.lastUpdate || hit.changed);
            } else {
                isActive = false;
                scopeLabel = `г. ${city.cityName} (громада)`;
                changed = formatAlertTimestamp(null);
                if (stateHit) {
                    const otherNames = stateSubAlerts.map(a => a.regionName).filter(Boolean).slice(0, 3);
                    const partialNote = otherNames.length > 0
                        ? `В области локальная тревога: ${otherNames.join(", ")}`
                        : "В области есть локальные тревоги (вне города/р-на)";
                    extraNote = extraNote ? `${extraNote} · ${partialNote}` : partialNote;
                }
            }
        } else {
            // ubilling.net.ua format (oblast fallback)
            sourceTag = sourceTag || "ubilling.net.ua";
            const statesMap = data.states || data.state || data;
            const entry = statesMap[city.oblast];
            if (!entry) throw new Error(`Регион "${city.oblast}" не найден`);
            isActive = Boolean(entry.alertnow ?? entry.alert ?? entry.enabled);
            scopeLabel = `${city.cityName} (область)`;
            changed = formatAlertTimestamp(entry.changed);
        }

        pill.className = "alert-pill " + (isActive ? "alert-active" : "alert-safe");
        pill.innerText = isActive ? "🚨 ТРЕВОГА" : "🟢 Отбой";

        const rawVia = String(wrapper.via || "");
        const rawViaLow = rawVia.toLowerCase();
        const isCachedOrDnsFallback = /cached|private-dns|dns-failed|offline|timeout|fallback/i.test(rawViaLow) || Boolean(wrapper.fromCache);
        const nowHmFallback = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const cacheHm = (changed && changed !== "—") ? changed.slice(-5) : nowHmFallback;
        const sumBadge = document.getElementById("airAlertSummaryBadge");
        if (sumBadge) {
            sumBadge.innerText = isActive ? "Тревога" : (isCachedOrDnsFallback ? `Кэш ${cacheHm}` : "Отбой");
            sumBadge.className = "badge text-xs " + (isActive ? "text-danger" : (isCachedOrDnsFallback ? "text-warning" : "text-success"));
        }

        const threatLine = threatText ? ` · ${escapeHtml(threatText)}` : "";
        let sourceHuman = "";
        if (isCachedOrDnsFallback) {
            sourceHuman = `Кэш от ${cacheHm} (сеть/DNS недоступны)`;
        } else if (sourceTag) {
            const cleanSrc = sourceTag === "siren.pp.ua" ? "Радар UA" : (sourceTag === "ubilling.net.ua" ? "Резерв UA" : sourceTag);
            sourceHuman = cleanSrc;
        }
        const sourceLine = sourceHuman ? ` · ${escapeHtml(sourceHuman)}` : "";
        const noteLine = extraNote ? `<br><span class="text-xs text-warning">${escapeHtml(extraNote)}</span>` : "";

        detail.innerHTML = isActive
            ? `<span class="text-danger font-bold">АКТИВНА ТРЕВОГА: ${escapeHtml(scopeLabel)}${threatLine}</span><br><span class="text-xs text-muted">Обновлено: ${escapeHtml(changed)}${sourceLine}</span>${noteLine}`
            : `<span class="text-success font-bold">Тишина: ${escapeHtml(scopeLabel)}</span><br><span class="text-xs text-muted">${isCachedOrDnsFallback ? escapeHtml(sourceHuman) : `Проверено: ${escapeHtml(changed)}${sourceLine}`}</span>${noteLine}`;

        const wasClearBefore = (airAlertState === "CLEAR_CONFIRMED") ||
            (airAlertState === "STALE" && lastAirAlertBeforeOffline === false);
        if (isActive && wasClearBefore) {
            window.haptic([250, 100, 250]);
            const nowMs = Date.now();
            const recentSameAlert = (AppState.events || []).some(e =>
                e && !e.voided &&
                e.type === "stress" &&
                e.payload?.trigger === "Воздушная тревога" &&
                e.occurred_at &&
                (nowMs - new Date(e.occurred_at).getTime()) < 30 * 60 * 1000
            );
            if (!recentSameAlert) {
                window.logEvent("stress", { trigger: "Воздушная тревога", region: scopeLabel });
                if (window.calculateRecoveryScore) window.calculateRecoveryScore();
            }
            if (window.AndroidBridge && window.AndroidBridge.showNotification) {
                window.AndroidBridge.showNotification("🚨 Воздушная тревога", `${scopeLabel}: перейди в укрытие`);
            }
        }
        airAlertState = isActive ? "ACTIVE" : "CLEAR_CONFIRMED";
        lastAirAlertBeforeOffline = isActive;
        lastAirAlertActive = isActive;
    } catch (err) {
        const hadKnownState = airAlertState === "ACTIVE" || airAlertState === "CLEAR_CONFIRMED" || airAlertState === "STALE";
        airAlertState = hadKnownState ? "STALE" : "OFFLINE_UNKNOWN";
        lastAirAlertActive = null;
        const sumBadge = document.getElementById("airAlertSummaryBadge");
        const offHm = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        if (sumBadge) {
            sumBadge.innerText = hadKnownState ? "Кэш" : "Оффлайн";
            sumBadge.className = "badge text-xs text-warning";
        }
        if (pill) {
            pill.className = hadKnownState ? "alert-pill text-warning" : "alert-pill";
            pill.innerText = hadKnownState ? "📡 Устарело" : "📡 Оффлайн";
        }
        if (detail) {
            const rawErr = String(err?.message || "");
            const cleanReason = /dns|resolve|host|timeout|network|offline|cached|vpn/i.test(rawErr)
                ? "сеть/DNS недоступны"
                : (rawErr ? escapeHtml(rawErr.slice(0, 60)) : "нет связи");
            const statusText = hadKnownState
                ? `Кэш от ${offHm} (${cleanReason})`
                : `Радар недоступен (${cleanReason}).`;
            detail.innerHTML = `<span class="text-warning">${statusText}</span>`;
        }
    }
};

let lastWeatherFetchMs = 0;
let lastWeatherCity = "";
let lastWeatherSummary = "";
let lastWeatherDetailHtml = "";
let lastWeatherSnapshot = null;
let lastUvBadgeText = "";
let lastUvBadgeClass = "";
let lastSolarDetailHtml = "";
const WEATHER_CACHE_TTL_MS = 60 * 60 * 1000;

let lastGeomagFetchMs = 0;
let lastGeomagBadgeText = "";
let lastGeomagBadgeClass = "";
let lastGeomagDetailHtml = "";
let lastGeomagSnapshot = null;
const GEOMAG_CACHE_TTL_MS = 2 * 60 * 60 * 1000;

let lastAirQualityFetchMs = 0;
let lastAirQualityCity = "";
let lastAirQualityBadgeText = "";
let lastAirQualityBadgeClass = "";
let lastAirQualityDetailHtml = "";
let lastAirQualitySnapshot = null;
const AIR_QUALITY_CACHE_TTL_MS = 60 * 60 * 1000;

let lastWeatherSummaryHtml = "";

function wmoWeatherInfo(code, tempC = null) {
    const c = Number(code);
    let info = { icon: "🌤", text: "Переменно" };
    if (c === 0) info = { icon: "☀️", text: "Ясно" };
    else if (c === 1 || c === 2) info = { icon: "🌤", text: "Малооблачно" };
    else if (c === 3) info = { icon: "☁️", text: "Пасмурно" };
    else if (c === 45 || c === 48) info = { icon: "🌫", text: "Туман" };
    else if (c >= 51 && c <= 57) info = { icon: "🌦", text: "Морось" };
    else if (c >= 61 && c <= 65) info = { icon: "🌧", text: "Дождь" };
    else if (c === 66 || c === 67) info = { icon: "🧊", text: "Ледяной дождь" };
    else if (c >= 71 && c <= 77) info = { icon: "❄️", text: "Снег" };
    else if (c >= 80 && c <= 82) info = { icon: "🌧", text: "Ливень" };
    else if (c === 85 || c === 86) info = { icon: "🌨", text: "Метель" };
    else if (c >= 95) info = { icon: "⛈", text: "Гроза" };

    if (tempC !== null && Number.isFinite(Number(tempC))) {
        const t = Number(tempC);
        if (t <= -10) {
            info.icon = "🥶";
        } else if (t <= 0) {
            if (info.icon === "🌧" || info.icon === "🌦") {
                info.icon = "🌨";
            } else if (info.icon === "☀️" || info.icon === "🌤" || info.icon === "☁️" || info.icon === "🌫") {
                info.icon = "❄️";
            }
        } else if (t >= 30 && (c === 0 || c === 1 || c === 2)) {
            info.icon = "🥵";
        }
    }
    return info;
}

function classifyPressureMm(pressureMm) {
    if (pressureMm === null || !Number.isFinite(Number(pressureMm))) {
        return { status: "unknown", label: "нет данных", cls: "text-muted" };
    }
    const mm = Number(pressureMm);
    if (mm < 740) return { status: "very_low", label: "резко пониженное", cls: "press-very-low" };
    if (mm < 748) return { status: "low", label: "пониженное", cls: "press-low" };
    if (mm <= 765) return { status: "normal", label: "норма", cls: "press-norm" };
    if (mm < 775) return { status: "high", label: "повышенное", cls: "press-high" };
    return { status: "very_high", label: "высокое!", cls: "press-very-high" };
}

function classifyUvIndex(uvVal, isDay = 1) {
    if (uvVal === null || uvVal === undefined || !Number.isFinite(Number(uvVal))) {
        return { status: "unknown", label: "нет данных", cls: "text-muted", shortTag: "—", spfShort: "—" };
    }
    const uv = Math.max(0, Math.round(Number(uvVal) * 10) / 10);
    if (uv < 0.1 || isDay === 0) {
        return { status: "night", label: "ночь · без SPF", cls: "uv-night", shortTag: "ночь · без SPF", spfShort: "не нужен" };
    }
    if (uv < 3.0) {
        return { status: "low", label: "норма", cls: "uv-low", shortTag: "норма", spfShort: "опц. 15–30" };
    }
    if (uv < 6.0) {
        return { status: "moderate", label: "умеренное", cls: "uv-mod", shortTag: "умер. · SPF 30", spfShort: "SPF 30" };
    }
    if (uv < 8.0) {
        return { status: "high", label: "высокое", cls: "uv-high", shortTag: "выс. · SPF 30-50", spfShort: "SPF 30–50" };
    }
    if (uv < 11.0) {
        return { status: "very_high", label: "очень высокое!", cls: "uv-vhigh", shortTag: "SPF 50+", spfShort: "SPF 50+" };
    }
    return { status: "extreme", label: "экстремальное!", cls: "uv-extreme", shortTag: "SPF 50+!", spfShort: "SPF 50+!" };
}

function buildSpfAdvice(uvNow, uvMaxToday, directWm2, cloudPct, tempC, isDay, monthIdx) {
    const isWinterMonth = monthIdx === 11 || monthIdx === 0 || monthIdx === 1;
    const isSnowRisk = Number.isFinite(Number(tempC)) && Number(tempC) <= 0;
    const brightDirect = Number.isFinite(Number(directWm2)) && Number(directWm2) >= 250;
    const uv = Number.isFinite(Number(uvNow)) ? Number(uvNow) : 0;
    const uvMax = Number.isFinite(Number(uvMaxToday)) ? Number(uvMaxToday) : uv;
    const clouds = Number.isFinite(Number(cloudPct)) ? Number(cloudPct) : null;

    if (isDay === 0 || uv < 0.1) {
        if (uvMax >= 3.0) {
            return `Ночь — SPF не нужен. Днём пик до ${uvMax.toFixed(1)} (ориентир SPF 30+).`;
        }
        return "Ночь — SPF не нужен.";
    }
    if (uv >= 8.0) {
        return "SPF 50+ обязательно (улица и у солнечного окна), очки и минимум прямых лучей.";
    }
    if (uv >= 6.0) {
        return "SPF 30–50 (если уже есть 50 — мажь смело).";
    }
    if (uv >= 3.0) {
        return `SPF 30+ на улицу и при прямом солнце у окна${isSnowRisk ? " (снег усиливает дозу)" : ""}.`;
    }
    if (brightDirect || (isSnowRisk && (clouds === null || clouds < 60))) {
        return "УФ низкий, но солнце яркое/снег отражает: при прогулке или у солнечного окна хватит SPF 20–30 (или 50, если уже есть).";
    }
    if (isWinterMonth) {
        return "Зима, УФ низкий: без прямого солнца дома не обязателен; на выход или у окна хватит SPF 20–30.";
    }
    return "УФ низкий: для короткого выхода SPF не нужен, при долгой работе у окна — лёгкий SPF 20–30.";
}

function windDegToCompass(deg) {
    const d = Number(deg);
    if (!Number.isFinite(d)) return "";
    const dirs = ["С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ"];
    const idx = Math.round((((d % 360) + 360) % 360) / 45) % 8;
    return dirs[idx];
}

function formatWindNum(val) {
    const n = Math.round(finiteOr(val, 0) * 10) / 10;
    return Number.isInteger(n) ? String(n) : n.toFixed(1);
}

window.refreshEnvironmentTelemetry = (manual = false) => {
    window.refreshWeather(manual);
    window.refreshGeomagnetic(manual);
    window.refreshAirQuality(manual);
};

function pickAllowedFields(obj, keys) {
    if (!obj || typeof obj !== "object") return null;
    const out = {};
    keys.forEach(k => {
        if (Object.prototype.hasOwnProperty.call(obj, k)) {
            const v = obj[k];
            if (v === null || typeof v === "string" || typeof v === "number" || typeof v === "boolean") {
                out[k] = v;
            }
        }
    });
    return out;
}

window.getEnvironmentSnapshot = () => ({
    home_environment: "Закрытый домашний контур (учитывай уличную t°, ощущается/точку росы, влажность, ветер, давление 748–765 мм рт. ст., фоновую модель воздуха ~11 км и график света)",
    weather: pickAllowedFields(lastWeatherSnapshot, [
        "city", "tempC", "apparentTempC", "dewPointC", "condition",
        "windMs", "windGustsMs", "windDir", "humidityPct",
        "pressureMmHg", "pressureStatus", "pressureLabel", "pressureNormRange",
        "pressureHpa", "pressureDelta3hMm", "uvIndex", "uvLevel", "uvStatus",
        "uvMaxToday", "uvPeakHour", "shortwaveWm2", "directWm2",
        "cloudCoverPct", "solarSumMj", "spfAdvice", "updatedAt"
    ]),
    geomagnetic: pickAllowedFields(lastGeomagSnapshot, [
        "kp", "kpNow", "status", "label", "risk", "source", "updatedAt"
    ]),
    air_quality: pickAllowedFields(lastAirQualitySnapshot, [
        "city", "europeanAqi", "status", "risk", "pm25", "pm10",
        "carbonMonoxide", "nitrogenDioxide", "ozone", "dust",
        "modelNote", "updatedAt", "isStale"
    ]),
    blackout: pickAllowedFields(window.lastBlackoutSnapshot, [
        "status", "badgeText", "minutesUntilChange", "nextChangeTime",
        "queueLabel", "aiSummary", "updatedAt"
    ])
});

window.refreshWeather = (manual = false) => {
    const city = getCityInfo();
    if (!city.hasCity) {
        const el = document.getElementById("weatherStatus");
        if (el) el.innerText = "🌤 Выбери город";
        const det = document.getElementById("meteoDetailBox");
        if (det) det.innerHTML = `<span class="text-muted">Укажи город в <b>🗃 Досье</b> для прогноза погоды, ветра и давления.</span>`;
        const uvBadge = document.getElementById("uvStatusBadge");
        if (uvBadge) { uvBadge.innerText = "☀️ УФ: —"; uvBadge.className = "text-muted"; }
        const sol = document.getElementById("solarDetailBox");
        if (sol) sol.innerHTML = `<span class="text-muted">Укажи город в <b>🗃 Досье</b> для УФ-индекса и солнца.</span>`;
        return;
    }
    const now = Date.now();
    if (!manual && (lastWeatherSummaryHtml || lastWeatherSummary) && lastWeatherCity === city.cityName && (now - lastWeatherFetchMs) < WEATHER_CACHE_TTL_MS) {
        const el = document.getElementById("weatherStatus");
        if (el) {
            if (lastWeatherSummaryHtml) el.innerHTML = lastWeatherSummaryHtml;
            else el.innerText = lastWeatherSummary;
        }
        const det = document.getElementById("meteoDetailBox");
        if (det && lastWeatherDetailHtml) det.innerHTML = lastWeatherDetailHtml;
        const uvBadge = document.getElementById("uvStatusBadge");
        if (uvBadge && lastUvBadgeText) {
            uvBadge.innerText = lastUvBadgeText;
            uvBadge.className = lastUvBadgeClass;
        }
        const sol = document.getElementById("solarDetailBox");
        if (sol && lastSolarDetailHtml) sol.innerHTML = lastSolarDetailHtml;
        return;
    }
    if (manual) {
        const el = document.getElementById("weatherStatus");
        if (el) el.innerText = `🌤 ${city.cityName}...`;
        const det = document.getElementById("meteoDetailBox");
        if (det) det.innerHTML = `<span class="text-muted">⏳ Обновление погоды, ветра и давления (${escapeHtml(city.cityName)})...</span>`;
        const sol = document.getElementById("solarDetailBox");
        if (sol) sol.innerHTML = `<span class="text-muted">⏳ Обновление УФ-индекса и солнечной радиации...</span>`;
    }
    if (window.AndroidBridge && window.AndroidBridge.fetchWeatherAsyncWithTz) {
        window.AndroidBridge.fetchWeatherAsyncWithTz(city.coords[0], city.coords[1], city.timezone || "auto", "onWeatherLoaded");
    } else if (window.AndroidBridge && window.AndroidBridge.fetchWeatherAsync) {
        window.AndroidBridge.fetchWeatherAsync(city.coords[0], city.coords[1], "onWeatherLoaded");
    } else {
        const tzParam = encodeURIComponent(city.timezone || "auto");
        fetch(`https://api.open-meteo.com/v1/forecast?latitude=${city.coords[0]}&longitude=${city.coords[1]}&current=temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m,pressure_msl,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m,weather_code,cloud_cover,uv_index,is_day&hourly=pressure_msl,uv_index,shortwave_radiation,direct_radiation,cloud_cover&daily=uv_index_max,shortwave_radiation_sum&forecast_days=1&wind_speed_unit=ms&timezone=${tzParam}`)
            .then(r => r.text())
            .then(body => window.onWeatherLoaded(JSON.stringify({ ok: true, body })))
            .catch(() => window.onWeatherLoaded(JSON.stringify({ ok: false, error: "Сетевой сбой" })));
    }
};

window.onWeatherLoaded = (wrapperStr) => {
    if (!VaultSession.unlocked) return;
    const renderWeatherOffline = (reasonText) => {
        const det = document.getElementById("meteoDetailBox");
        const ws = document.getElementById("weatherStatus");
        const uvBadge = document.getElementById("uvStatusBadge");
        const sol = document.getElementById("solarDetailBox");
        const errEsc = escapeHtml(reasonText || "оффлайн");
        if (lastWeatherDetailHtml && lastWeatherFetchMs > 0) {
            const ageMin = Math.max(1, Math.round((Date.now() - lastWeatherFetchMs) / 60000));
            if (ws) {
                ws.innerHTML = `${lastWeatherSummaryHtml || escapeHtml(lastWeatherSummary)} <span class="text-warning">(оффлайн ${ageMin}м)</span>`;
            }
            if (det) {
                det.innerHTML = `<div class="text-xs text-warning mb-1">⚠️ Оффлайн (${errEsc} · данные ${ageMin} мин назад):</div>${lastWeatherDetailHtml}`;
            }
            if (uvBadge && lastUvBadgeText) {
                uvBadge.innerText = `${lastUvBadgeText} · оффлайн`;
                uvBadge.className = "text-warning";
            }
            if (sol && lastSolarDetailHtml) {
                sol.innerHTML = `<div class="text-xs text-warning mb-1">⚠️ УФ из кэша (${ageMin} мин назад):</div>${lastSolarDetailHtml}`;
            }
        } else {
            if (ws) ws.innerText = "🌤 Оффлайн";
            if (det) det.innerHTML = `<span class="text-danger">Погода недоступна (${errEsc}).</span>`;
            if (uvBadge) { uvBadge.innerText = "☀️ УФ: оффлайн"; uvBadge.className = "text-warning"; }
            if (sol) sol.innerHTML = `<span class="text-danger">УФ и солнце недоступны (${errEsc}).</span>`;
        }
    };
    try {
        const wrapper = JSON.parse(wrapperStr);
        if (wrapper.locked || (wrapper.sessionGen !== undefined && wrapper.sessionGen !== VaultSession.gen)) return;
        if (!wrapper.ok) {
            renderWeatherOffline(wrapper.error || "оффлайн");
            return;
        }
        const data = JSON.parse(wrapper.body);
        if (data.current) {
            const cur = data.current;
            const temp = Math.round(finiteOr(cur.temperature_2m, 0));
            const tempStr = temp > 0 ? `+${temp}` : String(temp);
            const windMsNum = Math.round(finiteOr(cur.wind_speed_10m, 0) * 10) / 10;
            const windStr = formatWindNum(windMsNum);
            const gustsMsNum = Math.round(finiteOr(cur.wind_gusts_10m, windMsNum) * 10) / 10;
            const gustsStr = formatWindNum(gustsMsNum);
            const compass = windDegToCompass(cur.wind_direction_10m);
            const humidity = Number.isFinite(Number(cur.relative_humidity_2m)) ? Math.round(Number(cur.relative_humidity_2m)) : null;

            const rawHpa = Number.isFinite(Number(cur.pressure_msl))
                ? Number(cur.pressure_msl)
                : (Number.isFinite(Number(cur.surface_pressure)) ? Number(cur.surface_pressure) : NaN);
            const pressureHpa = Number.isFinite(rawHpa) ? Math.round(rawHpa) : null;
            const pressureMm = Number.isFinite(rawHpa) ? Math.round(rawHpa * 0.750062) : null;
            const pressInfo = classifyPressureMm(pressureMm);

            let trendMm3h = null;
            let hourIdx = -1;
            if (data.hourly && Array.isArray(data.hourly.time) && cur.time) {
                const targetPrefix = String(cur.time).slice(0, 13);
                hourIdx = data.hourly.time.findIndex(t => String(t).startsWith(targetPrefix));
            }
            if (hourIdx >= 3 && data.hourly && Array.isArray(data.hourly.pressure_msl)) {
                const pNow = Number(data.hourly.pressure_msl[hourIdx]);
                const pPrev = Number(data.hourly.pressure_msl[hourIdx - 3]);
                if (Number.isFinite(pNow) && Number.isFinite(pPrev)) {
                    trendMm3h = Math.round((pNow - pPrev) * 0.750062);
                }
            }

            // Solar / UV Index & Radiation (Open-Meteo current + hourly + daily)
            const isDay = cur.is_day !== undefined && cur.is_day !== null ? Number(cur.is_day) : 1;
            const rawUvCur = Number.isFinite(Number(cur.uv_index))
                ? Number(cur.uv_index)
                : (hourIdx >= 0 && Array.isArray(data.hourly?.uv_index) && Number.isFinite(Number(data.hourly.uv_index[hourIdx]))
                    ? Number(data.hourly.uv_index[hourIdx])
                    : NaN);
            const uvNow = Number.isFinite(rawUvCur) ? Math.max(0, Math.round(rawUvCur * 10) / 10) : null;
            const cloudPct = Number.isFinite(Number(cur.cloud_cover))
                ? Math.round(Number(cur.cloud_cover))
                : (hourIdx >= 0 && Array.isArray(data.hourly?.cloud_cover) && Number.isFinite(Number(data.hourly.cloud_cover[hourIdx]))
                    ? Math.round(Number(data.hourly.cloud_cover[hourIdx]))
                    : null);
            const shortwaveWm2 = (hourIdx >= 0 && Array.isArray(data.hourly?.shortwave_radiation) && Number.isFinite(Number(data.hourly.shortwave_radiation[hourIdx])))
                ? Math.round(Number(data.hourly.shortwave_radiation[hourIdx]))
                : null;
            const directWm2 = (hourIdx >= 0 && Array.isArray(data.hourly?.direct_radiation) && Number.isFinite(Number(data.hourly.direct_radiation[hourIdx])))
                ? Math.round(Number(data.hourly.direct_radiation[hourIdx]))
                : null;
            const rawUvMax = Array.isArray(data.daily?.uv_index_max) ? Number(data.daily.uv_index_max[0]) : NaN;
            let uvMaxToday = Number.isFinite(rawUvMax) ? Math.max(0, Math.round(rawUvMax * 10) / 10) : null;
            let uvPeakHour = "";
            if (Array.isArray(data.hourly?.uv_index) && Array.isArray(data.hourly?.time)) {
                let bestUv = -1;
                let bestTime = "";
                for (let i = 0; i < data.hourly.uv_index.length; i++) {
                    const v = Number(data.hourly.uv_index[i]);
                    if (Number.isFinite(v) && v > bestUv) {
                        bestUv = v;
                        bestTime = String(data.hourly.time[i] || "");
                    }
                }
                if (bestUv >= 0) {
                    if (uvMaxToday === null) uvMaxToday = Math.round(bestUv * 10) / 10;
                    if (bestUv >= 0.1 && bestTime.length >= 16) uvPeakHour = bestTime.slice(11, 16);
                }
            }
            const rawSolarSum = Array.isArray(data.daily?.shortwave_radiation_sum) ? Number(data.daily.shortwave_radiation_sum[0]) : NaN;
            const solarSumMj = Number.isFinite(rawSolarSum) ? Math.round(rawSolarSum * 10) / 10 : null;

            const uvInfo = classifyUvIndex(uvNow, isDay);
            const uvMaxInfo = classifyUvIndex(uvMaxToday, 1);
            const monthIdx = new Date().getMonth();
            const spfAdvice = buildSpfAdvice(uvNow, uvMaxToday, directWm2, cloudPct, temp, isDay, monthIdx);

            const wmo = wmoWeatherInfo(cur.weather_code, temp);
            const city = getCityInfo();
            if (!city.hasCity) return;
            const headerParts = [`${wmo.icon} ${city.cityName}: ${tempStr}°C`, `💨 ${windStr}м/с`];
            if (pressureMm !== null) headerParts.push(`${pressureMm}мм`);
            const text = headerParts.join(" · ");

            const pressHeaderHtml = pressureMm !== null
                ? ` · <span class="${pressInfo.cls}" title="Давление: ${escapeHtml(pressInfo.label)} (норма 748–765 мм рт. ст.)">${pressureMm}мм</span>`
                : "";
            const windPressGroup = `<span style="white-space:nowrap;">💨 ${escapeHtml(windStr)}м/с${pressHeaderHtml}</span>`;
            const headerHtml = `${wmo.icon} ${escapeHtml(city.cityName)}: ${escapeHtml(tempStr)}°C · ${windPressGroup}`;

            let trendHtml = `<span class="text-muted">→ стабильно</span>`;
            if (trendMm3h !== null && Math.abs(trendMm3h) >= 2) {
                const cls = Math.abs(trendMm3h) >= 4 ? "text-warning" : "text-primary";
                const arrow = trendMm3h > 0 ? `↗ +${trendMm3h}` : `↘ ${trendMm3h}`;
                trendHtml = `<span class="${cls}">${arrow} мм за 3ч</span>`;
            }

            const dirNote = compass ? ` (${escapeHtml(compass)})` : "";
            const gustNote = gustsMsNum >= windMsNum + 1.5 ? ` · порывы до <b>${escapeHtml(gustsStr)} м/с</b>` : "";
            const humNote = humidity !== null ? ` · Влажность: <b>${humidity}%</b>` : "";
            const pressLine = pressureMm !== null
                ? `🌡 Давление: <span class="${pressInfo.cls}">${pressureMm} мм рт. ст. (${escapeHtml(pressInfo.label)})</span> <span class="text-xs text-muted">(норма 748–765 · ${pressureHpa} гПа)</span> · ${trendHtml}`
                : `🌡 Давление: <span class="text-muted">нет данных</span>`;

            const updatedHm = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
            const detailHtml = `
                <div>${wmo.icon} <b>${escapeHtml(city.cityName)}: ${escapeHtml(tempStr)}°C</b> <span class="text-muted">(${escapeHtml(wmo.text)}${humNote})</span></div>
                <div>💨 Ветер: <b>${escapeHtml(windStr)} м/с${dirNote}</b>${gustNote}</div>
                <div>${pressLine}</div>
            `;

            const uvBadgeText = uvNow !== null
                ? `☀️ УФ ${uvNow.toFixed(1)} (${uvInfo.shortTag})`
                : "☀️ УФ: —";
            const uvBadgeClass = uvNow !== null ? uvInfo.cls : "text-muted";

            const uvNowStr = uvNow !== null
                ? `<span class="${uvInfo.cls}">${uvNow.toFixed(1)} (${escapeHtml(uvInfo.label)})</span>`
                : `<span class="text-muted">нет данных</span>`;
            const uvMaxPart = uvMaxToday !== null
                ? ` · пик дня: <span class="${uvMaxInfo.cls}">${uvMaxToday.toFixed(1)}</span>${uvPeakHour ? ` (${escapeHtml(uvPeakHour)})` : ""}`
                : "";
            const radParts = [];
            if (shortwaveWm2 !== null) radParts.push(`общ. <b>${shortwaveWm2} Вт/м²</b>`);
            if (directWm2 !== null) radParts.push(`прям. <b>${directWm2} Вт/м²</b>`);
            if (cloudPct !== null) radParts.push(`облачн. <b>${cloudPct}%</b>`);
            if (solarSumMj !== null) radParts.push(`за день <b>${solarSumMj} МДж/м²</b>`);
            const radLine = radParts.length ? radParts.join(" · ") : "нет данных по радиации";
            const solarHtml = `
                <div>☀️ Солнце / УФ: ${uvNowStr}${uvMaxPart}</div>
                <div class="text-xs text-muted mt-1">🔆 Радиация: ${radLine}</div>
                <div class="text-xs mt-1" style="line-height:1.35;">🧴 <b>SPF:</b> ${escapeHtml(spfAdvice)} <span class="text-muted">(обновл. ${escapeHtml(updatedHm)})</span></div>
            `;

            lastWeatherFetchMs = Date.now();
            lastWeatherCity = city.cityName;
            lastWeatherSummary = text;
            lastWeatherSummaryHtml = headerHtml;
            lastWeatherDetailHtml = detailHtml;
            lastUvBadgeText = uvBadgeText;
            lastUvBadgeClass = uvBadgeClass;
            lastSolarDetailHtml = solarHtml;
            const rawApparent = Number(cur.apparent_temperature);
            const apparentTemp = Number.isFinite(rawApparent) ? Math.round(rawApparent * 10) / 10 : null;
            const rawDew = Number(cur.dew_point_2m);
            const dewPoint = Number.isFinite(rawDew) ? Math.round(rawDew * 10) / 10 : null;

            lastWeatherSnapshot = {
                city: city.cityName,
                tempC: temp,
                apparentTempC: apparentTemp,
                dewPointC: dewPoint,
                condition: wmo.text,
                windMs: windMsNum,
                windGustsMs: gustsMsNum,
                windDir: compass,
                humidityPct: humidity,
                pressureMmHg: pressureMm,
                pressureStatus: pressInfo.status,
                pressureLabel: pressInfo.label,
                pressureNormRange: "748-765 мм рт. ст.",
                pressureHpa: pressureHpa,
                pressureDelta3hMm: trendMm3h,
                uvIndex: uvNow,
                uvLevel: uvInfo.label,
                uvStatus: uvInfo.status,
                uvMaxToday: uvMaxToday,
                uvPeakHour: uvPeakHour,
                shortwaveWm2: shortwaveWm2,
                directWm2: directWm2,
                cloudCoverPct: cloudPct,
                solarSumMj: solarSumMj,
                spfAdvice: spfAdvice,
                updatedAt: updatedHm
            };

            const wsEl = document.getElementById("weatherStatus");
            if (wsEl) wsEl.innerHTML = headerHtml;
            const detEl = document.getElementById("meteoDetailBox");
            if (detEl) detEl.innerHTML = detailHtml;
            const uvEl = document.getElementById("uvStatusBadge");
            if (uvEl) {
                uvEl.innerText = uvBadgeText;
                uvEl.className = uvBadgeClass;
            }
            const solEl = document.getElementById("solarDetailBox");
            if (solEl) solEl.innerHTML = solarHtml;
            renderSmartComfortDetail();
        } else {
            renderWeatherOffline("неверный ответ");
        }
    } catch (e) {
        renderWeatherOffline(e?.message || "ошибка разбора");
    }
};

function classifyEuropeanAqi(aqi) {
    const v = Number(aqi);
    if (!Number.isFinite(v)) return { label: "нет данных", cls: "text-muted", risk: "unknown" };
    if (v <= 20) return { label: "Отлично", cls: "text-success", risk: "low" };
    if (v <= 40) return { label: "Хорошо", cls: "text-success", risk: "low" };
    if (v <= 60) return { label: "Средне", cls: "text-primary", risk: "moderate" };
    if (v <= 80) return { label: "Плохо", cls: "text-warning", risk: "high" };
    if (v <= 100) return { label: "Очень плохо", cls: "text-danger", risk: "very_high" };
    return { label: "Опасно", cls: "text-danger", risk: "severe" };
}

function renderSmartComfortDetail() {
    const box = document.getElementById("smartComfortDetailBox");
    if (!box) return;
    const w = lastWeatherSnapshot;
    const aq = lastAirQualitySnapshot;
    const gm = lastGeomagSnapshot;
    if (!w && !aq) {
        box.innerHTML = "";
        return;
    }
    const parts = [];
    if (w && w.apparentTempC !== null && w.apparentTempC !== undefined) {
        const aStr = w.apparentTempC > 0 ? `+${w.apparentTempC}` : String(w.apparentTempC);
        parts.push(`Ощущается: <b>${escapeHtml(aStr)}°C</b>`);
    }
    if (w && w.dewPointC !== null && w.dewPointC !== undefined) {
        const dStr = w.dewPointC > 0 ? `+${w.dewPointC}` : String(w.dewPointC);
        parts.push(`Точка росы: <b>${escapeHtml(dStr)}°C</b>`);
    }

    const riskFactors = [];
    if (w && w.pressureDelta3hMm !== null && Math.abs(w.pressureDelta3hMm) >= 3) {
        riskFactors.push(`скачок давления ${w.pressureDelta3hMm > 0 ? "+" : ""}${w.pressureDelta3hMm} мм/3ч`);
    }
    if (gm && Number.isFinite(Number(gm.kp)) && Number(gm.kp) >= 5) {
        riskFactors.push(`магнитная буря Kp ${gm.kp}`);
    }
    if (aq && Number.isFinite(Number(aq.pm25)) && Number(aq.pm25) >= 25) {
        riskFactors.push(`пыль PM2.5 ${aq.pm25}`);
    }
    if (aq && Number.isFinite(Number(aq.carbonMonoxide)) && Number(aq.carbonMonoxide) >= 600) {
        riskFactors.push(`CO по модели ${aq.carbonMonoxide} мкг/м³ (ориентир фона, выхлоп рядом не видит)`);
    }
    const riskHtml = riskFactors.length
        ? `<span class="text-warning">⚠️ Риск для головы/сосудов:</span> ${escapeHtml(riskFactors.join(" · "))}`
        : `<span class="text-success">✅ Сосуды / голова:</span> фон спокойный`;
    box.innerHTML = `${parts.length ? `<div>🌡 ${parts.join(" · ")}</div>` : ""}<div>${riskHtml}</div>`;
}

window.refreshAirQuality = (manual = false) => {
    const city = getCityInfo();
    if (!city.hasCity) {
        const badge = document.getElementById("airQualityBadge");
        if (badge) { badge.innerText = ""; badge.className = "text-muted"; badge.style.display = "none"; }
        const det = document.getElementById("airQualityDetailBox");
        if (det) det.innerHTML = `<span class="text-muted">Укажи город в <b>🗃 Досье</b> для оценки качества воздуха.</span>`;
        return;
    }
    const now = Date.now();
    if (!manual && lastAirQualityDetailHtml && lastAirQualityCity === city.cityName && (now - lastAirQualityFetchMs) < AIR_QUALITY_CACHE_TTL_MS) {
        const badge = document.getElementById("airQualityBadge");
        if (badge) {
            if (lastAirQualityBadgeText) {
                badge.innerText = lastAirQualityBadgeText;
                badge.className = lastAirQualityBadgeClass;
                badge.style.display = "";
            } else {
                badge.innerText = "";
                badge.style.display = "none";
            }
        }
        const det = document.getElementById("airQualityDetailBox");
        if (det) det.innerHTML = lastAirQualityDetailHtml;
        renderSmartComfortDetail();
        return;
    }
    if (manual) {
        const det = document.getElementById("airQualityDetailBox");
        if (det) det.innerHTML = `<span class="text-muted">⏳ Обновление качества воздуха (${escapeHtml(city.cityName)})...</span>`;
    }
    if (window.AndroidBridge && window.AndroidBridge.fetchAirQualityAsyncWithTz) {
        window.AndroidBridge.fetchAirQualityAsyncWithTz(city.coords[0], city.coords[1], city.timezone || "auto", "onAirQualityLoaded");
    } else {
        const tzParam = encodeURIComponent(city.timezone || "auto");
        fetch(`https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${city.coords[0]}&longitude=${city.coords[1]}&current=european_aqi,pm2_5,pm10,carbon_monoxide,nitrogen_dioxide,ozone,dust,ammonia&timezone=${tzParam}`)
            .then(r => r.text())
            .then(body => window.onAirQualityLoaded(JSON.stringify({ ok: true, body })))
            .catch(() => window.onAirQualityLoaded(JSON.stringify({ ok: false, error: "Сетевой сбой" })));
    }
};

window.onAirQualityLoaded = (wrapperStr) => {
    if (!VaultSession.unlocked) return;
    const renderOffline = (reasonText) => {
        const badge = document.getElementById("airQualityBadge");
        const det = document.getElementById("airQualityDetailBox");
        const errEsc = escapeHtml(reasonText || "оффлайн");
        if (lastAirQualityDetailHtml && lastAirQualityFetchMs > 0) {
            const ageMin = Math.max(1, Math.round((Date.now() - lastAirQualityFetchMs) / 60000));
            if (badge) {
                if (lastAirQualityBadgeText) {
                    badge.innerText = `${lastAirQualityBadgeText} · кэш`;
                    badge.className = "text-warning";
                    badge.style.display = "";
                } else {
                    badge.innerText = "";
                    badge.style.display = "none";
                }
            }
            if (det) det.innerHTML = `<div class="text-xs text-warning mb-1">⚠️ Воздух из кэша (${ageMin} мин назад · ${errEsc}):</div>${lastAirQualityDetailHtml}`;
        } else {
            if (badge) { badge.innerText = ""; badge.className = "text-muted"; badge.style.display = "none"; }
            if (det) det.innerHTML = `<span class="text-danger">Воздух недоступен (${errEsc}).</span>`;
        }
    };
    try {
        const wrapper = JSON.parse(wrapperStr);
        if (wrapper.locked || (wrapper.sessionGen !== undefined && wrapper.sessionGen !== VaultSession.gen)) return;
        if (!wrapper.ok) {
            renderOffline(wrapper.error || "оффлайн");
            return;
        }
        const data = JSON.parse(wrapper.body);
        if (!data || !data.current) {
            renderOffline("неверный ответ");
            return;
        }
        const cur = data.current;
        const numOrNull = (v) => Number.isFinite(Number(v)) ? Math.round(Number(v) * 10) / 10 : null;
        const eaqi = Number.isFinite(Number(cur.european_aqi)) ? Math.round(Number(cur.european_aqi)) : null;
        const pm25 = numOrNull(cur.pm2_5);
        const pm10 = numOrNull(cur.pm10);
        const co = numOrNull(cur.carbon_monoxide);
        const no2 = numOrNull(cur.nitrogen_dioxide);
        const o3 = numOrNull(cur.ozone);
        const dust = numOrNull(cur.dust);
        const info = classifyEuropeanAqi(eaqi);
        const city = getCityInfo();
        if (!city.hasCity) return;

        const badgeText = eaqi !== null ? `🌫 Воздух ${eaqi}` : "";
        const badgeClass = eaqi !== null ? info.cls : "text-muted";
        const updatedHm = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const modelTimeRaw = typeof cur.time === "string" && cur.time.length >= 16 ? cur.time.slice(11, 16) : updatedHm;
        const modelNote = `Фон по городу, расчётная модель (~11 км). Выхлоп рядом не определяет. Данные от ${modelTimeRaw}`;
        const coNote = co !== null ? ` · CO: <b>${escapeHtml(String(co))}</b> мкг/м³` : "";
        const gasParts = [];
        if (no2 !== null) gasParts.push(`NO₂: ${no2}`);
        if (o3 !== null) gasParts.push(`O₃: ${o3}`);
        if (dust !== null) gasParts.push(`пыль: ${dust}`);
        const staleFlag = lastAirQualityFetchMs > 0 && (Date.now() - lastAirQualityFetchMs) > 2 * 60 * 60 * 1000;
        const detailHtml = `
            <div>🌫 Воздух (EAQI): <span class="${info.cls}"><b>${eaqi !== null ? escapeHtml(String(eaqi)) : "—"}</b> (${escapeHtml(info.label)})</span></div>
            <div class="text-xs text-muted mt-1">PM2.5: <b>${pm25 !== null ? escapeHtml(String(pm25)) : "—"}</b> · PM10: <b>${pm10 !== null ? escapeHtml(String(pm10)) : "—"}</b> мкг/м³${coNote}</div>
            ${gasParts.length ? `<div class="text-xs text-muted mt-1">${escapeHtml(gasParts.join(" · "))} мкг/м³</div>` : ""}
            <div class="text-xs mt-1 text-muted" style="line-height:1.35;">ℹ️ ${escapeHtml(modelNote)}${staleFlag ? " · ⚠️ устарело" : ""}</div>
        `;

        lastAirQualityFetchMs = Date.now();
        lastAirQualityCity = city.cityName;
        lastAirQualityBadgeText = badgeText;
        lastAirQualityBadgeClass = badgeClass;
        lastAirQualityDetailHtml = detailHtml;
        lastAirQualitySnapshot = {
            city: city.cityName,
            europeanAqi: eaqi,
            status: info.label,
            risk: info.risk,
            pm25: pm25,
            pm10: pm10,
            carbonMonoxide: co,
            nitrogenDioxide: no2,
            ozone: o3,
            dust: dust,
            modelNote: modelNote,
            isStale: false,
            updatedAt: modelTimeRaw
        };

        const badge = document.getElementById("airQualityBadge");
        if (badge) {
            if (badgeText) {
                badge.innerText = badgeText;
                badge.className = badgeClass;
                badge.style.display = "";
            } else {
                badge.innerText = "";
                badge.style.display = "none";
            }
        }
        const det = document.getElementById("airQualityDetailBox");
        if (det) det.innerHTML = detailHtml;
        renderSmartComfortDetail();
    } catch (e) {
        renderOffline(e?.message || "ошибка разбора");
    }
};

function parseNoaaUtcTs(rawTimeTag) {
    const s = String(rawTimeTag || "").trim();
    if (!s) return NaN;
    const iso = s.includes("T")
        ? (/[Z+-]\d*$/i.test(s) ? s : `${s}Z`)
        : `${s.replace(" ", "T")}Z`;
    return Date.parse(iso);
}

function formatKpBalls(kpVal) {
    const rounded = Math.round(Math.max(0, Math.min(9, finiteOr(kpVal, 0))) * 10) / 10;
    const isWhole = Math.abs(rounded - Math.round(rounded)) < 0.05;
    if (isWhole) {
        const b = Math.round(rounded);
        let word = "баллов";
        if (b === 1) word = "балл";
        else if (b >= 2 && b <= 4) word = "балла";
        return `${b} ${word}`;
    }
    return `${rounded.toFixed(1)} балла`;
}

function classifyKpLevel(kpVal, rawNoaaScale = "") {
    const kp = finiteOr(kpVal, 0);
    const explicitScale = String(rawNoaaScale || "").trim().toUpperCase();
    const scaleRank = (sc) => {
        if (sc === "G5") return 5;
        if (sc === "G4") return 4;
        if (sc === "G3") return 3;
        if (sc === "G2") return 2;
        if (sc === "G1") return 1;
        return 0;
    };
    let rank = 0;
    if (kp >= 8.67) rank = 5;
    else if (kp >= 7.67) rank = 4;
    else if (kp >= 6.67) rank = 3;
    else if (kp >= 5.67) rank = 2;
    else if (kp >= 4.67) rank = 1;
    rank = Math.max(rank, scaleRank(explicitScale));

    if (rank >= 5) return { g: "G5", label: "Экстремальная буря", cls: "text-danger", shortTag: "G5" };
    if (rank === 4) return { g: "G4", label: "Очень сильная буря", cls: "text-danger", shortTag: "G4" };
    if (rank === 3) return { g: "G3", label: "Сильная буря", cls: "text-danger", shortTag: "G3" };
    if (rank === 2) return { g: "G2", label: "Средняя буря", cls: "text-danger", shortTag: "G2" };
    if (rank === 1) return { g: "G1", label: "Слабая буря", cls: "text-warning", shortTag: "G1" };
    if (kp >= 4.0) return { g: "Kp4", label: "Умеренно (возбуждение)", cls: "text-warning", shortTag: "возб." };
    return { g: "G0", label: "Спокойно", cls: "text-success", shortTag: "норма" };
}

function parseNoaaKpRecords(rawJsonStr) {
    const arr = JSON.parse(rawJsonStr);
    if (!Array.isArray(arr) || arr.length === 0) return [];
    const records = [];
    if (Array.isArray(arr[0])) {
        const headers = arr[0].map(h => String(h || "").trim().toLowerCase());
        const iTime = headers.indexOf("time_tag");
        const iKp = headers.findIndex(h => h === "kp" || h === "kp_index");
        const iObs = headers.indexOf("observed");
        const iScale = headers.indexOf("noaa_scale");
        if (iTime < 0 || iKp < 0) return [];
        for (let i = 1; i < arr.length; i++) {
            const row = arr[i];
            if (!Array.isArray(row)) continue;
            const ts = parseNoaaUtcTs(row[iTime]);
            const kp = parseFloat(row[iKp]);
            if (!Number.isFinite(ts) || !Number.isFinite(kp)) continue;
            records.push({
                ts,
                kp,
                status: iObs >= 0 ? String(row[iObs] || "").toLowerCase() : "observed",
                noaaScale: iScale >= 0 && row[iScale] ? String(row[iScale]) : ""
            });
        }
    } else {
        for (const item of arr) {
            if (!item || typeof item !== "object") continue;
            const ts = parseNoaaUtcTs(item.time_tag);
            const kp = parseFloat(item.Kp ?? item.kp ?? item.kp_index);
            if (!Number.isFinite(ts) || !Number.isFinite(kp)) continue;
            records.push({
                ts,
                kp,
                status: String(item.observed || "observed").toLowerCase(),
                noaaScale: item.noaa_scale ? String(item.noaa_scale) : ""
            });
        }
    }
    records.sort((a, b) => a.ts - b.ts);
    return records;
}

window.refreshGeomagnetic = (manual = false) => {
    const now = Date.now();
    if (!manual && lastGeomagDetailHtml && (now - lastGeomagFetchMs) < GEOMAG_CACHE_TTL_MS) {
        const kpBadge = document.getElementById("kpStatusBadge");
        if (kpBadge && lastGeomagBadgeText) {
            kpBadge.innerText = lastGeomagBadgeText;
            kpBadge.className = lastGeomagBadgeClass;
        }
        const det = document.getElementById("geomagDetailBox");
        if (det) det.innerHTML = lastGeomagDetailHtml;
        return;
    }
    if (manual) {
        const det = document.getElementById("geomagDetailBox");
        if (det) det.innerHTML = `<span class="text-muted">⏳ Запрос официальных данных NOAA SWPC...</span>`;
    }
    if (window.AndroidBridge && window.AndroidBridge.fetchGeomagneticAsync) {
        window.AndroidBridge.fetchGeomagneticAsync("onGeomagneticLoaded");
    } else {
        fetch("https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json")
            .then(r => r.text())
            .then(body => window.onGeomagneticLoaded(JSON.stringify({ ok: true, source: "NOAA SWPC Forecast", body })))
            .catch(() => window.onGeomagneticLoaded(JSON.stringify({ ok: false, error: "NOAA SWPC недоступен" })));
    }
};

window.onGeomagneticLoaded = (wrapperStr) => {
    if (!VaultSession.unlocked) return;
    const det = document.getElementById("geomagDetailBox");
    const kpBadge = document.getElementById("kpStatusBadge");
    const renderGeomagOffline = (reasonText) => {
        const errEsc = escapeHtml(reasonText || "оффлайн");
        if (lastGeomagDetailHtml && lastGeomagFetchMs > 0) {
            const ageMin = Math.max(1, Math.round((Date.now() - lastGeomagFetchMs) / 60000));
            if (kpBadge && lastGeomagBadgeText) {
                kpBadge.innerText = `${lastGeomagBadgeText} · оффлайн`;
                kpBadge.className = "text-warning";
            }
            if (det) {
                det.innerHTML = `<div class="text-xs text-warning mb-1">⚠️ NOAA оффлайн (${errEsc} · данные ${ageMin} мин назад):</div>${lastGeomagDetailHtml}`;
            }
        } else {
            if (kpBadge) {
                kpBadge.innerText = "🧲 Оффлайн";
                kpBadge.className = "text-warning";
            }
            if (det) {
                det.innerHTML = `<span class="text-danger">Магнитные бури (NOAA SWPC) недоступны (${errEsc}).</span>`;
            }
        }
    };
    try {
        const wrapper = JSON.parse(wrapperStr);
        if (wrapper.locked || (wrapper.sessionGen !== undefined && wrapper.sessionGen !== VaultSession.gen)) return;
        if (!wrapper.ok) {
            renderGeomagOffline(wrapper.error || "оффлайн");
            return;
        }

        const records = parseNoaaKpRecords(wrapper.body);
        if (records.length === 0) throw new Error("Пустые данные NOAA");

        const nowMs = Date.now();
        let current = null;
        for (const r of records) {
            if (r.ts <= nowMs) {
                current = r;
            }
        }
        if (!current) current = records[0];

        const today = window.todayKey();
        const tomorrow = window.addDaysToDayKey(today, 1);
        const dayAfter = window.addDaysToDayKey(today, 2);

        const peakForDay = (dayKey) => {
            let best = null;
            for (const r of records) {
                const dk = window.dayKeyFromDate(new Date(r.ts));
                if (dk !== dayKey) continue;
                if (!best || r.kp > best.kp) best = r;
            }
            return best;
        };

        const d0Peak = peakForDay(today) || current;
        const d1Peak = peakForDay(tomorrow);
        const d2Peak = peakForDay(dayAfter);

        const curInfo = classifyKpLevel(current.kp, current.noaaScale);
        const d0Info = classifyKpLevel(d0Peak.kp, d0Peak.noaaScale);
        const nowTimeStr = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const curTimeStr = new Date(current.ts).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const curEndStr = new Date(current.ts + 3 * 3600 * 1000).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });
        const statusTag = current.status === "estimated" ? "оценка" : (current.status === "predicted" ? "прогноз" : "замер");

        const badgeKp = current;
        const badgeInfo = classifyKpLevel(badgeKp.kp, badgeKp.noaaScale);
        const badgeText = `🧲 ${nowTimeStr} · ${formatKpBalls(badgeKp.kp)}`;

        const shortDayDdMm = (dk) => (dk && dk.length >= 10) ? `${dk.slice(8, 10)}.${dk.slice(5, 7)}` : "";
        const renderDayPill = (label, dayKey, peakObj) => {
            const dTag = shortDayDdMm(dayKey);
            const fullLabel = dTag ? `${label} (${dTag})` : label;
            if (!peakObj) return `${fullLabel}: <span class="text-muted">—</span>`;
            const inf = classifyKpLevel(peakObj.kp, peakObj.noaaScale);
            return `${fullLabel}: <b class="${inf.cls}">${escapeHtml(formatKpBalls(peakObj.kp))}</b>`;
        };

        const rawVia = String(wrapper.via || "");
        const isCachedVia = /cached/i.test(rawVia);
        const cleanVia = isCachedVia
            ? `кэш от ${nowTimeStr}`
            : rawVia
                .replace(/system-private-dns-or-vpn/gi, "защищённый DNS")
                .replace(/system-private-dns-failed/gi, "резервный DNS")
                .replace(/orbot-socks5/gi, "Tor")
                .replace(/termux-loopback/gi, "локально")
                .replace(/literal-public-ip/gi, "прямой IP")
                .replace(/\bsystem\b/gi, "сеть")
                .trim();
        const viaNote = cleanVia ? ` · ${escapeHtml(cleanVia)}` : "";
        const adviceLine = d0Peak.kp >= 4.67
            ? `<div class="text-xs text-warning mt-1">⚠️ Пик сегодня ${escapeHtml(formatKpBalls(d0Peak.kp))} (${escapeHtml(d0Info.label.toLowerCase())}) — держи воду, магний и не перегружай ЦНС.</div>`
            : "";

        const detailHtml = `
            <div>🧲 <b>Магнитная буря:</b> <span class="text-primary font-bold">${escapeHtml(nowTimeStr)}</span> · <span class="${curInfo.cls} font-bold">${escapeHtml(formatKpBalls(current.kp))} — ${escapeHtml(curInfo.label)}</span> <span class="text-xs text-muted">(NOAA · ${escapeHtml(statusTag)} · 3ч окно ${escapeHtml(curTimeStr)}–${escapeHtml(curEndStr)}${viaNote} · обн. раз в 2ч)</span></div>
            <div class="text-xs text-muted mt-1">📅 По дням: ${renderDayPill("Сегодня", today, d0Peak)} · ${renderDayPill("Завтра", tomorrow, d1Peak)} · ${renderDayPill("Послезавтра", dayAfter, d2Peak)}</div>
            ${adviceLine}
        `;

        lastGeomagFetchMs = Date.now();
        lastGeomagBadgeText = badgeText;
        lastGeomagBadgeClass = badgeInfo.cls;
        lastGeomagDetailHtml = detailHtml;
        lastGeomagSnapshot = {
            source: wrapper.source || "NOAA SWPC",
            observedClock: nowTimeStr,
            currentKp: Math.round(current.kp * 10) / 10,
            currentLevel: curInfo.label,
            todayPeakKp: Math.round(d0Peak.kp * 10) / 10,
            todayLevel: d0Info.label,
            tomorrowPeakKp: d1Peak ? Math.round(d1Peak.kp * 10) / 10 : null,
            dayAfterPeakKp: d2Peak ? Math.round(d2Peak.kp * 10) / 10 : null
        };

        if (kpBadge) {
            kpBadge.innerText = badgeText;
            kpBadge.className = badgeInfo.cls;
        }
        if (det) det.innerHTML = detailHtml;
    } catch (e) {
        renderGeomagOffline(e?.message || "разбор");
    }
};

// --- Native File Save Helper ---
window.saveFileToDownloads = (filename, mimeType, bytesOrBase64, isAlreadyBase64 = false) => {
    let b64 = bytesOrBase64;
    if (!isAlreadyBase64) {
        const bytes = bytesOrBase64 instanceof Uint8Array ? bytesOrBase64 : new TextEncoder().encode(bytesOrBase64);
        let bin = "";
        for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
        b64 = btoa(bin);
    }

    if (window.AndroidBridge && window.AndroidBridge.saveExportFileBase64) {
        const ok = window.AndroidBridge.saveExportFileBase64(filename, mimeType, b64);
        if (ok) {
            showToast(`✅ Сохранено в Download/Raschet/${filename}`);
            return true;
        }
    }

    const byteChars = atob(b64);
    const arr = new Uint8Array(byteChars.length);
    for (let i = 0; i < byteChars.length; i++) arr[i] = byteChars.charCodeAt(i);
    const blob = new Blob([arr], { type: mimeType });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    showToast(`✅ Файл ${filename} скачан`);
    return true;
};

// --- Medical Report Export (.txt with UTF-8 BOM) ---
window.exportMedicalReportTxt = () => {
    if (!window.assertVaultUnlocked()) return;
    window.haptic(30);
    const d = AppState.dossier || {};
    let report = "\uFEFF";
    report += "=== МЕДИЧНИЙ ЗВІТ / ПАЦІЄНТ ===\n\n";
    report += `Дата генерації: ${new Date().toLocaleString("uk-UA")}\n`;
    report += `Місто: ${d.region || "Не вказано"}\n`;
    report += `Рік народження: ${d.year || "—"} | Зріст: ${d.height || "—"} см | Вага: ${d.weight || "—"} кг\n`;
    report += `Група крові: ${d.blood || "—"}\n`;
    report += `Алергії: ${d.allergies || "Не вказано"}\n`;
    report += `Хронічні стани / Травми: ${d.conditions || "Не вказано"}\n\n`;
    if (d.fullText && d.fullText.trim()) {
        report += "--- ПОВНЕ ТЕКСТОВЕ ДОСЬЄ ---\n";
        report += `${d.fullText.trim()}\n\n`;
    }

    report += "--- ПОТОЧНИЙ СТАН (ЦНС / ЕНЕРГІЯ ТІЛА) ---\n";
    report += `Оцінка ресурсу: ${AppState.bodyBattery} / 100\n`;
    report += `Вода сьогодні: ${AppState.water} / ${window.getWaterNorm()} мл\n`;
    report += `КБЖУ сьогодні: ${AppState.food.totalKcal} ккал (Б:${AppState.food.totalB} Ж:${AppState.food.totalF} У:${AppState.food.totalU})\n\n`;

    report += "--- БАДИ ТА ПРЕПАРАТИ ---\n";
    const meta = AppState.suppMeta || window.DEFAULT_SUPP_META;
    for (const k in meta) {
        if (meta[k].archived) continue;
        const takenTime = AppState.suppTakenTimes?.[k] ? ` о ${AppState.suppTakenTimes[k]}` : "";
        const taken = AppState.supps[k] ? `[ПРИЙНЯТО СЬОГОДНІ${takenTime}]` : "[Не прийнято]";
        const stock = AppState.suppsInventory[k] || 0;
        const unit = meta[k].unit || "шт";
        report += `- ${meta[k].label} ${taken} (залишок: ${stock} ${unit})\n`;
    }

    report += "\n--- ОСТАННІ ПОДІЇ ТА ТРИГЕРИ ---\n";
    const recent = (AppState.events || []).filter(e => e && !e.voided).slice(-15).reverse();
    recent.forEach(evt => {
        report += `[${new Date(evt.occurred_at).toLocaleString("uk-UA")}] ${evt.type} | ${JSON.stringify(evt.payload || {})}\n`;
    });

    const filename = `medical_report_${window.todayKey()}.txt`;
    window.saveFileToDownloads(filename, "text/plain;charset=utf-8", report, false);
};

let onboardingCurrentStep = 1;

window.wizGoToStep = (step) => {
    const s = Math.max(1, Math.min(3, Number(step) || 1));
    onboardingCurrentStep = s;
    for (let i = 1; i <= 3; i++) {
        const pane = document.getElementById(`wizStepPane${i}`);
        if (pane) pane.style.display = i === s ? "flex" : "none";
        const pill = document.querySelector(`[data-wiz-pill="${i}"]`);
        if (pill) {
            pill.classList.toggle("active", i === s);
            pill.classList.toggle("done", i < s);
        }
    }
    const prevBtn = document.getElementById("wizPrevBtn");
    const nextBtn = document.getElementById("wizNextBtn");
    const finBtn = document.getElementById("wizFinishBtn");
    if (prevBtn) prevBtn.style.display = s > 1 ? "block" : "none";
    if (nextBtn) nextBtn.style.display = s < 3 ? "block" : "none";
    if (finBtn) finBtn.style.display = s === 3 ? "block" : "none";
};

window.wizNextStep = () => {
    if (onboardingCurrentStep === 2 && AppState.dossier) {
        const hEl = document.getElementById("wizHeightInput");
        const wEl = document.getElementById("wizWeightInput");
        const gEl = document.getElementById("wizGoalSelect");
        const wnEl = document.getElementById("wizWaterNormInput");
        if (hEl) AppState.dossier.height = hEl.value.trim();
        if (wEl) AppState.dossier.weight = wEl.value.trim();
        if (gEl) AppState.dossier.goal = gEl.value || "maintenance";
        if (wnEl && safeParseInt(wnEl.value, 0) >= 500) AppState.dossier.waterNorm = safeParseInt(wnEl.value, 3000);
    }
    window.wizGoToStep(onboardingCurrentStep + 1);
};

window.wizPrevStep = () => {
    window.wizGoToStep(onboardingCurrentStep - 1);
};

window.openOnboardingWizard = (force = false) => {
    if (!VaultSession.unlocked) return;
    if (!force && (AppState.onboardingDone || VaultSession.slot !== 0)) return;
    if (window.TankI18n) {
        window.TankI18n.applyToDom();
    }
    const d = AppState.dossier || {};
    const hEl = document.getElementById("wizHeightInput");
    const wEl = document.getElementById("wizWeightInput");
    const gEl = document.getElementById("wizGoalSelect");
    const wnEl = document.getElementById("wizWaterNormInput");
    const privEl = document.getElementById("wizHidePrivateCheck");
    const pushEl = document.getElementById("wizCoachPushCheck");
    if (hEl) hEl.value = d.height || "";
    if (wEl) wEl.value = d.weight || "";
    if (gEl) gEl.value = d.goal || "maintenance";
    if (wnEl) wnEl.value = d.waterNorm || 3000;
    if (privEl) privEl.checked = Boolean(AppState.privacy?.hideDossierPrivateFromAi);
    if (pushEl) pushEl.checked = Boolean(AppState.coachPush?.enabled);

    const offlineStarter = window.TankCities ? window.TankCities.searchOffline("") : [];
    lastOfflineCityMatches = offlineStarter;
    renderCitySearchResults("wizCitySearchResults", offlineStarter, "🌍 Популярные города (или введи свой сверху)");
    window.updateActiveCityHints();
    window.wizGoToStep(1);
    const modal = document.getElementById("onboardingWizardModal");
    if (modal) modal.classList.add("open");
};

window.maybeOpenOnboardingWizard = (force = false) => {
    if (!VaultSession.unlocked) return;
    if (VaultSession.slot !== 0) return;
    if (force || !AppState.onboardingDone) {
        window.openOnboardingWizard(true);
    }
};

window.completeOnboardingWizard = (skipped = false) => {
    if (!VaultSession.unlocked) return;
    if (!skipped) {
        if (!AppState.dossier) AppState.dossier = {};
        const hEl = document.getElementById("wizHeightInput");
        const wEl = document.getElementById("wizWeightInput");
        const gEl = document.getElementById("wizGoalSelect");
        const wnEl = document.getElementById("wizWaterNormInput");
        const privEl = document.getElementById("wizHidePrivateCheck");
        const pushEl = document.getElementById("wizCoachPushCheck");

        const prevWeight = String(AppState.dossier.weight || "").trim();
        const nextWeight = wEl ? wEl.value.trim() : prevWeight;
        if (hEl) AppState.dossier.height = hEl.value.trim();
        AppState.dossier.weight = nextWeight;
        if (gEl) AppState.dossier.goal = gEl.value || "maintenance";
        if (wnEl) AppState.dossier.waterNorm = Math.max(500, safeParseInt(wnEl.value, 3000));

        const parsedW = parseFloat(nextWeight.replace(",", "."));
        if (nextWeight && nextWeight !== prevWeight && Number.isFinite(parsedW) && parsedW >= 30 && parsedW <= 250) {
            window.logEvent("weight", { weightKg: Math.round(parsedW * 10) / 10, source: "wizard" });
        }
        if (!AppState.privacy) AppState.privacy = {};
        if (privEl) AppState.privacy.hideDossierPrivateFromAi = Boolean(privEl.checked);
        if (!AppState.coachPush) AppState.coachPush = {};
        if (pushEl) AppState.coachPush.enabled = Boolean(pushEl.checked);
    }

    AppState.onboardingDone = true;
    const modal = document.getElementById("onboardingWizardModal");
    if (modal) modal.classList.remove("open");

    if (window.loadDossierUI) window.loadDossierUI();
    if (window.updateFoodUI) window.updateFoodUI();
    if (window.syncWaterFromNative) window.syncWaterFromNative(true);
    if (window.loadSecurityPrivacyUI) window.loadSecurityPrivacyUI();
    if (window.loadCoachPushSettingsUI) window.loadCoachPushSettingsUI();
    if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
    if (window.flushVaultNow) window.flushVaultNow(); else saveUIState();

    window.refreshAirAlerts(true);
    window.refreshWeather(true);
    showToast(skipped ? "🧭 Мастер пропущен (можно открыть в ⚙️ Настройках)" : "✅ Стартовая настройка завершена!");
};

window.SHIZUKU_UID2000_CMDS = [
    { label: "whitelist Doze (+com.veinytank.app)", cmd: "dumpsys deviceidle whitelist +com.veinytank.app" },
    { label: "exact alarm (SCHEDULE_EXACT_ALARM)", cmd: "appops set com.veinytank.app SCHEDULE_EXACT_ALARM allow" },
    { label: "фон HyperOS (RUN_ANY_IN_BACKGROUND)", cmd: "cmd appops set com.veinytank.app RUN_ANY_IN_BACKGROUND allow" },
    { label: "звонок (USE_FULL_SCREEN_INTENT)", cmd: "cmd appops set com.veinytank.app USE_FULL_SCREEN_INTENT allow" },
    { label: "поверх окон (SYSTEM_ALERT_WINDOW)", cmd: "cmd appops set com.veinytank.app SYSTEM_ALERT_WINDOW allow" }
];

window.HELP_TOPICS = {
    blackout: {
        title: "⚡ График света",
        body: "Вставь текст от @ChernigivOEbot или Облэнерго (или отправь в «Дневник» через «Поделиться» в Telegram).\n\n• Разбор полностью без интернета (0 токенов), лишние строки меню убираются сами.\n• Исходный текст хранится в сейфе до кнопки «Очистить».\n• Напоминания об отключении ставятся автоматически за 60 мин и за 30 мин.\n• В 12:00 дня окно обновляется для подсказок."
    },
    daily_comment: {
        title: "📝 Мой коммент и этапы дня",
        body: "Пиши или диктуй 🎤 своими словами: во сколько проснулся, зарядка + Микулин 120, Джефф (суглобы + сколиоз; пресс опционально), Мориарти (круги/раунды), коллаген + Вит C, душ 20м или тренировка.\n\n• Вика понимает живой текст и сама считает интервалы.\n• Переключатель «Экономить токены» пропускает повторные напоминания по уже выполненным этапам."
    },
    briefing: {
        title: "🎙️ Экспресс-брифинг Вики",
        body: "Быстрая сводка под выбранный сценарий дня:\n• «Озвучить (0 ток.)» — собирает данные локально (сон, свет, ЦНС, план дня) и сразу читает вслух без траты лимитов.\n• «Умный брифинг» — живой разбор из выбранного провайдера.\n• «В звонок» — открывает экран входящего вызова от Вики с этим текстом."
    },
    meteo: {
        title: "🌦 Погода, солнце и бури",
        body: "Сводка погоды, солнечной активности (Open-Meteo, автообновление раз в час) и магнитных бурь (NOAA SWPC).\n\nНормы давления (мм рт. ст.):\n• < 740 — очень низкое\n• 740–747 — пониженное\n• 748–765 — норма (белый)\n• 766–774 — повышенное\n• ≥ 775 — очень высокое\n\nШкала УФ-индекса ВОЗ (и SPF):\n• 0 — ночь (серый, SPF не нужен)\n• 0.1–2.9 — норма (белый): зима/дом без SPF, у окна или со снегом — SPF 20–30\n• 3.0–5.9 — умеренный (жёлтый): SPF 30\n• 6.0–7.9 — высокий (оранжевый): SPF 30–50\n• ≥ 8.0 — очень высокий (красный/малиновый): SPF 50+\n\nПро окно: обычное стекло режет UVB (ожоги), но пропускает большую часть UVA (старение и пигментация). На теневой стороне зимой без прямого солнца доза минимальна."
    },
    cns: {
        title: "🔋 Ресурс ЦНС и Триггеры",
        body: "Стартовый балл считается по сну и нагрузке. Нажатие на триггер стресса (сирена, недосып и т.д.) снижает текущий ресурс ЦНС.\n\nЕсли ЦНС ≤ 20 — в тренировках автоматически включается щадящий режим.\nНажатие на настроение фиксируется с точным временем и сразу видно Вике."
    },
    dossier_main: {
        title: "🗃 Личное Досье и Текст",
        body: "Все поля, диагнозы, аллергии и большое текстовое досье шифруются локально на телефоне (AES-256-GCM).\n\nЭти данные используются для расчёта КБЖУ, нормы воды, мед. отчёта .txt и подсказок помощника (учитывается скрытие личных полей в Настройках)."
    },
    dossier_avatar: {
        title: "👤 Аватарка и Внешность",
        body: "Аватар отображается в твоих сообщениях в чате с Викой. Можно выбрать кадр из твоей личной закрытой галереи в 1 клик.\n\nОписание внешности и целей помогает точнее комментировать форму и прогресс (если включена передача образа в Настройках)."
    },
    dossier_rewards: {
        title: "🎭 Мотивация от Вики (18+)",
        body: "Фото и видео (до 64 МБ) шифруются локально на телефоне и НИКОГДА не уходят в облако (0 байт медиа наружу).\n\n• В шторке фото и обложка видео вписываются целиком в 16:9 без обрезки. На видео виден значок ▶ ВИДЕО — тап открывает полный просмотр.\n• Галочка «Передавать только название/подпись» даёт текстовой модели лишь подпись, без самих фото и видео."
    },
    dossier_gallery: {
        title: "📸 Личная закрытая галерея",
        body: "Фото в категориях «Моё», «Форма» и «Блюда» хранятся строго локально в зашифрованном контейнере (без метаданных EXIF, скрыты от системной галереи).\n\nПоддерживаются проверка целостности, склейка «До → После» и оффлайн-оценка осанки."
    },
    nutrition_smart: {
        title: "🍗 Гибридный ввод и Кастрюли",
        body: "• Текстовый и голосовой ввод считает бутерброды, крупы, мясо, молочку и фрукты без интернета (0 токенов).\n• «МЕГА-ВАРКА (Кастрюля)» считает калорийность и КБЖУ всей кастрюли по сырым ингредиентам и списывает съеденные граммы."
    },
    water: {
        title: "💧 Вода (мл)",
        body: "• Указывай реальный объём в миллилитрах или пользуйся кнопками +250 / +500 мл.\n• Напоминания распределяют остаток цели ровно по дню и снижают объём вечером после 21:00 для спокойного сна."
    },
    sleep_mood: {
        title: "🎭 Настроение, Аналитика и Логи",
        body: "• Настроение фиксируется с точным временем и сразу учитывается в ответах.\n• Дневная лента собирает воду, еду, добавки, кофеин, сон и тренировки."
    },
    workout: {
        title: "🏋️ Таймер, Щадящий режим и Плечи",
        body: "• Таймер работает без сдвигов времени и даёт мягкий сигнал в конце подхода.\n• На жимах и отжиманиях держи локти под ~45° к корпусу для защиты плечевых суставов.\n• При ресурсе ЦНС ≤ 20/100 автоматически включается щадящий режим.",
        hideCopy: true
    },
    biometrics: {
        title: "🧬 Тест реакции",
        body: "Тест скорости реакции: 5 замеров в окне браузера или в нативном окне с точной синхронизацией экрана.\n\nЖми мгновенно при появлении красного сигнала. Личная норма формируется после 3+ полных серий."
    },
    stegano: {
        title: "🧱 Единый бэкап (Проводник / Proton / MEGA / ПК)",
        body: "Один зашифрованный архив со всем сразу: досье, подписи, фото, награды, видео, голосовые клипы, все ключи, пул моделей, логи и расписание звонков.\n\n• Папка по умолчанию в Проводнике: Download/БЕКАП ИНФЫ ТАНКА (файл calc_backup_....bak).\n• Кнопка «☁️ Бэкап в Proton» шифрует файл и отправляет в Proton Drive (или выбор облака).\n• Для восстановления из Proton Drive можно выбрать файл напрямую через «Из облака / приложения» или скачать его в Загрузки и забрать из Проводника."
    },
    settings_keys: {
        title: "🤖 Ключи и модели",
        body: "Все ключи хранятся ТОЛЬКО в зашифрованном сейфе и очищаются из оперативной памяти при блокировке.\n\n• Отдельные ключи и глубина рассуждений задаются для Тренера и для Разбора еды.\n• Запасные ключи #2 подключаются автоматически при лимите (429).\n• Выбранное полное имя модели всегда показано полностью под списком."
    },
    ai_reserve: {
        title: "🛰 Резервные провайдеры",
        body: "Быстрый резерв на случай лимитов основного сервиса:\n1) Выбери провайдера → 2) Выбери модель → 3) Нажми «📋 Вставить» для ключа.\n\n• Адрес и код модели подставляются автоматически.\n• Groq работает только для текста и речи (фото не поддерживает)."
    },
    ai_pool: {
        title: "🌐 Пул провайдеров (по очереди)",
        body: "Простой выбор сверху вниз: 1) Провайдер → 2) Роль → 3) Глубина рассуждений → 4) Модель (полное название видно ниже) → Вставить ключ.\n\n• Для звонка лучше всего подходят быстрые модели NVIDIA и Cloudflare.\n• OVHcloud и локальный Termux работают без обязательного ключа."
    },
    shizuku_cmds: {
        title: "🛠 Настройки телефона и Звук",
        body: "💡 Про звук: для уведомлений света и для Вики назначены разные сигналы.\n\nКоманды для Shizuku / ADB (UID 2000) на Redmi 13C (HyperOS 2.0), чтобы напоминания и звонок не блокировались системой — нажми на команду для копирования:",
        showShizukuCmds: true
    },
    photo_food: {
        title: "📷 Разбор еды · Вика",
        body: "• Сфоткай тарелку или выбери фото из галереи — Вика оценит граммовку, белки, жиры, углеводы и скрытые жиры.\n• Сразу под результатом есть кнопка «✅ Записать в БЖУ» — калории и граммы сразу попадут в дневник.\n• Кнопка «💬 Чат по фото» открывает единый полноэкранный чат с фото без обрезки."
    },
    photo_chat: {
        title: "💬 Единый полноэкранный чат",
        body: "• Все разборы, фото и уточнения открываются в большом полноэкранном чате — картинки видны целиком без обрезки.\n• Можно писать, надиктовывать 🎤 Голос или уточнять детали («там ещё ложка масла», «съел половину»).\n• Кнопка 🧹 чистит только переписку, не трогая уже записанные в БЖУ блюда."
    },
    chat: {
        title: "💬 Чат с Викой · Тренером",
        body: "• Укажи ключ в ⚙️ Настройки — активная модель видна сверху.\n• Пиши, диктуй 🎤 или прикрепляй фото 📷 (картинки открываются целиком без обрезки).\n• Быстрые кнопки «Блэкаут-план», «ЦНС», «Добор БЖУ» и «Ответ вслух» сразу берут живые данные из твоего сейфа."
    },
    vika_call: {
        title: "📞 Звонок от Вики",
        body: "Входящий полноэкранный вызов поверх блокировки с живым голосовым диалогом и сохранением стенограммы в чат.\n\n• В каждом слоте расписания можно задать свой режим: Авто, ИИ или Оффлайн.\n• Голос: Gemini TTS → автоматический переход на голос Android при лимите → .ogg / оффлайн-фразы.\n• Видео (2 слота): приветствие (1 раз при ответе), затем луп или фото с липсинком."
    },
    privacy_lock: {
        title: "🛡 Приватность и блокировка",
        body: "• Запрет скриншотов работает ТОЛЬКО пока открыт сейф. На экране калькулятора экран всегда обычный.\n• Чистый фасад скрывает подсказку быстрого кода и переключатель языка на калькуляторе."
    },
    pro_privacy: {
        title: "🔌 Приватность интеграций",
        body: "Все логи, фото и токены шифруются локально (AES-256-GCM) и никуда не отправляются без твоего прямого запроса.\n\nПри блокировке доменов можно указать свой адрес NextDNS в настройках."
    },
    vault_storage: {
        title: "🗄 Хранилище и память",
        body: "Данные сжимаются и шифруются внутри контейнера 2 МБ. При росте базы регулярно сохраняй единый бэкап .tankmon.\n\nКонтроль памяти помогает держать расход кэша в норме на устройствах с 4 ГБ ОЗУ."
    },
    security_codes: {
        title: "🛡 Дополнительные коды входа",
        body: "Поддерживаются числовые коды и формулы калькулятора (4–24 символа, например 93+93+93+=).\n\n• Коды не должны совпадать или пересекаться с основным кодом.\n• Второй контур открывает отдельный чистый дневник.\n• Код экстренного сброса стирает основной контур и открывает второй.\n• Быстрый код открывает помощь без входа в сейф."
    }
};

window._lastHelpTopicText = "";

window.copyHelpTopicText = () => {
    const txt = String(window._lastHelpTopicText || "").trim();
    if (!txt) return;
    if (window.AndroidBridge && window.AndroidBridge.copyTextToClipboard) {
        window.AndroidBridge.copyTextToClipboard(txt);
    } else if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(txt).catch(() => {});
    }
    showToast("📋 Справка скопирована в буфер!");
};

window.copyAllShizukuCmds = () => {
    const all = (window.SHIZUKU_UID2000_CMDS || []).map(x => x.cmd).join("\n");
    if (!all) return;
    if (window.copyShizukuCmd) {
        window.copyShizukuCmd(all);
    } else if (window.AndroidBridge && window.AndroidBridge.copyTextToClipboard) {
        window.AndroidBridge.copyTextToClipboard(all);
        showToast("📋 Все 5 команд скопированы!");
    }
};

window.openHelpTopic = (topicKey) => {
    const topic = window.HELP_TOPICS?.[topicKey];
    if (!topic || !window.openAppModal) return;
    const cmdList = topic.showShizukuCmds ? (window.SHIZUKU_UID2000_CMDS || []) : [];
    const cmdTextBlock = cmdList.length > 0
        ? "\n\n" + cmdList.map(c => c.cmd).join("\n")
        : "";
    window._lastHelpTopicText = `${topic.title}\n\n${topic.body}${cmdTextBlock}`;

    const cmdsHtml = cmdList.length > 0 ? `
        <div class="help-code-list">
            ${cmdList.map((c, idx) => `<button type="button" class="help-code-btn" data-shizuku-idx="${idx}">📋 ${escapeHtml(c.label)}:<br>${escapeHtml(c.cmd)}</button>`).join("")}
            <button type="button" class="btn btn-primary btn-sm mt-1" onclick="copyAllShizukuCmds()">📋 Копировать все 5 команд сразу</button>
        </div>
    ` : "";

    const footerHtml = topic.hideCopy
        ? `<button type="button" class="btn btn-primary btn-sm mt-1" onclick="closeAppModal()">Понятно</button>`
        : `<div class="grid-2 gap-2 mt-1">
                <button type="button" class="btn btn-outline btn-sm" onclick="copyHelpTopicText()">📋 Копировать</button>
                <button type="button" class="btn btn-primary btn-sm" onclick="closeAppModal()">Понятно</button>
            </div>`;
    window.openAppModal(topic.title, `
        <div class="flex-col gap-2" style="padding-bottom:calc(16px + env(safe-area-inset-bottom, 0px));">
            <div class="help-modal-text">${escapeHtml(topic.body)}</div>
            ${cmdsHtml}
            ${footerHtml}
        </div>
    `);
    if (cmdList.length > 0) {
        document.querySelectorAll("#appModalBody [data-shizuku-idx]").forEach(btn => {
            btn.addEventListener("click", () => {
                const idx = safeParseInt(btn.dataset.shizukuIdx, -1);
                if (idx >= 0 && cmdList[idx] && window.copyShizukuCmd) {
                    window.copyShizukuCmd(cmdList[idx].cmd);
                }
            });
        });
    }
};

window.autoGrowDailyComment = (el) => {
    if (!el) return;
    el.style.height = "auto";
    const nextH = Math.max(114, Math.min(260, Number(el.scrollHeight) || 114));
    el.style.height = `${nextH}px`;
};

window.verifyDomContract = () => {
    const requiredIds = [
        "loginOverlay", "vaultSetupContainer", "calcModeContainer", "calcDisplay",
        "batteryStatus", "airAlertStatus", "weatherStatus",
        "module-dashboard", "module-dossier", "module-nutrition", "module-photographer",
        "module-water", "module-sleep", "module-workout", "module-biometrics",
        "module-pharma", "module-chat", "module-stegano", "module-settings", "module-sos",
        "cnsChart", "pvtButton", "suppsContainer", "chatHistory", "chatSendBtn",
        "btnVoiceFood", "btnVoicePhoto", "btnVoicePhotoNote", "btnVoiceDossier", "btnVoiceChat", "todayWaterLog",
        "statsDaySelect", "dailyStatsSummary", "dailyStatsTimeline",
        "dashMoodChips", "cnsMoodChips", "hidePrivateDossierFromAi",
        "photoPreviewImg", "photoResultCard", "photoManualNoteInput", "dossierFullText",
        "trainerModelSelect", "visionModelSelect", "appVersionBadge",
        "settingFlagSecure", "settingStealthFacade", "settingBgAutoLock", "meteoDetailBox", "solarDetailBox", "uvStatusBadge", "geomagDetailBox", "kpStatusBadge", "airQualityBadge", "airQualityDetailBox", "smartComfortDetailBox", "vikaWaterQuipBox",
        "calcExprSub", "keyRingRamBadge",
        "visionStyleSelect", "trainerStyleSelect", "settingsAiStyleSelect", "settingsLangSelect",
        "squatPlanTextarea", "weeklyWorkoutTextarea", "coachPushEnabledToggle",
        "coachScheduleModeSelect", "chatPhotoAttachBar", "btnPhotoChat",
        "squatPlanCard", "btnLogSquatDone",
        "blackoutStatusBadge", "blackoutCard", "blackoutDetailBox",
        "proIntegrationsDetails", "automationCapabilitiesBox", "macrosListContainer",
        "citySearchInput", "citySearchResults", "onboardingWizardModal",
        "aiPoolListBox", "vikaCallCard", "btnPhotoCheckLiteChat", "galleryPostureResultBox",
        "dossierWaist", "dossierChest", "dossierBiceps", "btnAutoCalcWaterNorm", "btnOpenOfflineDigests",
        "photoSessionLogBox", "photoFollowUpInput", "sleepBedTime", "sleepWakeTime", "workoutOverloadHintBox",
        "cafDrinkType", "cafDrinkCalcPreview", "stegoVaultUsageHint",
        "aiPoolCloudflareAccountId", "btnTogglePotConstructor",
        "vikaLiveDialogueToggle", "vikaAutoListenToggle", "vikaSttModeSelect",
        "vikaVoiceOutputModeSelect", "vikaGeminiVoiceSelect", "vikaVoiceQuotaStatusBox",
        "apkIntegrityStatusBox", "setupRealPinConfirm",
        "settingSecurityCodesCard",
        "secCodesRealPinInput", "secCodesDecoyInput", "secCodesPanicInput", "secCodesSosInput",
        "btnSaveSecurityCodes", "secCodeTestInput", "btnTestSecurityCode",
        "ramAuditCard", "ramAuditStatusBox", "ramAuditPressureBadge", "btnRefreshRamAudit", "btnTrimRamNow",
        "btnLaunchNativePvt", "btnRun4GbStressTest", "ramStressResultBox",
        "briefingCard", "briefingStatusBadge", "briefingModeSelect", "briefingAutoSpeakToggle",
        "briefingPreviewBox", "btnSpeakOfflineBrief", "btnGenerateAiBrief", "btnCallWithBriefing",
        "btnStopBriefSpeech", "chatAiExclusivesBar",
        "phaseEngineCard", "phaseEngineNowBox", "phaseEnginePassportList", "vikaSlotsCountBadge",
        "aiPoolProviderSelect", "aiPoolRolePresetSelect", "aiPoolModelSelect", "aiPoolThinkingSelect",
        "trainerReserveProviderSelect", "trainerReserveModelSelect",
        "visionReserveProviderSelect", "visionReserveModelSelect",
        "monolithPassInput", "btnExportMonolith", "btnImportMonolith", "btnBackupProton", "btnShareMonolith", "monolithStatusBox"
    ];
    const missing = requiredIds.filter(id => !document.getElementById(id));
    if (missing.length > 0) {
        console.error("DOM contract missing IDs:", missing);
    }
    const requiredFns = [
        "lockToStealth", "calcBackspace", "calcToggleSign", "applyStealthFacadeAppearance",
        "saveDossier", "autoCalcWaterNormFromWeight", "analyzePhotographerTextNote", "runGlobalNetworkDiagnosticsUI",
        "updateSecurityPrivacySettings", "refreshEnvironmentTelemetry", "saveWorkoutPlan",
        "updateCoachPushSettingsUI", "refreshBlackoutUI", "ingestBlackoutTextUI", "refreshAutomationStatusUI",
        "searchCitiesUI", "openOnboardingWizard", "exportKeylessPresetUI", "exportGalleryTankgalUI",
        "exportMonolithBackupUI", "importMonolithBackupUI", "openMonolithSaveChoiceUI", "openMonolithRestoreChoiceUI",
        "shareMonolithBackupUI", "importMonolithBackupFromAppUI", "markVaultDirty",
        "saveAiPoolProfileUI", "loadVikaCallUI", "runPhotoCheckLiteUI", "analyzePhotoPoseOfflineUI",
        "recalcSleepHoursFromTimes", "addBeverageCaffeineUI", "openSavedWeeklyDigestsModalUI", "askPhotographerFollowUpUI",
        "toggleActivePotConstructorUI", "onAiPoolCloudflareAccountChanged",
        "resetVikaGeminiCooldownUI", "requestVikaMicPermUI",
        "refreshApkIntegrityUI", "pinApkSignatureBaselineUI",
        "clearCalcKeyRing", "loadSecurityCodesSettingsUI", "saveSecurityCodesFromSettingsUI",
        "testSecurityCodeFromSettingsUI",
        "refreshRamAuditUI", "runRamCleanupUI", "onNativeLowMemoryTrim",
        "launchNativePvtUI", "run4GbStressTestUI",
        "onVikaSpeechStateChanged", "stopVikaSpeechUI", "toggleSpeakTextCascadeUI",
        "renderLastBriefingUI", "generateLocalBriefingUI", "generateAiBriefingUI",
        "triggerBriefingCallUI", "runChatExclusiveFeatureUI", "logJeffComplexDoneUI",
        "renderPhaseEngineCardUI", "applyPhaseEngineCallSlotsUI", "triggerPhaseEngineCallNowUI",
        "addVikaCallSlotUI", "removeVikaCallSlotUI",
        "openHelpTopic", "copyHelpTopicText", "copyAllShizukuCmds", "autoGrowDailyComment",
        "pasteInputFromClipboardUI", "onAiPoolRoleChanged", "onAiPoolModelSelectChanged",
        "onAiPoolThinkingChanged", "onReserveProviderChanged", "onReserveModelChanged",
        "calcScientificWaterNormUI", "onWaterReminderConfigChanged", "testWaterSipPingUI",
        "hydrateWaterHydrationUI", "syncWaterHydrationToNative",
        "onDossierBloodPresetChanged", "onCustomExPresetChanged",
        "onVikaTestPhrasePresetChanged", "onTermuxScriptPresetChanged"
    ];
    const missingFns = requiredFns.filter(fn => typeof window[fn] !== "function");
    if (missingFns.length > 0) {
        console.error("JS contract missing functions:", missingFns);
    }
};

window.onDossierBloodPresetChanged = (val) => {
    const inp = document.getElementById("dossierBlood");
    if (!inp) return;
    if (val === "__custom__") {
        inp.style.display = "block";
        inp.focus();
        return;
    }
    inp.style.display = "none";
    inp.value = val || "";
    if (window.saveDossier) window.saveDossier();
};

window.onCustomExPresetChanged = (val) => {
    if (!val) return;
    const parts = String(val).split("|");
    const nameEl = document.getElementById("customExName");
    const setsEl = document.getElementById("customExSets");
    const repsEl = document.getElementById("customExReps");
    if (nameEl) nameEl.value = parts[0] || "";
    if (setsEl && parts[1]) setsEl.value = parts[1];
    if (repsEl && parts[2]) repsEl.value = parts[2];
};

window.onVikaTestPhrasePresetChanged = (val) => {
    const inp = document.getElementById("vikaTestPhraseInput");
    if (inp && val) inp.value = val;
};

window.onTermuxScriptPresetChanged = (val) => {
    if (!val) return;
    const [path, args] = String(val).split("|");
    const pathEl = document.getElementById("termuxScriptPathInput");
    const argsEl = document.getElementById("termuxScriptArgsInput");
    if (pathEl && path) pathEl.value = path;
    if (argsEl) argsEl.value = args || "";
};

let _liveHeaderClockTimer = null;

window.updateLiveHeaderClock = () => {
    const el = document.getElementById("liveHeaderClock");
    if (!el) return;
    const now = new Date();
    const tz = String(AppState?.location?.timezone || "").trim();
    let timeText = "";
    let fullText = "";
    try {
        const timeOpts = { hour: "2-digit", minute: "2-digit", hour12: false };
        const fullOpts = { weekday: "short", day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: false };
        if (tz) {
            timeOpts.timeZone = tz;
            fullOpts.timeZone = tz;
        }
        timeText = now.toLocaleTimeString("ru-RU", timeOpts);
        fullText = now.toLocaleString("ru-RU", fullOpts) + (tz ? ` (${tz})` : "");
    } catch (_) {
        timeText = now.toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit", hour12: false });
        fullText = now.toLocaleString("ru-RU");
    }
    el.textContent = timeText;
    el.title = fullText;
};

let _headerManualCompact = null;

window.setHeaderCompactUI = (isCompact) => {
    const compact = Boolean(isCompact) && !document.body.classList.contains("chat-immersive-mode");
    document.body.classList.toggle("header-compact", compact);
    const btn = document.getElementById("btnToggleHeaderStatus");
    if (btn) {
        btn.textContent = compact ? "▾" : "▴";
        btn.setAttribute("aria-expanded", compact ? "false" : "true");
    }
};

window.toggleHeaderStatusBarUI = () => {
    const next = !document.body.classList.contains("header-compact");
    _headerManualCompact = next;
    window.setHeaderCompactUI(next);
};

window.syncHeaderCompactForScroll = () => {
    if (document.body.classList.contains("chat-immersive-mode")) {
        document.body.classList.remove("header-compact");
        return;
    }
    const mainEl = document.getElementById("mainContent");
    const y = mainEl ? mainEl.scrollTop : 0;
    if (_headerManualCompact === true) {
        window.setHeaderCompactUI(true);
        return;
    }
    if (y > 44) {
        window.setHeaderCompactUI(true);
    } else if (y < 12) {
        _headerManualCompact = null;
        window.setHeaderCompactUI(false);
    }
};

function bindHeaderScrollCollapse() {
    const mainEl = document.getElementById("mainContent");
    if (!mainEl || mainEl.dataset.boundHeaderCollapse) return;
    mainEl.dataset.boundHeaderCollapse = "1";
    mainEl.addEventListener("scroll", () => {
        if (document.body.classList.contains("chat-immersive-mode")) return;
        const y = mainEl.scrollTop;
        if (_headerManualCompact === true && y < 6) {
            _headerManualCompact = null;
        }
        if (y > 44) {
            window.setHeaderCompactUI(true);
        } else if (y < 12 && _headerManualCompact !== true) {
            window.setHeaderCompactUI(false);
        }
    }, { passive: true });
}

window.startLiveHeaderClock = () => {
    window.updateLiveHeaderClock();
    if (_liveHeaderClockTimer) return;
    _liveHeaderClockTimer = setInterval(() => {
        if (!document.hidden) window.updateLiveHeaderClock();
    }, 15000);
};

document.addEventListener("DOMContentLoaded", () => {
    window.verifyDomContract();
    bindHeaderScrollCollapse();
    if (window.startLiveHeaderClock) window.startLiveHeaderClock();
    if (window.initStealthGate) window.initStealthGate();
});
