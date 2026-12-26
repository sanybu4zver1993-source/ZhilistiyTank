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

    // Общая рамка потолка (+34 см), турника SAB (215 см + 2 внутренние ручки 17 см) и устойчивого стула.
    function sabBarAndChairChrome(showChair = true) {
        return `
            <line x1="8" y1="9" x2="232" y2="9" stroke="#475569" stroke-width="2" stroke-dasharray="5 4"/>
            <text x="12" y="19" fill="#64748b" font-size="8.5" font-weight="700">Потолок (+34 см запас)</text>
            <rect x="26" y="30" width="188" height="7" rx="3.5" fill="#38bdf8"/>
            <rect x="98" y="30" width="7" height="16" rx="3" fill="#0ea5e9"/>
            <rect x="135" y="30" width="7" height="16" rx="3" fill="#0ea5e9"/>
            <line x1="20" y1="128" x2="220" y2="128" stroke="#334155" stroke-width="2"/>
            ${showChair ? `
                <rect x="138" y="96" width="52" height="7" rx="2" fill="#94a3b8"/>
                <line x1="145" y1="103" x2="145" y2="128" stroke="#64748b" stroke-width="3.5"/>
                <line x1="183" y1="103" x2="183" y2="128" stroke="#64748b" stroke-width="3.5"/>
                <text x="150" y="119" fill="#cbd5e1" font-size="8.5" font-weight="700">СТУЛ</text>
            ` : ""}
        `;
    }

    // Наглядные 2-фазные SVG-анимации: «ЗАМРИ И ДЕРЖИ» -> «МЕДЛЕННО ВНИЗ»
    function buildInlineSvg(svgKey) {
        switch (svgKey) {
            case "kav_pos_1_top":
                return `<svg viewBox="0 0 240 152" class="sab-svg" role="img" aria-label="Позиция 1: подбородок над трубой со стулом">
                    ${sabBarAndChairChrome(true)}
                    <g class="sab-phase-move-1">
                        <!-- Голова над трубой -->
                        <circle cx="120" cy="24" r="9.5" fill="#f1f5f9" stroke="#38bdf8" stroke-width="1.5"/>
                        <!-- Руки согнуты, кисти на 2 внутренних ручках -->
                        <path d="M104 42 L94 46 L101 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <path d="M136 42 L146 46 L139 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <!-- Плечи/лопатки/корпус -->
                        <line x1="103" y1="42" x2="137" y2="42" stroke="#22c55e" stroke-width="6" stroke-linecap="round"/>
                        <line x1="120" y1="42" x2="120" y2="78" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                        <!-- Ноги чуть вперёд, носочек на стуле -->
                        <path d="M120 78 L142 86 L154 96" fill="none" stroke="#38bdf8" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
                        <path d="M118 78 L112 104 L106 122" fill="none" stroke="#7dd3fc" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                    </g>
                    <!-- Стрелка медленно вниз -->
                    <line x1="36" y1="42" x2="36" y2="86" stroke="#f59e0b" stroke-width="3" class="sab-arrow-down"/>
                    <polygon points="31,82 41,82 36,92" fill="#f59e0b" class="sab-arrow-down"/>
                    <g class="sab-phase-label-hold">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#14532d"/>
                        <text x="120" y="145" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="800">ФАЗА 1: ЗАМРИ И ДЕРЖИ (носочек на стуле)</text>
                    </g>
                    <g class="sab-phase-label-down">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#78350f"/>
                        <text x="120" y="145" text-anchor="middle" fill="#fcd34d" font-size="9.5" font-weight="800">ФАЗА 2: МЕДЛЕННО ВНИЗ (4–5 сек)</text>
                    </g>
                </svg>`;
            case "kav_pos_2_crown":
                return `<svg viewBox="0 0 240 152" class="sab-svg" role="img" aria-label="Позиция 2: темя снизу у трубы">
                    ${sabBarAndChairChrome(true)}
                    <g class="sab-phase-move-2">
                        <!-- Темя прямо под трубой -->
                        <circle cx="120" cy="48" r="9.5" fill="#f1f5f9" stroke="#38bdf8" stroke-width="1.5"/>
                        <path d="M103 62 L92 52 L101 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <path d="M137 62 L148 52 L139 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <line x1="103" y1="62" x2="137" y2="62" stroke="#22c55e" stroke-width="6" stroke-linecap="round"/>
                        <line x1="120" y1="62" x2="120" y2="92" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                        <path d="M120 92 L146 95 L158 96" fill="none" stroke="#38bdf8" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
                        <path d="M118 92 L108 112 L102 125" fill="none" stroke="#7dd3fc" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <line x1="36" y1="48" x2="36" y2="88" stroke="#f59e0b" stroke-width="3" class="sab-arrow-down"/>
                    <polygon points="31,84 41,84 36,94" fill="#f59e0b" class="sab-arrow-down"/>
                    <g class="sab-phase-label-hold">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#14532d"/>
                        <text x="120" y="145" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="800">ФАЗА 1: ТЕМЯ У ТРУБЫ — ЗАМРИ</text>
                    </g>
                    <g class="sab-phase-label-down">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#78350f"/>
                        <text x="120" y="145" text-anchor="middle" fill="#fcd34d" font-size="9.5" font-weight="800">ФАЗА 2: ПЛАВНО ВНИЗ, НЕ ПАДАЙ</text>
                    </g>
                </svg>`;
            case "kav_pos_3_mid":
                return `<svg viewBox="0 0 240 152" class="sab-svg" role="img" aria-label="Позиция 3: середина, локти слегка согнуты">
                    ${sabBarAndChairChrome(true)}
                    <g class="sab-phase-move-3">
                        <circle cx="120" cy="60" r="9.5" fill="#f1f5f9" stroke="#f59e0b" stroke-width="1.8"/>
                        <path d="M103 73 L96 54 L101 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <path d="M137 73 L144 54 L139 38" fill="none" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
                        <line x1="103" y1="73" x2="137" y2="73" stroke="#22c55e" stroke-width="6" stroke-linecap="round"/>
                        <line x1="120" y1="73" x2="120" y2="100" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                        <path d="M120 100 L144 98 L156 96" fill="none" stroke="#38bdf8" stroke-width="5.5" stroke-linecap="round"/>
                        <path d="M118 100 L108 118 L104 125" fill="none" stroke="#7dd3fc" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <text x="16" y="66" fill="#fbbf24" font-size="8.5" font-weight="800">Тяжёлая</text>
                    <text x="16" y="76" fill="#fbbf24" font-size="8.5" font-weight="800">точка!</text>
                    <g class="sab-phase-label-hold">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#14532d"/>
                        <text x="120" y="145" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="800">ФАЗА 1: СЕРЕДИНА — ПРЕСС И ЖОПУ НАПРЯГИ</text>
                    </g>
                    <g class="sab-phase-label-down">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#78350f"/>
                        <text x="120" y="145" text-anchor="middle" fill="#fcd34d" font-size="9.5" font-weight="800">ФАЗА 2: МЕДЛЕННО ДО ПРЯМЫХ РУК</text>
                    </g>
                </svg>`;
            case "kav_pos_4_scap":
                return `<svg viewBox="0 0 240 152" class="sab-svg" role="img" aria-label="Позиция 4: вис на прямых руках, плечи вниз от ушей">
                    ${sabBarAndChairChrome(false)}
                    <!-- Кисти зафиксированы -->
                    <line x1="101" y1="38" x2="101" y2="70" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                    <line x1="139" y1="38" x2="139" y2="70" stroke="#e2e8f0" stroke-width="5" stroke-linecap="round"/>
                    <g class="sab-phase-scap-drop">
                        <circle cx="120" cy="62" r="9.5" fill="#f1f5f9" stroke="#22c55e" stroke-width="1.8"/>
                        <line x1="101" y1="74" x2="139" y2="74" stroke="#22c55e" stroke-width="6.5" stroke-linecap="round"/>
                        <line x1="120" y1="74" x2="120" y2="104" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                        <path d="M118 104 L110 124" fill="none" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                        <path d="M122 104 L132 124" fill="none" stroke="#38bdf8" stroke-width="5" stroke-linecap="round"/>
                    </g>
                    <!-- Стрелки плечи ВНИЗ от ушей -->
                    <line x1="76" y1="54" x2="76" y2="80" stroke="#22c55e" stroke-width="3.5"/>
                    <polygon points="71,77 81,77 76,86" fill="#22c55e"/>
                    <line x1="164" y1="54" x2="164" y2="80" stroke="#22c55e" stroke-width="3.5"/>
                    <polygon points="159,77 169,77 164,86" fill="#22c55e"/>
                    <g class="sab-phase-label-hold">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#14532d"/>
                        <text x="120" y="145" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="800">ФАЗА 1: ПЛЕЧИ ВНИЗ ОТ УШЕЙ — ДЕРЖИ</text>
                    </g>
                    <g class="sab-phase-label-down">
                        <rect x="8" y="133" width="224" height="17" rx="5" fill="#78350f"/>
                        <text x="120" y="145" text-anchor="middle" fill="#fcd34d" font-size="9.5" font-weight="800">ФАЗА 2: МЯГКО ОТПУСТИ ПЛЕЧИ ВВЕРХ</text>
                    </g>
                </svg>`;
            case "cornix":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: кистевой эспандер Корникс">
                    <g transform="translate(120,66)">
                        <g class="sab-anim-squeeze-l"><rect x="-46" y="-34" width="16" height="68" rx="7" fill="#38bdf8" transform="rotate(-14 -38 0)"/></g>
                        <g class="sab-anim-squeeze-r"><rect x="30" y="-34" width="16" height="68" rx="7" fill="#38bdf8" transform="rotate(14 38 0)"/></g>
                        <circle cx="0" cy="-34" r="15" fill="none" stroke="#f59e0b" stroke-width="6.5"/>
                        <path d="M-70 0 L-52 0" stroke="#22c55e" stroke-width="3.5"/><polygon points="-55,-5 -55,5 -46,0" fill="#22c55e"/>
                        <path d="M70 0 L52 0" stroke="#22c55e" stroke-width="3.5"/><polygon points="55,-5 55,5 46,0" fill="#22c55e"/>
                        <text x="0" y="6" text-anchor="middle" fill="#f1f5f9" font-size="11" font-weight="800">1-2-3</text>
                    </g>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#7dd3fc" font-size="9.5" font-weight="700">Сжал 1с → держи 2с → отпускай 3с</text>
                </svg>`;
            case "extensor":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: резинка-паутинка для пальцев">
                    <g transform="translate(120,62)">
                        <g class="sab-anim-expand">
                            <ellipse cx="0" cy="0" rx="40" ry="28" fill="none" stroke="#a855f7" stroke-width="5.5"/>
                            <circle cx="-32" cy="-14" r="7" fill="#f1f5f9"/><circle cx="0" cy="-28" r="7" fill="#f1f5f9"/>
                            <circle cx="32" cy="-14" r="7" fill="#f1f5f9"/><circle cx="-22" cy="22" r="7" fill="#f1f5f9"/>
                            <circle cx="22" cy="22" r="7" fill="#f1f5f9"/>
                        </g>
                    </g>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#d8b4fe" font-size="9.5" font-weight="700">Широко раскрой пальцы → плавно сведи</text>
                </svg>`;
            case "donut":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: кольцо-пончик на хват">
                    <g transform="translate(120,62)">
                        <ellipse cx="0" cy="0" rx="38" ry="32" fill="none" stroke="#22c55e" stroke-width="15" class="sab-anim-donut"/>
                        <path d="M-74 0 L-52 0" stroke="#f59e0b" stroke-width="3.5"/><polygon points="-55,-5 -55,5 -46,0" fill="#f59e0b"/>
                        <path d="M74 0 L52 0" stroke="#f59e0b" stroke-width="3.5"/><polygon points="55,-5 55,5 46,0" fill="#f59e0b"/>
                    </g>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="700">Сожми кольцо и просто замри и держи</text>
                </svg>`;
            case "gyroball":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: шар-гиробол, вращение кистью">
                    <g transform="translate(120,60)">
                        <circle cx="0" cy="0" r="35" fill="#0f172a" stroke="#38bdf8" stroke-width="4.5"/>
                        <g class="sab-anim-spin">
                            <ellipse cx="0" cy="0" rx="24" ry="11" fill="none" stroke="#22c55e" stroke-width="4.5"/>
                            <circle cx="24" cy="0" r="4.5" fill="#f59e0b"/>
                        </g>
                        <path d="M44 -14 A46 46 0 0 1 44 14" fill="none" stroke="#f59e0b" stroke-width="3"/>
                        <polygon points="39,12 49,12 44,21" fill="#f59e0b"/>
                    </g>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#7dd3fc" font-size="9.5" font-weight="700">Крути кистью по кругу в самом конце</text>
                </svg>`;
            case "wall_sit":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: стульчик у стены">
                    <line x1="68" y1="12" x2="68" y2="116" stroke="#64748b" stroke-width="7"/>
                    <line x1="42" y1="116" x2="205" y2="116" stroke="#334155" stroke-width="3"/>
                    <g class="sab-anim-pulse">
                        <circle cx="84" cy="36" r="10" fill="#f1f5f9"/>
                        <line x1="82" y1="46" x2="82" y2="80" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                        <line x1="82" y1="80" x2="130" y2="80" stroke="#38bdf8" stroke-width="8" stroke-linecap="round"/>
                        <line x1="130" y1="80" x2="130" y2="112" stroke="#38bdf8" stroke-width="7" stroke-linecap="round"/>
                    </g>
                    <text x="150" y="64" fill="#fbbf24" font-size="11" font-weight="800">90°</text>
                    <text x="148" y="79" fill="#86efac" font-size="10" font-weight="700">ДЕРЖИ</text>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#7dd3fc" font-size="9.5" font-weight="700">Спина к стене, колени 90° — замри</text>
                </svg>`;
            case "lsit_bent":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: колени на весу в упоре (пресс)">
                    <rect x="38" y="18" width="12" height="92" rx="5" fill="#64748b"/>
                    <rect x="38" y="58" width="66" height="9" rx="4" fill="#38bdf8"/>
                    <circle cx="72" cy="28" r="10" fill="#f1f5f9"/>
                    <line x1="72" y1="38" x2="72" y2="80" stroke="#22c55e" stroke-width="8" stroke-linecap="round"/>
                    <g class="sab-anim-tuck">
                        <path d="M72 80 L124 68 L138 92" fill="none" stroke="#f59e0b" stroke-width="7.5" stroke-linecap="round" stroke-linejoin="round"/>
                    </g>
                    <path d="M150 86 L150 56" stroke="#22c55e" stroke-width="3"/><polygon points="145,59 155,59 150,50" fill="#22c55e"/>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="700">Подкрути таз вперёд и держи колени</text>
                </svg>`;
            case "forearm_hang":
                return `<svg viewBox="0 0 240 146" class="sab-svg" role="img" aria-label="Схема: удержание предплечий на турнике">
                    <rect x="24" y="24" width="192" height="9.5" rx="4.5" fill="#38bdf8"/>
                    <g class="sab-anim-scap">
                        <line x1="84" y1="28" x2="84" y2="98" stroke="#e2e8f0" stroke-width="11" stroke-linecap="round"/>
                        <line x1="156" y1="28" x2="156" y2="98" stroke="#e2e8f0" stroke-width="11" stroke-linecap="round"/>
                        <rect x="70" y="17" width="28" height="20" rx="6" fill="#22c55e"/>
                        <rect x="142" y="17" width="28" height="20" rx="6" fill="#22c55e"/>
                    </g>
                    <rect x="8" y="122" width="224" height="19" rx="5" fill="#0f172a"/>
                    <text x="120" y="135" text-anchor="middle" fill="#86efac" font-size="9.5" font-weight="700">Сжимай трубу плотно, мизинец включён</text>
                </svg>`;
            default:
                return "";
        }
    }

    function deloadSets(base) {
        return Math.max(1, Math.round(Math.max(1, Number(base) || 1) * 0.6));
    }

    function monoNow() {
        return (typeof performance !== "undefined" && typeof performance.now === "function")
            ? performance.now()
            : Date.now();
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

    function getTodayCycleKey() {
        const split = getSplitMode();
        if (split === "weekdays") {
            return getTodayWeekdayKey();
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
                mediaType: "svg",
                mediaKey: "kav_pos_1_top",
                cue: "Встань на устойчивый стул, подбородок выше трубы — замри и держи. Если пока тяжело 5 секунд: слегка помогай себе носочком, стоя на стуле, снимай часть веса.",
                painSwap: "Если плечо ноет сильнее 2 из 10 — скидывай на мягкий вис или тягу к животу в наклоне с гантелями/палкой."
            },
            {
                id: "kav_pos_2_crown",
                title: "2. Голова/темя снизу у перекладины",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5 с",
                timedSec: 5,
                mediaType: "svg",
                mediaKey: "kav_pos_2_crown",
                cue: "Опустись чуть ниже, чтобы темя было возле трубы, потом плавно вниз. До потолка 34 см — не дёргай головой вверх!",
                painSwap: "Болит плечо — не терпи, переключись на тягу к животу в наклоне с палкой или гантелями."
            },
            {
                id: "kav_pos_3_mid",
                title: "3. Середина (локти слегка согнуты)",
                target: deload ? "1–2 раза × 3–5 с" : "2 раза × 5–6 с",
                timedSec: 5,
                mediaType: "svg",
                mediaKey: "kav_pos_3_mid",
                cue: "Самая тяжёлая точка старта! Не болтайся как сопля — ноги чуть вперёд, пресс и жопу напряги, держи и плавно вниз.",
                painSwap: "При боли в плече > 2 из 10 — пропусти и сделай тягу к животу в наклоне."
            },
            {
                id: "kav_pos_4_scap",
                title: "4. Вис на прямых руках (плечи вниз от ушей)",
                target: deload ? "1–2 раза × 8–10 с" : (isM1Early ? "2 раза × 10–15 с" : (isM2 ? "2–3 раза × 20–30 с" : "3 раза × 30–45 с")),
                timedSec: isM3 ? 45 : (isM2 ? 25 : 15),
                mediaType: "svg",
                mediaKey: "kav_pos_4_scap",
                cue: "Висишь на прямых руках, плечи опускаешь вниз от ушей и сводишь лопатки — держи, потом мягко отпускаешь.",
                painSwap: "Тянет плечо — слегка подставь ноги на стул и сними часть веса."
            }
        ];
        const orderedChair = orderLabel === "4→3→2→1" ? [...chairPositions].reverse() : chairPositions;

        const dayAExercises = [
            ...orderedChair,
            {
                id: "kav_pullup_par_17",
                title: "Узкий хват за 2 внутренние ручки (ладони друг к другу)",
                target: deload ? "2×1–2 без отказа" : (isM1Early ? "2–3×1–3 чистых или медленно вниз 2×4–5 с" : (isM1Late ? "3×2–3 без отказа" : (isM2 ? "4×2–3 чистых" : "5–6×2–4 (можно по чуть-чуть в течение дня)"))),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_neutral",
                cue: "Старт со стула без прыжка! Грудь к трубе, локти примерно под 45°, медленно опускайся вниз, не падай камнем.",
                painSwap: "Болит плечо — меняй на медленное опускание с опорой носочком на стул или тягу к животу в наклоне."
            },
            {
                id: "kav_pullup_chinup",
                title: "Подтягивания обратным хватом на бицепс (ладони к себе)",
                target: deload ? "1×1–2 легко" : (isM1Early ? "2×1–2 (или медленно вниз 4 с)" : (isM2 ? "2–3×2–3 чистых" : "3×3–4 чистых")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pullup_chinup",
                cue: "Ноги чуть вперёд, пресс и жопу напряги. Плечи от ушей вниз, подбородок спокойно выше трубы.",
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
                id: "kav_old_bar_row",
                title: "Тяга к животу в наклоне (с гантелями или палкой)",
                target: deload ? "1×10 легко" : "2×10–12",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "bar_row",
                cue: "Спина ровная, тяни гантели или палку к животу, своди лопатки и не дёргай поясницей.",
                painSwap: "Бережёшь спину — делай с лёгкой палкой без веса."
            },
            ...(isM2 || isM3 ? [{
                id: "kav_forearm_bar",
                title: "Предплечья на турнике (укрепление хвата)",
                target: deload ? "1×15 с" : "2×20–30 с",
                timedSec: 25,
                mediaType: "svg",
                mediaKey: "forearm_hang",
                cue: "Сжимай перекладину всей ладонью с мизинцем. Ставь строго в самом конце тяги!",
                painSwap: "Устали кисти — скидывай на резинку-паутинку."
            }] : []),
            {
                id: "kav_old_bicep_curl",
                title: "Бицепс с гантелями",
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
                title: "Хват (в конце): резинка-паутинка (разгибание пальцев)",
                target: deload ? "2×15" : "3×20–25 на руку",
                timedSec: 0,
                mediaType: "svg",
                mediaKey: "extensor",
                cue: "Широко раскрывай пальцы (короткая мини-резинка на пальцы тоже подходит), потом плавно своди.",
                painSwap: "Безопасное движение — просто уменьши число повторов."
            },
            {
                id: "kav_grip_donut",
                title: "Хват (в конце): кольцо-пончик ~30 кг (замри и держи)",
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
                title: "Хват (самый финал): шар-гиробол",
                target: deload ? "2×45 с" : "3×60–90 с на руку",
                timedSec: 60,
                mediaType: "svg",
                mediaKey: "gyroball",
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
                cue: "Встань на колени, ладони на пол пальцами к себе и чуть отклонись назад — сними забитость с предплечий.",
                painSwap: "Не дави сильно — должна быть приятная тяга без боли."
            }
        ];

        const dayBExercises = [
            {
                id: "kav_old_pushup",
                title: "Отжимания от пола",
                target: deload ? "2×8–10 легко" : (isM1Early ? "3×10–12" : "3–4×12–15"),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "pushup",
                cue: "Локти под ~45° к корпусу, не разводи в стороны! Тело прямое, пресс напряжён.",
                painSwap: "Болит плечо — ставь руки на диван/стол выше, так легче."
            },
            {
                id: "kav_old_floor_press",
                title: "Жим гантелей лёжа на полу",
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
                title: "Запасной упор на брусьях (плечи вниз)",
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
                title: "Приседания в медленном темпе 3-3-1-3",
                target: deload ? "2×8 плавно" : (isM1Early ? "3×10 до колен" : (isM1Late ? "4×10" : "5×10–12")),
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "squat_bw",
                cue: "3 сек вниз — 3 пауза — 1 вверх — 3 наверху. Без ударов в коленях, дыхание спокойное.",
                painSwap: "Ноет колено — уменьшай глубину и темп, держись за опору."
            },
            {
                id: "kav_old_glute_bridge",
                title: "Подъём таза лёжа на полу",
                target: deload ? "2×10" : "3×12–15",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "glute_bridge",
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
                cue: "Чуть согнул колени, зад назад, наклон с прямой спиной — качает заднюю часть ног и поясницу.",
                painSwap: "Поясница устала — снижай вес до нуля или замени на подъём таза лёжа на полу."
            },
            {
                id: "kav_old_lunge",
                title: "Выпады на месте",
                target: deload ? "1×8 на ногу" : "2×8–10 на ногу",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "lunge",
                cue: "Шаг спокойный, корпус прямой, колено задней ноги не бей об пол.",
                painSwap: "Тянет колено — замени на стульчик у стены."
            },
            {
                id: "kav_old_wall_sit",
                title: "Стульчик у стены",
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
                title: "Колени влево-вправо (боковой пресс)",
                target: deload ? "1×6 на сторону" : "2×8 на сторону",
                timedSec: 0,
                mediaType: "webp",
                mediaKey: "knee_raise_side",
                cue: "Плавно подкручивай таз вбок, без раскачки как маятник.",
                painSwap: "Отдаёт в поясницу — вернись к обычному подъёму коленей."
            }, {
                id: "kav_lsit_bent",
                title: "Колени на весу в упоре (пресс)",
                target: deload ? "1×10 с" : "2×12–20 с",
                timedSec: 15,
                mediaType: "svg",
                mediaKey: "lsit_bent",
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
                cue: "Встал на ладони и колени: выгнул спину горбом вверх, потом мягко прогнул вниз. Без резких хрустов!",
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
                title: "Прогиб спины на четвереньках + лёгкая осанка",
                target: "5 минут спокойно",
                timedSec: 300,
                mediaType: "webp",
                mediaKey: "cat_stretch",
                cue: "Встал на ладони и колени: выгнул спину горбом вверх, потом мягко прогнул вниз.",
                painSwap: "Отдыхай с чистой совестью."
            }
        ];

        return [
            { key: "day_b", title: "Понедельник — Грудь, плечи и отжимания", subtitle: "отжимания · жим на полу · упор на брусьях · брусья до 90° при 0 боли", exercises: dayBExercises },
            { key: "day_c", title: "Вторник — Ноги, приседания и пресс", subtitle: "приседания 3-3-1-3 · подъём таза · наклон с гантелями · стульчик · пресс", exercises: dayCExercises },
            { key: "day_wed_rest", title: "Среда — Отдых и лёгкая разминка", subtitle: "сон · белок 125–150 г · ходьба 15 минут · лёгкая осанка", exercises: dayRestExercises },
            { key: "day_a", title: `Четверг — Спина, турник и кисти (${orderLabel})`, subtitle: "4 ступени со стулом · подтягивания · тяга к животу · кисти в конце", exercises: dayAExercises },
            { key: "day_fri", title: `Пятница — Спина, турник и кисти (добивка, ${orderLabel})`, subtitle: "турник / добивка спины и кистей · все сегодняшние отметки видны здесь", exercises: dayAExercises },
            { key: "day_sat_rest", title: "Суббота — Отдых и разминка спины", subtitle: "прогиб спины на четвереньках · лёгкая ходьба · восстановление", exercises: dayRestExercises },
            { key: "day_rest", title: "Воскресенье — Отдых и восстановление", subtitle: "сон · белок 125–150 г · замер талии · восстановление связок", exercises: dayRestExercises }
        ];
    }

    let openDayKey = null;
    let openExKey = null;
    let frameToggle = false;
    let frameTimerId = null;

    let workoutSwRunning = false;
    let workoutSwStartMs = 0;
    let workoutSwElapsedMs = 0;
    let workoutSwTickId = null;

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
            const isVideo = /\.(mp4|webm|mov|m4v)(\?|$)/i.test(customUrl);
            mediaInner = isVideo
                ? `<video src="${escapeHtml(customUrl)}" autoplay loop muted playsinline controls class="sab-media-img"></video>`
                : `<img src="${escapeHtml(customUrl)}" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = isVideo ? "Своё видео (в .tankmon)" : "Свой файл (в .tankmon)";
        } else if (ex.mediaType === "webp" && MEDIA_WEBP_KEYS.has(ex.mediaKey)) {
            mediaInner = `<img id="sabActiveFrameImg" data-webp-key="${escapeHtml(ex.mediaKey)}" src="ex/${escapeHtml(ex.mediaKey)}_0.webp" alt="${escapeHtml(ex.title)}" class="sab-media-img">`;
            badgeTxt = "Анимация 2 кадра";
        } else {
            mediaInner = buildInlineSvg(ex.mediaKey);
            badgeTxt = "Схема 2 фазы (можно свой файл)";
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
            ? (workoutSwElapsedMs + (monoNow() - workoutSwStartMs)) / 1000
            : workoutSwElapsedMs / 1000;
        if (el) el.textContent = formatClock(totalSec);
        if (btn) {
            btn.textContent = workoutSwRunning ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку";
            btn.className = workoutSwRunning ? "btn btn-danger btn-sm sab-touch-btn" : "btn btn-success btn-sm sab-touch-btn";
        }
    }

    if (typeof document !== "undefined" && typeof document.addEventListener === "function") {
        document.addEventListener("visibilitychange", () => {
            if (document.hidden) {
                stopFrameAnimation();
                if (workoutSwTickId) {
                    clearInterval(workoutSwTickId);
                    workoutSwTickId = null;
                }
                if (exSwTickId) {
                    clearInterval(exSwTickId);
                    exSwTickId = null;
                }
            } else if (window.activeModuleId === "workout") {
                startFrameAnimationForOpenCard();
                if (workoutSwRunning && !workoutSwTickId) {
                    workoutSwTickId = setInterval(updateGlobalStopwatchDom, 500);
                    updateGlobalStopwatchDom();
                }
                if (exSwRunningId && !exSwTickId) {
                    const id = exSwRunningId;
                    exSwTickId = setInterval(() => {
                        const live = exSwElapsedSec + Math.round((monoNow() - exSwStartMs) / 1000);
                        const c = document.getElementById(`sabExSwClock_${id}`);
                        if (c) c.textContent = formatClock(live);
                        const cp = document.getElementById(`sabExSwCopy_${id}`);
                        if (cp) cp.textContent = `Вписать ${live} с`;
                    }, 500);
                }
            }
        });
    }

    window.toggleSabGlobalStopwatch = () => {
        if (!window.assertVaultUnlocked || !window.assertVaultUnlocked()) return;
        window.haptic && window.haptic(25);
        if (!workoutSwRunning) {
            workoutSwRunning = true;
            workoutSwStartMs = monoNow();
            if (workoutSwTickId) clearInterval(workoutSwTickId);
            workoutSwTickId = setInterval(updateGlobalStopwatchDom, 500);
            updateGlobalStopwatchDom();
        } else {
            workoutSwElapsedMs += Math.max(0, monoNow() - workoutSwStartMs);
            workoutSwRunning = false;
            if (workoutSwTickId) {
                clearInterval(workoutSwTickId);
                workoutSwTickId = null;
            }
            const swDurSec = Math.max(1, Math.round(workoutSwElapsedMs / 1000));
            const customMeta = window.getWorkoutLogWhenAndDuration
                ? window.getWorkoutLogWhenAndDuration({ clearAfter: true })
                : null;
            const useCustomWhen = Boolean(customMeta && customMeta.hasCustomDateOrTime);
            const durSec = (customMeta && customMeta.durationSec > 0) ? customMeta.durationSec : swDurSec;
            const st = ensureState();
            const day = useCustomWhen ? customMeta.when.day : (window.todayKey ? window.todayKey() : new Date().toISOString().slice(0, 10));
            const evWhen = useCustomWhen ? customMeta.when : null;
            const activeDayKey = openDayKey || getTodayCycleKey();
            const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
            const activeDayObj = days.find(d => d.key === activeDayKey);
            const dayTitle = activeDayObj ? activeDayObj.title : activeDayKey;
            st.sessionLogs.push({
                id: "sess_" + Date.now().toString(36),
                date: day,
                time: evWhen ? evWhen.time : new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }),
                dayKey: activeDayKey,
                dayTitle,
                week: getCurrentWeek(),
                order: getPullOrderLabel(),
                durationSec: durSec,
                ts: evWhen ? evWhen.ts : Date.now()
            });
            if (st.sessionLogs.length > 365) st.sessionLogs = st.sessionLogs.slice(-365);
            ensureWorkoutDayMarked(day, durSec);
            if (window.logEvent) {
                window.logEvent("workout", {
                    source: "sab_stopwatch",
                    dayKey: activeDayKey,
                    time: evWhen ? evWhen.time : new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }),
                    durationSec: durSec,
                    week: getCurrentWeek(),
                    note: `${dayTitle} (${formatClock(durSec)})`
                }, evWhen);
            }
            workoutSwElapsedMs = 0;
            updateGlobalStopwatchDom();
            if (window.calculateRecoveryScore) window.calculateRecoveryScore();
            if (window.renderHeatmap) window.renderHeatmap();
            if (window.renderDailyStatsLog) window.renderDailyStatsLog();
            window.saveUIState && window.saveUIState();
            if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
            const tag = (useCustomWhen && customMeta.label) ? ` [${customMeta.label}]` : "";
            window.showToast && window.showToast(`✅ Тренировка записана: ${formatClock(durSec)}${tag}`);
            window.renderSabProgramUI();
        }
    };

    window.toggleSabExStopwatch = (exId) => {
        const isSameRunning = exSwRunningId === exId;
        if (isSameRunning) {
            exSwElapsedSec += Math.max(0, Math.round((monoNow() - exSwStartMs) / 1000));
            stopExStopwatch();
        } else {
            stopExStopwatch();
            exSwRunningId = exId;
            exSwStartMs = monoNow();
            exSwElapsedSec = 0;
            exSwTickId = setInterval(() => {
                const live = exSwElapsedSec + Math.max(0, Math.round((monoNow() - exSwStartMs) / 1000));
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
            ? exSwElapsedSec + Math.max(0, Math.round((monoNow() - exSwStartMs) / 1000))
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

    function ensureWorkoutDayMarked(day, addDurationSec = 0) {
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
        AppState.dailyHistory[day] = Object.assign({}, prev, {
            workout: true,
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
        const isCustomDate = Boolean(customMeta && customMeta.hasCustomDateOrTime);
        const targetDay = isCustomDate ? customMeta.when.day : today;
        const evWhen = isCustomDate ? customMeta.when : null;
        const days = buildProgramDays(getCurrentWeek(), getPullOrderLabel());
        const dayObj = days.find(d => d.key === dayKey);
        const exObj = dayObj ? dayObj.exercises.find(e => e.id === exId) : null;
        const exTitle = exObj ? exObj.title : exId;
        if (!st.logsByDate[targetDay] || typeof st.logsByDate[targetDay] !== "object") {
            st.logsByDate[targetDay] = {};
        }
        const logs = isCustomDate ? st.logsByDate[targetDay] : getTodayLogsMap();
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
            if (isCustomDate) {
                ensureWorkoutDayMarked(targetDay, 0);
            } else {
                ensureWorkoutDayMarked(today, 0);
            }
            const activeCount = Object.values(logs).filter(v => v && (v.status === "done" || v.status === "partial")).length;
            if (AppState.dailyHistory && AppState.dailyHistory[targetDay]) {
                AppState.dailyHistory[targetDay].workoutExCount = Math.max(
                    Number(AppState.dailyHistory[targetDay].workoutExCount) || 0,
                    activeCount
                );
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
        if (status === "done" || status === "partial") {
            if (window.calculateRecoveryScore) window.calculateRecoveryScore();
            if (window.renderHeatmap) window.renderHeatmap();
            if (window.renderDailyStatsLog) window.renderDailyStatsLog();
            if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
            if (isCustomDate && customMeta?.label && window.showToast) {
                window.showToast(`🕒 Записано за ${customMeta.label}: ${exTitle}`);
            }
        }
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
        window.showToast && window.showToast("↩ Возвращена встроенная анимация/схема");
    };

    window.onExerciseMediaUpdated = () => {
        window.renderSabProgramUI();
        if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
        window.showToast && window.showToast("🎬 Видео/файл прикреплён и попадёт в .tankmon!");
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
        const days = buildProgramDays(week, order);
        const logs = getTodayLogsMap();
        if (openDayKey === null || !days.some(d => d.key === openDayKey)) {
            openDayKey = resolveInitialOpenDayKey(days, logs, todayCycleKey);
        }
        const lastSess = st.sessionLogs.length ? st.sessionLogs[st.sessionLogs.length - 1] : null;
        const lastSessTxt = lastSess ? `Последняя: ${formatClock(lastSess.durationSec)} (${lastSess.date})` : "Пока нет замеров";

        const shoulderBlockedBanner = st.shoulderPainBlocked ? `
            <div class="card bg-dark text-danger flex-col gap-1" style="padding:8px; border-color:var(--danger); line-height:1.35;">
                <div class="font-bold">🩹 Боль в плече (${Number(st.shoulderPainScore || 3)}/10): повышение недели заблокировано</div>
                <div class="text-xs">Брусья/широкий хват на паузе. Делай только упор (замри и держи) или тягу к животу без боли.</div>
                <button type="button" class="btn btn-outline btn-xs sab-touch-btn mt-1" onclick="sabClearShoulderBlock()">Снять блок (боль ≤ 2)</button>
            </div>
        ` : "";

        const topBarHtml = `
            <div class="card flex-col gap-2 mb-2" style="border-color:rgba(56,189,248,0.45);">
                <div class="flex justify-between align-center gap-2" style="flex-wrap:wrap;">
                    <div class="text-xs font-bold" style="color:#38bdf8;">
                        Неделя ${week} · ${split === "eod" ? "Через день" : "Пн–Вс (по дням недели)"} · Хват: ${escapeHtml(order)}
                    </div>
                    <span class="badge-pill text-xs">${escapeHtml(ph.isDeload ? "Разгрузка −40%" : ph.label.split(":")[0])}</span>
                </div>
                ${shoulderBlockedBanner}
                <div class="sab-sw-bar">
                    <div>
                        <div class="text-xs text-muted">Общий секундомер</div>
                        <div id="sabGlobalSwClock" class="sab-sw-clock">${formatClock(workoutSwRunning ? (workoutSwElapsedMs + (monoNow() - workoutSwStartMs)) / 1000 : workoutSwElapsedMs / 1000)}</div>
                    </div>
                    <button type="button" id="sabGlobalSwBtn" class="btn ${workoutSwRunning ? "btn-danger" : "btn-success"} btn-sm sab-touch-btn" onclick="toggleSabGlobalStopwatch()">
                        ${workoutSwRunning ? "⏹ Стоп (сохранить)" : "▶ Начать тренировку"}
                    </button>
                </div>
                <div class="text-xs text-muted">${escapeHtml(lastSessTxt)} · Отдых между подходами строго по самочувствию, без пищалок.</div>
                <div class="grid-2 gap-1">
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabAdjustProgramWeek(-1)">−1 нед</button>
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" ${st.shoulderPainBlocked ? "disabled" : ""} onclick="sabAdjustProgramWeek(1)">${st.shoulderPainBlocked ? "🔒 +1 нед (плечо)" : "+1 нед"}</button>
                    ${split === "eod" ? `<button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabShiftCyclePlusOne()">Сдвинуть +1 день</button>` : `<button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="toggleSabDayAccordion('${escapeHtml(todayCycleKey)}')">Открыть сегодня</button>`}
                    <button type="button" class="btn btn-outline btn-xs sab-touch-btn" onclick="sabToggleSplitMode()">${split === "eod" ? "📅 По дням (Пн–Вс)" : "🔁 Через день"}</button>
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
                                <span id="sabExSwClock_${escapeHtml(ex.id)}" class="sab-ex-sw-clock">${formatClock(exSwRunningId === ex.id ? exSwElapsedSec + Math.round((monoNow() - exSwStartMs) / 1000) : 0)}</span>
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
