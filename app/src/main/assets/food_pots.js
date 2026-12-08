"use strict";

// База продуктов (КБЖУ на 100г + штучный вес + алиасы)
window.FOOD_CATALOG_BASE = {
    // Сухие крупы и бобовые (для конструктора кастрюли по сырому весу)
    "горох сухой": { b: 20, f: 2, u: 53, k: 290, pieceGrams: 100, dryGrain: true, aliases: ["сухой горох"] },
    "крупа пшеничная (сухая)": { b: 11, f: 1, u: 67, k: 320, pieceGrams: 100, dryGrain: true, aliases: ["пшеничка сухая", "сухая пшеничка", "пшеничная крупа", "пшеничка"] },
    "перловка сухая": { b: 9, f: 1, u: 73, k: 320, pieceGrams: 100, dryGrain: true, aliases: ["сухая перловка"] },
    "гречка сухая": { b: 13, f: 3, u: 71, k: 343, pieceGrams: 100, dryGrain: true, aliases: ["сухая гречка", "гречневая крупа"] },
    "рис сухой": { b: 7, f: 1, u: 78, k: 344, pieceGrams: 100, dryGrain: true, aliases: ["сухой рис"] },
    "пшено (сухая крупа)": { b: 11.5, f: 3.3, u: 66.5, k: 348, pieceGrams: 100, dryGrain: true, aliases: ["пшенка сухая", "сухое пшено", "пшенка", "пшенная крупа"] },
    "овсянка сухая": { b: 12, f: 6, u: 61, k: 350, pieceGrams: 100, dryGrain: true, aliases: ["сухая овсянка", "геркулес", "овсяные хлопья"] },
    "манка сухая": { b: 10.3, f: 1, u: 73.3, k: 333, pieceGrams: 100, dryGrain: true, aliases: ["сухая манка", "манная крупа"] },
    "чечевица сухая": { b: 24, f: 1.5, u: 46, k: 310, pieceGrams: 100, dryGrain: true, aliases: ["сухая чечевица"] },

    // Готовые варёные каши (для быстрого ввода съеденной порции; скрыты в кастрюле)
    "каша овсяная (вареная)": { b: 3, f: 1.5, u: 15, k: 88, pieceGrams: 250, cookedOnly: true, aliases: ["каша", "овсяная каша", "овсянка", "каша на воде"] },
    "каша овсяная на молоке": { b: 3.5, f: 2.5, u: 16, k: 102, pieceGrams: 250, cookedOnly: true, aliases: ["овсянка на молоке", "молочная каша"] },
    "гречка вареная": { b: 4, f: 1, u: 21, k: 110, pieceGrams: 200, cookedOnly: true, aliases: ["гречка", "вареная гречка", "гречка готовая", "гречневая каша"] },
    "рис вареный": { b: 2.5, f: 0.3, u: 28, k: 130, pieceGrams: 200, cookedOnly: true, aliases: ["вареный рис", "рис", "рисовая каша"] },
    "пшеничная каша (вареная)": { b: 3.5, f: 0.4, u: 21, k: 102, pieceGrams: 200, cookedOnly: true, aliases: ["пшеничка", "пшеничка вареная", "пшеничная каша"] },
    "перловка вареная": { b: 3, f: 0.4, u: 23, k: 106, pieceGrams: 200, cookedOnly: true, aliases: ["перловка", "перловая каша"] },
    "пшенная каша (вареная)": { b: 3.5, f: 1, u: 21, k: 110, pieceGrams: 200, cookedOnly: true, aliases: ["пшенка", "пшенка вареная", "пшено", "пшенная каша"] },
    "манка вареная": { b: 3, f: 2.2, u: 16, k: 98, pieceGrams: 200, cookedOnly: true, aliases: ["манка", "манная каша"] },
    "гороховая каша (вареная)": { b: 6, f: 0.8, u: 16, k: 97, pieceGrams: 200, cookedOnly: true, aliases: ["горох", "гороховая каша"] },
    "чечевица вареная": { b: 9, f: 0.5, u: 17, k: 112, pieceGrams: 200, cookedOnly: true, aliases: ["чечевица", "вареная чечевица"] },

    "курица": { b: 21, f: 6, u: 0, k: 140, pieceGrams: 150, aliases: ["куриная грудка", "филе куриное", "курятина"] },
    "свинина (мякоть)": { b: 16, f: 20, u: 0, k: 244, pieceGrams: 150, aliases: ["свинина"] },
    "свиной язык": { b: 16, f: 16, u: 0, k: 208, pieceGrams: 150, aliases: ["язык"] },
    "печень": { b: 19, f: 6, u: 1, k: 140, pieceGrams: 150, aliases: ["жареная печень", "куриная печень", "свиная печень"] },
    "яйцо": { b: 13, f: 11, u: 1, k: 155, pieceGrams: 55, alwaysPieces: true, aliases: ["яйца", "яйцо куриное"] },
    "творог": { b: 16, f: 5, u: 3, k: 121, pieceGrams: 200, aliases: [] },
    "молоко": { b: 3, f: 2.5, u: 4.7, k: 52, pieceGrams: 250, aliases: [] },
    "сыр": { b: 25, f: 28, u: 0, k: 350, pieceGrams: 30, aliases: [] },
    "батон": { b: 8, f: 3, u: 51, k: 265, pieceGrams: 30, aliases: [] },
    "хлеб": { b: 7, f: 1.5, u: 40, k: 210, pieceGrams: 35, aliases: [] },
    "колбаса": { b: 12, f: 22, u: 1, k: 250, pieceGrams: 40, aliases: [] },
    "овощи": { b: 2, f: 0, u: 6, k: 30, pieceGrams: 150, aliases: ["салат", "огурец", "помидор"] },
    "грибы": { b: 3, f: 0.5, u: 3, k: 27, pieceGrams: 100, aliases: ["шампиньоны"] },
    "изюм": { b: 3, f: 0.5, u: 71, k: 299, pieceGrams: 30, aliases: [] },
    "банан": { b: 1.5, f: 0.1, u: 22, k: 89, pieceGrams: 120, alwaysPieces: true, aliases: [] },
    "яблоко": { b: 0.4, f: 0.4, u: 11, k: 52, pieceGrams: 180, alwaysPieces: true, aliases: [] },
    "орехи": { b: 15, f: 65, u: 7, k: 654, pieceGrams: 30, aliases: ["грецкий орех", "арахис"] },
    "мёд": { b: 0.8, f: 0, u: 81, k: 329, pieceGrams: 20, aliases: ["мед"] },
    "медовая смесь (суперфуд)": { b: 8, f: 15, u: 55, k: 395, pieceGrams: 30, aliases: ["медовая смесь", "суперфуд"] },
    "трутневое молочко": { b: 10, f: 2, u: 5, k: 78, pieceGrams: 10, aliases: ["гомогенат"] },
    "масло": { b: 0.5, f: 82, u: 0.8, k: 748, pieceGrams: 10, aliases: ["сливочное масло", "масло растительное"] }
};

