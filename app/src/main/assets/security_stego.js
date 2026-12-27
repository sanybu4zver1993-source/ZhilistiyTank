"use strict";

// --- Exact Decimal Recursive-Descent Math Evaluator (BigInt rational, No eval / No float drift) ---
const CALC_DIV_SCALE = 16;

function decNormalize(n, s) {
    if (n === 0n) return { n: 0n, s: 0 };
    let num = n;
    let scale = s;
    while (scale > 0 && num % 10n === 0n) {
        num /= 10n;
        scale -= 1;
    }
    return { n: num, s: scale };
}

function decFromToken(tok) {
    const clean = String(tok || "").replace(/,/g, ".");
    const parts = clean.split(".");
    if (parts.length > 2) throw new Error("Num");
    const intPart = parts[0] || "0";
    const fracPart = parts[1] || "";
    const digits = (intPart + fracPart).replace(/^0+(?=\d)/, "") || "0";
    return decNormalize(BigInt(digits), fracPart.length);
}

function decPow10(exp) {
    return 10n ** BigInt(Math.max(0, exp));
}

function decAdd(a, b) {
    const ms = Math.max(a.s, b.s);
    const an = a.n * decPow10(ms - a.s);
    const bn = b.n * decPow10(ms - b.s);
    return decNormalize(an + bn, ms);
}

function decSub(a, b) {
    return decAdd(a, { n: -b.n, s: b.s });
}

function decRoundHalfUp(n, currentScale, targetScale) {
    if (currentScale <= targetScale) return decNormalize(n, currentScale);
    const diff = currentScale - targetScale;
    const neg = n < 0n;
    const absN = neg ? -n : n;
    const divBy = decPow10(diff - 1);
    const shifted = absN / divBy;
    const guard = shifted % 10n;
    let q = shifted / 10n;
    if (guard >= 5n) q += 1n;
    return decNormalize(neg ? -q : q, targetScale);
}

function decMul(a, b) {
    const res = decNormalize(a.n * b.n, a.s + b.s);
    return res.s > 24 ? decRoundHalfUp(res.n, res.s, CALC_DIV_SCALE) : res;
}

function decDiv(a, b) {
    if (b.n === 0n) throw new Error("Div0");
    const neg = (a.n < 0n) !== (b.n < 0n);
    const aAbs = a.n < 0n ? -a.n : a.n;
    const bAbs = b.n < 0n ? -b.n : b.n;
    const shift = CALC_DIV_SCALE + 1 + b.s - a.s;
    const num = shift >= 0 ? aAbs * decPow10(shift) : aAbs;
    const den = shift < 0 ? bAbs * decPow10(-shift) : bAbs;
    const qGuard = num / den;
    const guard = qGuard % 10n;
    let q = qGuard / 10n;
    if (guard >= 5n) q += 1n;
    return decNormalize(neg ? -q : q, CALC_DIV_SCALE);
}

function decToString(d) {
    const norm = decNormalize(d.n, d.s);
    if (norm.n === 0n) return "0";
    const neg = norm.n < 0n;
    const absStr = (neg ? -norm.n : norm.n).toString();
    let intStr = absStr;
    let fracStr = "";
    if (norm.s > 0) {
        if (absStr.length <= norm.s) {
            intStr = "0";
            fracStr = absStr.padStart(norm.s, "0");
        } else {
            const cut = absStr.length - norm.s;
            intStr = absStr.slice(0, cut);
            fracStr = absStr.slice(cut);
        }
        fracStr = fracStr.replace(/0+$/, "");
    }
    if (intStr.length > 18) throw new Error("Overflow");
    return (neg ? "-" : "") + intStr + (fracStr ? `.${fracStr}` : "");
}

function evaluateSafeMath(expr) {
    const normalized = String(expr || "")
        .replace(/\s+/g, "")
        .replace(/×/g, "*")
        .replace(/÷/g, "/")
        .replace(/−/g, "-")
        .replace(/,/g, ".");
    if (!normalized) throw new Error("Empty");
    const tokens = normalized.match(/\d+(?:\.\d+)?|\.\d+|[+\-*/()%]/g);
    if (!tokens || tokens.join("") !== normalized) {
        throw new Error("Invalid expression");
    }
    let pos = 0;

    function parseExpr() {
        let left = parseTerm();
        while (pos < tokens.length && (tokens[pos] === "+" || tokens[pos] === "-")) {
            const op = tokens[pos++];
            const right = parseTerm();
            left = op === "+" ? decAdd(left, right) : decSub(left, right);
        }
        return left;
    }

    function parseTerm() {
        let left = parseUnary();
        while (pos < tokens.length && (tokens[pos] === "*" || tokens[pos] === "/")) {
            const op = tokens[pos++];
            const right = parseUnary();
            left = op === "*" ? decMul(left, right) : decDiv(left, right);
        }
        return left;
    }

    function parseUnary() {
        const tok = tokens[pos];
        if (tok === "-") { pos++; return decSub({ n: 0n, s: 0 }, parseUnary()); }
        if (tok === "+") { pos++; return parseUnary(); }
        return parsePostfix();
    }

    function parsePostfix() {
        let val = parsePrimary();
        while (pos < tokens.length && tokens[pos] === "%") {
            pos++;
            val = decDiv(val, { n: 100n, s: 0 });
        }
        return val;
    }

    function parsePrimary() {
        if (pos >= tokens.length) throw new Error("Syntax");
        const tok = tokens[pos];
        if (tok === "(") {
            pos++;
            const val = parseExpr();
            if (tokens[pos++] !== ")") throw new Error("Paren");
            return val;
        }
        pos++;
        return decFromToken(tok);
    }

    const res = parseExpr();
    if (pos !== tokens.length) throw new Error("Syntax");
    return decToString(res);
}

function evaluateStealthCalc(expr) {
    if (window.AndroidBridge && window.AndroidBridge.evaluateCalculatorExpression) {
        const nativeRes = String(window.AndroidBridge.evaluateCalculatorExpression(String(expr || "")) || "");
        if (!nativeRes || nativeRes === "Err") {
            throw new Error("Err");
        }
        return nativeRes;
    }
    return evaluateSafeMath(expr);
}

// --- Stealth Calculator, Rolling 24-Token Ring & RAM-only Vault Gate ---
const CALC_KEYRING_MAX = 24;
let calcKeyRing = [];
let currentCalc = "";
let calcJustEvaluated = false;
let eqHoldTimer = null;
let eqLongPressTriggered = false;
let isUnlockingVault = false;
let unlockWatchdogTimer = null;
let activeUnlockSeq = 0;
let pendingUnlockReqSeq = 0;
let versionTapCount = 0;
let versionTapTimer = null;

window.cancelPendingUnlock = () => {
    activeUnlockSeq++;
    pendingUnlockReqSeq = 0;
    isUnlockingVault = false;
    clearTimeout(unlockWatchdogTimer);
    unlockWatchdogTimer = null;
};

window.clearCalcKeyRing = () => {
    calcKeyRing = [];
};

function pushKeyRingToken(tok) {
    const t = String(tok || "");
    if (!t) return;
    calcKeyRing.push(t);
    if (calcKeyRing.length > CALC_KEYRING_MAX) {
        calcKeyRing.splice(0, calcKeyRing.length - CALC_KEYRING_MAX);
    }
}

function buildUnlockCandidates() {
    const out = [];
    const seen = new Set();
    const addCand = (s) => {
        const clean = String(s || "").trim();
        if (clean.length >= 4 && clean.length <= CALC_KEYRING_MAX && !seen.has(clean)) {
            seen.add(clean);
            out.push(clean);
        }
    };
    const ringStr = calcKeyRing.join("");
    for (let start = 0; start < ringStr.length; start++) {
        const subWithEq = ringStr.slice(start);
        if (subWithEq.length >= 4) addCand(subWithEq);
        if (subWithEq.endsWith("=")) {
            const subNoEq = subWithEq.slice(0, -1);
            if (subNoEq.length >= 4) addCand(subNoEq);
        }
    }
    if (currentCalc.length >= 4) {
        addCand(currentCalc);
        addCand(currentCalc + "=");
    }
    return out;
}

