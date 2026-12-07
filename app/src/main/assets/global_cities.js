"use strict";

// --- Global Cities Database (~62 Offline Cities) + Open-Meteo Geocoding & Smart UA Radar Matching ---
window.TankCities = (() => {
    const PRESET_CITIES = [
        // Ukraine (24 Oblast Centers + Kryvyi Rih)
        { key: "Чернигов", label: "Чернигов / Чернігів", country: "Украина", countryCode: "UA", admin1: "Чернігівська область", lat: 51.4982, lon: 31.2893, timezone: "Europe/Kyiv", aliases: "chernihiv chernigov чернігів" },
        { key: "Киев", label: "Киев / Київ", country: "Украина", countryCode: "UA", admin1: "м. Київ", lat: 50.4501, lon: 30.5234, timezone: "Europe/Kyiv", aliases: "kyiv kiev київ" },
        { key: "Сумы", label: "Сумы / Суми", country: "Украина", countryCode: "UA", admin1: "Сумська область", lat: 50.9077, lon: 34.7981, timezone: "Europe/Kyiv", aliases: "sumy суми" },
        { key: "Харьков", label: "Харьков / Харків", country: "Украина", countryCode: "UA", admin1: "Харківська область", lat: 49.9935, lon: 36.2304, timezone: "Europe/Kyiv", aliases: "kharkiv kharkov харків" },
        { key: "Днепр", label: "Днепр / Дніпро", country: "Украина", countryCode: "UA", admin1: "Дніпропетровська область", lat: 48.4647, lon: 35.0462, timezone: "Europe/Kyiv", aliases: "dnipro dnepr дніпро" },
        { key: "Одесса", label: "Одесса / Одеса", country: "Украина", countryCode: "UA", admin1: "Одеська область", lat: 46.4825, lon: 30.7233, timezone: "Europe/Kyiv", aliases: "odesa odessa одеса" },
        { key: "Львов", label: "Львов / Львів", country: "Украина", countryCode: "UA", admin1: "Львівська область", lat: 49.8397, lon: 24.0297, timezone: "Europe/Kyiv", aliases: "lviv lvov львів" },
        { key: "Полтава", label: "Полтава", country: "Украина", countryCode: "UA", admin1: "Полтавська область", lat: 49.5883, lon: 34.5514, timezone: "Europe/Kyiv", aliases: "poltava" },
        { key: "Житомир", label: "Житомир", country: "Украина", countryCode: "UA", admin1: "Житомирська область", lat: 50.2547, lon: 28.6587, timezone: "Europe/Kyiv", aliases: "zhytomyr zhitomir" },
        { key: "Винница", label: "Винница / Вінниця", country: "Украина", countryCode: "UA", admin1: "Вінницька область", lat: 49.2331, lon: 28.4682, timezone: "Europe/Kyiv", aliases: "vinnytsia vinnitsa вінниця" },
        { key: "Черкассы", label: "Черкассы / Черкаси", country: "Украина", countryCode: "UA", admin1: "Черкаська область", lat: 49.4444, lon: 32.0598, timezone: "Europe/Kyiv", aliases: "cherkasy черкаси" },
        { key: "Кропивницкий", label: "Кропивницкий / Кропивницький", country: "Украина", countryCode: "UA", admin1: "Кіровоградська область", lat: 48.5079, lon: 32.2623, timezone: "Europe/Kyiv", aliases: "kropyvnytskyi kirovohrad кропивницький" },
        { key: "Николаев", label: "Николаев / Миколаїв", country: "Украина", countryCode: "UA", admin1: "Миколаївська область", lat: 46.9750, lon: 31.9946, timezone: "Europe/Kyiv", aliases: "mykolaiv nikolaev миколаїв" },
        { key: "Херсон", label: "Херсон", country: "Украина", countryCode: "UA", admin1: "Херсонська область", lat: 46.6354, lon: 32.6169, timezone: "Europe/Kyiv", aliases: "kherson" },
        { key: "Запорожье", label: "Запорожье / Запоріжжя", country: "Украина", countryCode: "UA", admin1: "Запорізька область", lat: 47.8388, lon: 35.1396, timezone: "Europe/Kyiv", aliases: "zaporizhzhia zaporozhye запоріжжя" },
        { key: "Кривой Рог", label: "Кривой Рог / Кривий Ріг", country: "Украина", countryCode: "UA", admin1: "Дніпропетровська область", lat: 47.9105, lon: 33.3918, timezone: "Europe/Kyiv", aliases: "kryvyi rih кривий ріг" },
        { key: "Ровно", label: "Ровно / Рівне", country: "Украина", countryCode: "UA", admin1: "Рівненська область", lat: 50.6199, lon: 26.2516, timezone: "Europe/Kyiv", aliases: "rivne rovno рівне" },
        { key: "Луцк", label: "Луцк / Луцьк", country: "Украина", countryCode: "UA", admin1: "Волинська область", lat: 50.7472, lon: 25.3254, timezone: "Europe/Kyiv", aliases: "lutsk луцьк" },
        { key: "Тернополь", label: "Тернополь / Тернопіль", country: "Украина", countryCode: "UA", admin1: "Тернопільська область", lat: 49.5535, lon: 25.5948, timezone: "Europe/Kyiv", aliases: "ternopil тернопіль" },
        { key: "Хмельницкий", label: "Хмельницкий / Хмельницький", country: "Украина", countryCode: "UA", admin1: "Хмельницька область", lat: 49.4230, lon: 26.9871, timezone: "Europe/Kyiv", aliases: "khmelnytskyi хмельницький" },
        { key: "Ивано-Франковск", label: "Ивано-Франковск / Івано-Франківськ", country: "Украина", countryCode: "UA", admin1: "Івано-Франківська область", lat: 48.9226, lon: 24.7111, timezone: "Europe/Kyiv", aliases: "ivano-frankivsk івано-франківськ" },
        { key: "Черновцы", label: "Черновцы / Чернівці", country: "Украина", countryCode: "UA", admin1: "Чернівецька область", lat: 48.2921, lon: 25.9358, timezone: "Europe/Kyiv", aliases: "chernivtsi чернівці" },
        { key: "Ужгород", label: "Ужгород", country: "Украина", countryCode: "UA", admin1: "Закарпатська область", lat: 48.6208, lon: 22.2879, timezone: "Europe/Kyiv", aliases: "uzhhorod" },

        // Europe
        { key: "Warsaw", label: "Warsaw / Варшава", country: "Poland", countryCode: "PL", admin1: "Masovia", lat: 52.2297, lon: 21.0122, timezone: "Europe/Warsaw", aliases: "варшава warszawa" },
        { key: "Krakow", label: "Kraków / Краков", country: "Poland", countryCode: "PL", admin1: "Lesser Poland", lat: 50.0647, lon: 19.9450, timezone: "Europe/Warsaw", aliases: "краков krakow" },
        { key: "Prague", label: "Prague / Прага", country: "Czechia", countryCode: "CZ", admin1: "Prague", lat: 50.0755, lon: 14.4378, timezone: "Europe/Prague", aliases: "прага praha" },
        { key: "Berlin", label: "Berlin / Берлин", country: "Germany", countryCode: "DE", admin1: "Berlin", lat: 52.5200, lon: 13.4050, timezone: "Europe/Berlin", aliases: "берлин" },
        { key: "Munich", label: "Munich / Мюнхен", country: "Germany", countryCode: "DE", admin1: "Bavaria", lat: 48.1351, lon: 11.5820, timezone: "Europe/Berlin", aliases: "мюнхен münchen" },
        { key: "Vienna", label: "Vienna / Вена", country: "Austria", countryCode: "AT", admin1: "Vienna", lat: 48.2082, lon: 16.3738, timezone: "Europe/Vienna", aliases: "вена wien" },
        { key: "Zurich", label: "Zurich / Цюрих", country: "Switzerland", countryCode: "CH", admin1: "Zurich", lat: 47.3769, lon: 8.5417, timezone: "Europe/Zurich", aliases: "цюрих zürich" },
        { key: "London", label: "London / Лондон", country: "United Kingdom", countryCode: "GB", admin1: "England", lat: 51.5074, lon: -0.1278, timezone: "Europe/London", aliases: "лондон" },
        { key: "Paris", label: "Paris / Париж", country: "France", countryCode: "FR", admin1: "Île-de-France", lat: 48.8566, lon: 2.3522, timezone: "Europe/Paris", aliases: "париж" },
        { key: "Amsterdam", label: "Amsterdam / Амстердам", country: "Netherlands", countryCode: "NL", admin1: "North Holland", lat: 52.3676, lon: 4.9041, timezone: "Europe/Amsterdam", aliases: "амстердам" },
        { key: "Madrid", label: "Madrid / Мадрид", country: "Spain", countryCode: "ES", admin1: "Madrid", lat: 40.4168, lon: -3.7038, timezone: "Europe/Madrid", aliases: "мадрид" },
        { key: "Barcelona", label: "Barcelona / Барселона", country: "Spain", countryCode: "ES", admin1: "Catalonia", lat: 41.3874, lon: 2.1686, timezone: "Europe/Madrid", aliases: "барселона" },
        { key: "Lisbon", label: "Lisbon / Лиссабон", country: "Portugal", countryCode: "PT", admin1: "Lisbon", lat: 38.7223, lon: -9.1393, timezone: "Europe/Lisbon", aliases: "лиссабон lisboa" },
        { key: "Rome", label: "Rome / Рим", country: "Italy", countryCode: "IT", admin1: "Lazio", lat: 41.9028, lon: 12.4964, timezone: "Europe/Rome", aliases: "рим roma" },
        { key: "Milan", label: "Milan / Милан", country: "Italy", countryCode: "IT", admin1: "Lombardy", lat: 45.4642, lon: 9.1900, timezone: "Europe/Rome", aliases: "милан milano" },
        { key: "Bucharest", label: "Bucharest / Бухарест", country: "Romania", countryCode: "RO", admin1: "Bucharest", lat: 44.4268, lon: 26.1025, timezone: "Europe/Bucharest", aliases: "бухарест bucurești" },
        { key: "Istanbul", label: "Istanbul / Стамбул", country: "Turkey", countryCode: "TR", admin1: "Istanbul", lat: 41.0082, lon: 28.9784, timezone: "Europe/Istanbul", aliases: "стамбул istanbul" },
        { key: "Vilnius", label: "Vilnius / Вильнюс", country: "Lithuania", countryCode: "LT", admin1: "Vilnius", lat: 54.6872, lon: 25.2797, timezone: "Europe/Vilnius", aliases: "вильнюс" },
        { key: "Riga", label: "Riga / Рига", country: "Latvia", countryCode: "LV", admin1: "Riga", lat: 56.9496, lon: 24.1052, timezone: "Europe/Riga", aliases: "рига" },

        // Americas
        { key: "New York", label: "New York / Нью-Йорк", country: "United States", countryCode: "US", admin1: "New York", lat: 40.7128, lon: -74.0060, timezone: "America/New_York", aliases: "нью-йорк nyc" },
        { key: "Los Angeles", label: "Los Angeles / Лос-Анджелес", country: "United States", countryCode: "US", admin1: "California", lat: 34.0522, lon: -118.2437, timezone: "America/Los_Angeles", aliases: "лос-анджелес la" },
        { key: "Chicago", label: "Chicago / Чикаго", country: "United States", countryCode: "US", admin1: "Illinois", lat: 41.8781, lon: -87.6298, timezone: "America/Chicago", aliases: "чикаго" },
        { key: "Toronto", label: "Toronto / Торонто", country: "Canada", countryCode: "CA", admin1: "Ontario", lat: 43.6532, lon: -79.3832, timezone: "America/Toronto", aliases: "торонто" },
        { key: "Montreal", label: "Montreal / Монреаль", country: "Canada", countryCode: "CA", admin1: "Quebec", lat: 45.5017, lon: -73.5673, timezone: "America/Toronto", aliases: "монреаль quebec" },
        { key: "Mexico City", label: "Mexico City / Мехико", country: "Mexico", countryCode: "MX", admin1: "CDMX", lat: 19.4326, lon: -99.1332, timezone: "America/Mexico_City", aliases: "мехико" },
        { key: "Sao Paulo", label: "São Paulo / Сан-Паулу", country: "Brazil", countryCode: "BR", admin1: "São Paulo", lat: -23.5505, lon: -46.6333, timezone: "America/Sao_Paulo", aliases: "сан-паулу sao paulo" },
        { key: "Buenos Aires", label: "Buenos Aires / Буэнос-Айрес", country: "Argentina", countryCode: "AR", admin1: "Buenos Aires", lat: -34.6037, lon: -58.3816, timezone: "America/Argentina/Buenos_Aires", aliases: "буэнос-айрес" },

        // Middle East, Asia & Oceania
        { key: "Tel Aviv", label: "Tel Aviv / Тель-Авив", country: "Israel", countryCode: "IL", admin1: "Tel Aviv", lat: 32.0853, lon: 34.7818, timezone: "Asia/Jerusalem", aliases: "тель-авив tel-aviv" },
        { key: "Dubai", label: "Dubai / Дубай", country: "UAE", countryCode: "AE", admin1: "Dubai", lat: 25.2048, lon: 55.2708, timezone: "Asia/Dubai", aliases: "дубай" },
        { key: "Riyadh", label: "Riyadh / Эр-Рияд", country: "Saudi Arabia", countryCode: "SA", admin1: "Riyadh", lat: 24.7136, lon: 46.6753, timezone: "Asia/Riyadh", aliases: "эр-рияд" },
        { key: "New Delhi", label: "New Delhi / Нью-Дели", country: "India", countryCode: "IN", admin1: "Delhi", lat: 28.6139, lon: 77.2090, timezone: "Asia/Kolkata", aliases: "нью-дели дели" },
        { key: "Bangkok", label: "Bangkok / Бангкок", country: "Thailand", countryCode: "TH", admin1: "Bangkok", lat: 13.7563, lon: 100.5018, timezone: "Asia/Bangkok", aliases: "бангкок" },
        { key: "Singapore", label: "Singapore / Сингапур", country: "Singapore", countryCode: "SG", admin1: "Singapore", lat: 1.3521, lon: 103.8198, timezone: "Asia/Singapore", aliases: "сингапур" },
        { key: "Tokyo", label: "Tokyo / Токио", country: "Japan", countryCode: "JP", admin1: "Tokyo", lat: 35.6762, lon: 139.6503, timezone: "Asia/Tokyo", aliases: "токио 東京" },
        { key: "Seoul", label: "Seoul / Сеул", country: "South Korea", countryCode: "KR", admin1: "Seoul", lat: 37.5665, lon: 126.9780, timezone: "Asia/Seoul", aliases: "сеул 서울" },
        { key: "Taipei", label: "Taipei / Тайбэй", country: "Taiwan", countryCode: "TW", admin1: "Taipei", lat: 25.0330, lon: 121.5654, timezone: "Asia/Taipei", aliases: "тайбэй" },
        { key: "Sydney", label: "Sydney / Сидней", country: "Australia", countryCode: "AU", admin1: "New South Wales", lat: -33.8688, lon: 151.2093, timezone: "Australia/Sydney", aliases: "сидней" },
        { key: "Melbourne", label: "Melbourne / Мельбурн", country: "Australia", countryCode: "AU", admin1: "Victoria", lat: -37.8136, lon: 144.9631, timezone: "Australia/Melbourne", aliases: "мельбурн" }
    ];

    const UA_OBLAST_ALIASES = [
        { kw: ["cherkasy", "черкас"], oblast: "Черкаська область", stateLower: "черкаська область" },
        { kw: ["chernihiv", "черніг", "черниг"], oblast: "Чернігівська область", stateLower: "чернігівська область" },
        { kw: ["chernivtsi", "чернів", "чернов"], oblast: "Чернівецька область", stateLower: "чернівецька область" },
        { kw: ["dnipro", "kryvyi", "дніпр", "днепр", "кривий", "кривой"], oblast: "Дніпропетровська область", stateLower: "дніпропетровська область" },
        { kw: ["donetsk", "донец", "краматор", "слов'ян"], oblast: "Донецька область", stateLower: "донецька область" },
        { kw: ["ivano-frankivsk", "івано-франк", "ивано-франк"], oblast: "Івано-Франківська область", stateLower: "івано-франківська область" },
        { kw: ["kharkiv", "харків", "харьков"], oblast: "Харківська область", stateLower: "харківська область" },
        { kw: ["kherson", "херсон"], oblast: "Херсонська область", stateLower: "херсонська область" },
        { kw: ["khmelnytsky", "хмельниц"], oblast: "Хмельницька область", stateLower: "хмельницька область" },
        { kw: ["kropyvnytsky", "kirovohrad", "кропивн", "кіровоград"], oblast: "Кіровоградська область", stateLower: "кіровоградська область" },
        { kw: ["kyiv", "kiev", "київ", "киев"], oblast: "м. Київ", stateLower: "м. київ", stateAlt: "київська область" },
        { kw: ["luhansk", "луган"], oblast: "Луганська область", stateLower: "луганська область" },
        { kw: ["lviv", "львів", "львов"], oblast: "Львівська область", stateLower: "львівська область" },
        { kw: ["mykolaiv", "миколаїв", "николаев"], oblast: "Миколаївська область", stateLower: "миколаївська область" },
        { kw: ["odesa", "odessa", "одес"], oblast: "Одеська область", stateLower: "одеська область" },
        { kw: ["poltava", "полтав"], oblast: "Полтавська область", stateLower: "полтавська область" },
        { kw: ["rivne", "рівн", "ровн"], oblast: "Рівненська область", stateLower: "рівненська область" },
        { kw: ["sumy", "сум"], oblast: "Сумська область", stateLower: "сумська область" },
        { kw: ["ternopil", "терноп"], oblast: "Тернопільська область", stateLower: "тернопільська область" },
        { kw: ["vinnyts", "вінниц", "винниц"], oblast: "Вінницька область", stateLower: "вінницька область" },
        { kw: ["volyn", "lutsk", "волин", "луцьк", "луцк"], oblast: "Волинська область", stateLower: "волинська область" },
        { kw: ["zakarpattia", "uzhhorod", "закарпат", "ужгород"], oblast: "Закарпатська область", stateLower: "закарпатська область" },
        { kw: ["zaporizh", "запоріз", "запорож"], oblast: "Запорізька область", stateLower: "запорізька область" },
        { kw: ["zhytomyr", "житомир"], oblast: "Житомирська область", stateLower: "житомирська область" }
    ];

    function findPresetByKey(key) {
        const clean = String(key || "").trim().toLowerCase();
        if (!clean) return null;
        return PRESET_CITIES.find(c =>
            c.key.toLowerCase() === clean ||
            c.label.toLowerCase() === clean
        ) || null;
    }

    function guessUaOblast(cityName, admin1) {
        const hay = `${cityName || ""} ${admin1 || ""}`.toLowerCase();
        const found = UA_OBLAST_ALIASES.find(item => item.kw.some(k => hay.includes(k)));
        if (found) return found;
        const cleanAdmin = String(admin1 || "").trim();
        return cleanAdmin ? { oblast: cleanAdmin, stateLower: cleanAdmin.toLowerCase() } : null;
    }

    function searchOffline(query) {
        const q = String(query || "").trim().toLowerCase();
        if (!q) return PRESET_CITIES.slice(0, 14);
        return PRESET_CITIES.filter(c => {
            const blob = `${c.key} ${c.label} ${c.country} ${c.admin1} ${c.aliases || ""}`.toLowerCase();
            return blob.includes(q);
        }).slice(0, 14);
    }

    function normalizeGeocodingResults(rawJsonStr) {
        try {
            const obj = typeof rawJsonStr === "string" ? JSON.parse(rawJsonStr) : rawJsonStr;
            const list = Array.isArray(obj?.results) ? obj.results : [];
            return list
                .filter(r => r && Number.isFinite(Number(r.latitude)) && Number.isFinite(Number(r.longitude)))
                .map(r => {
                    const name = String(r.name || "").trim();
                    const admin1 = String(r.admin1 || "").trim();
                    const country = String(r.country || "").trim();
                    const countryCode = String(r.country_code || "").trim().toUpperCase();
                    const timezone = String(r.timezone || "auto").trim() || "auto";
                    const suffix = [admin1, country].filter(Boolean).join(", ");
                    return {
                        key: name,
                        label: suffix ? `${name} (${suffix})` : name,
                        country,
                        countryCode,
                        admin1,
                        lat: Math.round(Number(r.latitude) * 10000) / 10000,
                        lon: Math.round(Number(r.longitude) * 10000) / 10000,
                        timezone
                    };
                });
        } catch (_) {
            return [];
        }
    }

    return {
        PRESET_CITIES,
        findPresetByKey,
        guessUaOblast,
        searchOffline,
        normalizeGeocodingResults
    };
})();