const LEGACY_POT_DRY_MAP = {
    "гречка": "гречка сухая",
    "гречка вареная": "гречка сухая",
    "овсянка": "овсянка сухая",
    "горох": "горох сухой",
    "пшеничка": "крупа пшеничная (сухая)",
    "пшеничка сухая": "крупа пшеничная (сухая)",
    "пшеничка вареная": "крупа пшеничная (сухая)",
    "перловка": "перловка сухая",
    "пшенка": "пшено (сухая крупа)",
    "пшенка сухая": "пшено (сухая крупа)",
    "пшенка вареная": "пшено (сухая крупа)",
    "манка": "манка сухая",
    "чечевица": "чечевица сухая",
    "рис вареный": "рис сухой"
};

window.getPotIngredients = (forPotBuilder = false) => {
    const out = {};
    for (const key in window.FOOD_CATALOG_BASE) {
        const item = window.FOOD_CATALOG_BASE[key];
        if (forPotBuilder && item.cookedOnly) continue;
        out[key] = item;
    }
    const custom = AppState.customPotIngredients || {};
    for (const key in custom) {
        out[key] = custom[key];
    }
    return out;
};

// --- Offline Morphological Food Parser ---
const OfflineFoodParser = (() => {
    const UNIT_TO_GRAMS = {
        "г": 1, "гр": 1, "грамм": 1, "грамма": 1, "граммов": 1,
        "кг": 1000, "кило": 1000, "мл": 1, "л": 1000, "литр": 1000,
        "стл": 18, "чл": 5, "скуп": 30, "черпак": 30,
        "порц": null, "шт": null
    };

    const NUM_WORDS = {
        "один": 1, "одна": 1, "одно": 1, "два": 2, "две": 2, "пару": 2, "пара": 2,
        "три": 3, "четыре": 4, "пять": 5, "пол": 0.5, "половина": 0.5, "полтора": 1.5
    };

    const RU_SUFFIX_RE = /(иями|ями|ами|его|ого|ему|ому|ыми|ими|ей|ой|ий|ый|ая|яя|ое|ее|ые|ие|ую|юю|ов|ев|ам|ям|ах|ях|ом|ем|ью|ия|ья|ье|а|я|о|е|ы|и|у|ю|ь)$/;

    const STEM_OVERRIDES = {
        "яйца": "яйц", "яиц": "яйц", "яйцо": "яйц",
        "яблоко": "яблок", "яблоки": "яблок", "яблок": "яблок",
        "молоко": "молок", "молока": "молок",
        "масло": "масл", "масла": "масл",
        "мед": "мед", "меда": "мед",
        "печень": "печен", "печени": "печен",
        "каша": "каш", "каши": "каш", "кашу": "каш",
        "филе": "филе"
    };

    const STOP_WORDS = new Set(["с", "со", "из", "в", "на", "по", "без", "для", "от"]);

    function stemWord(word) {
        const w = word.toLowerCase().replace(/ё/g, "е").trim();
        if (STEM_OVERRIDES[w]) return STEM_OVERRIDES[w];
        if (w.length <= 3) return w;
        const stripped = w.replace(RU_SUFFIX_RE, "");
        return stripped.length >= 3 ? stripped : w.slice(0, 3);
    }

    function tokenizeStems(text) {
        return text
            .toLowerCase()
            .replace(/ё/g, "е")
            .replace(/[^a-zа-я0-9\s-]/g, " ")
            .split(/\s+/)
            .filter(t => t.length > 0 && !STOP_WORDS.has(t))
            .map(stemWord);
    }

    function buildCatalogIndex() {
        const catalog = [];
        const base = window.getPotIngredients();
        for (const name in base) {
            const d = base[name];
            catalog.push({
                name,
                b100: d.b, f100: d.f, u100: d.u, k100: d.k,
                pieceGrams: d.pieceGrams || 100,
                alwaysPieces: Boolean(d.alwaysPieces),
                aliases: d.aliases || []
            });
        }
        ["green", "white"].forEach(t => {
            const pot = AppState.activePots && AppState.activePots[t];
            if (pot) {
                catalog.push({
                    name: pot.name,
                    b100: pot.b100, f100: pot.f100, u100: pot.u100, k100: pot.k100,
                    pieceGrams: 300,
                    alwaysPieces: false,
                    aliases: [t === "green" ? "зеленая кастрюля" : "белая кастрюля"]
                });
            }
        });

        return catalog.map(item => ({
            item,
            stemSets: [item.name, ...item.aliases].map(n => tokenizeStems(n))
        }));
    }

    function parseSegment(rawSeg, indexedCatalog) {
        let s = rawSeg.toLowerCase().replace(/ё/g, "е").trim();
        if (!s) return null;

        s = s.replace(/ст\.?\s*лож\w*|ст\.?\s*л\.?/g, " стл ")
            .replace(/ч\.?\s*лож\w*|ч\.?\s*л\.?/g, " чл ");

        let qty = null;
        let unit = null;

        const numUnitRe = /(?:^|\s)(\d+(?:[.,]\d+)?)\s*(кг|кило|гр|грамм\w*|г|мл|литр\w*|л|стл|чл|скуп\w*|черпак\w*|порц\w*|шт\w*)?(?=\s|$)/i;
        const match = s.match(numUnitRe);

        if (match) {
            qty = parseFloat(match[1].replace(",", "."));
            if (match[2]) {
                const uRaw = match[2];
                unit = Object.keys(UNIT_TO_GRAMS).find(k => uRaw === k || (k.length >= 2 && uRaw.startsWith(k))) || "шт";
            }
            s = s.replace(match[0], " ");
        } else {
            for (const [word, val] of Object.entries(NUM_WORDS)) {
                const wRe = new RegExp(`(?:^|\\s)${word}(?=\\s|$)`);
                if (wRe.test(s)) { qty = val; s = s.replace(wRe, " "); break; }
            }
        }

        const queryStems = tokenizeStems(s);
        if (queryStems.length === 0) return null;
        const querySet = new Set(queryStems);

        let bestMatch = null;
        let bestScore = 0;

        for (const entry of indexedCatalog) {
            for (const targetStems of entry.stemSets) {
                if (targetStems.length === 0) continue;
                let matchedCount = 0;
                for (const ts of targetStems) {
                    if (querySet.has(ts)) matchedCount++;
                }
                if (matchedCount === 0) continue;

                const targetCoverage = matchedCount / targetStems.length;
                const queryCoverage = matchedCount / querySet.size;
                const score = (targetCoverage * 0.65) + (queryCoverage * 0.35) + (matchedCount * 0.08);

                if (targetCoverage >= 0.5 && score > bestScore) {
                    bestScore = score;
                    bestMatch = entry.item;
                }
            }
        }

        if (!bestMatch) return null;

        let grams;
        const defaultPieceG = bestMatch.pieceGrams || 100;

        if (qty === null) {
            grams = defaultPieceG;
        } else if (!unit || UNIT_TO_GRAMS[unit] === null) {
            if (!unit && qty > 15 && !bestMatch.alwaysPieces) {
                grams = qty;
            } else {
                grams = qty * defaultPieceG;
            }
        } else {
            grams = qty * UNIT_TO_GRAMS[unit];
        }

        const factor = grams / 100;
        return {
            name: bestMatch.name,
            grams: Math.round(grams),
            b: bestMatch.b100 * factor,
            f: bestMatch.f100 * factor,
            u: bestMatch.u100 * factor,
            k: bestMatch.k100 * factor
        };
    }

    function parseMealText(input) {
        const indexed = buildCatalogIndex();
        const segments = input.split(/[,;\n+]+|\s+(?:и|плюс|да)\s+/i);
        let totalB = 0, totalF = 0, totalU = 0, totalK = 0, count = 0;
        const items = [];
        for (const seg of segments) {
            const res = parseSegment(seg, indexed);
            if (res) {
                totalB += res.b;
                totalF += res.f;
                totalU += res.u;
                totalK += res.k;
                count++;
                items.push({ name: res.name, grams: res.grams, k: Math.round(res.k) });
            }
        }
        return { totalB, totalF, totalU, totalK, count, items };
    }

    return { parseMealText };
})();