function formatCalcForDisplay(expr) {
    if (!expr) return "0";
    return String(expr)
        .replace(/\*/g, "×")
        .replace(/\//g, "÷")
        .replace(/-/g, "−");
}

window.isStealthFacadeUiEnabled = () => {
    const stored = localStorage.getItem("vt_stealth_facade_ui");
    if (stored === "0") return false;
    if (stored === "1") return true;
    if (window.AndroidBridge && window.AndroidBridge.isStealthFacadeDefault) {
        try { return Boolean(window.AndroidBridge.isStealthFacadeDefault()); } catch (_) {}
    }
    return true;
};

window.applyStealthFacadeAppearance = () => {
    const overlay = document.getElementById("loginOverlay");
    if (!overlay) return;
    const calcBox = document.getElementById("calcModeContainer");
    const isCalcVisible = Boolean(calcBox && calcBox.style.display !== "none");
    const useCleanFacade = isCalcVisible && window.isStealthFacadeUiEnabled();
    overlay.classList.toggle("stealth-clean-facade", useCleanFacade);
};

async function hashBrowserPinWithSalt(pin, saltHex) {
    if (!window.crypto || !crypto.subtle) {
        throw new Error("WebCrypto недоступен в небезопасном контексте");
    }
    const enc = new TextEncoder();
    let buf = enc.encode(`${saltHex}:${pin}`);
    for (let i = 0; i < 1000; i++) {
        const digest = await crypto.subtle.digest("SHA-256", buf);
        buf = new Uint8Array(digest);
    }
    return Array.from(buf).map(b => b.toString(16).padStart(2, "0")).join("");
}

async function storeBrowserPinHash(role, pin) {
    const storageKey = `vt_browser_pin_hash_${role}`;
    localStorage.removeItem(`vt_browser_pin_${role}`);
    if (!pin) {
        localStorage.removeItem(storageKey);
        return;
    }
    const saltBytes = crypto.getRandomValues(new Uint8Array(16));
    const saltHex = Array.from(saltBytes).map(b => b.toString(16).padStart(2, "0")).join("");
    const hashHex = await hashBrowserPinWithSalt(pin, saltHex);
    localStorage.setItem(storageKey, JSON.stringify({ saltHex, hashHex }));
}

async function verifyBrowserPinHash(role, candidate) {
    localStorage.removeItem(`vt_browser_pin_${role}`);
    const raw = localStorage.getItem(`vt_browser_pin_hash_${role}`);
    if (!raw) return false;
    try {
        const parsed = JSON.parse(raw);
        if (!parsed.saltHex || !parsed.hashHex) return false;
        const candHash = await hashBrowserPinWithSalt(candidate, parsed.saltHex);
        if (candHash.length !== parsed.hashHex.length) return false;
        let diff = 0;
        for (let i = 0; i < candHash.length; i++) {
            diff |= candHash.charCodeAt(i) ^ parsed.hashHex.charCodeAt(i);
        }
        return diff === 0;
    } catch (_) {
        return false;
    }
}

window.openLockscreenSOS = () => {
    const appBox = document.getElementById("appContainer");
    if (VaultSession.unlocked) {
        document.body.classList.remove("lockscreen-sos-mode");
        document.getElementById("loginOverlay").style.display = "none";
        if (appBox) { appBox.style.display = "flex"; void appBox.offsetHeight; }
        window.showModule("sos");
        if (window.showSosCategory) window.showSosCategory("panic");
        return;
    }
    document.body.classList.add("lockscreen-sos-mode");
    document.getElementById("loginOverlay").style.display = "none";
    if (appBox) { appBox.style.display = "flex"; void appBox.offsetHeight; }
    document.querySelectorAll(".module").forEach(el => el.classList.remove("active"));
    const sosMod = document.getElementById("module-sos");
    if (sosMod) sosMod.classList.add("active");
    if (window.showSosCategory) window.showSosCategory("panic");
};

window.exitLockscreenSOS = () => {
    if (window.stopAllSosTimers) window.stopAllSosTimers();
    document.body.classList.remove("lockscreen-sos-mode");
    const sosMod = document.getElementById("module-sos");
    if (sosMod) sosMod.classList.remove("active");
    const sosSub = document.getElementById("sosSubContainer");
    if (sosSub) sosSub.style.display = "none";
    const appBox = document.getElementById("appContainer");
    if (appBox) appBox.style.display = "none";
    document.getElementById("loginOverlay").style.display = "flex";
    window.applyStealthFacadeAppearance();
};

window.initStealthGate = () => {
    if (window.TankI18n) {
        window.TankI18n.applyToDom();
    }
    const setupBox = document.getElementById("vaultSetupContainer");
    const calcBox = document.getElementById("calcModeContainer");

    const hasNativeVault = Boolean(window.AndroidBridge && window.AndroidBridge.isVaultInitialized);
    const initialized = hasNativeVault
        ? window.AndroidBridge.isVaultInitialized()
        : Boolean(localStorage.getItem("vt_browser_vault_init"));

    const recoveryBanner = document.getElementById("keystoreRecoveryBanner");
    if (recoveryBanner) {
        let needRecovery = false;
        if (window.AndroidBridge && window.AndroidBridge.isKeystoreRecoveryNeeded) {
            try { needRecovery = Boolean(window.AndroidBridge.isKeystoreRecoveryNeeded()); } catch (_) {}
        }
        recoveryBanner.style.display = needRecovery ? "block" : "none";
    }

    if (!initialized) {
        setupBox.style.display = "flex";
        calcBox.style.display = "none";
    } else {
        setupBox.style.display = "none";
        calcBox.style.display = "flex";
    }
    window.applyStealthFacadeAppearance();

    const eqBtn = document.getElementById("calcEqBtn");
    if (eqBtn && !eqBtn.dataset.holdBound) {
        eqBtn.dataset.holdBound = "1";
        const startHold = () => {
            eqLongPressTriggered = false;
            eqHoldTimer = setTimeout(() => {
                eqLongPressTriggered = true;
                window.haptic([80, 60, 120]);
                window.openLockscreenSOS();
            }, 800);
        };
        const cancelHold = () => clearTimeout(eqHoldTimer);
        eqBtn.addEventListener("pointerdown", startHold, { passive: true });
        eqBtn.addEventListener("pointerup", cancelHold, { passive: true });
        eqBtn.addEventListener("pointercancel", cancelHold, { passive: true });
        eqBtn.addEventListener("pointerleave", cancelHold, { passive: true });
    }
};

let pendingInitialVaultJson = null;
let pendingPreInitSecrets = null;
let pendingPreInitBackupPass = "";
let pendingPreInitNewPin = "";

window.completeVaultSetup = async () => {
    const realPin = (document.getElementById("setupRealPin")?.value || "").replace(/\s+/g, "");
    const confirmEl = document.getElementById("setupRealPinConfirm");
    const confirmPin = confirmEl ? (confirmEl.value || "").replace(/\s+/g, "") : realPin;
    if (realPin.length < 4 || realPin.length > 24) {
        return showToast("Задай PIN или формулу от 4 до 24 символов!");
    }
    if (confirmEl && confirmPin !== realPin) {
        return showToast("Коды в полях ввода и подтверждения не совпадают!");
    }

    const btn = document.getElementById("btnInitVault");
    btn.disabled = true;
    btn.innerText = "⏳ Создание AES-256 сейфа...";

    if (window.TankI18n) {
        AppState.i18nLang = window.TankI18n.getLanguage();
    }
    AppState.onboardingDone = false;
    const initialJson = JSON.stringify(AppState);
    pendingInitialVaultJson = initialJson;
    pendingPreInitSecrets = null;

    if (window.AndroidBridge && window.AndroidBridge.setupVaultSinglePinAsync) {
        window.AndroidBridge.setupVaultSinglePinAsync(realPin, initialJson, "onVaultSetupDone");
    } else {
        try {
            await storeBrowserPinHash("real", realPin);
            localStorage.setItem("vt_browser_vault_init", "1");
            sessionStorage.setItem("vt_fallback_slot_0", initialJson);
            window.onVaultSetupDone(JSON.stringify({ ok: true }));
        } catch (e) {
            pendingInitialVaultJson = null;
            showToast("❌ " + e.message);
            if (btn) { btn.disabled = false; btn.innerText = "Создать и войти"; }
        }
    }
};

window.onVaultSetupDone = (resStr) => {
    const btn = document.getElementById("btnInitVault");
    if (btn) { btn.disabled = false; btn.innerText = window.t ? window.t("vault_create_btn", "Создать и войти") : "Создать и войти"; }
    const setupInput = document.getElementById("setupRealPin");
    if (setupInput) setupInput.value = "";
    const setupConfirm = document.getElementById("setupRealPinConfirm");
    if (setupConfirm) setupConfirm.value = "";
    const syncedSnapshot = pendingInitialVaultJson || JSON.stringify(AppState);
    pendingInitialVaultJson = null;
    const restoredSecrets = pendingPreInitSecrets;
    pendingPreInitSecrets = null;

    try {
        const res = JSON.parse(resStr);
        if (!res.ok) return showToast("❌ Ошибка инициализации сейфа");

        VaultSession.unlocked = true;
        VaultSession.slot = 0;
        VaultSession.gen = res.sessionGen || ((VaultSession.gen || 0) + 1);

        if (restoredSecrets) {
            window.AppState = window.mergeStateWithDefaults(JSON.parse(syncedSnapshot));
            if (window.AndroidBridge && window.AndroidBridge.restoreNativeBackupSecrets) {
                window.AndroidBridge.restoreNativeBackupSecrets(JSON.stringify(restoredSecrets));
            }
        }

        localStorage.setItem("vt_stealth_facade_ui", AppState.privacy?.stealthFacadeEnabled !== false ? "1" : "0");
        if (window.AndroidBridge && window.AndroidBridge.getSecretsStatus && AppState.apiKeys) {
            try {
                const st = JSON.parse(window.AndroidBridge.getSecretsStatus() || "{}");
                Object.assign(AppState.apiKeys, st);
            } catch (_) {}
        }

        document.getElementById("vaultSetupContainer").style.display = "none";
        document.getElementById("calcModeContainer").style.display = "flex";
        document.getElementById("loginOverlay").style.display = "none";
        const appBox = document.getElementById("appContainer");
        if (appBox) {
            appBox.style.display = "flex";
            void appBox.offsetHeight;
        }
        if (window.markVaultSynced) window.markVaultSynced(syncedSnapshot);
        if (restoredSecrets && window.flushVaultNow) {
            window.flushVaultNow();
        }
        window.showModule("dashboard");
        try {
            window.hydrateAllUI();
        } catch (hydrateErr) {
            showToast("⚠️ Ошибка отрисовки: " + (hydrateErr?.message || hydrateErr));
        }
        if (!restoredSecrets && window.maybeOpenOnboardingWizard) {
            window.maybeOpenOnboardingWizard(true);
        }
        showToast(restoredSecrets ? "✅ Сейф восстановлен из .tank!" : "🔐 Крипто-сейф создан!");
    } catch (_) {
        showToast("❌ Ошибка ответа Vault");
    }
};

window.startPreInitTankRestoreUI = () => {
    window.openAppModal("📂 Восстановление из .tank", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0;">Укажи пароль от файла <code>.tank</code> и новый мастер-код для этого устройства.</p>
            <div class="input-group">
                <label>Пароль архива .tank</label>
                <input type="password" id="preInitTankPassInput" placeholder="Пароль от бэкапа" autocomplete="off">
            </div>
            <div class="input-group">
                <label>Новый мастер-PIN / формула (4–24 симв.)</label>
                <input type="text" id="preInitNewPinInput" placeholder="Напр: 4815 или 35+17" autocomplete="off">
            </div>
            <button type="button" class="btn btn-primary btn-sm" onclick="triggerPreInitTankPicker()">Выбрать файл .tank</button>
        </div>
    `);
};

window.triggerPreInitTankPicker = () => {
    const pass = (document.getElementById("preInitTankPassInput")?.value || "").trim();
    const newPin = (document.getElementById("preInitNewPinInput")?.value || "").replace(/\s+/g, "");
    if (pass.length < 4) return showToast("Введи пароль от .tank (мин. 4 симв.)");
    if (newPin.length < 4 || newPin.length > 24) return showToast("Новый мастер-код: от 4 до 24 символов");
    pendingPreInitBackupPass = pass;
    pendingPreInitNewPin = newPin;
    const inp = document.getElementById("preInitTankFileInput");
    if (inp) inp.click();
};

window.handlePreInitTankFileSelected = async (event) => {
    const file = event.target?.files?.[0];
    if (event.target) event.target.value = "";
    const pass = pendingPreInitBackupPass;
    const newPin = pendingPreInitNewPin;
    pendingPreInitBackupPass = "";
    pendingPreInitNewPin = "";
    if (!file || !pass || !newPin) return;

    if (file.size > 12 * 1024 * 1024) {
        return showToast("❌ Файл .tank превышает безопасный лимит (12 МБ)");
    }

    try {
        showToast("⏳ Расшифровка .tank (AES-256-GCM)...");
        const buf = new Uint8Array(await file.arrayBuffer());
        const payload = await StegoVault.decryptPayloadBytes(buf, pass);
        if (!payload || !payload.AppState) throw new Error("Неверный формат .tank");
        window.closeAppModal();

        const imp = JSON.parse(JSON.stringify(payload.AppState));
        const impKeys = (imp.apiKeys && typeof imp.apiKeys === "object") ? imp.apiKeys : {};
        pendingPreInitSecrets = {
            trainerKey: String(impKeys.trainerKey || "").trim(),
            trainerBackupKey: String(impKeys.trainerBackupKey || "").trim(),
            trainerCustomKey: String(impKeys.trainerCustomKey || "").trim(),
            visionKey: String(impKeys.visionKey || "").trim(),
            visionBackupKey: String(impKeys.visionBackupKey || "").trim(),
            visionCustomKey: String(impKeys.visionCustomKey || "").trim(),
            alertsInUaToken: String(impKeys.alertsInUaToken || "").trim(),
            aiPoolJson: String(impKeys.aiPoolJson || "").trim()
        };
        if (imp.apiKeys && typeof imp.apiKeys === "object") {
            delete imp.apiKeys.trainerKey;
            delete imp.apiKeys.trainerBackupKey;
            delete imp.apiKeys.trainerCustomKey;
            delete imp.apiKeys.visionKey;
            delete imp.apiKeys.visionBackupKey;
            delete imp.apiKeys.visionCustomKey;
            delete imp.apiKeys.alertsInUaToken;
            delete imp.apiKeys.aiPoolJson;
        }
        const merged = window.mergeStateWithDefaults(imp);
        merged.onboardingDone = true;
        window.AppState = merged;
        const initialJson = JSON.stringify(merged);
        pendingInitialVaultJson = initialJson;

        if (window.AndroidBridge && window.AndroidBridge.setupVaultSinglePinAsync) {
            window.AndroidBridge.setupVaultSinglePinAsync(newPin, initialJson, "onVaultSetupDone");
        } else {
            await storeBrowserPinHash("real", newPin);
            localStorage.setItem("vt_browser_vault_init", "1");
            const safeFallback = window.stripApiSecretsForBrowserFallback
                ? window.stripApiSecretsForBrowserFallback(merged)
                : initialJson;
            sessionStorage.setItem("vt_fallback_slot_0", safeFallback);
            window.onVaultSetupDone(JSON.stringify({ ok: true }));
        }
    } catch (e) {
        pendingPreInitSecrets = null;
        showToast("❌ " + (e?.message || "Ошибка восстановления .tank"));
    }
};

function updateCalcDisplayDom() {
    const disp = document.getElementById("calcDisplay");
    if (disp) disp.innerText = formatCalcForDisplay(currentCalc);
}

window.calcInput = (char) => {
    window.haptic(20);
    const exprSub = document.getElementById("calcExprSub");
    if (char === "C") {
        calcKeyRing = [];
        currentCalc = "";
        calcJustEvaluated = false;
        if (exprSub) exprSub.innerText = "";
        updateCalcDisplayDom();
        return;
    }

    // Always capture raw keystrokes in rolling 24-token buffer regardless of math state or "Err"
    pushKeyRingToken(char);

    const isBinaryOp = char === "+" || char === "-" || char === "*" || char === "/";
    if (calcJustEvaluated) {
        calcJustEvaluated = false;
        if (exprSub) exprSub.innerText = "";
        if (!isBinaryOp && char !== "%") {
            currentCalc = char === "." ? "0." : char;
            updateCalcDisplayDom();
            return;
        }
        if (!currentCalc) currentCalc = "0";
    }

    if (char === ".") {
        const lastSeg = currentCalc.split(/[+\-*/%()]/).pop() || "";
        if (lastSeg.includes(".")) {
            updateCalcDisplayDom();
            return;
        }
        if (!currentCalc || /[+\-*/(]$/.test(currentCalc)) {
            currentCalc += "0.";
            updateCalcDisplayDom();
            return;
        }
    }

    if (isBinaryOp) {
        if (!currentCalc) {
            if (char === "-") currentCalc = "-";
            updateCalcDisplayDom();
            return;
        }
        if (/[+\-*/]$/.test(currentCalc)) {
            if (currentCalc.length === 1 && currentCalc === "-" && char !== "-") {
                updateCalcDisplayDom();
                return;
            }
            currentCalc = currentCalc.slice(0, -1) + char;
            updateCalcDisplayDom();
            return;
        }
    }

    if (char === "%" && (!currentCalc || /[+\-*/(]$/.test(currentCalc))) {
        updateCalcDisplayDom();
        return;
    }

    currentCalc += char;
    updateCalcDisplayDom();
};

window.calcBackspace = () => {
    window.haptic(15);
    if (calcKeyRing.length > 0) calcKeyRing.pop();
    const exprSub = document.getElementById("calcExprSub");
    if (calcJustEvaluated) {
        currentCalc = "";
        calcJustEvaluated = false;
        if (exprSub) exprSub.innerText = "";
    } else if (currentCalc.length > 0) {
        currentCalc = currentCalc.slice(0, -1);
    }
    updateCalcDisplayDom();
};

window.calcToggleSign = () => {
    window.haptic(15);
    calcJustEvaluated = false;
    if (!currentCalc) {
        currentCalc = "-";
        updateCalcDisplayDom();
        return;
    }
    const match = currentCalc.match(/(.*?)(-?\d+(?:\.\d+)?)$/);
    if (match) {
        const prefix = match[1];
        const numPart = match[2];
        if (numPart.startsWith("-")) {
            currentCalc = prefix + numPart.slice(1);
        } else {
            currentCalc = prefix + "-" + numPart;
        }
    } else if (currentCalc === "-") {
        currentCalc = "";
    }
    updateCalcDisplayDom();
};

function renderMathEvaluationResult(expr) {
    const exprSub = document.getElementById("calcExprSub");
    const raw = String(expr || "").trim();
    if (!raw) {
        if (exprSub) exprSub.innerText = "";
        calcJustEvaluated = false;
        updateCalcDisplayDom();
        return;
    }
    // Stock calculator convenience: trim trailing binary operators (e.g. 93+93+93+ -> 279)
    const cleanExpr = raw.replace(/[+\-*/]+$/, "");
    if (!cleanExpr) {
        if (exprSub) exprSub.innerText = "";
        currentCalc = "";
        calcJustEvaluated = false;
        updateCalcDisplayDom();
        return;
    }
    try {
        const resultStr = String(evaluateStealthCalc(cleanExpr));
        if (exprSub) exprSub.innerText = `${formatCalcForDisplay(cleanExpr)} =`;
        currentCalc = resultStr;
        calcJustEvaluated = true;
        updateCalcDisplayDom();
    } catch (_) {
        if (exprSub) exprSub.innerText = "";
        const disp = document.getElementById("calcDisplay");
        if (disp) disp.innerText = "Err";
        currentCalc = "";
        calcJustEvaluated = false;
    }
}

window.calcEq = () => {
    if (eqLongPressTriggered) {
        eqLongPressTriggered = false;
        return;
    }
    if ((!currentCalc && calcKeyRing.length === 0) || isUnlockingVault) return;
    pushKeyRingToken("=");
    const candidates = buildUnlockCandidates();

    // Fast path: short inputs (< 4 chars) cannot be any code -> evaluate math immediately
    if (candidates.length === 0) {
        renderMathEvaluationResult(currentCalc);
        return;
    }

    const reqSeq = ++activeUnlockSeq;
    pendingUnlockReqSeq = reqSeq;

    if (window.AndroidBridge && window.AndroidBridge.unlockVaultCandidatesAsync) {
        isUnlockingVault = true;
        clearTimeout(unlockWatchdogTimer);
        unlockWatchdogTimer = setTimeout(() => {
            if (activeUnlockSeq === reqSeq) isUnlockingVault = false;
        }, 15000);
        window.AndroidBridge.unlockVaultCandidatesAsync(JSON.stringify(candidates), "onVaultUnlockResult");
    } else if (window.AndroidBridge && window.AndroidBridge.unlockVaultAsync) {
        isUnlockingVault = true;
        clearTimeout(unlockWatchdogTimer);
        unlockWatchdogTimer = setTimeout(() => {
            if (activeUnlockSeq === reqSeq) isUnlockingVault = false;
        }, 15000);
        window.AndroidBridge.unlockVaultAsync(currentCalc || candidates[0], "onVaultUnlockResult");
    } else {
        isUnlockingVault = true;
        (async () => {
            try {
                for (const candidate of candidates) {
                    if (reqSeq !== activeUnlockSeq) return;
                    if (await verifyBrowserPinHash("panic", candidate)) {
                        localStorage.clear();
                        sessionStorage.clear();
                        if (reqSeq === activeUnlockSeq) {
                            window.onVaultUnlockResult(JSON.stringify({ status: "WIPED", openedDecoy: false, slot: 1, stateJson: "{}" }));
                        }
                        return;
                    }
                    if (await verifyBrowserPinHash("real", candidate)) {
                        const raw = sessionStorage.getItem("vt_fallback_slot_0") || "{}";
                        if (reqSeq === activeUnlockSeq) {
                            window.onVaultUnlockResult(JSON.stringify({ status: "OK", slot: 0, stateJson: raw }));
                        }
                        return;
                    }
                    if (await verifyBrowserPinHash("decoy", candidate)) {
                        const raw = sessionStorage.getItem("vt_fallback_slot_1") || "{}";
                        if (reqSeq === activeUnlockSeq) {
                            window.onVaultUnlockResult(JSON.stringify({ status: "OK", slot: 1, stateJson: raw }));
                        }
                        return;
                    }
                }
                if (reqSeq === activeUnlockSeq) {
                    window.onVaultUnlockResult(JSON.stringify({ status: "DENIED" }));
                }
            } catch (_) {
                if (reqSeq === activeUnlockSeq) {
                    window.onVaultUnlockResult(JSON.stringify({ status: "DENIED" }));
                }
            }
        })();
    }
};

window.onVaultUnlockResult = (resStr) => {
    clearTimeout(unlockWatchdogTimer);
    unlockWatchdogTimer = null;
    const staleInJs = !isUnlockingVault || pendingUnlockReqSeq !== activeUnlockSeq;
    isUnlockingVault = false;
    pendingUnlockReqSeq = 0;
    try {
        const res = JSON.parse(resStr);
        if (staleInJs || res.stale) {
            if (res.status === "OK" && window.AndroidBridge && window.AndroidBridge.lockVaultSessionNow) {
                window.AndroidBridge.lockVaultSessionNow();
            }
            return;
        }
        if (res.status === "SOS") {
            calcKeyRing = [];
            currentCalc = "";
            calcJustEvaluated = false;
            const exprSub = document.getElementById("calcExprSub");
            if (exprSub) exprSub.innerText = "";
            updateCalcDisplayDom();
            window.openLockscreenSOS();
            return;
        }
        if (res.status === "THROTTLED") {
            if (window.isStealthFacadeUiEnabled && window.isStealthFacadeUiEnabled()) {
                renderMathEvaluationResult(currentCalc);
                return;
            }
            currentCalc = "";
            calcJustEvaluated = false;
            const exprSub = document.getElementById("calcExprSub");
            if (exprSub) exprSub.innerText = "";
            updateCalcDisplayDom();
            showToast(`⏳ Слишком много попыток. Подожди ${res.waitSeconds || 5} сек.`);
            return;
        }
        if (res.status === "OK" || (res.status === "WIPED" && res.openedDecoy)) {
            calcKeyRing = [];
            VaultSession.unlocked = true;
            VaultSession.slot = Number(res.slot) || 0;
            VaultSession.gen = res.sessionGen || ((VaultSession.gen || 0) + 1);

            const parsedState = res.stateJson ? JSON.parse(res.stateJson) : {};
            window.AppState = window.mergeStateWithDefaults(parsedState);
            localStorage.setItem("vt_stealth_facade_ui", window.AppState.privacy?.stealthFacadeEnabled !== false ? "1" : "0");
            if (window.markVaultSynced) {
                window.markVaultSynced(JSON.stringify(window.AppState));
            }
            if (window.AndroidBridge && window.AndroidBridge.getSecretsStatus && window.AppState.apiKeys) {
                try {
                    const st = JSON.parse(window.AndroidBridge.getSecretsStatus() || "{}");
                    Object.assign(window.AppState.apiKeys, st);
                } catch (_) {}
            }

            currentCalc = "";
            calcJustEvaluated = false;
            const exprSub = document.getElementById("calcExprSub");
            if (exprSub) exprSub.innerText = "";
            updateCalcDisplayDom();
            document.body.classList.remove("lockscreen-sos-mode");
            document.getElementById("loginOverlay").style.display = "none";
            if (window.wipeRuntimeSensitiveDom) window.wipeRuntimeSensitiveDom();
            const appBox = document.getElementById("appContainer");
            if (appBox) {
                appBox.style.display = "flex";
                void appBox.offsetHeight;
            }
            window.showModule("dashboard");
            try {
                window.hydrateAllUI();
            } catch (hydrateErr) {
                showToast("⚠️ Ошибка отрисовки: " + (hydrateErr?.message || hydrateErr));
            }
            try {
                if (window.consumePendingDeepLinksAfterUnlock) {
                    window.consumePendingDeepLinksAfterUnlock();
                }
            } catch (_) {}
            // Note: When Panic transitions cleanly to openedDecoy=true, NEVER flash a shredder toast!
            return;
        }
        if (res.status === "WIPED" && !res.openedDecoy) {
            calcKeyRing = [];
            currentCalc = "";
            calcJustEvaluated = false;
            window.lockToStealth(true);
            window.initStealthGate();
            return;
        }
    } catch (_) {}

    // Not a valid PIN — evaluate quietly as standard stock calculator expression
    renderMathEvaluationResult(currentCalc);
};

// --- Slot-Neutral PIN Change (Works identically in Slot 0 & Slot 1 for Plausible Deniability) ---
window.changeCurrentSlotPinUI = async () => {
    if (!window.assertVaultUnlocked()) return;
    const oldPin = (document.getElementById("oldCurrentPin").value || "").replace(/\s+/g, "");
    const newPin = (document.getElementById("newCurrentPin").value || "").replace(/\s+/g, "");

    if (!oldPin) return showToast("Введи текущий PIN-код");
    if (newPin.length < 4) return showToast("Новый PIN должен быть от 4 символов!");

    if (window.AndroidBridge && window.AndroidBridge.changeCurrentSlotPinAsync) {
        window.AndroidBridge.changeCurrentSlotPinAsync(oldPin, newPin, "onCurrentPinChanged");
    } else {
        const role = VaultSession.slot === 1 ? "decoy" : "real";
        try {
            if (!(await verifyBrowserPinHash(role, oldPin))) {
                return window.onCurrentPinChanged(JSON.stringify({ status: "WRONG_PIN" }));
            }
            await storeBrowserPinHash(role, newPin);
            window.onCurrentPinChanged(JSON.stringify({ status: "OK" }));
        } catch (_) {
            window.onCurrentPinChanged(JSON.stringify({ status: "ERROR" }));
        }
    }
};

window.onCurrentPinChanged = (resStr) => {
    try {
        const res = JSON.parse(resStr);
        if (res.status === "OK") {
            document.getElementById("oldCurrentPin").value = "";
            document.getElementById("newCurrentPin").value = "";
            showToast("✅ PIN-код доступа обновлён!");
        } else if (res.status === "WRONG_PIN") {
            showToast("❌ Текущий PIN введён неверно");
        } else if (res.status === "INVALID_NEW_PIN") {
            showToast("❌ Новый PIN слишком короткий");
        } else if (res.status === "LOCKED") {
            window.lockToStealth();
        } else {
            showToast("❌ Ошибка смены PIN");
        }
    } catch (_) {
        showToast("❌ Ошибка ответа Vault");
    }
};

// --- Hidden 5-Tap Security Config (Strictly Slot 0; innocent toast in Slot 1) ---
window.handleVersionTap = () => {
    versionTapCount++;
    clearTimeout(versionTapTimer);
    versionTapTimer = setTimeout(() => { versionTapCount = 0; }, 3000);

    if (versionTapCount < 5) return;
    versionTapCount = 0;

    if (!VaultSession.unlocked || VaultSession.slot !== 0) {
        const verTag = window.getDynamicBuildVersionTag ? window.getDynamicBuildVersionTag() : "v4.2";
        showToast(`Сборка актуальна: ${verTag}`);
        return;
    }

    const devSec = document.getElementById("devToolsSection");
    if (devSec) devSec.style.display = "block";
    showToast("🛠 Режим разработчика открыт");

    window.openAppModal("🛡 Дополнительные коды (Слот 0)", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted">Опционально задай второй (фейковый) профиль и PIN экстренного крипто-шреддинга. Пустые поля отключают соответствующий код (при сохранении Слот 1 переинициализируется шумом, если поле пустое).</p>
            <div class="input-group">
                <label>Подтверди текущий основной PIN</label>
                <input type="password" id="hiddenRealPinConfirm" placeholder="Твой основной PIN">
            </div>
            <div class="input-group">
                <label>Дополнительный PIN (Слот 1, опц.)</label>
                <input type="text" id="hiddenDecoyPin" placeholder="Пусто = отключён (от 4 символов)">
            </div>
            <div class="input-group">
                <label>Экстренный Wipe PIN (шреддинг, опц.)</label>
                <input type="text" id="hiddenPanicPin" placeholder="Пусто = отключён (от 4 символов)">
            </div>
            <button class="btn btn-primary mt-1" onclick="saveHiddenCodesFromModal()">🔐 Применить конфигурацию</button>
        </div>
    `);
};

window.saveHiddenCodesFromModal = async () => {
    if (!window.assertVaultUnlocked() || VaultSession.slot !== 0) return;
    const realPin = (document.getElementById("hiddenRealPinConfirm").value || "").replace(/\s+/g, "");
    const decoyPin = (document.getElementById("hiddenDecoyPin").value || "").replace(/\s+/g, "");
    const panicPin = (document.getElementById("hiddenPanicPin").value || "").replace(/\s+/g, "");

    if (!realPin) return showToast("Введи основной PIN для подтверждения!");
    if (decoyPin && (decoyPin.length < 4 || decoyPin === realPin)) {
        return showToast("Дополнительный PIN должен быть от 4 символов и отличаться от основного!");
    }
    if (panicPin && (panicPin.length < 4 || panicPin === realPin || panicPin === decoyPin)) {
        return showToast("Wipe PIN должен быть от 4 символов и не совпадать с рабочими!");
    }

    if (window.AndroidBridge && window.AndroidBridge.configureHiddenCodesAsync) {
        window.AndroidBridge.configureHiddenCodesAsync(realPin, decoyPin, panicPin, "onHiddenCodesSaved");
    } else {
        try {
            if (!(await verifyBrowserPinHash("real", realPin))) {
                return window.onHiddenCodesSaved(JSON.stringify({ status: "WRONG_REAL_PIN" }));
            }
            await storeBrowserPinHash("decoy", decoyPin);
            await storeBrowserPinHash("panic", panicPin);
            window.onHiddenCodesSaved(JSON.stringify({ status: "OK" }));
        } catch (_) {
            window.onHiddenCodesSaved(JSON.stringify({ status: "ERROR" }));
        }
    }
};

window.onHiddenCodesSaved = (resStr) => {
    try {
        const res = JSON.parse(resStr);
        if (res.status === "OK") {
            window.closeAppModal();
            showToast("✅ Коды безопасности обновлены!");
        } else if (res.status === "WRONG_REAL_PIN") {
            showToast("❌ Основной PIN указан неверно");
        } else if (res.status === "INVALID_DECOY") {
            showToast("❌ Некорректный дополнительный PIN");
        } else if (res.status === "INVALID_PANIC") {
            showToast("❌ Некорректный Wipe PIN");
        } else {
            showToast("❌ Доступ запрещён");
        }
    } catch (_) {
        showToast("❌ Ошибка ответа Vault");
    }
};

// --- Visible Settings Card: Decoy Slot 1, Panic Wipe & SOS Code (Slot 0 Only) ---
window.loadSecurityCodesSettingsUI = () => {
    const card = document.getElementById("settingSecurityCodesCard");
    if (!card) return;
    if (!VaultSession.unlocked || VaultSession.slot !== 0) {
        card.style.display = "none";
        return;
    }
    let st = { allowed: true, hasDecoy: false, hasPanic: false, hasSos: false };
    if (window.AndroidBridge && window.AndroidBridge.getSecurityCodesStatusJson) {
        try { st = JSON.parse(window.AndroidBridge.getSecurityCodesStatusJson() || "{}"); } catch (_) {}
    }
    if (!st.allowed) {
        card.style.display = "none";
        return;
    }
    card.style.display = "flex";
    const badgeD = document.getElementById("secCodeStatusDecoy");
    const badgeP = document.getElementById("secCodeStatusPanic");
    const badgeS = document.getElementById("secCodeStatusSos");
    if (badgeD) {
        badgeD.innerText = st.hasDecoy ? `Decoy: задан (${st.decoyLen || "4+"} симв.)` : "Decoy: выкл";
        badgeD.style.color = st.hasDecoy ? "var(--success)" : "var(--muted)";
    }
    if (badgeP) {
        badgeP.innerText = st.hasPanic ? `Panic: задан (${st.panicLen || "4+"} симв.)` : "Panic: выкл";
        badgeP.style.color = st.hasPanic ? "var(--danger)" : "var(--muted)";
    }
    if (badgeS) {
        badgeS.innerText = st.hasSos ? `SOS: задан (${st.sosLen || "4+"} симв.)` : "SOS: выкл";
        badgeS.style.color = st.hasSos ? "var(--warning)" : "var(--muted)";
    }
};

window.saveSecurityCodesFromSettingsUI = () => {
    if (!window.assertVaultUnlocked() || VaultSession.slot !== 0) return;
    const realPin = (document.getElementById("secCodesRealPinInput")?.value || "").replace(/\s+/g, "");
    const decoyPin = (document.getElementById("secCodesDecoyInput")?.value || "").replace(/\s+/g, "");
    const panicPin = (document.getElementById("secCodesPanicInput")?.value || "").replace(/\s+/g, "");
    const sosPin = (document.getElementById("secCodesSosInput")?.value || "").replace(/\s+/g, "");

    if (!realPin) return showToast("Введи текущий мастер-код для сохранения!");
    if (!decoyPin && !panicPin && !sosPin) {
        return showToast("Заполни хотя бы одно поле нового кода (или нажми ✕ для отключения)");
    }
    if (decoyPin && (decoyPin.length < 4 || decoyPin.length > 24)) return showToast("Decoy PIN: от 4 до 24 символов");
    if (panicPin && (panicPin.length < 4 || panicPin.length > 24)) return showToast("Panic PIN: от 4 до 24 символов");
    if (sosPin && (sosPin.length < 4 || sosPin.length > 24)) return showToast("SOS код: от 4 до 24 символов");

    if (window.AndroidBridge && window.AndroidBridge.configureSecurityCodesAsync) {
        window.AndroidBridge.configureSecurityCodesAsync(
            realPin, decoyPin, panicPin, sosPin, false, false, false, "onSecurityCodesSettingsSaved"
        );
    } else {
        showToast("Доступно внутри Android APK");
    }
};

window.clearSingleSecurityCodeUI = (role) => {
    if (!window.assertVaultUnlocked() || VaultSession.slot !== 0) return;
    const realPin = (document.getElementById("secCodesRealPinInput")?.value || "").replace(/\s+/g, "");
    if (!realPin) return showToast("Сначала введи текущий мастер-код выше, чтобы отключить код!");
    const clearDecoy = role === "decoy";
    const clearPanic = role === "panic";
    const clearSos = role === "sos";
    if (window.AndroidBridge && window.AndroidBridge.configureSecurityCodesAsync) {
        window.AndroidBridge.configureSecurityCodesAsync(
            realPin, "", "", "", clearDecoy, clearPanic, clearSos, "onSecurityCodesSettingsSaved"
        );
    }
};

window.onSecurityCodesSettingsSaved = (resStr) => {
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.ok || res.status === "OK") {
            ["secCodesRealPinInput", "secCodesDecoyInput", "secCodesPanicInput", "secCodesSosInput"].forEach(id => {
                const el = document.getElementById(id);
                if (el) el.value = "";
            });
            window.loadSecurityCodesSettingsUI();
            showToast("✅ Коды безопасности обновлены!");
        } else {
            showToast("❌ " + (res.error || res.status || "Ошибка сохранения кодов"));
        }
    } catch (_) {
        showToast("❌ Ошибка ответа Vault");
    }
};

