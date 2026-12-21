"use strict";

// --- Multilingual i18n Engine (30 Languages & Dialects, RTL Support, AI Language Directive) ---
window.TankI18n = (() => {
    const STORAGE_KEY = "vt_lang";

    const OVERRIDE_KEY = "vt_lang_pending_override";

    const LANGUAGES = [
        { code: "ru", name: "Русский", flag: "🌐", dir: "ltr", locale: "ru-RU", fallback: [], aiName: "Russian (Русский)" },
        { code: "uk", name: "Українська", flag: "🇺🇦", dir: "ltr", locale: "uk-UA", fallback: ["en-US"], aiName: "Ukrainian (Українська мова)" },
        { code: "uk-gal", name: "Українська (Галицький)", flag: "🇺🇦", dir: "ltr", locale: "uk-UA", fallback: ["uk", "en-US"], aiName: "Western Ukrainian / Galician dialect (Галицький діалект: природна львівська говірка з помірними діалектизмами як 'файно', 'філіжанка', 'канапка', 'мешти', 'горнятко')" },
        { code: "uk-slob", name: "Українська (Слобожанський)", flag: "🇺🇦", dir: "ltr", locale: "uk-UA", fallback: ["uk", "en-US"], aiName: "Slobozhanshchyna Ukrainian (Слобожанська українська, жива харківсько-сумська говірка)" },
        { code: "be", name: "Беларуская", flag: "🇧🇾", dir: "ltr", locale: "be-BY", fallback: ["uk", "en-US"], aiName: "Belarusian (Беларуская мова)" },
        { code: "en-US", name: "English (US)", flag: "🇺🇸", dir: "ltr", locale: "en-US", fallback: [], aiName: "American English" },
        { code: "en-GB", name: "English (UK)", flag: "🇬🇧", dir: "ltr", locale: "en-GB", fallback: ["en-US"], aiName: "British English (UK spelling and idioms)" },
        { code: "en-AU", name: "English (Australia)", flag: "🇦🇺", dir: "ltr", locale: "en-AU", fallback: ["en-GB", "en-US"], aiName: "Australian English (Aussie slang where appropriate)" },
        { code: "de", name: "Deutsch (DE)", flag: "🇩🇪", dir: "ltr", locale: "de-DE", fallback: ["en-US"], aiName: "German (Deutsch)" },
        { code: "de-AT", name: "Deutsch (Österreich)", flag: "🇦🇹", dir: "ltr", locale: "de-AT", fallback: ["de", "en-US"], aiName: "Austrian German (Österreichisches Deutsch)" },
        { code: "de-CH", name: "Schweizerdeutsch (CH)", flag: "🇨🇭", dir: "ltr", locale: "de-CH", fallback: ["de", "en-US"], aiName: "Swiss German / Schweizer Hochdeutsch" },
        { code: "fr", name: "Français (FR)", flag: "🇫🇷", dir: "ltr", locale: "fr-FR", fallback: ["en-US"], aiName: "French (Français)" },
        { code: "fr-CA", name: "Français (Québec)", flag: "🇨🇦", dir: "ltr", locale: "fr-CA", fallback: ["fr", "en-US"], aiName: "Québécois French (Français du Québec)" },
        { code: "es", name: "Español (ES)", flag: "🇪🇸", dir: "ltr", locale: "es-ES", fallback: ["en-US"], aiName: "Spanish (Castilian Español)" },
        { code: "es-MX", name: "Español (México)", flag: "🇲🇽", dir: "ltr", locale: "es-MX", fallback: ["es", "en-US"], aiName: "Mexican Spanish (Español de México)" },
        { code: "es-AR", name: "Español (Argentina)", flag: "🇦🇷", dir: "ltr", locale: "es-AR", fallback: ["es", "en-US"], aiName: "Argentine Spanish (Rioplatense con voseo)" },
        { code: "pt-BR", name: "Português (Brasil)", flag: "🇧🇷", dir: "ltr", locale: "pt-BR", fallback: ["es", "en-US"], aiName: "Brazilian Portuguese (Português do Brasil)" },
        { code: "pt-PT", name: "Português (Portugal)", flag: "🇵🇹", dir: "ltr", locale: "pt-PT", fallback: ["pt-BR", "en-US"], aiName: "European Portuguese (Português Europeu)" },
        { code: "it", name: "Italiano", flag: "🇮🇹", dir: "ltr", locale: "it-IT", fallback: ["en-US"], aiName: "Italian (Italiano)" },
        { code: "pl", name: "Polski", flag: "🇵🇱", dir: "ltr", locale: "pl-PL", fallback: ["uk", "en-US"], aiName: "Polish (Polski)" },
        { code: "cs", name: "Čeština", flag: "🇨🇿", dir: "ltr", locale: "cs-CZ", fallback: ["pl", "en-US"], aiName: "Czech (Čeština)" },
        { code: "ro", name: "Română", flag: "🇷🇴", dir: "ltr", locale: "ro-RO", fallback: ["it", "en-US"], aiName: "Romanian (Română)" },
        { code: "tr", name: "Türkçe", flag: "🇹🇷", dir: "ltr", locale: "tr-TR", fallback: ["en-US"], aiName: "Turkish (Türkçe)" },
        { code: "ar", name: "العربية", flag: "🇸🇦", dir: "rtl", locale: "ar-SA", fallback: ["en-US"], aiName: "Arabic (العربية)" },
        { code: "he", name: "עברית", flag: "🇮🇱", dir: "rtl", locale: "he-IL", fallback: ["en-US"], aiName: "Hebrew (עברית)" },
        { code: "hi", name: "हिन्दी", flag: "🇮🇳", dir: "ltr", locale: "hi-IN", fallback: ["en-US"], aiName: "Hindi (हिन्दी)" },
        { code: "ja", name: "日本語", flag: "🇯🇵", dir: "ltr", locale: "ja-JP", fallback: ["en-US"], aiName: "Japanese (日本語)" },
        { code: "ko", name: "한국어", flag: "🇰🇷", dir: "ltr", locale: "ko-KR", fallback: ["en-US"], aiName: "Korean (한국어)" },
        { code: "zh-Hans", name: "简体中文", flag: "🇨🇳", dir: "ltr", locale: "zh-CN", fallback: ["en-US"], aiName: "Simplified Chinese (简体中文)" },
        { code: "zh-Hant", name: "繁體中文", flag: "🇹🇼", dir: "ltr", locale: "zh-TW", fallback: ["zh-Hans", "en-US"], aiName: "Traditional Chinese (繁體中文)" }
    ];

    const STRINGS = {
        ru: {
            app_title: "Дневник",
            lock_hide_btn: "🔒 Скрыть",
            vault_setup_title: "🔐 Создание сейфа",
            vault_setup_desc: "Задай код или формулу для калькулятора (от 4 символов, например: 4815 или 35+17).",
            vault_pin_label: "Код доступа",
            vault_pin_confirm_label: "Подтверди PIN / формулу",
            vault_pin_ph: "Напр: 4815 или 35+17",
            vault_create_btn: "Создать и войти",
            calc_hold_sos: "Удерживай '=' для офлайн-помощи",
            nav_dashboard: "🎛 Главная",
            nav_dossier: "🗃 Досье",
            nav_nutrition: "🍗 БЖУ",
            nav_photographer: "📷 Фото еды",
            nav_water: "💧 Вода",
            nav_sleep: "🛌 ЦНС и сон",
            nav_workout: "🏋️ Тренировки",
            nav_biometrics: "🧬 Реакция",
            nav_pharma: "💊 Добавки",
            nav_chat: "💬 Тренер",
            nav_stegano: "🧱 Монолит",
            nav_settings: "⚙️ Настройки",
            nav_sos: "🆘 SOS Протоколы (Паника / Срыв / Отхода)",
            dash_title: "🎛 Оперативная сводка",
            air_alert_title: "🚨 Воздушная тревога",
            blackout_title: "⚡ График света (ЧОЕ / ДТЭК / текст)",
            meteo_title: "🌦 Погода, солнце и бури",
            cns_title_prefix: "🔋 Ресурс ЦНС:",
            activity_14d_title: "Активность (14 дней)",
            supps_today_title: "💊 Стек БАДов на сегодня",
            btn_refresh: "🔄 Обновить",
            dossier_title: "🗃 Личное Досье",
            export_med_btn: "📄 Выгрузить мед. отчёт (.txt)",
            dossier_city_label: "Город / Часовой пояс (Весь мир + Радар UA)",
            city_search_ph: "Поиск города (Чернигов, Warsaw, Tokyo...)",
            btn_search_city: "🔍 Найти",
            btn_save_dossier: "💾 Сохранить досье",
            gallery_title: "📸 Крипто-галерея прогресса и блюд",
            chat_title: "💬 ИИ-Тренер",
            stegano_title: "🧱 Единый монолит-бэкап",
            presets_title: "📦 Пресеты без ключей (.tankpreset.json)",
            presets_desc: "Экспорт и импорт тренировок, рецептов кастрюль, схем БАДов и стиля ИИ — строго БЕЗ API-ключей, токенов, фото и личного досье.",
            btn_export_preset: "📤 Скачать пресет",
            btn_copy_preset: "📋 Копировать JSON",
            btn_import_preset: "📥 Файл пресета",
            btn_paste_preset: "📝 Вставить JSON",
            tankgal_title: "🖼 Портативный бэкап галереи (.tankgal)",
            tankgal_desc: "Перенос зашифрованных фото формы и блюд на другое устройство (Слот 0 · потоковый AES-256-GCM с паролем).",
            tankgal_pass_ph: "Пароль для архива .tankgal (мин. 4 символа)",
            btn_export_tankgal: "📦 Экспорт .tankgal",
            btn_import_tankgal: "📂 Импорт .tankgal",
            settings_title: "⚙️ Настройки и Безопасность",
            lang_card_title: "🌍 Язык, Локаль и Мастер входа",
            lang_select_label: "Язык интерфейса и ответов ИИ",
            wizard_launch_btn: "🧭 Запустить мастер настройки",
            coach_push_title: "📣 Автономная AI-пиналка и HyperOS 2.0",
            privacy_title: "🛡 Приватность и блокировка",
            pin_change_title: "🔐 Изменить PIN-код доступа",
            sos_title: "🆘 SOS Протоколы (Оффлайн)",
            radar_intl_pill: "🌍 Мир (без UA)",
            radar_intl_detail: "Международный режим: радар воздушных тревог работает для городов Украины. Погода, давление и бури NOAA работают в полном объёме!",
            radar_pick_city: "📡 Город?",
            wiz_title: "🧭 Мастер первого входа",
            wiz_step_1_title: "1/4 · Выбери язык и диалект",
            wiz_step_1_desc: "Интерфейс, даты и ответы Вики · Тренера (включая разбор еды) сразу подстроятся под выбранный язык.",
            wiz_step_2_title: "2/4 · Город и часовой пояс",
            wiz_step_2_desc: "Для точной погоды, местного времени и украинского радара тревог (для мира — чистая телеметрия погоды).",
            wiz_step_3_title: "3/4 · Базовые параметры и цель",
            wiz_step_3_desc: "Используются локально для расчёта нормы воды, КБЖУ и рекомендаций ЦНС.",
            wiz_step_4_title: "4/4 · Приватность и автономка",
            wiz_step_4_desc: "Ключи хранятся только в твоём крипто-сейфе. Настрой фильтры приватности перед стартом.",
            wiz_back: "← Назад",
            wiz_next: "Далее →",
            wiz_skip: "Пропустить",
            wiz_finish: "✅ Завершить настройку",
            water_tracker_title: "💧 Трекер воды (мл)",
            water_daily_goal_label: "Цель:",
            water_reminder_toggle: "🔔 Напоминания о воде (мл)"
        },
        uk: {
            app_title: "Розрахунок v4.2",
            lock_hide_btn: "🔒 Сховати",
            vault_setup_title: "🔐 Створення Крипто-Сейфа",
            vault_setup_desc: "AES-256-GCM + TrustZone TEE. Задай PIN або формулу для калькулятора (від 4 символів, напр.: 4815 або 35+17).",
            vault_pin_label: "PIN-код доступу",
            vault_pin_confirm_label: "Підтверди PIN / формулу",
            vault_pin_ph: "Напр: 4815 або 35+17",
            vault_create_btn: "Створити та увійти",
            calc_hold_sos: "Утримуй '=' для оффлайн SOS-протоколу",
            nav_dashboard: "🎛 Головна",
            nav_dossier: "🗃 Досьє",
            nav_nutrition: "🍗 БЖВ",
            nav_photographer: "📷 Фото їжі",
            nav_water: "💧 Вода",
            nav_sleep: "🛌 ЦНС і сон",
            nav_workout: "🏋️ Тренування",
            nav_biometrics: "🧬 Біометрія",
            nav_pharma: "☕ Фарма",
            nav_chat: "💬 Тренер",
            nav_stegano: "🧱 Моноліт",
            nav_settings: "⚙️ Налаштування",
            nav_sos: "🆘 SOS Протоколи (Паніка / Зрив / Відходняк)",
            dash_title: "🎛 Оперативне зведення",
            air_alert_title: "🚨 Повітряна тривога",
            blackout_title: "⚡ Графік світла (ЧОЕ / ДТЕК / текст)",
            meteo_title: "🌦 Погода, сонце та бурі",
            cns_title_prefix: "🔋 Ресурс ЦНС:",
            activity_14d_title: "Активність (14 днів)",
            supps_today_title: "💊 Стек БАДів на сьогодні",
            btn_refresh: "🔄 Оновити",
            dossier_title: "🗃 Особисте Досьє",
            export_med_btn: "📄 Вивантажити мед. звіт (.txt)",
            dossier_city_label: "Місто / Часовий пояс (Увесь світ + Радар UA)",
            city_search_ph: "Пошук міста (Чернігів, Львів, Warsaw...)",
            btn_search_city: "🔍 Знайти",
            btn_save_dossier: "💾 Зберегти досьє",
            gallery_title: "📸 Крипто-галерея форми та страв",
            chat_title: "💬 ІІ-Тренер",
            stegano_title: "🧱 Єдиний моноліт-бекап",
            presets_title: "📦 Пресети без ключів (.tankpreset.json)",
            presets_desc: "Експорт та імпорт тренувань, рецептів каструль, схем БАДів і стилю ІІ — суворо БЕЗ API-ключів, токенів, фото чи досьє.",
            btn_export_preset: "📤 Скачати пресет",
            btn_copy_preset: "📋 Копіювати JSON",
            btn_import_preset: "📥 Файл пресета",
            btn_paste_preset: "📝 Вставити JSON",
            tankgal_title: "🖼 Портативний бекап галереї (.tankgal)",
            tankgal_desc: "Перенесення зашифрованих фото форми та страв на інший пристрій (Слот 0 · потоковий AES-256-GCM з паролем).",
            tankgal_pass_ph: "Пароль архіву .tankgal (мін. 4 символи)",
            btn_export_tankgal: "📦 Експорт .tankgal",
            btn_import_tankgal: "📂 Імпорт .tankgal",
            settings_title: "⚙️ Налаштування і Безпека",
            lang_card_title: "🌍 Мова, Локаль та Майстер входу",
            lang_select_label: "Мова інтерфейсу та відповідей ІІ",
            wizard_launch_btn: "🧭 Запустити майстер налаштування",
            coach_push_title: "📣 Автономна AI-пиналка та HyperOS 2.0",
            privacy_title: "🛡 Приватність і блокування",
            pin_change_title: "🔐 Змінити PIN-код доступу",
            sos_title: "🆘 SOS Протоколи (Оффлайн)",
            radar_intl_pill: "🌍 Світ (поза UA)",
            radar_intl_detail: "Міжнародний режим: радар тривог працює для міст України. Погода, тиск та бурі NOAA працюють повністю!",
            radar_pick_city: "📡 Місто?",
            wiz_title: "🧭 Майстер першого входу",
            wiz_step_1_title: "1/4 · Обери мову та діалект",
            wiz_step_1_desc: "Інтерфейс, дати та відповіді Віки · Тренера (включно з розбором їжі) одразу підлаштуються під обрану мову.",
            wiz_step_2_title: "2/4 · Місто та часовий пояс",
            wiz_step_2_desc: "Для точної погоди, місцевого часу й українського радара тривог (для світу — погодна телеметрія).",
            wiz_step_3_title: "3/4 · Базові параметри та ціль",
            wiz_step_3_desc: "Використовуються локально для розрахунку норми води, БЖВ та порад щодо ЦНС.",
            wiz_step_4_title: "4/4 · Приватність та автономність",
            wiz_step_4_desc: "Ключі зберігаються лише у твоєму крипто-сейфі. Налаштуй фільтри приватності перед стартом.",
            wiz_back: "← Назад",
            wiz_next: "Далі →",
            wiz_skip: "Пропустити",
            wiz_finish: "✅ Завершити",
            water_tracker_title: "💧 Трекер води (мл)",
            water_daily_goal_label: "Ціль:",
            water_reminder_toggle: "🔔 Нагадування про воду (мл)"
        },
        "uk-gal": {
            lock_hide_btn: "🔒 Сховатисі",
            vault_setup_title: "🔐 Файний Крипто-Сейф",
            dash_title: "🎛 Файне зведення дня",
            btn_refresh: "🔄 Відсвіжити",
            btn_save_dossier: "💾 Записати досьє",
            wiz_title: "🧭 Файний майстер входу",
            wiz_finish: "✅ Готово, їдемо далі!"
        },
        "uk-slob": {
            dash_title: "🎛 Оперативка дня",
            btn_refresh: "🔄 Оновити",
            wiz_finish: "✅ Погнали!"
        },
        be: {
            app_title: "Разлік v4.2",
            lock_hide_btn: "🔒 Схаваць",
            vault_setup_title: "🔐 Стварэнне Крыпта-Сейфа",
            vault_setup_desc: "AES-256-GCM + TrustZone TEE. Задай PIN або формулу для калькулятара (ад 4 сімвалаў, напр.: 4815 або 35+17).",
            vault_pin_label: "PIN-код доступу",
            vault_pin_confirm_label: "Пацвердзі PIN / формулу",
            vault_pin_ph: "Напр: 4815 або 35+17",
            vault_create_btn: "Стварыць і ўвайсці",
            calc_hold_sos: "Трымай '=' для афлайн SOS-пратакола",
            nav_dashboard: "🎛 Галоўная",
            nav_dossier: "🗃 Дасье",
            nav_nutrition: "🍗 БЖВ",
            nav_photographer: "📷 Разбор ежы",
            nav_water: "💧 Вада",
            nav_sleep: "🛌 Сон і ЦНС",
            nav_workout: "🏋️ Трэніроўкі",
            nav_biometrics: "🧬 Біяметрыя",
            nav_pharma: "☕ Фарма",
            nav_chat: "💬 Трэнер",
            nav_stegano: "🖼 Стэга і QR",
            nav_settings: "⚙️ Налады",
            nav_sos: "🆘 SOS Пратаколы (Паніка / Зрыў / Адыходняк)",
            dash_title: "🎛 Аператыўная зводка",
            air_alert_title: "🚨 Паветраная трывога",
            blackout_title: "⚡ Графік святла (ЧАЭ / ДТЭК / тэкст)",
            meteo_title: "🌦 Надвор'е і Магнітныя буры",
            cns_title_prefix: "🔋 Рэсурс ЦНС:",
            activity_14d_title: "Актыўнасць (14 дзён)",
            supps_today_title: "💊 Стэк БАДаў на сёння",
            btn_refresh: "🔄 Абнавіць",
            dossier_title: "🗃 Асабістае Дасье",
            export_med_btn: "📄 Выгрузіць мед. справаздачу (.txt)",
            dossier_city_label: "Горад / Гадзінны пояс (Увесь свет + Радар UA)",
            city_search_ph: "Пошук горада (Мінск, Чарнігаў, Warsaw...)",
            btn_search_city: "🔍 Знайсці",
            btn_save_dossier: "💾 Захаваць дасье",
            gallery_title: "📸 Крыпта-галерэя прагрэсу і страў",
            chat_title: "💬 ІІ-Трэнер",
            stegano_title: "🖼 Стэганаграфія, Бэкап і QR",
            presets_title: "📦 Прэсеты без ключоў (.tankpreset.json)",
            presets_desc: "Экспарт і імпарт трэніровак, рэцэптаў рондаляў, схем БАДаў і стылю ІІ — строга БЕЗ API-ключоў, токенаў, фота і дасье.",
            btn_export_preset: "📤 Спампаваць прэсет",
            btn_copy_preset: "📋 Капіяваць JSON",
            btn_import_preset: "📥 Файл прэсета",
            btn_paste_preset: "📝 Уставіць JSON",
            tankgal_title: "🖼 Партатыўны бэкап галерэі (.tankgal)",
            tankgal_desc: "Перанос зашыфраваных фота формы і страў на іншую прыладу (Слот 0 · струменевы AES-256-GCM з паролем).",
            tankgal_pass_ph: "Пароль архіва .tankgal (мін. 4 сімвалы)",
            btn_export_tankgal: "📦 Экспарт .tankgal",
            btn_import_tankgal: "📂 Імпарт .tankgal",
            settings_title: "⚙️ Налады і Бяспека",
            lang_card_title: "🌍 Мова, Лакаль і Майстар уваходу",
            lang_select_label: "Мова інтэрфейсу і адказаў ІІ",
            wizard_launch_btn: "🧭 Запусціць майстар налад",
            coach_push_title: "📣 Аўтаномная AI-піналка і HyperOS 2.0",
            privacy_title: "🛡 Прыватнасць і блакіроўка",
            pin_change_title: "🔐 Змяніць PIN-код доступу",
            sos_title: "🆘 SOS Пратаколы (Афлайн)",
            radar_intl_pill: "🌍 Свет (без UA)",
            radar_intl_detail: "Міжнародны рэжым: радар трывог працуе для гарадоў Украіны. Надвор'е, ціск і буры NOAA працуюць поўнасцю!",
            radar_pick_city: "📡 Горад?",
            wiz_title: "🧭 Майстар першага ўваходу",
            wiz_step_1_title: "1/4 · Абяры мову і дыялект",
            wiz_step_1_desc: "Інтэрфейс, даты і адказы Вікі · Трэнера (уключна з разборам ежы) адразу падладжваюцца пад абраную мову.",
            wiz_step_2_title: "2/4 · Горад і гадзінны пояс",
            wiz_step_2_desc: "Для дакладнага надвор'я, мясцовага часу і ўкраінскага радара трывог (для свету — тэлеметрыя надвор'я).",
            wiz_step_3_title: "3/4 · Базавыя параметры і мэта",
            wiz_step_3_desc: "Выкарыстоўваюцца лакальна для разліку нормы вады, БЖВ і парад па ЦНС.",
            wiz_step_4_title: "4/4 · Прыватнасць і аўтаномка",
            wiz_step_4_desc: "Ключы захоўваюцца толькі ў тваім крыпта-сейфе. Наладзь фільтры прыватнасці перад стартам.",
            wiz_back: "← Назад",
            wiz_next: "Далей →",
            wiz_skip: "Прапусціць",
            wiz_finish: "✅ Завяршыць",
            water_tracker_title: "💧 Трэкер вады (мл)",
            water_daily_goal_label: "Мэта:",
            water_reminder_toggle: "🔔 Напаміны пра ваду (мл)"
        },
        "en-US": {
            app_title: "Diary",
            lock_hide_btn: "🔒 Hide",
            vault_setup_title: "🔐 Create Crypto Vault",
            vault_setup_desc: "AES-256-GCM + TrustZone TEE. Set a calculator PIN or formula (4+ chars, e.g. 4815 or 35+17).",
            vault_pin_label: "Access PIN",
            vault_pin_confirm_label: "Confirm PIN / formula",
            vault_pin_ph: "e.g. 4815 or 35+17",
            vault_create_btn: "Create & Unlock",
            calc_hold_sos: "Hold '=' for offline SOS protocol",
            nav_dashboard: "🎛 Home",
            nav_dossier: "🗃 Dossier",
            nav_nutrition: "🍗 Macros",
            nav_photographer: "📷 Photo AI",
            nav_water: "💧 Water",
            nav_sleep: "🛌 Sleep & CNS",
            nav_workout: "🏋️ Workouts",
            nav_biometrics: "🧬 Biometrics",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Coach",
            nav_stegano: "🧱 Monolith",
            nav_settings: "⚙️ Settings",
            nav_sos: "🆘 SOS Protocols (Panic / Relapse / Crash)",
            dash_title: "🎛 Operations Dashboard",
            air_alert_title: "🚨 Air Raid Radar",
            blackout_title: "⚡ Power Outage Schedule",
            meteo_title: "🌦 Weather & Geomagnetic Storms",
            cns_title_prefix: "🧠 CNS Energy:",
            activity_14d_title: "Activity (14 Days)",
            supps_today_title: "💊 Today's Supplement Stack",
            btn_refresh: "🔄 Refresh",
            dossier_title: "🗃 Personal Dossier",
            export_med_btn: "📄 Export Medical Report (.txt)",
            dossier_city_label: "City / Timezone (Worldwide + UA Radar)",
            city_search_ph: "Search city (London, New York, Chernihiv...)",
            btn_search_city: "🔍 Search",
            btn_save_dossier: "💾 Save Dossier",
            gallery_title: "📸 Encrypted Form & Meal Gallery",
            chat_title: "💬 AI Coach",
            stegano_title: "🧱 Unified Monolith Backup",
            presets_title: "📦 Key-Free Presets (.tankpreset.json)",
            presets_desc: "Share workout splits, pot recipes, supplement stacks & AI style — strictly WITHOUT API keys, tokens, photos, or medical dossier.",
            btn_export_preset: "📤 Export Preset",
            btn_copy_preset: "📋 Copy JSON",
            btn_import_preset: "📥 Import File",
            btn_paste_preset: "📝 Paste JSON",
            tankgal_title: "🖼 Portable Encrypted Gallery (.tankgal)",
            tankgal_desc: "Transfer encrypted form & meal photos across devices (Slot 0 · streaming password AES-256-GCM).",
            tankgal_pass_ph: "Archive password (min 4 chars)",
            btn_export_tankgal: "📦 Export .tankgal",
            btn_import_tankgal: "📂 Import .tankgal",
            settings_title: "⚙️ Settings & Security",
            lang_card_title: "🌍 Language, Locale & Setup Wizard",
            lang_select_label: "UI & AI Response Language",
            wizard_launch_btn: "🧭 Launch Onboarding Wizard",
            coach_push_title: "📣 Autonomous AI Coach Pushes",
            privacy_title: "🛡 Privacy & Screen Lock",
            pin_change_title: "🔐 Change Access PIN",
            sos_title: "🆘 Offline SOS Protocols",
            radar_intl_pill: "🌍 Global (non-UA)",
            radar_intl_detail: "International mode: air-raid radar covers Ukrainian cities. Weather, pressure & NOAA storms are active worldwide!",
            radar_pick_city: "📡 City?",
            wiz_title: "🧭 First-Run Setup Wizard",
            wiz_step_1_title: "1/4 · Choose Language & Dialect",
            wiz_step_1_desc: "UI labels, dates, and AI Coach/Vision replies adapt immediately to your selection.",
            wiz_step_2_title: "2/4 · City & Timezone",
            wiz_step_2_desc: "Used for accurate weather, local timezone, and UA alert radar (weather-only outside UA).",
            wiz_step_3_title: "3/4 · Baseline Stats & Goal",
            wiz_step_3_desc: "Stored encrypted locally for water target, macro goals, and CNS recovery scoring.",
            wiz_step_4_title: "4/4 · Privacy & Local Vault",
            wiz_step_4_desc: "Your keys never leave your vault except direct calls you trigger. Configure privacy below.",
            wiz_back: "← Back",
            wiz_next: "Next →",
            wiz_skip: "Skip",
            wiz_finish: "✅ Finish Setup",
            water_tracker_title: "💧 Water Tracker (ml)",
            water_daily_goal_label: "Daily goal:",
            water_reminder_toggle: "🔔 Offline reminders (ml)"
        },
        "en-GB": {
            app_title: "Diary",
            wiz_step_1_desc: "UI labels, dates and AI Coach/Vision replies adapt straight away to your selection.",
            presets_desc: "Share workout splits, pot recipes, supplement stacks & AI style — strictly WITHOUT API keys, tokens, photos or personal dossier."
        },
        "en-AU": {
            app_title: "Diary",
            lock_hide_btn: "🔒 Stash It",
            wiz_finish: "✅ Ripper, All Done!"
        },
        de: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Verbergen",
            vault_setup_title: "🔐 Krypto-Tresor erstellen",
            vault_pin_label: "Zugangs-PIN",
            vault_pin_confirm_label: "PIN / Formel bestätigen",
            vault_create_btn: "Erstellen & Entsperren",
            calc_hold_sos: "'=' gedrückt halten für Offline-SOS",
            nav_dashboard: "🎛 Übersicht",
            nav_dossier: "🗃 Dossier",
            nav_nutrition: "🍗 Makros",
            nav_photographer: "📷 Foto-KI",
            nav_water: "💧 Wasser",
            nav_sleep: "🛌 Schlaf & ZNS",
            nav_workout: "🏋️ Training",
            nav_biometrics: "🧬 Biometrie",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Coach",
            nav_stegano: "🖼 Stego & QR",
            nav_settings: "⚙️ Einstellungen",
            nav_sos: "🆘 SOS-Protokolle",
            dash_title: "🎛 Lagebericht",
            air_alert_title: "🚨 Luftalarm-Radar",
            blackout_title: "⚡ Stromausfall-Plan",
            meteo_title: "🌦 Wetter & Magnetstürme",
            btn_refresh: "🔄 Aktualisieren",
            dossier_title: "🗃 Persönliches Dossier",
            dossier_city_label: "Stadt / Zeitzone (Weltweit + UA-Radar)",
            city_search_ph: "Stadt suchen (Berlin, Wien, Zürich...)",
            btn_search_city: "🔍 Suchen",
            btn_save_dossier: "💾 Dossier speichern",
            settings_title: "⚙️ Einstellungen & Sicherheit",
            lang_card_title: "🌍 Sprache & Einrichtungsassistent",
            lang_select_label: "Sprache für UI & KI-Antworten",
            wizard_launch_btn: "🧭 Einrichtungsassistent starten",
            wiz_title: "🧭 Ersteinrichtungs-Assistent",
            wiz_back: "← Zurück",
            wiz_next: "Weiter →",
            wiz_skip: "Überspringen",
            wiz_finish: "✅ Fertig"
        },
        "de-AT": { dash_title: "🎛 Tagesüberblick (AT)", wiz_finish: "✅ Passt, erledigt!" },
        "de-CH": { dash_title: "🎛 Tagesübersicht (CH)", wiz_finish: "✅ Erledigt!" },
        fr: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Masquer",
            vault_setup_title: "🔐 Créer le Coffre Crypto",
            vault_create_btn: "Créer et déverrouiller",
            nav_dashboard: "🎛 Accueil",
            nav_dossier: "🗃 Dossier",
            nav_nutrition: "🍗 Macros",
            nav_photographer: "📷 Photo IA",
            nav_water: "💧 Eau",
            nav_sleep: "🛌 Sommeil & SNC",
            nav_workout: "🏋️ Entraînement",
            nav_biometrics: "🧬 Biométrie",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Coach",
            nav_stegano: "🖼 Stégo & QR",
            nav_settings: "⚙️ Paramètres",
            nav_sos: "🆘 Protocoles SOS",
            dash_title: "🎛 Tableau de bord",
            meteo_title: "🌦 Météo & Orages géomagnétiques",
            btn_refresh: "🔄 Actualiser",
            btn_save_dossier: "💾 Enregistrer",
            settings_title: "⚙️ Paramètres et Sécurité",
            lang_card_title: "🌍 Langue et Assistant",
            wizard_launch_btn: "🧭 Lancer l'assistant",
            wiz_title: "🧭 Assistant de configuration",
            wiz_back: "← Retour",
            wiz_next: "Suivant →",
            wiz_skip: "Ignorer",
            wiz_finish: "✅ Terminer"
        },
        "fr-CA": { lock_hide_btn: "🔒 Cacher", wiz_finish: "✅ C'est parti!" },
        es: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Ocultar",
            vault_setup_title: "🔐 Crear Bóveda Cripto",
            vault_create_btn: "Crear y entrar",
            nav_dashboard: "🎛 Inicio",
            nav_dossier: "🗃 Expediente",
            nav_nutrition: "🍗 Macros",
            nav_photographer: "📷 Foto IA",
            nav_water: "💧 Agua",
            nav_sleep: "🛌 Sueño & SNC",
            nav_workout: "🏋️ Entreno",
            nav_biometrics: "🧬 Biometría",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Coach",
            nav_stegano: "🖼 Estego & QR",
            nav_settings: "⚙️ Ajustes",
            nav_sos: "🆘 Protocolos SOS",
            dash_title: "🎛 Panel Operativo",
            btn_refresh: "🔄 Actualizar",
            btn_save_dossier: "💾 Guardar",
            settings_title: "⚙️ Ajustes y Seguridad",
            lang_card_title: "🌍 Idioma y Asistente",
            wizard_launch_btn: "🧭 Abrir asistente inicial",
            wiz_title: "🧭 Asistente de inicio",
            wiz_back: "← Atrás",
            wiz_next: "Siguiente →",
            wiz_skip: "Omitir",
            wiz_finish: "✅ Finalizar"
        },
        "es-MX": { dash_title: "🎛 Resumen de Hoy", wiz_finish: "✅ ¡Listo!" },
        "es-AR": { dash_title: "🎛 Panel del Día", wiz_finish: "✅ ¡Listo, dale!" },
        "pt-BR": {
            app_title: "Diary",
            lock_hide_btn: "🔒 Ocultar",
            nav_dashboard: "🎛 Início",
            nav_dossier: "🗃 Dossiê",
            nav_nutrition: "🍗 Macros",
            nav_photographer: "📷 Foto IA",
            nav_water: "💧 Água",
            nav_sleep: "🛌 Sono & SNC",
            nav_workout: "🏋️ Treino",
            nav_biometrics: "🧬 Biometria",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Treinador",
            nav_stegano: "🖼 Estego & QR",
            nav_settings: "⚙️ Ajustes",
            nav_sos: "🆘 Protocolos SOS",
            dash_title: "🎛 Resumo Operacional",
            btn_refresh: "🔄 Atualizar",
            settings_title: "⚙️ Ajustes e Segurança",
            lang_card_title: "🌍 Idioma e Assistente",
            wiz_title: "🧭 Assistente Inicial",
            wiz_finish: "✅ Concluir"
        },
        "pt-PT": { nav_workout: "🏋️ Treinos", wiz_finish: "✅ Concluir" },
        it: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Nascondi",
            nav_dashboard: "🎛 Home",
            nav_dossier: "🗃 Dossier",
            nav_nutrition: "🍗 Macro",
            nav_photographer: "📷 Foto IA",
            nav_water: "💧 Acqua",
            nav_sleep: "🛌 Sonno & SNC",
            nav_workout: "🏋️ Allenamenti",
            nav_biometrics: "🧬 Biometria",
            nav_pharma: "☕ Pharma",
            nav_chat: "💬 Coach",
            nav_stegano: "🖼 Stego & QR",
            nav_settings: "⚙️ Impostazioni",
            nav_sos: "🆘 Protocolli SOS",
            dash_title: "🎛 Cruscotto Operativo",
            btn_refresh: "🔄 Aggiorna",
            settings_title: "⚙️ Impostazioni e Sicurezza",
            lang_card_title: "🌍 Lingua e Configurazione",
            wiz_title: "🧭 Configurazione iniziale",
            wiz_finish: "✅ Completa"
        },
        pl: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Ukryj",
            vault_setup_title: "🔐 Utwórz Krypto-Sejf",
            vault_create_btn: "Utwórz i wejdź",
            nav_dashboard: "🎛 Start",
            nav_dossier: "🗃 Kartoteka",
            nav_nutrition: "🍗 Makro",
            nav_photographer: "📷 Foto AI",
            nav_water: "💧 Woda",
            nav_sleep: "🛌 Sen i OUN",
            nav_workout: "🏋️ Trening",
            nav_biometrics: "🧬 Biometria",
            nav_pharma: "☕ Suple",
            nav_chat: "💬 Trener",
            nav_stegano: "🖼 Stego i QR",
            nav_settings: "⚙️ Ustawienia",
            nav_sos: "🆘 Protokoły SOS",
            dash_title: "🎛 Podsumowanie operacyjne",
            air_alert_title: "🚨 Radar alarmów",
            meteo_title: "🌦 Pogoda i Burze magnetyczne",
            btn_refresh: "🔄 Odśwież",
            settings_title: "⚙️ Ustawienia i Bezpieczeństwo",
            lang_card_title: "🌍 Język i Kreator startowy",
            wizard_launch_btn: "🧭 Uruchom kreator",
            wiz_title: "🧭 Kreator pierwszego uruchomienia",
            wiz_back: "← Wstecz",
            wiz_next: "Dalej →",
            wiz_skip: "Pomiń",
            wiz_finish: "✅ Zakończ"
        },
        cs: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Skrýt",
            nav_dashboard: "🎛 Přehled",
            nav_dossier: "🗃 Dossier",
            nav_nutrition: "🍗 Makra",
            nav_water: "💧 Voda",
            nav_sleep: "🛌 Spánek",
            nav_workout: "🏋️ Trénink",
            nav_chat: "💬 Trenér",
            nav_settings: "⚙️ Nastavení",
            dash_title: "🎛 Operační přehled",
            btn_refresh: "🔄 Obnovit",
            wiz_title: "🧭 Průvodce nastavením",
            wiz_finish: "✅ Dokončit"
        },
        ro: {
            app_title: "Diary",
            lock_hide_btn: "🔒 Ascunde",
            nav_dashboard: "🎛 Acasă",
            nav_dossier: "🗃 Dosar",
            nav_nutrition: "🍗 Macro",
            nav_water: "💧 Apă",
            nav_sleep: "🛌 Somn & SNC",
            nav_workout: "🏋️ Antrenament",
            nav_chat: "💬 Antrenor",
            nav_settings: "⚙️ Setări",
            dash_title: "🎛 Sumar Operațional",
            btn_refresh: "🔄 Actualizează",
            wiz_title: "🧭 Ghid de configurare",
            wiz_finish: "✅ Finalizează"
        },
        tr: {
            app_title: "Günlük",
            lock_hide_btn: "🔒 Gizle",
            vault_setup_title: "🔐 Kasa Oluştur",
            vault_setup_desc: "Hesap makinesi için kod veya formül belirle (en az 4 karakter, örn: 4815 veya 35+17).",
            vault_pin_label: "Erişim kodu",
            vault_pin_confirm_label: "Kodu / formülü onayla",
            vault_pin_ph: "Örn: 4815 veya 35+17",
            vault_create_btn: "Oluştur ve gir",
            calc_hold_sos: "Çevrimdışı yardım için '=' tuşunu basılı tut",
            nav_dashboard: "🎛 Ana Sayfa",
            nav_dossier: "🗃 Profil",
            nav_nutrition: "🍗 Makro",
            nav_photographer: "📷 Öğün Analizi",
            nav_water: "💧 Su",
            nav_sleep: "🛌 Uyku ve MSS",
            nav_workout: "🏋️ Antrenman",
            nav_biometrics: "🧬 Tepki",
            nav_pharma: "💊 Takviyeler",
            nav_chat: "💬 Koç",
            nav_stegano: "🧱 Monolit",
            nav_settings: "⚙️ Ayarlar",
            nav_sos: "🆘 SOS Protokolleri (Panik / Nüks / Kriz)",
            dash_title: "🎛 Operasyon Özeti",
            air_alert_title: "🚨 Hava Saldırısı Uyarısı",
            blackout_title: "⚡ Kesinti Programı",
            meteo_title: "🌦 Hava, Güneş ve Fırtınalar",
            cns_title_prefix: "🔋 MSS Kaynağı:",
            activity_14d_title: "Aktivite (14 gün)",
            supps_today_title: "💊 Bugünkü Takviye Yığını",
            btn_refresh: "🔄 Yenile",
            dossier_title: "🗃 Kişisel Dosya",
            export_med_btn: "📄 Tıbbi Rapor İndir (.txt)",
            dossier_city_label: "Şehir / Saat Dilimi (Dünya + UA Radar)",
            city_search_ph: "Şehir ara (İstanbul, Varşova, Tokyo...)",
            btn_search_city: "🔍 Bul",
            btn_save_dossier: "💾 Profili Kaydet",
            gallery_title: "📸 Şifreli Form ve Öğün Galerisi",
            chat_title: "💬 Yapay Zeka Koçu",
            stegano_title: "🧱 Tek Monolit Yedek",
            presets_title: "📦 Anahtarsız Hazır Ayarlar (.tankpreset.json)",
            presets_desc: "Antrenman, yemek, takviye planı ve AI stilini paylaş — API anahtarları, tokenlar, fotoğraflar ve kişisel bilgiler HARİÇ.",
            btn_export_preset: "📤 İndir",
            btn_copy_preset: "📋 JSON Kopyala",
            btn_import_preset: "📥 Dosya Yükle",
            btn_paste_preset: "📝 JSON Yapıştır",
            tankgal_title: "🖼 Taşınabilir Galeri Yedeği (.tankgal)",
            tankgal_desc: "Şifreli form ve öğün fotoğraflarını başka cihaza aktar (Slot 0 · parolalı akış AES-256-GCM).",
            tankgal_pass_ph: ".tankgal arşivi parolası (en az 4 karakter)",
            btn_export_tankgal: "📦 .tankgal Dışa Aktar",
            btn_import_tankgal: "📂 .tankgal İçe Aktar",
            settings_title: "⚙️ Ayarlar ve Güvenlik",
            lang_card_title: "🌍 Dil, Yerel Ayarlar ve Kurulum",
            lang_select_label: "Arayüz ve AI yanıt dili",
            wizard_launch_btn: "🧭 Kurulum Sihirbazını Başlat",
            coach_push_title: "📣 Otonom AI Hatırlatıcıları ve HyperOS 2.0",
            privacy_title: "🛡 Gizlilik ve Kilit",
            pin_change_title: "🔐 PIN Kodunu Değiştir",
            sos_title: "🆘 SOS Protokolleri (Çevrimdışı)",
            radar_intl_pill: "🌍 Dünya (UA dışı)",
            radar_intl_detail: "Uluslararası mod: hava uyarısı Ukrayna şehirleri içindir. Hava durumu, UV ve NOAA fırtına verileri tüm dünyada aktiftir!",
            radar_pick_city: "📡 Şehir?",
            wiz_title: "🧭 İlk Kurulum Sihirbazı",
            wiz_step_1_title: "1/4 · Dil ve Lehçe Seç",
            wiz_step_1_desc: "Arayüz, tarihler ve Koç yanıtları (öğün analizi dahil) hemen seçilen dile uyarlanır.",
            wiz_step_2_title: "2/4 · Şehir ve Saat Dilimi",
            wiz_step_2_desc: "Doğru hava durumu, yerel saat ve uyarı radarı için kullanılır.",
            wiz_step_3_title: "3/4 · Temel Ölçüler ve Hedef",
            wiz_step_3_desc: "Su hedefi, makro değerler ve MSS toparlanma hesabı için yerel olarak saklanır.",
            wiz_step_4_title: "4/4 · Gizlilik ve Yerel Kasa",
            wiz_step_4_desc: "Anahtarların sadece kendi şifreli kasanda kalır. Başlamadan önce gizlilik filtrelerini ayarla.",
            wiz_back: "← Geri",
            wiz_next: "İleri →",
            wiz_skip: "Atla",
            wiz_finish: "✅ Kurulumu Tamamla",
            water_tracker_title: "💧 Su Takibi (Yudum)",
            water_daily_goal_label: "Günlük hedef:",
            water_reminder_toggle: "🔔 Çevrimdışı yudum hatırlatıcı (su damlası sesi)"
        },
        ar: {
            app_title: "Diary",
            lock_hide_btn: "🔒 إخفاء",
            vault_setup_title: "🔐 إنشاء الخزنة المشفرة",
            vault_create_btn: "إنشاء وفتح",
            nav_dashboard: "🎛 الرئيسية",
            nav_dossier: "🗃 الملف الشخصي",
            nav_nutrition: "🍗 السعرات",
            nav_photographer: "📷 محلل الصور",
            nav_water: "💧 الماء",
            nav_sleep: "🛌 النوم والجهاز العصبي",
            nav_workout: "🏋️ التمارين",
            nav_biometrics: "🧬 القياسات",
            nav_pharma: "☕ المكملات",
            nav_chat: "💬 المدرب",
            nav_stegano: "🖼 النسخ الاحتياطي",
            nav_settings: "⚙️ الإعدادات",
            nav_sos: "🆘 بروتوكول الطوارئ",
            dash_title: "🎛 ملخص العمليات",
            meteo_title: "🌦 الطقس والعواصف المغناطيسية",
            btn_refresh: "🔄 تحديث",
            settings_title: "⚙️ الإعدادات والأمان",
            lang_card_title: "🌍 اللغة ومعالج الإعداد",
            wiz_title: "🧭 معالج الإعداد الأولي",
            wiz_back: "← رجوع",
            wiz_next: "التالي →",
            wiz_skip: "تخطي",
            wiz_finish: "✅ إنهاء"
        },
        he: {
            app_title: "Diary",
            lock_hide_btn: "🔒 הסתר",
            vault_setup_title: "🔐 יצירת כספת מוצפנת",
            vault_create_btn: "צור והיכנס",
            nav_dashboard: "🎛 ראשי",
            nav_dossier: "🗃 תיק אישי",
            nav_nutrition: "🍗 תזונה",
            nav_photographer: "📷 צלם AI",
            nav_water: "💧 מים",
            nav_sleep: "🛌 שינה",
            nav_workout: "🏋️ אימונים",
            nav_biometrics: "🧬 ביומטריה",
            nav_pharma: "☕ תוספים",
            nav_chat: "💬 מאמן",
            nav_stegano: "🖼 גיבוי ו-QR",
            nav_settings: "⚙️ הגדרות",
            nav_sos: "🆘 פרוטוקול חירום",
            dash_title: "🎛 סיכום יומי",
            btn_refresh: "🔄 רענן",
            settings_title: "⚙️ הגדרות ואבטחה",
            lang_card_title: "🌍 שפה ואשף הגדרה",
            wiz_title: "🧭 אשף הגדרה ראשונית",
            wiz_back: "← חזרה",
            wiz_next: "הבא →",
            wiz_skip: "דלג",
            wiz_finish: "✅ סיום"
        },
        hi: {
            app_title: "Diary",
            lock_hide_btn: "🔒 छिपाएँ",
            nav_dashboard: "🎛 मुख्य",
            nav_dossier: "🗃 प्रोफ़ाइल",
            nav_nutrition: "🍗 पोषण",
            nav_water: "💧 पानी",
            nav_sleep: "🛌 नींद व CNS",
            nav_workout: "🏋️ कसरत",
            nav_chat: "💬 कोच",
            nav_settings: "⚙️ सेटिंग्स",
            dash_title: "🎛 दैनिक सारांश",
            btn_refresh: "🔄 रीफ्रेश",
            wiz_title: "🧭 प्रारंभिक सेटअप",
            wiz_finish: "✅ पूर्ण करें"
        },
        ja: {
            app_title: "Diary",
            lock_hide_btn: "🔒 隠す",
            vault_setup_title: "🔐 暗号化ボールト作成",
            nav_dashboard: "🎛 ホーム",
            nav_dossier: "🗃 プロフィール",
            nav_nutrition: "🍗 栄養・PFC",
            nav_photographer: "📷 AI写真",
            nav_water: "💧 水分",
            nav_sleep: "🛌 睡眠・CNS",
            nav_workout: "🏋️ トレ",
            nav_biometrics: "🧬 生体",
            nav_pharma: "☕ サプリ",
            nav_chat: "💬 コーチ",
            nav_stegano: "🖼 バックアップ",
            nav_settings: "⚙️ 設定",
            nav_sos: "🆘 SOSプロトコル",
            dash_title: "🎛 本日のサマリー",
            btn_refresh: "🔄 更新",
            settings_title: "⚙️ 設定とセキュリティ",
            lang_card_title: "🌍 言語とセットアップ",
            wiz_title: "🧭 初回セットアップ",
            wiz_back: "← 戻る",
            wiz_next: "次へ →",
            wiz_skip: "スキップ",
            wiz_finish: "✅ 完了"
        },
        ko: {
            app_title: "Diary",
            lock_hide_btn: "🔒 숨기기",
            nav_dashboard: "🎛 홈",
            nav_dossier: "🗃 프로필",
            nav_nutrition: "🍗 영양/매크로",
            nav_photographer: "📷 AI 포토",
            nav_water: "💧 수분",
            nav_sleep: "🛌 수면/CNS",
            nav_workout: "🏋️ 운동",
            nav_biometrics: "🧬 생체",
            nav_pharma: "☕ 영양제",
            nav_chat: "💬 코치",
            nav_stegano: "🖼 백업/QR",
            nav_settings: "⚙️ 설정",
            nav_sos: "🆘 SOS 프로토콜",
            dash_title: "🎛 일일 브리핑",
            btn_refresh: "🔄 새로고침",
            settings_title: "⚙️ 설정 및 보안",
            lang_card_title: "🌍 언어 및 초기 설정",
            wiz_title: "🧭 초기 설정 마법사",
            wiz_back: "← 이전",
            wiz_next: "다음 →",
            wiz_skip: "건너뛰기",
            wiz_finish: "✅ 완료"
        },
        "zh-Hans": {
            app_title: "Diary",
            lock_hide_btn: "🔒 隐藏",
            vault_setup_title: "🔐 创建加密保险库",
            nav_dashboard: "🎛 主页",
            nav_dossier: "🗃 档案",
            nav_nutrition: "🍗 营养宏量",
            nav_photographer: "📷 AI识图",
            nav_water: "💧 饮水",
            nav_sleep: "🛌 睡眠与CNS",
            nav_workout: "🏋️ 训练",
            nav_biometrics: "🧬 生物数据",
            nav_pharma: "☕ 补剂",
            nav_chat: "💬 AI教练",
            nav_stegano: "🖼 隐写与备份",
            nav_settings: "⚙️ 设置",
            nav_sos: "🆘 SOS 应急协议",
            dash_title: "🎛 今日行动概览",
            btn_refresh: "🔄 刷新",
            settings_title: "⚙️ 设置与安全",
            lang_card_title: "🌍 语言与设置向导",
            wiz_title: "🧭 首次使用向导",
            wiz_back: "← 上一步",
            wiz_next: "下一步 →",
            wiz_skip: "跳过",
            wiz_finish: "✅ 完成设置"
        },
        "zh-Hant": {
            app_title: "Diary",
            lock_hide_btn: "🔒 隱藏",
            nav_dashboard: "🎛 主頁",
            nav_dossier: "🗃 檔案",
            nav_nutrition: "🍗 營養巨量",
            nav_photographer: "📷 AI識圖",
            nav_water: "💧 飲水",
            nav_sleep: "🛌 睡眠與CNS",
            nav_workout: "🏋️ 訓練",
            nav_biometrics: "🧬 生物數據",
            nav_pharma: "☕ 補劑",
            nav_chat: "💬 AI教練",
            nav_stegano: "🖼 隱寫與備份",
            nav_settings: "⚙️ 設定",
            nav_sos: "🆘 SOS 應急協議",
            dash_title: "🎛 今日行動概覽",
            btn_refresh: "🔄 重新整理",
            settings_title: "⚙️ 設定與安全",
            lang_card_title: "🌍 語言與設定精靈",
            wiz_title: "🧭 初次設定精靈",
            wiz_finish: "✅ 完成設定"
        }
    };

    function getMeta(code) {
        return LANGUAGES.find(l => l.code === code) || LANGUAGES[0];
    }

    function detectInitialLanguage() {
        try {
            const saved = localStorage.getItem(STORAGE_KEY);
            if (saved && LANGUAGES.some(l => l.code === saved)) return saved;
        } catch (_) {}
        return "ru";
    }

    let activeLang = detectInitialLanguage();

    function getLanguage() {
        return (window.AppState && window.AppState.i18nLang && LANGUAGES.some(l => l.code === window.AppState.i18nLang))
            ? window.AppState.i18nLang
            : activeLang;
    }

    function t(key, fallbackText = "") {
        const lang = getLanguage();
        const meta = getMeta(lang);
        const chain = [lang, ...(meta.fallback || []), "en-US", "ru"];
        for (const code of chain) {
            const dict = STRINGS[code];
            if (dict && Object.prototype.hasOwnProperty.call(dict, key)) {
                return dict[key];
            }
        }
        return fallbackText || key;
    }

    function populateSelectOptions(selectEl) {
        if (!selectEl) return;
        const cur = getLanguage();
        selectEl.innerHTML = LANGUAGES.map(l =>
            `<option value="${l.code}">${l.flag} ${l.name}</option>`
        ).join("");
        selectEl.value = cur;
    }

    function applyToDom(overrideCode = null) {
        const code = overrideCode && LANGUAGES.some(l => l.code === overrideCode) ? overrideCode : getLanguage();
        activeLang = code;
        const meta = getMeta(code);

        document.documentElement.lang = code;
        document.documentElement.dir = meta.dir || "ltr";
        document.body.dir = meta.dir || "ltr";

        ["stealthLangSelect", "settingsLangSelect", "wizLangSelect"].forEach(id => {
            const sel = document.getElementById(id);
            if (sel) {
                if (sel.options.length !== LANGUAGES.length) {
                    populateSelectOptions(sel);
                }
                sel.value = code;
            }
        });

        document.querySelectorAll("[data-i18n]").forEach(el => {
            const key = el.getAttribute("data-i18n");
            if (!key) return;
            const translated = t(key, el.textContent);
            if (translated) el.textContent = translated;
        });
        document.querySelectorAll("[data-i18n-placeholder]").forEach(el => {
            const key = el.getAttribute("data-i18n-placeholder");
            if (!key) return;
            const translated = t(key, el.getAttribute("placeholder") || "");
            if (translated) el.setAttribute("placeholder", translated);
        });
        document.querySelectorAll("[data-i18n-title]").forEach(el => {
            const key = el.getAttribute("data-i18n-title");
            if (!key) return;
            const translated = t(key, el.getAttribute("title") || "");
            if (translated) el.setAttribute("title", translated);
        });
    }

    function getSpeechLocale() {
        return getMeta(getLanguage()).locale || "ru-RU";
    }

    function setLanguage(code, persistInVault = true, fromUserAction = false) {
        const clean = LANGUAGES.some(l => l.code === code) ? code : "ru";
        activeLang = clean;
        const meta = getMeta(clean);
        try {
            localStorage.setItem(STORAGE_KEY, clean);
            if (fromUserAction && !(window.AppState && window.VaultSession?.unlocked)) {
                localStorage.setItem(OVERRIDE_KEY, clean);
            }
        } catch (_) {}
        if (persistInVault && window.AppState && window.VaultSession?.unlocked) {
            window.AppState.i18nLang = clean;
            try { localStorage.removeItem(OVERRIDE_KEY); } catch (_) {}
            if (window.saveUIState) window.saveUIState();
            if (window.syncCoachPushToNative) window.syncCoachPushToNative(true);
        }
        try {
            if (window.AndroidBridge && window.AndroidBridge.setActiveSpeechLocale) {
                window.AndroidBridge.setActiveSpeechLocale(meta.locale || "ru-RU");
            }
        } catch (_) {}
        applyToDom(clean);
    }

    function getAiDirective() {
        const meta = getMeta(getLanguage());
        if (meta.code === "ru") {
            return "";
        }
        return `\nЯЗЫК ОТВЕТА (КРИТИЧНО): Отвечай пользователю строго на языке/диалекте **${meta.aiName}** (${meta.code}). Сохраняй JSON-ключи строго на английском, а текстовые значения (reply, comment, description, title, body) пиши на **${meta.aiName}**.`;
    }

    function resetToNeutral() {
        activeLang = "ru";
        try {
            localStorage.setItem(STORAGE_KEY, "ru");
            localStorage.removeItem(OVERRIDE_KEY);
        } catch (_) {}
        document.documentElement.lang = "ru";
        document.documentElement.dir = "ltr";
        document.body.dir = "ltr";
        applyToDom("ru");
    }

    return {
        LANGUAGES,
        getMeta,
        getLanguage,
        getSpeechLocale,
        setLanguage,
        resetToNeutral,
        t,
        applyToDom,
        populateSelectOptions,
        getAiDirective
    };
})();

window.t = (key, fb) => window.TankI18n.t(key, fb);
window.getAiResponseLanguageDirective = () => window.TankI18n.getAiDirective();
window.onLanguageChanged = (code, fromStealth = false) => {
    window.TankI18n.setLanguage(code, !fromStealth || Boolean(window.VaultSession?.unlocked), true);
    if (!fromStealth && window.VaultSession?.unlocked) {
        if (window.refreshAirAlerts) window.refreshAirAlerts(false);
        const meta = window.TankI18n.getMeta(window.TankI18n.getLanguage());
        if (window.showToast) window.showToast(`${meta.flag} ${meta.name}`);
    }
};