window.OfflineFoodParser = OfflineFoodParser;

window.autoParseFood = () => {
    const text = (document.getElementById("smartFoodInput").value || "").trim();
    const previewEl = document.getElementById("smartFoodPreview");
    if (!text) {
        if (previewEl) {
            previewEl.style.display = "none";
            previewEl.innerHTML = "";
        }
        return;
    }
    const parsed = OfflineFoodParser.parseMealText(text);
    if (parsed.count > 0) {
        document.getElementById("foodName").value = text.substring(0, 40);
        document.getElementById("foodB").value = Math.round(parsed.totalB);
        document.getElementById("foodF").value = Math.round(parsed.totalF);
        document.getElementById("foodU").value = Math.round(parsed.totalU);
        document.getElementById("foodKcal").value = Math.round(parsed.totalK);
        if (previewEl) {
            const summary = parsed.items
                .map(it => `${escapeHtml(it.name)} (${it.grams}г · ${it.k} ккал)`)
                .join(" + ");
            previewEl.style.display = "block";
            previewEl.innerHTML = `✅ Понял как: <b>${summary}</b> = <b>${Math.round(parsed.totalK)} ккал</b>`;
        }
    } else if (previewEl) {
        previewEl.style.display = "block";
        previewEl.innerHTML = `<span class="text-muted">❓ Оффлайн не распознал продукты — проверь формулировку (напр. «200г каши, 3 яйца») или вбей КБЖУ вручную.</span>`;
    }
};

// --- Quick Single-Food Search & Grams Calculator ---
let selectedQuickFoodKey = "";

function getQuickFoodEntryMap() {
    const map = {};
    const base = window.getPotIngredients(false);
    Object.keys(base).forEach(k => {
        if (!base[k]?.dryGrain) map[k] = base[k];
    });
    // Include dry grains as fallback when explicitly searched
    Object.keys(base).forEach(k => {
        if (!map[k]) map[k] = base[k];
    });
    return map;
}

window.renderQuickFoodCatalog = () => {
    const listBox = document.getElementById("quickFoodResults");
    if (!listBox) return;
    const qRaw = (document.getElementById("quickFoodSearchInput")?.value || "")
        .toLowerCase()
        .replace(/ё/g, "е")
        .trim();

    const catalog = getQuickFoodEntryMap();
    const keys = Object.keys(catalog).filter(k => {
        const item = catalog[k];
        if (!qRaw && item.dryGrain) return false; // prioritize ready-to-eat items when search is empty
        if (!qRaw) return true;
        const hay = [k, ...(item.aliases || [])].join(" ").toLowerCase().replace(/ё/g, "е");
        return qRaw.split(/\s+/).every(tok => hay.includes(tok));
    });

    const sorted = keys.sort((a, b) => a.localeCompare(b, "ru")).slice(0, 18);
    if (sorted.length === 0) {
        listBox.innerHTML = `<div class="text-xs text-muted p-2">Ничего не найдено. Добавь свой продукт через «⚙️ Свой продукт» в Кастрюле или вбей КБЖУ ниже.</div>`;
        return;
    }

    listBox.innerHTML = sorted.map(k => {
        const d = catalog[k];
        const isSel = selectedQuickFoodKey === k;
        const label = k.charAt(0).toUpperCase() + k.slice(1);
        const unitHint = d.pieceGrams ? ` · порц/шт ~${d.pieceGrams}г` : "";
        return `
            <button type="button" class="city-result-item" style="min-height:40px; padding:6px 10px; ${isSel ? "border-color:var(--primary); background:rgba(187,134,252,0.16);" : ""}" onclick="selectQuickFoodProduct('${escapeHtml(k.replace(/'/g, "\\'"))}')">
                <div style="flex:1; min-width:0;">
                    <div class="text-xs font-bold" style="white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escapeHtml(label)}</div>
                    <div class="text-xs text-muted">${Math.round(d.k)} ккал/100г · Б${d.b} Ж${d.f} У${d.u}${escapeHtml(unitHint)}</div>
                </div>
                <span class="badge-pill">${isSel ? "✓" : "+"}</span>
            </button>
        `;
    }).join("");
};