window.testSecurityCodeFromSettingsUI = () => {
    if (!window.assertVaultUnlocked() || VaultSession.slot !== 0) return;
    const cand = (document.getElementById("secCodeTestInput")?.value || "").replace(/\s+/g, "");
    const box = document.getElementById("secCodeTestResultBox");
    if (cand.length < 4) {
        if (box) box.innerText = "Введи минимум 4 символа для проверки";
        return;
    }
    if (window.AndroidBridge && window.AndroidBridge.testSecurityCodeMatch) {
        try {
            const res = JSON.parse(window.AndroidBridge.testSecurityCodeMatch(cand) || "{}");
            const labels = {
                real: "✅ Совпало: Основной мастер-код (Слот 0)",
                decoy: "🎭 Совпало: Decoy-профиль (Слот 1)",
                panic: "🧨 Совпало: Panic Wipe (шреддинг Слота 0 → Декой)",
                sos: "🆘 Совпало: Секретный SOS-код",
                none: "✖️ Код не совпал ни с одним активным слотом"
            };
            if (box) box.innerText = labels[res.role] || labels.none;
        } catch (_) {}
    }
};

window.restoreTankFromWizardUI = () => {
    window.openAppModal("💾 Восстановление базы .tank", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0;">Введи пароль от твоего файла <code>.tank</code> и выбери файл.</p>
            <input type="password" id="wizTankPassModalInput" placeholder="Пароль .tank (мин. 4 симв.)" autocomplete="off">
            <button type="button" class="btn btn-primary btn-sm" onclick="const p=(document.getElementById('wizTankPassModalInput')?.value||'').trim(); if(p.length<4)return showToast('Мин. 4 символа'); const dst=document.getElementById('tankBackupPassInput'); if(dst)dst.value=p; closeAppModal(); const fi=document.getElementById('tankImportInput'); if(fi)fi.click();">Выбрать .tank файл</button>
        </div>
    `);
};

window.restoreTankgalFromWizardUI = () => {
    window.openAppModal("🖼 Восстановление галереи .tankgal", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0;">Введи пароль от архива <code>.tankgal</code> и выбери файл через SAF.</p>
            <input type="password" id="wizTankgalPassModalInput" placeholder="Пароль .tankgal (мин. 4 симв.)" autocomplete="off">
            <button type="button" class="btn btn-primary btn-sm" onclick="const p=(document.getElementById('wizTankgalPassModalInput')?.value||'').trim(); if(p.length<4)return showToast('Мин. 4 символа'); const dst=document.getElementById('tankgalPassInput'); if(dst)dst.value=p; closeAppModal(); window.importGalleryTankgalUI();">Выбрать .tankgal архив</button>
        </div>
    `);
};