window.selectQuickFoodProduct = (key) => {
    const catalog = getQuickFoodEntryMap();
    if (!catalog[key]) return;
    selectedQuickFoodKey = key;
    const item = catalog[key];
    const gramsEl = document.getElementById("quickFoodGramsInput");
    if (gramsEl && (!gramsEl.value || Number(gramsEl.value) <= 0)) {
        gramsEl.value = String(item.pieceGrams || 100);
    }
    window.renderQuickFoodCatalog();
    window.recalcQuickFoodPreview(true);
};

window.recalcQuickFoodPreview = (syncFormInputs = true) => {
    const prevEl = document.getElementById("quickFoodCalcPreview");
    const gramsEl = document.getElementById("quickFoodGramsInput");
    const catalog = getQuickFoodEntryMap();
    const item = selectedQuickFoodKey ? catalog[selectedQuickFoodKey] : null;
    if (!item) {
        if (prevEl) prevEl.innerText = "Выбери продукт из списка выше и укажи граммы.";
        return null;
    }
    const g = Math.max(1, Math.min(5000, parseFloat(gramsEl?.value) || item.pieceGrams || 100));
    const factor = g / 100;
    const b = Math.round(item.b * factor);
    const f = Math.round(item.f * factor);
    const u = Math.round(item.u * factor);
    const k = Math.round(item.k * factor);
    const title = `${selectedQuickFoodKey.charAt(0).toUpperCase() + selectedQuickFoodKey.slice(1)} (${Math.round(g)}г)`;

    if (prevEl) {
        prevEl.innerHTML = `✅ <b>${escapeHtml(title)}</b> → <b>${k} ккал</b> · Б:${b}г Ж:${f}г У:${u}г`;
    }
    if (syncFormInputs) {
        const n = document.getElementById("foodName");
        const kEl = document.getElementById("foodKcal");
        const bEl = document.getElementById("foodB");
        const fEl = document.getElementById("foodF");
        const uEl = document.getElementById("foodU");
        if (n) n.value = title.slice(0, 60);
        if (kEl) kEl.value = String(k);
        if (bEl) bEl.value = String(b);
        if (fEl) fEl.value = String(f);
        if (uEl) uEl.value = String(u);
    }
    return { name: title, b, f, u, kcal: k };
};

window.addQuickFoodToLog = () => {
    const calc = window.recalcQuickFoodPreview(false);
    if (!calc) return showToast("Сначала выбери продукт из поиска!");
    if (!window.commitFoodEntry) return;
    const ok = window.commitFoodEntry(calc);
    if (!ok) return;
    selectedQuickFoodKey = "";
    const sEl = document.getElementById("quickFoodSearchInput");
    const gEl = document.getElementById("quickFoodGramsInput");
    if (sEl) sEl.value = "";
    if (gEl) gEl.value = "";
    window.recalcQuickFoodPreview(false);
    window.renderQuickFoodCatalog();
};

// --- Native Speech Recognizer (Food, Photographer Hint & Trainer Chat; zero RECORD_AUDIO permission) ---
let activeVoiceTarget = null;

function launchUnifiedVoiceInput(promptText, targetConfig) {
    if (!window.assertVaultUnlocked()) return;
    activeVoiceTarget = targetConfig;

    if (window.AndroidBridge && window.AndroidBridge.startVoiceInputAsync) {
        if (window.AndroidBridge.canUseVoiceInput && !window.AndroidBridge.canUseVoiceInput()) {
            showToast("🎤 Голосовой сервис не найден — используй микрофон клавиатуры");
            return;
        }
        window.AndroidBridge.startVoiceInputAsync(promptText, "onUnifiedVoiceResult");
        return;
    }
    if (window.AndroidBridge && window.AndroidBridge.startVoiceFoodAsync) {
        window.AndroidBridge.startVoiceFoodAsync("onUnifiedVoiceResult");
        return;
    }

    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
        return showToast("Голосовой ввод недоступен на этом устройстве (используй микрофон клавиатуры)");
    }
    const recognition = new SpeechRec();
    recognition.lang = "ru-RU";
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    recognition.onresult = (event) => {
        const transcript = event.results[0]?.[0]?.transcript || "";
        window.onUnifiedVoiceResult(JSON.stringify({ ok: Boolean(transcript.trim()), text: transcript }));
    };
    recognition.onerror = (event) => showToast("Ошибка голоса: " + event.error);
    recognition.start();
    showToast("🎤 Говори...");
}

window.onUnifiedVoiceResult = (resStr) => {
    try {
        const res = JSON.parse(resStr);
        if (res.locked || !VaultSession.unlocked) return;
        if (res.cancelled) return;
        if (!res.ok || !res.text) {
            if (res.error) showToast("⚠️ " + res.error);
            return;
        }
        const cfg = activeVoiceTarget;
        if (!cfg || !cfg.inputId) return;
        const el = document.getElementById(cfg.inputId);
        if (!el) return;

        const clean = String(res.text).trim();
        if (cfg.append && el.value.trim()) {
            el.value = el.value.trim() + " " + clean;
        } else {
            el.value = clean;
        }
        if (typeof cfg.onAfter === "function") cfg.onAfter(clean);
        el.focus();
        showToast("🎤 Распознано");
    } catch (_) {}
};

window.initVoiceFoodButton = () => {
    ["btnVoiceFood", "btnVoicePhoto", "btnVoicePhotoNote", "btnVoiceDossier", "btnVoiceChat"].forEach(id => {
        const btn = document.getElementById(id);
        if (btn) btn.style.display = "inline-flex";
    });
};

window.startVoiceFood = () => {
    launchUnifiedVoiceInput("Назови еду и вес...", {
        inputId: "smartFoodInput",
        append: false,
        onAfter: () => { if (window.autoParseFood) window.autoParseFood(); }
    });
};

window.onVoiceFoodResult = window.onUnifiedVoiceResult;

window.startVoicePhotoHint = () => {
    launchUnifiedVoiceInput("Надиктуй подсказку к фото (размер, масло, соус)...", {
        inputId: "photoContextInput",
        append: true
    });
};

window.startVoicePhotoManualNote = () => {
    launchUnifiedVoiceInput("Надиктуй что съел или комментарий к блюду...", {
        inputId: "photoManualNoteInput",
        append: true
    });
};