// --- Native WebCrypto + CompressionStream Stego & .tank Backup (600k PBKDF2 + 150k fallback) ---
const StegoVault = (() => {
    const MAGIC = new Uint8Array([0x56, 0x54, 0x4E, 0x4B]); // VTNK
    const PBKDF2_ITER_EXPORT = 600000;
    const PBKDF2_ITER_LEGACY = 150000;
    const MAX_PNG_COMPRESSED_BYTES = 512 * 1024;

    async function deriveKey(password, salt, usage, iterations = PBKDF2_ITER_EXPORT) {
        const keyMat = await crypto.subtle.importKey(
            "raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveKey"]
        );
        return crypto.subtle.deriveKey(
            { name: "PBKDF2", salt, iterations, hash: "SHA-256" },
            keyMat,
            { name: "AES-GCM", length: 256 },
            false,
            [usage]
        );
    }

    async function streamTransform(uint8Data, transformStream, maxOutBytes = 20 * 1024 * 1024) {
        const writer = transformStream.writable.getWriter();
        writer.write(uint8Data);
        writer.close();
        const chunks = [];
        const reader = transformStream.readable.getReader();
        let total = 0;
        while (true) {
            const { value, done } = await reader.read();
            if (done) break;
            total += value.byteLength;
            if (total > maxOutBytes) {
                try { await reader.cancel(); } catch (_) {}
                throw new Error("Размер данных превышает безопасный лимит (20 МБ)");
            }
            chunks.push(value);
        }
        const out = new Uint8Array(total);
        let offset = 0;
        for (const c of chunks) { out.set(c, offset); offset += c.byteLength; }
        return out;
    }

    async function encryptPayloadBytes(stateObj, password, enforcePngCap = false) {
        if (!window.crypto || !crypto.subtle) {
            throw new Error("WebCrypto недоступен в текущем контексте");
        }
        if (typeof CompressionStream === "undefined") {
            throw new Error("Сжатие (CompressionStream) не поддерживается текущим WebView — обнови Android System WebView");
        }
        const rawUtf8 = new TextEncoder().encode(JSON.stringify(stateObj));
        const compressed = await streamTransform(rawUtf8, new CompressionStream("deflate-raw"));
        if (enforcePngCap && compressed.byteLength > MAX_PNG_COMPRESSED_BYTES) {
            throw new Error(`Сжатый слепок (${Math.round(compressed.byteLength / 1024)} КБ) превышает лимит PNG (512 КБ) — используй экспорт .tank`);
        }
        const salt = crypto.getRandomValues(new Uint8Array(16));
        const iv = crypto.getRandomValues(new Uint8Array(12));
        const key = await deriveKey(password, salt, "encrypt", PBKDF2_ITER_EXPORT);
        const ciphertext = new Uint8Array(
            await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, compressed)
        );
        const payloadLen = salt.length + iv.length + ciphertext.length;
        const packet = new Uint8Array(8 + payloadLen);
        packet.set(MAGIC, 0);
        new DataView(packet.buffer).setUint32(4, payloadLen, false);
        packet.set(salt, 8);
        packet.set(iv, 24);
        packet.set(ciphertext, 36);
        return packet;
    }

    async function decryptPayloadBytes(packet, password) {
        if (!window.crypto || !crypto.subtle) {
            throw new Error("WebCrypto недоступен в текущем контексте");
        }
        if (typeof DecompressionStream === "undefined") {
            throw new Error("Распаковка (DecompressionStream) не поддерживается текущим WebView — обнови Android System WebView");
        }
        if (packet.length < 40) throw new Error("Файл слишком мал");
        for (let i = 0; i < 4; i++) {
            if (packet[i] !== MAGIC[i]) throw new Error("Неверная сигнатура VTNK");
        }
        const payloadLen = new DataView(packet.buffer, packet.byteOffset, packet.byteLength).getUint32(4, false);
        if (payloadLen <= 28 || payloadLen + 8 > packet.length) throw new Error("Повреждён заголовок");
        const salt = packet.slice(8, 24);
        const iv = packet.slice(24, 36);
        const ciphertext = packet.slice(36, 8 + payloadLen);

        let compressed = null;
        for (const iter of [PBKDF2_ITER_EXPORT, PBKDF2_ITER_LEGACY]) {
            try {
                const key = await deriveKey(password, salt, "decrypt", iter);
                compressed = new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv }, key, ciphertext));
                break;
            } catch (_) {}
        }
        if (!compressed) {
            throw new Error("Неверный пароль или файл повреждён");
        }
        const rawUtf8 = await streamTransform(compressed, new DecompressionStream("deflate-raw"));
        return JSON.parse(new TextDecoder().decode(rawUtf8));
    }

    async function encodeToPngBytes(stateObj, password) {
        const packet = await encryptPayloadBytes(stateObj, password, true);
        const totalBits = packet.length * 8;
        const minPixels = Math.ceil(totalBits / 3) + 1024;
        const side = Math.max(512, Math.ceil(Math.sqrt(minPixels)));

        const canvas = document.createElement("canvas");
        canvas.width = side;
        canvas.height = side;
        const ctx = canvas.getContext("2d", { colorSpace: "srgb", willReadFrequently: true });
        const imgData = ctx.createImageData(side, side);
        const px = imgData.data;

        const noiseBuf = new Uint8Array(side * 4);
        for (let y = 0; y < side; y++) {
            crypto.getRandomValues(noiseBuf);
            for (let x = 0; x < side; x++) {
                const idx = (y * side + x) * 4;
                px[idx] = Math.min(248, Math.max(8, Math.floor((x / side) * 90 + 20) + (noiseBuf[x * 4] & 7)));
                px[idx + 1] = Math.min(248, Math.max(8, Math.floor((y / side) * 110 + 30) + (noiseBuf[x * 4 + 1] & 7)));
                px[idx + 2] = Math.min(248, Math.max(8, Math.floor(((x + y) / (2 * side)) * 130 + 40) + (noiseBuf[x * 4 + 2] & 7)));
                px[idx + 3] = 255;
            }
        }

        let bitIdx = 0;
        for (let i = 0; i < px.length && bitIdx < totalBits; i += 4) {
            for (let ch = 0; ch < 3 && bitIdx < totalBits; ch++) {
                const bytePos = bitIdx >> 3;
                const bitShift = 7 - (bitIdx & 7);
                const bit = (packet[bytePos] >> bitShift) & 1;
                px[i + ch] = (px[i + ch] & 0xFE) | bit;
                bitIdx++;
            }
        }

        ctx.putImageData(imgData, 0, 0);
        const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/png"));
        if (!blob) throw new Error("Не удалось сформировать PNG");
        return new Uint8Array(await blob.arrayBuffer());
    }

    async function decodeFromPngBlob(pngBlob, password) {
        if (!pngBlob || (Number(pngBlob.size) || 0) > 12 * 1024 * 1024) {
            throw new Error("PNG превышает безопасный лимит (12 МБ)");
        }
        const bitmap = await createImageBitmap(pngBlob, {
            colorSpaceConversion: "none",
            premultiplyAlpha: "none"
        });
        if (bitmap.width <= 0 || bitmap.height <= 0 || bitmap.width > 4096 || bitmap.height > 4096) {
            if (typeof bitmap.close === "function") bitmap.close();
            throw new Error("Размеры PNG превышают допустимый предел (4096×4096)");
        }
        const canvas = document.createElement("canvas");
        canvas.width = bitmap.width;
        canvas.height = bitmap.height;
        const ctx = canvas.getContext("2d", { colorSpace: "srgb", willReadFrequently: true });
        ctx.drawImage(bitmap, 0, 0);
        if (typeof bitmap.close === "function") bitmap.close();
        const px = ctx.getImageData(0, 0, canvas.width, canvas.height).data;

        function readBytes(startBit, byteCount) {
            const out = new Uint8Array(byteCount);
            let bitIdx = startBit;
            for (let b = 0; b < byteCount; b++) {
                let val = 0;
                for (let bit = 0; bit < 8; bit++) {
                    const pixelIdx = Math.floor(bitIdx / 3) * 4;
                    const channel = bitIdx % 3;
                    if (pixelIdx + channel >= px.length) throw new Error("Неожиданный конец PNG");
                    val = (val << 1) | (px[pixelIdx + channel] & 1);
                    bitIdx++;
                }
                out[b] = val;
            }
            return out;
        }

        const header = readBytes(0, 8);
        for (let i = 0; i < 4; i++) {
            if (header[i] !== MAGIC[i]) throw new Error("Бэкап не найден (вероятно, PNG был сжат мессенджером)");
        }
        const payloadLen = new DataView(header.buffer).getUint32(4, false);
        if (payloadLen <= 28 || payloadLen > 50 * 1024 * 1024) throw new Error("Повреждённый заголовок PNG");
        const payload = readBytes(64, payloadLen);
        const packet = new Uint8Array(8 + payloadLen);
        packet.set(header, 0);
        packet.set(payload, 8);
        return decryptPayloadBytes(packet, password);
    }

    return { encryptPayloadBytes, decryptPayloadBytes, encodeToPngBytes, decodeFromPngBlob };
})();

function buildBackupSnapshot() {
    const snapshot = JSON.parse(JSON.stringify(AppState));
    const includeKeys = Boolean(document.getElementById("backupIncludeApiKeys")?.checked);
    if (!snapshot.apiKeys || typeof snapshot.apiKeys !== "object") snapshot.apiKeys = {};
    const secretFields = [
        "trainerKey", "trainerBackupKey", "trainerCustomKey",
        "visionKey", "visionBackupKey", "visionCustomKey",
        "alertsInUaToken"
    ];
    if (includeKeys) {
        if (window.AndroidBridge && window.AndroidBridge.getNativeBackupSecrets) {
            try {
                const sec = JSON.parse(window.AndroidBridge.getNativeBackupSecrets() || "{}");
                secretFields.forEach(f => {
                    snapshot.apiKeys[f] = String(sec[f] || "");
                });
                if (typeof sec.aiPoolJson === "string" && sec.aiPoolJson.trim()) {
                    snapshot.apiKeys.aiPoolJson = sec.aiPoolJson;
                } else if (Array.isArray(sec.aiPool) && sec.aiPool.length > 0) {
                    snapshot.apiKeys.aiPoolJson = JSON.stringify(sec.aiPool);
                }
            } catch (_) {}
        }
    } else {
        secretFields.forEach(f => { snapshot.apiKeys[f] = ""; });
        snapshot.apiKeys.hasTrainerKey = false;
        snapshot.apiKeys.trainerKeyMasked = "";
        snapshot.apiKeys.hasTrainerBackupKey = false;
        snapshot.apiKeys.trainerBackupKeyMasked = "";
        snapshot.apiKeys.hasTrainerCustomKey = false;
        snapshot.apiKeys.trainerCustomKeyMasked = "";
        snapshot.apiKeys.hasVisionKey = false;
        snapshot.apiKeys.visionKeyMasked = "";
        snapshot.apiKeys.hasVisionBackupKey = false;
        snapshot.apiKeys.visionBackupKeyMasked = "";
        snapshot.apiKeys.hasVisionCustomKey = false;
        snapshot.apiKeys.visionCustomKeyMasked = "";
        snapshot.apiKeys.hasAlertsInUaToken = false;
        snapshot.apiKeys.alertsInUaTokenMasked = "";
        snapshot.apiKeys.aiPool = [];
        snapshot.apiKeys.aiPoolJson = "";
    }
    return snapshot;
}

function applyImportedBackupState(importedState) {
    const cloned = JSON.parse(JSON.stringify(importedState || {}));
    const impKeys = (cloned.apiKeys && typeof cloned.apiKeys === "object") ? cloned.apiKeys : {};
    if (window.AndroidBridge && window.AndroidBridge.restoreNativeBackupSecrets) {
        const secretPayload = {
            trainerKey: String(impKeys.trainerKey || "").trim(),
            trainerBackupKey: String(impKeys.trainerBackupKey || "").trim(),
            trainerCustomKey: String(impKeys.trainerCustomKey || "").trim(),
            visionKey: String(impKeys.visionKey || "").trim(),
            visionBackupKey: String(impKeys.visionBackupKey || "").trim(),
            visionCustomKey: String(impKeys.visionCustomKey || "").trim(),
            alertsInUaToken: String(impKeys.alertsInUaToken || "").trim(),
            aiPoolJson: String(impKeys.aiPoolJson || "").trim()
        };
        if (Object.values(secretPayload).some(Boolean)) {
            window.AndroidBridge.restoreNativeBackupSecrets(JSON.stringify(secretPayload));
        }
        if (cloned.apiKeys && typeof cloned.apiKeys === "object") {
            delete cloned.apiKeys.trainerKey;
            delete cloned.apiKeys.trainerBackupKey;
            delete cloned.apiKeys.trainerCustomKey;
            delete cloned.apiKeys.visionKey;
            delete cloned.apiKeys.visionBackupKey;
            delete cloned.apiKeys.visionCustomKey;
            delete cloned.apiKeys.alertsInUaToken;
            delete cloned.apiKeys.aiPoolJson;
        }
    }
    window.AppState = window.mergeStateWithDefaults(cloned);
    if (window.AndroidBridge && window.AndroidBridge.getSecretsStatus && window.AppState.apiKeys) {
        try {
            const st = JSON.parse(window.AndroidBridge.getSecretsStatus() || "{}");
            Object.assign(window.AppState.apiKeys, st);
        } catch (_) {}
    }
    if (window.AndroidBridge && window.AndroidBridge.getAiPoolJson && window.AppState.apiKeys) {
        try {
            const poolArr = JSON.parse(window.AndroidBridge.getAiPoolJson() || "[]");
            if (Array.isArray(poolArr)) window.AppState.apiKeys.aiPool = poolArr;
        } catch (_) {}
    }
    window.flushVaultNow();
    window.hydrateAllUI();
}