window.startVoiceDossierText = () => {
    launchUnifiedVoiceInput("Надиктуй текст для личного досье...", {
        inputId: "dossierFullText",
        append: true,
        onAfter: () => { if (window.saveDossier) window.saveDossier(); }
    });
};

window.startVoiceChat = () => {
    launchUnifiedVoiceInput("Скажи тренеру (вопрос или что съел/выпил/принял)...", {
        inputId: "chatInput",
        append: true
    });
};

// --- Native Compressed Food Photo Picker & Camera Capture (1024px RGB_565 JPEG 80%) ---
function ensureVisionKeyReadyOrWarn() {
    if (window.syncApiKeysFromInputs) window.syncApiKeysFromInputs(false);
    const keys = AppState.apiKeys || {};
    const hasKey = Boolean(keys.hasVisionKey || keys.hasTrainerKey || (keys.visionKey || "").trim() || (keys.trainerKey || "").trim());
    if (!hasKey) {
        showToast("🔑 Сначала вставь Gemini API ключ в ⚙️ Настройки!");
        return false;
    }
    return true;
}

window.takeFoodCameraPhoto = () => {
    if (!window.assertVaultUnlocked()) return;
    if (!ensureVisionKeyReadyOrWarn()) return;
    if (window.AndroidBridge && window.AndroidBridge.takeFoodPhotoAsync) {
        const statusEl = document.getElementById("photoStatusBox") || document.getElementById("foodImageStatus");
        if (statusEl) statusEl.innerHTML = "<span class='text-muted'>📸 Открываю камеру...</span>";
        window.AndroidBridge.takeFoodPhotoAsync("onFoodPhotoPicked");
    } else {
        const inp = document.getElementById("foodVisionInput");
        if (inp) inp.click();
    }
};

window.pickFoodPhoto = () => {
    if (!window.assertVaultUnlocked()) return;
    if (!ensureVisionKeyReadyOrWarn()) return;
    if (window.AndroidBridge && window.AndroidBridge.pickAndCompressFoodPhotoAsync) {
        const statusEl = document.getElementById("photoStatusBox") || document.getElementById("foodImageStatus");
        if (statusEl) statusEl.innerHTML = "<span class='text-muted'>🖼 Выбор и сжатие фото...</span>";
        window.AndroidBridge.pickAndCompressFoodPhotoAsync("onFoodPhotoPicked");
    } else {
        const inp = document.getElementById("foodVisionInput");
        if (inp) inp.click();
    }
};

window.onFoodPhotoPicked = (resStr) => {
    const statusBox = document.getElementById("photoStatusBox");
    const nutritionStatus = document.getElementById("foodImageStatus");
    const setStat = (html) => {
        if (statusBox) statusBox.innerHTML = html;
        if (nutritionStatus) nutritionStatus.innerHTML = html;
    };

    try {
        const res = JSON.parse(resStr);
        if (res.locked || !VaultSession.unlocked) return;
        if (res.cancelled) {
            setStat("");
            return;
        }
        if (!res.ok || !res.base64) {
            setStat(`<span class="text-danger">❌ ${escapeHtml(res.error || "Ошибка фото")}</span>`);
            return;
        }
        if (window.analyzeFoodImageBase64) {
            window.analyzeFoodImageBase64(res.base64, res.mimeType || "image/jpeg");
        }
    } catch (_) {
        setStat(`<span class="text-danger">❌ Ошибка обработки фото</span>`);
    }
};

window.analyzeFoodImageFallback = (event) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (!ensureVisionKeyReadyOrWarn()) return;
    const reader = new FileReader();
    reader.onload = (e) => {
        const dataUrl = String(e.target.result || "");
        const base64data = dataUrl.split(",")[1];
        if (base64data && window.analyzeFoodImageBase64) {
            window.analyzeFoodImageBase64(base64data, file.type || "image/jpeg");
        }
    };
    reader.readAsDataURL(file);
};

// --- Pot Builder (Мега-Варка) with Event Delegation, Search & Live Macro Preview ---
let currentPotType = "";
let currentPotRows = [];
let potRowCounter = 0;
let potIngredientFilter = "";

function bindPotEvents() {
    const container = document.getElementById("potCalculator");
    if (!container || container.dataset.delegated) return;
    container.dataset.delegated = "1";

    container.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-action]");
        if (!btn) return;
        const action = btn.dataset.action;
        const type = btn.dataset.potType || currentPotType;

        if (action === "eat-pot") window.eatActivePotGrams(type);
        else if (action === "new-pot") window.startNewPot(type);
        else if (action === "load-recipe") window.loadPotRecipe(type);
        else if (action === "save-recipe") window.savePotRecipe(type);
        else if (action === "remove-row") window.removePotRow(safeParseInt(btn.dataset.rowId, -1));
        else if (action === "add-row") window.addPotRow();
        else if (action === "quick-add-pot-ing") window.quickAddPotIngredient(btn.dataset.ingKey || "");
        else if (action === "open-custom-ing") window.openCustomIngredientModal();
        else if (action === "apply-tare") window.applyTareToGross();
        else if (action === "calc-pot") window.calcPot();
    });

    container.addEventListener("change", (e) => {
        const sel = e.target.closest("[data-row-field='ingredientKey']");
        if (sel) {
            window.updatePotRow(safeParseInt(sel.dataset.rowId, -1), "ingredientKey", sel.value);
            window.updatePotLivePreview();
            return;
        }
        const tareInp = e.target.closest("#potTareWeight");
        if (tareInp) {
            window.updatePotTare(currentPotType, tareInp.value);
        }
    });

    container.addEventListener("input", (e) => {
        const gInp = e.target.closest("[data-row-field='grams']");
        if (gInp) {
            window.updatePotRow(safeParseInt(gInp.dataset.rowId, -1), "grams", gInp.value);
            window.updatePotLivePreview();
            return;
        }
        if (e.target && e.target.id === "potNetWeight") {
            window.updatePotLivePreview();
            return;
        }
        if (e.target && e.target.id === "potIngSearchInput") {
            potIngredientFilter = e.target.value || "";
            window.renderPotQuickPickChips();
            window.renderPotRowsOnly();
        }
    });
}

window.openPotModal = (type) => {
    bindPotEvents();
    currentPotType = type;
    const container = document.getElementById("potCalculator");
    container.style.display = "block";
    if (AppState.activePots && AppState.activePots[type]) {
        window.renderActivePot(type);
    } else {
        window.startNewPot(type);
    }
};

window.renderActivePot = (type) => {
    bindPotEvents();
    const container = document.getElementById("potCalculator");
    const pot = AppState.activePots[type];
    if (!pot) return window.startNewPot(type);

    container.innerHTML = `
        <h4 class="${type === "green" ? "text-success" : "text-warning"} mb-1 text-center">
            ${type === "green" ? "🟢 Зеленая (3л)" : "🌼 Белая (2л)"} — Активная!
        </h4>
        <div class="card" style="border-color:${type === "green" ? "#2ecc71" : "#f1c40f"};">
            <p class="font-bold mb-1">${escapeHtml(pot.name)}</p>
            <p class="text-sm mb-1">Осталось: <span class="text-primary font-bold">${pot.remainingWeight}</span> г (из ${pot.totalWeight} г)</p>
            <p class="text-xs text-muted mb-2">На 100г: ${Math.round(pot.k100)} ккал | Б:${pot.b100.toFixed(1)} Ж:${pot.f100.toFixed(1)} У:${pot.u100.toFixed(1)}</p>
            <hr class="border-gray">
            <p class="text-xs mb-1 font-bold">Сколько грамм ты сейчас съел?</p>
            <div class="flex gap-2">
                <input type="number" id="eatenPotGramsActive" placeholder="Напр. 300" style="flex:1">
                <button class="btn btn-primary btn-sm" style="width:auto;" data-action="eat-pot" data-pot-type="${escapeHtml(type)}">Съесть</button>
            </div>
            <button class="btn btn-outline btn-sm mt-2 text-danger" data-action="new-pot" data-pot-type="${escapeHtml(type)}">🗑 Сбросить и сварить новую</button>
        </div>
    `;
};

window.startNewPot = (type) => {
    bindPotEvents();
    currentPotType = type;
    potIngredientFilter = "";
    currentPotRows = [];
    potRowCounter = 0;
    if (type === "green") {
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "гречка сухая", grams: "" });
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "курица", grams: "" });
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "овощи", grams: "" });
    } else {
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "овсянка сухая", grams: "" });
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "молоко", grams: "" });
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "изюм", grams: "" });
        currentPotRows.push({ id: potRowCounter++, ingredientKey: "банан", grams: "" });
    }
    window.renderPotBuilder();
};

window.addPotRow = (defaultKey = "", defaultGrams = "") => {
    currentPotRows.push({ id: potRowCounter++, ingredientKey: defaultKey, grams: defaultGrams });
    window.renderPotRowsOnly();
    window.updatePotLivePreview();
};

window.quickAddPotIngredient = (key) => {
    if (!key) return;
    const emptyRow = currentPotRows.find(r => !r.ingredientKey);
    if (emptyRow) {
        emptyRow.ingredientKey = key;
    } else {
        currentPotRows.push({ id: potRowCounter++, ingredientKey: key, grams: "" });
    }
    potIngredientFilter = "";
    const sInp = document.getElementById("potIngSearchInput");
    if (sInp) sInp.value = "";
    window.renderPotQuickPickChips();
    window.renderPotRowsOnly();
    window.updatePotLivePreview();
    showToast(`➕ Добавлен: ${key}`);
};

window.removePotRow = (id) => {
    currentPotRows = currentPotRows.filter(r => r.id !== id);
    window.renderPotRowsOnly();
    window.updatePotLivePreview();
};

window.updatePotRow = (id, field, value) => {
    const row = currentPotRows.find(r => r.id === id);
    if (row) row[field] = value;
};

function getFilteredPotIngredientKeys(ingredients, selectedKey = "") {
    const q = String(potIngredientFilter || "").toLowerCase().replace(/ё/g, "е").trim();
    const allKeys = Object.keys(ingredients).sort((a, b) => a.localeCompare(b, "ru"));
    if (!q) return allKeys;
    const toks = q.split(/\s+/);
    return allKeys.filter(k => {
        if (k === selectedKey) return true;
        const item = ingredients[k];
        const hay = [k, ...(item?.aliases || [])].join(" ").toLowerCase().replace(/ё/g, "е");
        return toks.every(t => hay.includes(t));
    });
}

window.renderPotQuickPickChips = () => {
    const box = document.getElementById("potQuickAddRow");
    if (!box) return;
    const ingredients = window.getPotIngredients(true);
    const keys = getFilteredPotIngredientKeys(ingredients);
    const showList = potIngredientFilter.trim()
        ? keys.slice(0, 12)
        : ["овсянка сухая", "гречка сухая", "рис сухой", "крупа пшеничная (сухая)", "пшено (сухая крупа)", "курица", "свинина (мякоть)", "молоко", "банан", "изюм", "масло"].filter(k => ingredients[k]);
    if (showList.length === 0) {
        box.innerHTML = `<span class="text-xs text-muted">Не найдено в базе кастрюли</span>`;
        return;
    }
    box.innerHTML = showList.map(k => {
        const label = k.charAt(0).toUpperCase() + k.slice(1);
        return `<button type="button" class="preset-chip" data-action="quick-add-pot-ing" data-ing-key="${escapeHtml(k)}">+ ${escapeHtml(label)}</button>`;
    }).join("");
};

window.renderPotRowsOnly = () => {
    const wrap = document.getElementById("potBuilderRowsWrap");
    if (!wrap) return;
    const ingredients = window.getPotIngredients(true);
    wrap.innerHTML = currentPotRows.map(row => {
        const mappedSelected = LEGACY_POT_DRY_MAP[row.ingredientKey] || row.ingredientKey;
        row.ingredientKey = mappedSelected;
        const keys = getFilteredPotIngredientKeys(ingredients, mappedSelected);
        const options = keys.map(k =>
            `<option value="${escapeHtml(k)}" ${mappedSelected === k ? "selected" : ""}>${escapeHtml(k.charAt(0).toUpperCase() + k.slice(1))}</option>`
        ).join("");
        return `
            <div class="flex gap-1 align-center">
                <select style="flex:2; min-width:0;" data-row-id="${row.id}" data-row-field="ingredientKey">
                    <option value="" disabled ${!mappedSelected ? "selected" : ""}>Выбери...</option>
                    ${options}
                </select>
                <input type="number" style="flex:1; min-width:0;" placeholder="г (сырой)" value="${escapeHtml(row.grams)}" data-row-id="${row.id}" data-row-field="grams">
                <button class="btn btn-danger btn-sm" style="width:auto; flex-shrink:0;" data-action="remove-row" data-row-id="${row.id}">✖</button>
            </div>
        `;
    }).join("");
};