let isBackupOpInFlight = false;

window.exportStegoBackup = async () => {
    if (!window.assertVaultUnlocked()) return;
    if (isBackupOpInFlight) return showToast("⏳ Подожди завершения текущей операции бэкапа...");
    const pass = (document.getElementById("steganoPassInput").value || "").trim();
    if (pass.length < 4) return showToast("Введи пароль (от 4 символов) в поле выше!");
    isBackupOpInFlight = true;
    try {
        showToast("⏳ Упаковка PNG (AES-256-GCM)...");
        const snapshot = buildBackupSnapshot();
        const pngBytes = await StegoVault.encodeToPngBytes({ AppState: snapshot, ts: new Date().toISOString() }, pass);
        window.saveFileToDownloads(`tank_stego_${window.todayKey()}.png`, "image/png", pngBytes, false);
    } catch (e) {
        showToast("❌ " + e.message);
    } finally {
        isBackupOpInFlight = false;
    }
};

window.importStegoBackup = async (event) => {
    if (!window.assertVaultUnlocked()) return;
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (file.size > 12 * 1024 * 1024) return showToast("❌ PNG превышает безопасный лимит (12 МБ)");
    if (isBackupOpInFlight) return showToast("⏳ Подожди завершения текущей операции бэкапа...");
    const pass = (document.getElementById("steganoPassInput").value || "").trim();
    if (pass.length < 4) return showToast("Сначала введи пароль расшифровки в поле выше!");
    isBackupOpInFlight = true;
    try {
        showToast("⏳ Расшифровка PNG...");
        const payload = await StegoVault.decodeFromPngBlob(file, pass);
        if (!payload || !payload.AppState) throw new Error("Пустой снимок");
        applyImportedBackupState(payload.AppState);
        showToast("✅ База успешно восстановлена из PNG!");
    } catch (e) {
        showToast("❌ " + e.message);
    } finally {
        isBackupOpInFlight = false;
    }
};

window.exportEncryptedJSON = async () => {
    if (!window.assertVaultUnlocked()) return;
    if (isBackupOpInFlight) return showToast("⏳ Подожди завершения текущей операции бэкапа...");
    const pass = (document.getElementById("tankBackupPassInput").value || "").trim();
    if (pass.length < 4) return showToast("Введи пароль для .tank (от 4 символов)!");
    isBackupOpInFlight = true;
    try {
        const snapshot = buildBackupSnapshot();
        const bytes = await StegoVault.encryptPayloadBytes({ AppState: snapshot, ts: new Date().toISOString() }, pass, false);
        window.saveFileToDownloads(`calc_state_${window.todayKey()}.bak`, "application/octet-stream", bytes, false);
    } catch (e) {
        showToast("❌ Ошибка экспорта .tank: " + e.message);
    } finally {
        isBackupOpInFlight = false;
    }
};

window.importEncryptedJSON = async (event) => {
    if (!window.assertVaultUnlocked()) return;
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (file.size > 12 * 1024 * 1024) return showToast("❌ Файл .tank превышает безопасный лимит (12 МБ)");
    if (isBackupOpInFlight) return showToast("⏳ Подожди завершения текущей операции бэкапа...");
    const pass = (document.getElementById("tankBackupPassInput").value || "").trim();
    if (pass.length < 4) return showToast("Сначала введи пароль от .tank в поле выше!");
    isBackupOpInFlight = true;
    try {
        const buf = new Uint8Array(await file.arrayBuffer());
        const payload = await StegoVault.decryptPayloadBytes(buf, pass);
        if (!payload || !payload.AppState) throw new Error("Неверный формат .tank");
        applyImportedBackupState(payload.AppState);
        showToast("✅ База восстановлена из .tank!");
    } catch (e) {
        showToast("❌ " + e.message);
    } finally {
        isBackupOpInFlight = false;
    }
};