window.updatePotLivePreview = () => {
    const box = document.getElementById("potLivePreview");
    if (!box) return;
    const ingredients = window.getPotIngredients(true);
    let b = 0, f = 0, u = 0, k = 0, rawWeight = 0;
    currentPotRows.forEach(row => {
        const key = LEGACY_POT_DRY_MAP[row.ingredientKey] || row.ingredientKey;
        const g = parseFloat(row.grams);
        const data = key ? ingredients[key] : null;
        if (data && !isNaN(g) && g > 0) {
            b += (data.b * g / 100);
            f += (data.f * g / 100);
            u += (data.u * g / 100);
            k += (data.k * g / 100);
            rawWeight += g;
        }
    });
    if (rawWeight <= 0) {
        box.innerHTML = `<span class="text-muted">Укажи сырой вес ингредиентов в граммах — кастрюля сама посчитает весь котёл и КБЖУ на 100г готовой каши.</span>`;
        return;
    }
    const netEl = document.getElementById("potNetWeight");
    const netVal = parseFloat(netEl?.value);
    const finalW = (!isNaN(netVal) && netVal >= 10) ? netVal : rawWeight;
    const k100 = Math.round((k / finalW) * 100);
    const b100 = ((b / finalW) * 100).toFixed(1);
    const f100 = ((f / finalW) * 100).toFixed(1);
    const u100 = ((u / finalW) * 100).toFixed(1);
    box.innerHTML = `
        <div>🍲 Сырой вес: <b>${Math.round(rawWeight)}г</b> · Готовая база: <b>${Math.round(finalW)}г</b></div>
        <div class="text-primary">Весь котёл: <b>${Math.round(k)} ккал</b> (Б:${Math.round(b)} Ж:${Math.round(f)} У:${Math.round(u)}) · На 100г: <b>${k100} ккал</b> (Б${b100} Ж${f100} У${u100})</div>
    `;
};

window.renderPotBuilder = () => {
    bindPotEvents();
    const container = document.getElementById("potCalculator");

    container.innerHTML = `
        <div class="flex justify-between align-center mb-2 gap-1">
            <h4 class="${currentPotType === "green" ? "text-success" : "text-warning"}">
                ${currentPotType === "green" ? "🟢 Зеленая (3л)" : "🌼 Белая (2л)"}
            </h4>
            <div class="flex gap-1">
                <button class="btn btn-outline btn-sm" style="width:auto;" data-action="load-recipe" data-pot-type="${escapeHtml(currentPotType)}">📥 Загр.</button>
                <button class="btn btn-outline btn-sm" style="width:auto;" data-action="save-recipe" data-pot-type="${escapeHtml(currentPotType)}">💾 Сохр.</button>
            </div>
        </div>
        <div class="input-group mb-2">
            <input type="text" id="potIngSearchInput" value="${escapeHtml(potIngredientFilter)}" placeholder="🔍 Поиск ингредиента (напр: овсянка, пшено, банан...)">
        </div>
        <div id="potQuickAddRow" class="preset-chip-row mb-2"></div>
        <div id="potBuilderRowsWrap" class="flex-col gap-2 mb-2"></div>
        <div class="grid-2 gap-2 mb-2">
            <button class="btn btn-outline btn-sm" data-action="add-row">+ Строка</button>
            <button class="btn btn-outline btn-sm" data-action="open-custom-ing">⚙️ Свой продукт</button>
        </div>
        <div id="potLivePreview" class="card bg-dark text-xs mb-2" style="padding:8px 10px; border-color:rgba(187,134,252,0.35);"></div>
        <div class="card mb-2" style="border-style:dashed; padding:10px;">
            <p class="text-xs font-bold text-center mb-1">⚖️ Взвешивание готовой кастрюли</p>
            <div class="grid-2 gap-2 mb-2">
                <div class="input-group">
                    <label>Пустая тара (г)</label>
                    <input type="number" id="potTareWeight" value="${(AppState.potTare && AppState.potTare[currentPotType]) || 0}">
                </div>
                <div class="input-group">
                    <label>Вес с едой (г)</label>
                    <div class="flex gap-1">
                        <input type="number" id="potGrossWeight" placeholder="2500" style="flex:1; min-width:0;">
                        <button class="btn btn-outline btn-sm" style="width:auto; flex-shrink:0;" data-action="apply-tare">- Тара</button>
                    </div>
                </div>
            </div>
            <div class="input-group">
                <label class="text-primary">ЧИСТЫЙ вес готовой еды (г)</label>
                <input type="number" id="potNetWeight" placeholder="Если пусто — возьмётся сырой вес">
            </div>
        </div>
        <button class="btn btn-primary btn-sm" data-action="calc-pot">🔥 Сварить кастрюлю</button>
    `;
    window.renderPotQuickPickChips();
    window.renderPotRowsOnly();
    window.updatePotLivePreview();
};

window.updatePotTare = (type, val) => {
    if (!window.assertVaultUnlocked()) return;
    const v = safeParseInt(val, 0);
    if (v >= 0) {
        AppState.potTare[type] = v;
        saveUIState();
    }
};

window.applyTareToGross = () => {
    const gross = parseFloat(document.getElementById("potGrossWeight").value);
    const tareInp = document.getElementById("potTareWeight");
    let tare = (AppState.potTare && AppState.potTare[currentPotType]) || 0;
    if (tareInp) {
        const parsedTare = parseFloat(tareInp.value);
        if (!isNaN(parsedTare) && parsedTare >= 0) {
            tare = Math.round(parsedTare);
            if (!AppState.potTare) AppState.potTare = {};
            AppState.potTare[currentPotType] = tare;
        }
    }
    if (!isNaN(gross) && gross > tare) {
        document.getElementById("potNetWeight").value = Math.round(gross - tare);
        window.updatePotLivePreview();
        showToast("Тара вычтена!");
    } else {
        showToast("Вес с едой должен быть больше тары!");
    }
};

window.savePotRecipe = (type) => {
    if (!window.assertVaultUnlocked()) return;
    const validRows = currentPotRows.filter(r => r.ingredientKey && r.grams);
    if (validRows.length === 0) return showToast("Нет ингредиентов для сохранения!");
    AppState.potRecipes[type] = validRows.map(r => ({ k: r.ingredientKey, g: r.grams }));
    saveUIState();
    showToast("💾 Рецепт сохранён!");
};

window.loadPotRecipe = (type) => {
    const rec = AppState.potRecipes && AppState.potRecipes[type];
    if (!rec || rec.length === 0) return showToast("Нет сохранённого рецепта!");
    currentPotRows = [];
    potRowCounter = 0;
    rec.forEach(r => {
        const mappedKey = LEGACY_POT_DRY_MAP[r.k] || r.k;
        currentPotRows.push({ id: potRowCounter++, ingredientKey: mappedKey, grams: r.g });
    });
    window.renderPotBuilder();
    showToast("📥 Рецепт загружен!");
};

window.openCustomIngredientModal = () => {
    if (!window.assertVaultUnlocked()) return;
    window.openAppModal("⚙️ Новый продукт в базу", `
        <div class="flex-col gap-2">
            <input type="text" id="custIngName" placeholder="Название (напр: Индейка)">
            <div class="grid-2 gap-2">
                <input type="number" id="custIngK" placeholder="Ккал / 100г">
                <input type="number" id="custIngB" placeholder="Белки / 100г">
            </div>
            <div class="grid-2 gap-2">
                <input type="number" id="custIngF" placeholder="Жиры / 100г">
                <input type="number" id="custIngU" placeholder="Углеводы / 100г">
            </div>
            <button class="btn btn-success mt-1" onclick="saveCustomIngredientFromModal()">Сохранить продукт</button>
        </div>
    `);
};

window.saveCustomIngredientFromModal = () => {
    if (!window.assertVaultUnlocked()) return;
    const name = (document.getElementById("custIngName").value || "").trim().toLowerCase();
    const k = parseFloat(document.getElementById("custIngK").value);
    const b = parseFloat(document.getElementById("custIngB").value);
    const f = parseFloat(document.getElementById("custIngF").value);
    const u = parseFloat(document.getElementById("custIngU").value);
    if (!name || isNaN(k) || isNaN(b) || isNaN(f) || isNaN(u) || k < 0 || b < 0 || f < 0 || u < 0) {
        return showToast("❌ Заполни все поля корректно (значения >= 0)");
    }
    AppState.customPotIngredients[name] = { b, f, u, k, pieceGrams: 100, aliases: [] };
    saveUIState();
    window.closeAppModal();
    window.renderPotBuilder();
    showToast(`✅ Добавлен продукт: ${name}`);
};

window.calcPot = () => {
    if (!window.assertVaultUnlocked()) return;
    let b = 0, f = 0, u = 0, k = 0, rawWeight = 0;
    const ingredients = window.getPotIngredients();

    currentPotRows.forEach(row => {
        const resolvedKey = LEGACY_POT_DRY_MAP[row.ingredientKey] || row.ingredientKey;
        const g = parseFloat(row.grams);
        if (resolvedKey && !isNaN(g) && g > 0 && ingredients[resolvedKey]) {
            const data = ingredients[resolvedKey];
            b += (data.b * g / 100);
            f += (data.f * g / 100);
            u += (data.u * g / 100);
            k += (data.k * g / 100);
            rawWeight += g;
        }
    });

    if (rawWeight === 0) return showToast("Введи сырой вес ингредиентов!");

    let finalWeight = rawWeight;
    const netVal = parseFloat(document.getElementById("potNetWeight").value);
    if (!isNaN(netVal) && netVal > 0) finalWeight = netVal;
    if (!Number.isFinite(finalWeight) || finalWeight < 10) {
        return showToast("Вес готовой кастрюли должен быть не менее 10 г!");
    }

    const mainIng = currentPotRows[0]?.ingredientKey || "Кастрюля";
    const name = `${currentPotType === "green" ? "Мясная" : "Молочная"} (${mainIng.charAt(0).toUpperCase() + mainIng.slice(1)})`;

    const potData = {
        batchId: "BATCH_" + Date.now().toString(36).toUpperCase(),
        name,
        totalWeight: Math.round(finalWeight),
        remainingWeight: Math.round(finalWeight),
        k100: (k / finalWeight) * 100,
        b100: (b / finalWeight) * 100,
        f100: (f / finalWeight) * 100,
        u100: (u / finalWeight) * 100
    };

    AppState.activePots[currentPotType] = potData;
    window.logEvent("pot_batch_created", potData);
    saveUIState();
    showToast(`✅ Кастрюля сварена (${potData.totalWeight} г)!`);
    window.renderActivePot(currentPotType);
};

window.eatActivePotGrams = (type) => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    const pot = AppState.activePots[type];
    if (!pot) return;
    const eaten = parseFloat(document.getElementById("eatenPotGramsActive").value);
    if (isNaN(eaten) || eaten <= 0) return showToast("Укажи сколько съел!");
    if (eaten > pot.remainingWeight) return showToast(`В кастрюле осталось только ${pot.remainingWeight} г!`);

    const k = Math.round((pot.k100 * eaten) / 100);
    const b = Math.round((pot.b100 * eaten) / 100);
    const f = Math.round((pot.f100 * eaten) / 100);
    const u = Math.round((pot.u100 * eaten) / 100);
    const label = `${pot.name} [${eaten}г]`;
    const timeStr = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });

    pot.remainingWeight = Math.round(pot.remainingWeight - eaten);
    const ev = window.logEvent("food", {
        name: label,
        B: b,
        F: f,
        U: u,
        Kcal: k,
        type: "batch_portion_eaten",
        remaining: pot.remainingWeight,
        time: timeStr
    });

    AppState.food.totalB += b;
    AppState.food.totalF += f;
    AppState.food.totalU += u;
    AppState.food.totalKcal += k;
    AppState.todayFoodItems.push({ eventId: ev?.id || "", name: label, b, f, u, k, time: timeStr });

    if (pot.remainingWeight <= 0) {
        AppState.activePots[type] = null;
        document.getElementById("potCalculator").style.display = "none";
        showToast(`✅ Съедено ${eaten}г! Кастрюля доедена.`);
    } else {
        window.renderActivePot(type);
        showToast(`✅ +${k} ккал. Осталось в кастрюле: ${pot.remainingWeight}г`);
    }
    if (window.recomputeDay) window.recomputeDay(window.todayKey());
    window.updateFoodUI();
    saveUIState();
};

document.addEventListener("DOMContentLoaded", () => {
    bindPotEvents();
    window.initVoiceFoodButton();
});