// --- Key-Free Sharable Config Presets (.tankpreset.json) ---
function sanitizePlainMap(src, opts = {}) {
    const out = {};
    if (!src || typeof src !== "object" || Array.isArray(src)) return out;
    const strictIdKeys = Boolean(opts.strictIdKeys);
    const maxKeys = Math.max(1, Math.min(500, Number(opts.maxKeys) || 250));
    let count = 0;
    for (const k of Object.keys(src)) {
        if (k === "__proto__" || k === "constructor" || k === "prototype") continue;
        const cleanKey = String(k).trim();
        if (!cleanKey || cleanKey.length > 80) continue;
        if (strictIdKeys) {
            if (!/^[A-Za-z0-9_-]{1,64}$/.test(cleanKey)) continue;
        } else if (/['"`<>\\\r\n\t\0]/.test(cleanKey)) {
            continue;
        }
        out[cleanKey] = src[k];
        if (++count >= maxKeys) break;
    }
    return out;
}

function sanitizePotRecipeEntry(raw) {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
    const cleanNum = (v, maxVal = 50000) => {
        const n = Number(v);
        return Number.isFinite(n) ? Math.max(0, Math.min(maxVal, n)) : 0;
    };
    const extras = Array.isArray(raw.extras)
        ? raw.extras.slice(0, 40).filter(r => r && typeof r === "object").map(r => ({
            ingredientKey: String(r.ingredientKey || "").replace(/['"`<>\\\r\n\t\0]/g, "").slice(0, 80),
            grams: cleanNum(r.grams, 20000)
        })).filter(r => r.ingredientKey)
        : [];
    return {
        name: String(raw.name || "").slice(0, 80),
        dishType: String(raw.dishType || "custom").slice(0, 24),
        grainKey: String(raw.grainKey || "").replace(/['"`<>\\\r\n\t\0]/g, "").slice(0, 80),
        grainGrams: cleanNum(raw.grainGrams, 20000),
        finalWeight: cleanNum(raw.finalWeight, 30000),
        extras
    };
}

function sanitizeCustomIngredientsMap(src) {
    const clean = sanitizePlainMap(src, { maxKeys: 200 });
    const out = {};
    for (const k of Object.keys(clean)) {
        const item = clean[k];
        if (!item || typeof item !== "object" || Array.isArray(item)) continue;
        const clampNum = (v, maxVal) => {
            const n = Number(v);
            return Number.isFinite(n) ? Math.max(0, Math.min(maxVal, n)) : 0;
        };
        out[k] = {
            b: clampNum(item.b, 100),
            f: clampNum(item.f, 100),
            u: clampNum(item.u, 100),
            k: clampNum(item.k, 1000),
            category: String(item.category || "extra").slice(0, 24)
        };
    }
    return out;
}

function buildKeylessPresetObject() {
    const cleanSuppMeta = {};
    const rawMeta = AppState.suppMeta || {};
    Object.keys(rawMeta).forEach(k => {
        if (k === "__proto__" || k === "constructor" || k === "prototype") return;
        const m = rawMeta[k];
        if (!m || typeof m !== "object") return;
        cleanSuppMeta[k] = {
            id: String(m.id || k),
            label: String(m.label || k),
            doseMg: Number(m.doseMg) || 0,
            doseUnit: String(m.doseUnit || "мг"),
            dailyDose: Math.max(1, Math.min(20, Math.round(Number(m.dailyDose) || 1))),
            unit: String(m.unit || "шт"),
            archived: Boolean(m.archived)
        };
    });

    const safeMacros = (Array.isArray(AppState.macros) ? AppState.macros : [])
        .filter(m => m && typeof m === "object" && m.action && m.action !== "termux")
        .map(m => ({
            id: String(m.id || `mac_${Date.now()}`),
            title: String(m.title || "").slice(0, 60),
            action: ["water", "blackout_text", "coach_prompt"].includes(m.action) ? m.action : "coach_prompt",
            payload: String(m.payload || "").slice(0, 400)
        }));

    return {
        format: "vtpreset-1",
        appVersion: "4.2",
        exportedAt: new Date().toISOString(),
        workoutPlan: {
            currentWeek: Number(AppState.workoutPlan?.currentWeek) || 1,
            squatPlanText: String(AppState.workoutPlan?.squatPlanText || ""),
            weeklyScheduleText: String(AppState.workoutPlan?.weeklyScheduleText || "")
        },
        suppMeta: cleanSuppMeta,
        potRecipes: JSON.parse(JSON.stringify(AppState.potRecipes || { green: null, white: null })),
        customPotIngredients: sanitizePlainMap(AppState.customPotIngredients),
        potTare: {
            green: Math.max(0, Number(AppState.potTare?.green) || 0),
            white: Math.max(0, Number(AppState.potTare?.white) || 0)
        },
        aiStyle: {
            trainerStyle: String(AppState.apiKeys?.trainerStyle || "cheeky_wife"),
            visionStyle: String(AppState.apiKeys?.visionStyle || "cheeky_wife"),
            syncAiStyles: AppState.apiKeys?.syncAiStyles !== false,
            scheduleMode: AppState.coachPush?.scheduleMode === "sparse_3h" ? "sparse_3h" : "full_day"
        },
        cnsTriggers: (Array.isArray(AppState.cnsTriggers) ? AppState.cnsTriggers : [])
            .map(s => String(s || "").trim())
            .filter(Boolean)
            .slice(0, 20),
        macros: safeMacros
    };
}

window.exportKeylessPresetUI = () => {
    if (!window.assertVaultUnlocked()) return;
    const presetJson = JSON.stringify(buildKeylessPresetObject(), null, 2);
    window.saveFileToDownloads(`calc_preset_${window.todayKey()}.json`, "application/json", presetJson, false);
};

window.copyKeylessPresetUI = async () => {
    if (!window.assertVaultUnlocked()) return;
    const presetJson = JSON.stringify(buildKeylessPresetObject(), null, 2);
    try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            await navigator.clipboard.writeText(presetJson);
            return showToast("📋 Пресет без ключей скопирован в буфер!");
        }
    } catch (_) {}
    window.openAppModal("📋 Пресет (.tankpreset.json)", `
        <div class="flex-col gap-2">
            <textarea rows="10" style="font-family:monospace;font-size:11px;" readonly>${escapeHtml(presetJson)}</textarea>
            <button type="button" class="btn btn-primary btn-sm" onclick="closeAppModal()">Готово</button>
        </div>
    `);
};

window.applyImportedKeylessPreset = (rawInput) => {
    if (!window.assertVaultUnlocked()) return false;
    let obj = rawInput;
    if (typeof rawInput === "string") {
        if (rawInput.length > 1024 * 1024) {
            throw new Error("Пресет превышает лимит 1 МБ");
        }
        obj = JSON.parse(rawInput.trim());
    }
    if (!obj || typeof obj !== "object" || obj.format !== "vtpreset-1") {
        throw new Error("Неверный формат пресета (ожидался vtpreset-1)");
    }

    const appliedParts = [];
    if (obj.workoutPlan && typeof obj.workoutPlan === "object") {
        AppState.workoutPlan = {
            currentWeek: Math.max(1, Math.min(52, Math.round(Number(obj.workoutPlan.currentWeek) || AppState.workoutPlan?.currentWeek || 1))),
            squatPlanText: String(obj.workoutPlan.squatPlanText || AppState.workoutPlan?.squatPlanText || "").slice(0, 6000),
            weeklyScheduleText: String(obj.workoutPlan.weeklyScheduleText || AppState.workoutPlan?.weeklyScheduleText || "").slice(0, 6000)
        };
        appliedParts.push("тренировки");
    }

    if (obj.suppMeta && typeof obj.suppMeta === "object" && !Array.isArray(obj.suppMeta)) {
        if (!AppState.suppMeta) AppState.suppMeta = {};
        if (!AppState.supps) AppState.supps = {};
        if (!AppState.suppsInventory) AppState.suppsInventory = {};
        const cleanMeta = sanitizePlainMap(obj.suppMeta, { strictIdKeys: true, maxKeys: 200 });
        Object.keys(cleanMeta).forEach(k => {
            const m = cleanMeta[k];
            if (!m || typeof m !== "object" || Array.isArray(m)) return;
            const existing = AppState.suppMeta[k] || {};
            const doseRaw = Number(m.doseMg);
            AppState.suppMeta[k] = {
                id: k,
                label: String(m.label || existing.label || k).slice(0, 80),
                doseMg: Number.isFinite(doseRaw) ? Math.max(0, Math.min(100000, doseRaw)) : 0,
                doseUnit: String(m.doseUnit || existing.doseUnit || "мг").slice(0, 16),
                dailyDose: Math.max(1, Math.min(20, Math.round(Number(m.dailyDose) || 1))),
                unit: String(m.unit || existing.unit || "шт").slice(0, 16),
                expiresAt: String(existing.expiresAt || ""),
                lot: String(existing.lot || ""),
                archived: Boolean(m.archived)
            };
            if (AppState.supps[k] === undefined) AppState.supps[k] = false;
            if (AppState.suppsInventory[k] === undefined) AppState.suppsInventory[k] = 30;
            if (!AppState.suppJars) AppState.suppJars = {};
            if (!AppState.suppJars[k]) {
                AppState.suppJars[k] = { activeJarIndex: 0, jars: [Math.max(0, Math.round(Number(AppState.suppsInventory[k]) || 0))] };
            }
        });
        appliedParts.push("БАДы");
    }

    if (obj.potRecipes && typeof obj.potRecipes === "object") {
        if (!AppState.potRecipes) AppState.potRecipes = { green: null, white: null };
        const cleanGreen = sanitizePotRecipeEntry(obj.potRecipes.green);
        const cleanWhite = sanitizePotRecipeEntry(obj.potRecipes.white);
        if (cleanGreen) AppState.potRecipes.green = cleanGreen;
        if (cleanWhite) AppState.potRecipes.white = cleanWhite;
        appliedParts.push("кастрюли");
    }
    if (obj.customPotIngredients && typeof obj.customPotIngredients === "object") {
        AppState.customPotIngredients = Object.assign(
            {},
            AppState.customPotIngredients || {},
            sanitizeCustomIngredientsMap(obj.customPotIngredients)
        );
    }
    if (obj.potTare && typeof obj.potTare === "object") {
        const gTare = Number(obj.potTare.green);
        const wTare = Number(obj.potTare.white);
        AppState.potTare = {
            green: Number.isFinite(gTare) ? Math.max(0, Math.min(10000, gTare)) : 0,
            white: Number.isFinite(wTare) ? Math.max(0, Math.min(10000, wTare)) : 0
        };
    }

    if (obj.aiStyle && typeof obj.aiStyle === "object") {
        const validStyle = (s) => ["cheeky_wife", "strict_coach", "calm_med"].includes(s) ? s : "cheeky_wife";
        if (!AppState.apiKeys) AppState.apiKeys = {};
        AppState.apiKeys.trainerStyle = validStyle(obj.aiStyle.trainerStyle);
        AppState.apiKeys.visionStyle = validStyle(obj.aiStyle.visionStyle);
        AppState.apiKeys.syncAiStyles = obj.aiStyle.syncAiStyles !== false;
        if (!AppState.coachPush) AppState.coachPush = {};
        AppState.coachPush.scheduleMode = obj.aiStyle.scheduleMode === "sparse_3h" ? "sparse_3h" : "full_day";
        appliedParts.push("стиль ИИ");
    }

    if (Array.isArray(obj.cnsTriggers) && obj.cnsTriggers.length > 0) {
        AppState.cnsTriggers = obj.cnsTriggers.map(s => String(s || "").trim().slice(0, 80)).filter(Boolean).slice(0, 20);
        appliedParts.push("триггеры");
    }

    if (Array.isArray(obj.macros) && obj.macros.length > 0) {
        const existing = Array.isArray(AppState.macros) ? AppState.macros : [];
        const safeNew = obj.macros
            .filter(m => m && typeof m === "object" && m.title && ["water", "blackout_text", "coach_prompt"].includes(m.action))
            .slice(0, 30)
            .map(m => ({
                id: String(m.id || `mac_${Date.now()}_${Math.floor(Math.random() * 1000)}`).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 48) || `mac_${Date.now()}`,
                title: String(m.title).slice(0, 60),
                action: m.action,
                payload: String(m.payload || "").slice(0, 400)
            }));
        safeNew.forEach(nm => {
            if (!existing.some(e => e.title === nm.title && e.action === nm.action)) {
                existing.push(nm);
            }
        });
        AppState.macros = existing.slice(0, 30);
        appliedParts.push("макросы");
    }

    if (window.flushVaultNow) window.flushVaultNow(); else if (window.saveUIState) window.saveUIState();
    window.hydrateAllUI();
    showToast(`✅ Пресет применён (${appliedParts.join(", ") || "OK"}) · ключи не затронуты!`);
    return true;
};

window.importKeylessPresetFileUI = async (event) => {
    if (!window.assertVaultUnlocked()) return;
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (file.size > 1024 * 1024) {
        return showToast("❌ Файл пресета превышает безопасный лимит (1 МБ)");
    }
    try {
        const text = await file.text();
        window.applyImportedKeylessPreset(text);
    } catch (e) {
        showToast("❌ " + (e?.message || "Ошибка импорта пресета"));
    }
};

window.openPastePresetModalUI = () => {
    if (!window.assertVaultUnlocked()) return;
    window.openAppModal("📝 Импорт пресета (.tankpreset.json)", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0;">Вставь JSON пресета (только конфиг без API-ключей и досье):</p>
            <textarea id="presetPasteTextarea" rows="8" placeholder='{"format":"vtpreset-1",...}' style="font-family:monospace;font-size:11px;"></textarea>
            <button type="button" class="btn btn-success btn-sm" onclick="try{applyImportedKeylessPreset(document.getElementById('presetPasteTextarea').value);closeAppModal();}catch(e){showToast('❌ '+e.message);}">✅ Применить пресет</button>
        </div>
    `);
};

// --- Unified Streaming Monolith Backup (.tankmon, Slot 0 Native SAF, zero KeyStore lock) ---
function setMonolithStatus(html) {
    const box = document.getElementById("monolithStatusBox");
    if (box) box.innerHTML = html;
}

function setMonolithBusy(busy) {
    ["btnExportMonolith", "btnImportMonolith", "btnBackupProton", "btnShareMonolith"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.disabled = Boolean(busy);
    });
}

function getValidatedMonolithPass(forRestore = false) {
    const pass = (document.getElementById("monolithPassInput")?.value || "").trim();
    if (pass.length < 8) {
        showToast(forRestore
            ? "Сначала введи пароль от архива бэкапа (мин. 8 символов)"
            : "⚠️ Задай сильный пароль минимум 8 символов (в бэкапе все API-ключи!)");
        return "";
    }
    return pass;
}

window.openMonolithSaveChoiceUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Монолит-бэкап доступен только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(false);
    if (!pass) return;
    window.openAppModal("📤 Сохранить ➔ Куда? (в телефон / облако)", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0; line-height:1.45;">
                Выгружаем зашифрованный бэкап <b>из приложения ➔ наружу</b>. Выбери куда:
            </p>
            <button type="button" class="btn btn-primary btn-sm" style="min-height:48px; justify-content:flex-start;" onclick="closeAppModal(); exportMonolithBackupUI();">
                📁 ➔ В Проводник / Fossil / Загрузки (память телефона или флешка)
            </button>
            <button type="button" class="btn btn-outline btn-sm" style="min-height:48px; justify-content:flex-start; border-color:rgba(138,107,255,0.6); color:#c9b8ff;" onclick="closeAppModal(); shareMonolithBackupUI(true);">
                ☁️ ➔ В Proton Drive (сразу в облако)
            </button>
            <button type="button" class="btn btn-outline btn-sm" style="min-height:48px; justify-content:flex-start;" onclick="closeAppModal(); shareMonolithBackupUI(false);">
                📤 ➔ В MEGA / На Хромбук (Quick Share) / другое приложение
            </button>
        </div>
    `);
};

window.openMonolithRestoreChoiceUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Восстановление монолита доступно только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(true);
    if (!pass) return;
    window.openAppModal("📥 Загрузить ⬅ Откуда? (в приложение)", `
        <div class="flex-col gap-2">
            <p class="text-xs text-muted" style="margin:0; line-height:1.45;">
                Закидываем сохранённый бэкап <b>обратно ⬅ в приложение</b> (<code>calc_backup_....bak</code>):
            </p>
            <button type="button" class="btn btn-success btn-sm" style="min-height:48px; justify-content:flex-start;" onclick="closeAppModal(); importMonolithBackupUI();">
                📁 ⬅ Из Проводника / Загрузок (с телефона или флешки)
            </button>
            <button type="button" class="btn btn-outline btn-sm" style="min-height:48px; justify-content:flex-start; border-color:rgba(138,107,255,0.6); color:#c9b8ff;" onclick="closeAppModal(); importMonolithBackupFromAppUI();">
                ☁️ ⬅ Из облака / приложения (Proton, MEGA, Fossil…)
            </button>
            <div class="text-xs text-muted" style="line-height:1.4; opacity:0.9;">
                💡 Если Proton Drive не даёт выбрать файл напрямую: открой <b>Proton Drive</b> → на файле нажми <b>⋮ → Скачать</b>, и выбери его здесь «с телефона».
            </div>
        </div>
    `);
};

window.exportMonolithBackupUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Монолит-бэкап доступен только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(false);
    if (!pass) return;
    if (!window.AndroidBridge || !window.AndroidBridge.exportMonolithBackupAsync) {
        return showToast("Доступно в Android APK");
    }
    if (window.syncDailyCommentDraftBeforeFlush) window.syncDailyCommentDraftBeforeFlush();
    if (window.reconcileWorkoutHistoryFromState && window.AppState) window.reconcileWorkoutHistoryFromState(AppState);
    if (window.flushVaultNow) window.flushVaultNow(true);
    setMonolithStatus("<span class='text-primary'>⏳ Выбери папку в Проводнике для сохранения бэкапа...</span>");
    window.AndroidBridge.exportMonolithBackupAsync(pass, "onMonolithExportResult");
};

window.shareMonolithBackupUI = (preferProton = false) => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Монолит-бэкап доступен только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(false);
    if (!pass) return;
    if (!window.AndroidBridge || !window.AndroidBridge.shareMonolithBackupAsync) {
        return showToast("Доступно в Android APK");
    }
    if (window.syncDailyCommentDraftBeforeFlush) window.syncDailyCommentDraftBeforeFlush();
    if (window.reconcileWorkoutHistoryFromState && window.AppState) window.reconcileWorkoutHistoryFromState(AppState);
    if (window.flushVaultNow) window.flushVaultNow(true);
    setMonolithBusy(true);
    setMonolithStatus(preferProton
        ? "<span class='text-primary'>⏳ Шифрую бэкап (AES-256-GCM) для Proton Drive...</span>"
        : "<span class='text-primary'>⏳ Шифрую бэкап (AES-256-GCM) и открываю список приложений...</span>");
    window.AndroidBridge.shareMonolithBackupAsync(pass, Boolean(preferProton), "onMonolithShareResult");
};

window.onMonolithShareResult = (resStr) => {
    setMonolithBusy(false);
    const passEl = document.getElementById("monolithPassInput");
    if (passEl) passEl.value = "";
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.locked) return window.lockToStealth();
        if (!res.ok) {
            setMonolithStatus(`<span class='text-danger'>❌ ${escapeHtml(res.error || "Ошибка подготовки бэкапа")}</span>`);
            return showToast("❌ " + (res.error || "Ошибка подготовки бэкапа"));
        }
        const where = res.target === "proton"
            ? "Proton Drive"
            : "выбранное приложение (Proton / MEGA / Хромбук / Проводник)";
        if (window.AppState) {
            AppState.lastMonolithBackupMs = Date.now();
            if (window.markVaultDirty) window.markVaultDirty();
        }
        const info = `✅ Свежий бэкап сделан сегодня · ${res.fileName || "архив"} (${res.totalKb || 0} КБ · фото ${res.photoCount || 0}, видео ${res.videoCount || 0}, клипы ${res.clipCount || 0}, видео/фото упр. ${res.exMediaCount || 0}) → ${where}`;
        setMonolithStatus(`<span>${escapeHtml(info)}</span>`);
        showToast("✅ Подтверди загрузку в открывшемся окне!");
    } catch (_) {
        setMonolithStatus("<span class='text-danger'>❌ Ошибка подготовки отправки</span>");
    }
};

window.onMonolithExportResult = (resStr) => {
    setMonolithBusy(false);
    const passEl = document.getElementById("monolithPassInput");
    if (passEl) passEl.value = "";
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.locked) return window.lockToStealth();
        if (res.cancelled) {
            setMonolithStatus("<span class='text-muted'>Сохранение бэкапа отменено</span>");
            return;
        }
        if (!res.ok) {
            setMonolithStatus(`<span class='text-danger'>❌ ${escapeHtml(res.error || "Ошибка сохранения .tankmon")}</span>`);
            return showToast("❌ " + (res.error || "Ошибка сохранения .tankmon"));
        }
        if (window.AppState) {
            AppState.lastMonolithBackupMs = Date.now();
            if (window.markVaultDirty) window.markVaultDirty();
        }
        const info = `✅ Свежий бэкап сделан сегодня (фото ${res.photoCount || 0}, видео ${res.videoCount || 0}, клипы ${res.clipCount || 0}, видео/фото упр. ${res.exMediaCount || 0}, ${res.totalKb || 0} КБ)`;
        setMonolithStatus(`<span>${escapeHtml(info)}</span>`);
        showToast(info);
    } catch (_) {
        setMonolithStatus("<span class='text-danger'>❌ Ошибка ответа SAF</span>");
    }
};

window.importMonolithBackupUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Восстановление монолита доступно только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(true);
    if (!pass) return;
    if (!window.AndroidBridge || !window.AndroidBridge.importMonolithBackupAsync) {
        return showToast("Доступно в Android APK");
    }
    setMonolithStatus("<span class='text-primary'>⏳ Выбери файл бэкапа в Проводнике...</span>");
    window.AndroidBridge.importMonolithBackupAsync(pass, "onMonolithImportResult");
};

window.importMonolithBackupFromAppUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Восстановление монолита доступно только в основном контуре (Слот 0)");
    }
    const pass = getValidatedMonolithPass(true);
    if (!pass) return;
    if (!window.AndroidBridge || !window.AndroidBridge.importMonolithBackupFromAppAsync) {
        return window.importMonolithBackupUI();
    }
    setMonolithStatus("<span class='text-primary'>⏳ Выбери файл бэкапа в Proton Drive, MEGA или Проводнике...</span>");
    window.AndroidBridge.importMonolithBackupFromAppAsync(pass, "onMonolithImportResult");
};

window.onMonolithImportResult = (resStr) => {
    setMonolithBusy(false);
    const passEl = document.getElementById("monolithPassInput");
    if (passEl) passEl.value = "";
    if (!VaultSession.unlocked || VaultSession.slot !== 0) return;
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.locked) return window.lockToStealth();
        if (res.cancelled) {
            setMonolithStatus("<span class='text-muted'>Восстановление бэкапа отменено</span>");
            return;
        }
        if (!res.ok) {
            setMonolithStatus(`<span class='text-danger'>❌ ${escapeHtml(res.error || "Ошибка расшифровки бэкапа")}</span>`);
            return showToast("❌ " + (res.error || "Ошибка восстановления"));
        }
        if (Number.isFinite(Number(res.sessionGen)) && Number(res.sessionGen) > 0) {
            VaultSession.gen = Number(res.sessionGen);
        }
        if (res.stateJson) {
            const parsed = JSON.parse(res.stateJson);
            window.AppState = window.mergeStateWithDefaults ? window.mergeStateWithDefaults(parsed) : parsed;
            if (window.checkDailyReset) window.checkDailyReset();
            if (window.reconcileWorkoutHistoryFromState && window.AppState) window.reconcileWorkoutHistoryFromState(AppState);
            if (window.markVaultSynced) window.markVaultSynced(null);
            if (window.hydrateAllUI) window.hydrateAllUI();
            if (window.renderDailyCommentUI) window.renderDailyCommentUI(true);
            if (window.renderSabProgramUI) window.renderSabProgramUI();
            if (window.renderCustomExercisesUI) window.renderCustomExercisesUI();
            if (window.renderSupps) window.renderSupps();
            if (window.renderDailyStatsLog) window.renderDailyStatsLog();
            if (window.flushVaultNow) window.flushVaultNow(true);
        }
        const info = `✅ Восстановлено из бэкапа: фото ${res.restoredPhotos || 0}, видео ${res.restoredVideos || 0}, клипы ${res.restoredClips || 0}, видео/фото упр. ${res.restoredExMedia || 0}`;
        setMonolithStatus(`<span class='text-success'>${escapeHtml(info)}</span>`);
        showToast(info);
    } catch (e) {
        setMonolithStatus(`<span class='text-danger'>❌ ${escapeHtml(e.message || "Ошибка восстановления бэкапа")}</span>`);
    }
};

// --- Portable Encrypted Gallery Archive (.tankgal, Slot 0 Native SAF) ---
function setTankgalStatus(html) {
    const box = document.getElementById("tankgalStatusBox");
    if (box) box.innerHTML = html;
}

window.exportGalleryTankgalUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Экспорт галереи доступен только в основном контуре (Слот 0)");
    }
    const pass = (document.getElementById("tankgalPassInput")?.value || "").trim();
    if (pass.length < 4) return showToast("Введи пароль .tankgal (мин. 4 символа)");
    if (!window.AndroidBridge || !window.AndroidBridge.exportEncryptedGalleryBackupAsync) {
        return showToast("Доступно в Android APK");
    }
    setTankgalStatus("<span class='text-primary'>⏳ Выбери куда сохранить файл .tankgal (AES-256-GCM)...</span>");
    const combinedMeta = [
        ...(Array.isArray(AppState.dossierGallery) ? AppState.dossierGallery : []),
        ...(Array.isArray(AppState.coachRewardGallery) ? AppState.coachRewardGallery.map(r => Object.assign({}, r, { bucket: "reward", kind: "reward" })) : [])
    ];
    window.AndroidBridge.exportEncryptedGalleryBackupAsync(
        pass,
        JSON.stringify(combinedMeta),
        "onTankgalExportResult"
    );
};

window.onTankgalExportResult = (resStr) => {
    const passEl = document.getElementById("tankgalPassInput");
    if (passEl) passEl.value = "";
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.locked) return window.lockToStealth();
        if (res.cancelled) {
            setTankgalStatus("<span class='text-muted'>Экспорт отменён</span>");
            return;
        }
        if (!res.ok) {
            setTankgalStatus(`<span class='text-danger'>❌ ${escapeHtml(res.error || "Ошибка экспорта")}</span>`);
            return showToast("❌ " + (res.error || "Ошибка экспорта .tankgal"));
        }
        setTankgalStatus(`<span class='text-success'>✅ Экспортировано фото: ${res.exportedCount || 0} (${res.totalKb || 0} КБ)</span>`);
        showToast(`✅ .tankgal сохранён (${res.exportedCount || 0} фото)`);
    } catch (_) {
        setTankgalStatus("<span class='text-danger'>❌ Ошибка ответа SAF</span>");
    }
};

window.importGalleryTankgalUI = () => {
    if (!window.assertVaultUnlocked()) return;
    if (VaultSession.slot !== 0) {
        return showToast("🔒 Импорт галереи доступен только в основном контуре (Слот 0)");
    }
    const pass = (document.getElementById("tankgalPassInput")?.value || "").trim();
    if (pass.length < 4) return showToast("Сначала введи пароль от архива .tankgal!");
    if (!window.AndroidBridge || !window.AndroidBridge.importEncryptedGalleryBackupAsync) {
        return showToast("Доступно в Android APK");
    }
    setTankgalStatus("<span class='text-primary'>⏳ Выбери .tankgal файл для расшифровки...</span>");
    window.AndroidBridge.importEncryptedGalleryBackupAsync(pass, "onTankgalImportResult");
};

window.onTankgalImportResult = (resStr) => {
    const passEl = document.getElementById("tankgalPassInput");
    if (passEl) passEl.value = "";
    if (!VaultSession.unlocked || VaultSession.slot !== 0) return;
    try {
        const res = JSON.parse(resStr || "{}");
        if (res.locked) return window.lockToStealth();
        if (res.cancelled) {
            setTankgalStatus("<span class='text-muted'>Импорт отменён</span>");
            return;
        }
        if (!res.ok) {
            setTankgalStatus(`<span class='text-danger'>❌ ${escapeHtml(res.error || "Ошибка расшифровки")}</span>`);
            return showToast("❌ " + (res.error || "Ошибка импорта .tankgal"));
        }
        const items = Array.isArray(res.items) ? res.items : [];
        if (!Array.isArray(AppState.dossierGallery)) AppState.dossierGallery = [];
        if (!Array.isArray(AppState.coachRewardGallery)) AppState.coachRewardGallery = [];
        const existingDossierById = new Map(AppState.dossierGallery.map(it => [it.id, it]));
        const existingRewardById = new Map(AppState.coachRewardGallery.map(it => [it.id, it]));
        let added = 0;
        let rewardImported = 0;
        items.forEach(it => {
            if (!it || !it.id) return;
            const idStr = String(it.id);
            const isReward = it.bucket === "reward" || it.kind === "reward" || idStr.startsWith("rw_");
            if (isReward) {
                if (!existingRewardById.has(idStr)) added++;
                const cleanReward = Object.assign({}, existingRewardById.get(idStr) || {}, {
                    id: idStr,
                    role: it.role === "vision" ? "vision" : "trainer",
                    tags: Array.isArray(it.tags) ? it.tags.slice(0, 8) : [],
                    note: String(it.note || "").slice(0, 220),
                    ts: Number(it.ts) || Date.now()
                });
                existingRewardById.set(idStr, cleanReward);
                rewardImported++;
            } else {
                if (!existingDossierById.has(idStr)) added++;
                const mergedDossier = Object.assign({}, existingDossierById.get(idStr) || {}, it);
                if (!mergedDossier.kind) {
                    mergedDossier.kind = idStr.startsWith("gu_") ? "personal" : (idStr.startsWith("gm_") ? "meal" : "physique");
                }
                existingDossierById.set(idStr, mergedDossier);
            }
        });
        AppState.dossierGallery = Array.from(existingDossierById.values())
            .sort((a, b) => (Number(a.ts) || 0) - (Number(b.ts) || 0))
            .slice(-250);
        AppState.coachRewardGallery = Array.from(existingRewardById.values())
            .sort((a, b) => (Number(a.ts) || 0) - (Number(b.ts) || 0))
            .slice(-60);
        if (window.flushVaultNow) window.flushVaultNow(); else if (window.saveUIState) window.saveUIState();
        if (window.renderDossierGalleryUI) window.renderDossierGalleryUI();
        if (window.renderRewardGalleryUI) window.renderRewardGalleryUI();
        if (rewardImported > 0 && window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        setTankgalStatus(`<span class='text-success'>✅ Импортировано фото: ${res.importedCount || 0} (новых записей: ${added})</span>`);
        showToast(`✅ Восстановлено ${res.importedCount || 0} фото из .tankgal!`);
    } catch (_) {
        setTankgalStatus("<span class='text-danger'>❌ Ошибка разбора ответа .tankgal</span>");
    }
};

// --- Safe UTF-8 Byte-Checked QR Generator with Privacy Toggle ---
function truncateUtf8Safe(str, maxBytes) {
    const encoder = new TextEncoder();
    if (encoder.encode(str).length <= maxBytes) return { text: str, truncated: false };
    let out = "";
    for (const ch of str) {
        if (encoder.encode(out + ch).length > maxBytes - 4) break;
        out += ch;
    }
    return { text: out + "…", truncated: true };
}

window.generateSummaryQR = () => {
    const box = document.getElementById("qrOutput");
    if (!box) return;
    if (typeof QRCode === "undefined") return showToast("QRCode модуль не загружен");

    let text = (document.getElementById("qrInputText").value || "").trim();
    if (!text) {
        const d = AppState.dossier || {};
        const includeCond = Boolean(document.getElementById("qrIncludeConditions")?.checked);
        text = `Calc|BB:${AppState.bodyBattery}|Blood:${d.blood || "-"}|Allergy:${d.allergies || "none"}`;
        if (includeCond && d.conditions) {
            text += `|Cond:${d.conditions}`;
        }
    }

    const encodedLen = new TextEncoder().encode(text).length;
    const correctLevel = encodedLen > 700 ? QRCode.CorrectLevel.L : QRCode.CorrectLevel.M;
    const checked = truncateUtf8Safe(text, 1800);

    box.innerHTML = "";
    box.style.display = "flex";
    try {
        new QRCode(box, { text: checked.text, width: 220, height: 220, correctLevel });
        if (checked.truncated) {
            showToast("⚠️ Текст сокращён для надёжного чтения QR-сканером");
        }
    } catch (e) {
        box.style.display = "none";
        showToast("❌ Данные не помещаются в QR-код");
    }
};
