"use strict";

// База продуктов (КБЖУ на 100г + штучный вес + алиасы)
window.FOOD_CATALOG_BASE = {
    // Сухие крупы и бобовые (для конструктора кастрюли по сырому весу)
    "горох сухой": { b: 20, f: 2, u: 53, k: 290, pieceGrams: 100, dryGrain: true, cookFactor: 2.6, aliases: ["сухой горох"] },
    "крупа пшеничная (сухая)": { b: 11, f: 1, u: 67, k: 320, pieceGrams: 100, dryGrain: true, cookFactor: 3.0, aliases: ["пшеничка сухая", "сухая пшеничка", "пшеничная крупа", "пшеничка", "артек"] },
    "перловка сухая": { b: 9, f: 1, u: 73, k: 320, pieceGrams: 100, dryGrain: true, cookFactor: 3.0, aliases: ["сухая перловка", "перловая крупа"] },
    "гречка сухая": { b: 13, f: 3, u: 71, k: 343, pieceGrams: 100, dryGrain: true, cookFactor: 2.9, aliases: ["сухая гречка", "гречневая крупа", "гречка ядрица"] },
    "гречка зеленая (сухая)": { b: 12.6, f: 3.3, u: 62, k: 329, pieceGrams: 100, dryGrain: true, cookFactor: 2.9, aliases: ["зеленая гречка сухая", "сухая зеленая гречка"] },
    "булгур сухой": { b: 12.3, f: 1.3, u: 63.4, k: 342, pieceGrams: 100, dryGrain: true, cookFactor: 2.8, aliases: ["сухой булгур"] },
    "кукурузная крупа (сухая)": { b: 8.3, f: 1.2, u: 71.0, k: 328, pieceGrams: 100, dryGrain: true, cookFactor: 3.5, aliases: ["кукурузная крупа", "полента сухая", "мамалыга сухая"] },
    "ячневая крупа (сухая)": { b: 10.0, f: 1.3, u: 65.4, k: 313, pieceGrams: 100, dryGrain: true, cookFactor: 3.1, aliases: ["ячка сухая", "ячневая крупа"] },
    "кускус сухой": { b: 12.8, f: 0.6, u: 72.4, k: 376, pieceGrams: 100, dryGrain: true, cookFactor: 2.6, aliases: ["сухой кускус"] },
    "киноа сухая": { b: 14.1, f: 6.1, u: 64.2, k: 368, pieceGrams: 100, dryGrain: true, cookFactor: 2.8, aliases: ["сухая киноа"] },
    "рис сухой": { b: 7, f: 1, u: 78, k: 344, pieceGrams: 100, dryGrain: true, cookFactor: 2.7, aliases: ["сухой рис", "рис белый сухой"] },
    "рис бурый (сухой)": { b: 7.5, f: 2.6, u: 72.7, k: 362, pieceGrams: 100, dryGrain: true, cookFactor: 2.8, aliases: ["бурый рис сухой", "коричневый рис сухой"] },
    "пшено (сухая крупа)": { b: 11.5, f: 3.3, u: 66.5, k: 348, pieceGrams: 100, dryGrain: true, cookFactor: 3.0, aliases: ["пшенка сухая", "сухое пшено", "пшенка", "пшенная крупа"] },
    "овсянка сухая": { b: 12, f: 6, u: 61, k: 350, pieceGrams: 100, dryGrain: true, cookFactor: 3.5, aliases: ["сухая овсянка", "геркулес", "овсяные хлопья"] },
    "манка сухая": { b: 10.3, f: 1, u: 73.3, k: 333, pieceGrams: 100, dryGrain: true, cookFactor: 3.5, aliases: ["сухая манка", "манная крупа"] },
    "чечевица сухая": { b: 24, f: 1.5, u: 46, k: 310, pieceGrams: 100, dryGrain: true, cookFactor: 2.6, aliases: ["сухая чечевица"] },
    "фасоль сухая": { b: 21, f: 1.6, u: 47, k: 298, pieceGrams: 100, dryGrain: true, cookFactor: 2.4, aliases: ["сухая фасоль"] },
    "нут сухой": { b: 19.3, f: 6.0, u: 44.0, k: 364, pieceGrams: 100, dryGrain: true, cookFactor: 2.3, aliases: ["сухой нут", "турецкий горох сухой"] },

    // Готовые варёные каши и гарниры (для быстрого ввода съеденной порции; скрыты в кастрюле)
    "каша овсяная (вареная)": { b: 3, f: 1.5, u: 15, k: 88, pieceGrams: 250, cookedOnly: true, aliases: ["каша", "овсяная каша", "овсянка", "каша на воде"] },
    "каша овсяная на молоке": { b: 3.5, f: 2.5, u: 16, k: 102, pieceGrams: 250, cookedOnly: true, aliases: ["овсянка на молоке", "молочная каша"] },
    "гречка вареная": { b: 4.2, f: 1.1, u: 21.3, k: 110, pieceGrams: 200, cookedOnly: true, aliases: ["гречка", "вареная гречка", "гречка готовая", "гречневая каша", "гречка жареная"] },
    "гречка зеленая (вареная)": { b: 4.2, f: 1.0, u: 20.0, k: 105, pieceGrams: 200, cookedOnly: true, aliases: ["зеленая гречка", "гречка зеленая готовая", "вареная зеленая гречка"] },
    "булгур вареный": { b: 3.1, f: 0.2, u: 18.6, k: 83, pieceGrams: 200, cookedOnly: true, aliases: ["булгур", "булгур готовый", "каша булгур"] },
    "кукурузная каша (вареная)": { b: 2.3, f: 0.4, u: 17.8, k: 86, pieceGrams: 200, cookedOnly: true, aliases: ["кукурузная каша", "полента", "мамалыга", "банош"] },
    "ячневая каша (вареная)": { b: 2.3, f: 0.3, u: 15.7, k: 76, pieceGrams: 200, cookedOnly: true, aliases: ["ячка", "ячневая каша", "ячка вареная"] },
    "кускус вареный": { b: 3.8, f: 0.2, u: 23.2, k: 112, pieceGrams: 200, cookedOnly: true, aliases: ["кускус", "кускус готовый"] },
    "киноа вареная": { b: 4.4, f: 1.9, u: 21.3, k: 120, pieceGrams: 200, cookedOnly: true, aliases: ["киноа", "киноа готовая"] },
    "рис вареный": { b: 2.5, f: 0.3, u: 28, k: 130, pieceGrams: 200, cookedOnly: true, aliases: ["вареный рис", "рис", "рисовая каша", "белый рис"] },
    "рис бурый (вареный)": { b: 2.6, f: 0.9, u: 23.0, k: 111, pieceGrams: 200, cookedOnly: true, aliases: ["бурый рис", "коричневый рис", "бурый рис готовый"] },
    "пшеничная каша (вареная)": { b: 3.5, f: 0.4, u: 21, k: 102, pieceGrams: 200, cookedOnly: true, aliases: ["пшеничка", "пшеничка вареная", "пшеничная каша", "артек вареный"] },
    "перловка вареная": { b: 3, f: 0.4, u: 23, k: 106, pieceGrams: 200, cookedOnly: true, aliases: ["перловка", "перловая каша"] },
    "пшенная каша (вареная)": { b: 3.5, f: 1, u: 21, k: 110, pieceGrams: 200, cookedOnly: true, aliases: ["пшенка", "пшенка вареная", "пшено", "пшенная каша"] },
    "манка вареная": { b: 3, f: 2.2, u: 16, k: 98, pieceGrams: 200, cookedOnly: true, aliases: ["манка", "манная каша"] },
    "гороховая каша (вареная)": { b: 6, f: 0.8, u: 16, k: 97, pieceGrams: 200, cookedOnly: true, aliases: ["горох", "гороховая каша"] },
    "чечевица вареная": { b: 9, f: 0.5, u: 17, k: 112, pieceGrams: 200, cookedOnly: true, aliases: ["чечевица", "вареная чечевица"] },
    "фасоль вареная": { b: 8.7, f: 0.5, u: 22.8, k: 127, pieceGrams: 200, cookedOnly: true, aliases: ["фасоль", "вареная фасоль"] },
    "нут вареный": { b: 8.9, f: 2.6, u: 27.4, k: 164, pieceGrams: 200, cookedOnly: true, aliases: ["нут", "вареный нут"] },
    "макароны вареные": { b: 3.6, f: 0.5, u: 23, k: 112, pieceGrams: 200, cookedOnly: true, aliases: ["макароны", "спагетти", "вермишель", "паста"] },
    "картофель вареный": { b: 2, f: 0.4, u: 17, k: 82, pieceGrams: 150, aliases: ["картошка", "вареная картошка", "пюре", "картофель"] },

    // Яйца, сырки, бутерброды и быстрый перекус (по умолчанию штучно и по граммам)
    "яйцо вареное": { b: 12.6, f: 10.6, u: 0.7, k: 155, pieceGrams: 55, alwaysPieces: true, aliases: ["вареное яйцо", "яйца вареные", "вареные яйца", "яйцо вкрутую", "яйцо всмятку"] },
    "яйцо": { b: 12.6, f: 10.6, u: 0.7, k: 155, pieceGrams: 55, alwaysPieces: true, aliases: ["яйца", "яйцо куриное", "куриное яйцо"] },
    "яичница (на масле)": { b: 12, f: 15, u: 1, k: 188, pieceGrams: 60, alwaysPieces: true, cookedOnly: true, aliases: ["яичница", "глазунья"] },
    "плавленый сырок": { b: 13, f: 20, u: 3.5, k: 245, pieceGrams: 90, alwaysPieces: true, aliases: ["сырок", "сырок плавленый", "дружба сырок", "янтарь сырок"] },
    "бутерброд с плавленым сырком": { b: 10.2, f: 10.5, u: 30, k: 255, pieceGrams: 80, alwaysPieces: true, cookedOnly: true, aliases: ["бутер с плавленым сырком", "бутер с сырком", "бутерброд с сырком", "хлеб с сырком"] },
    "бутерброд с сыром": { b: 14.5, f: 13.5, u: 28, k: 292, pieceGrams: 65, alwaysPieces: true, cookedOnly: true, aliases: ["бутер с сыром", "хлеб с сыром", "батон с сыром"] },
    "бутерброд с колбасой": { b: 9.8, f: 11.5, u: 28, k: 255, pieceGrams: 70, alwaysPieces: true, cookedOnly: true, aliases: ["бутер с колбасой", "хлеб с колбасой", "батон с колбасой"] },
    "бутерброд с ветчиной": { b: 11, f: 7.5, u: 27, k: 222, pieceGrams: 75, alwaysPieces: true, cookedOnly: true, aliases: ["бутер с ветчиной", "хлеб с ветчиной", "батон с ветчиной"] },
    "бутерброд с маслом и сыром": { b: 12, f: 21, u: 24, k: 333, pieceGrams: 75, alwaysPieces: true, cookedOnly: true, aliases: ["бутер с маслом и сыром"] },

    // Мясо, рыба, молочка, хлеб, напитки и добавки
    "курица": { b: 21, f: 6, u: 0, k: 140, pieceGrams: 150, aliases: ["куриная грудка", "филе куриное", "курятина", "филе"] },
    "куриное бедро / ножка": { b: 18, f: 12, u: 0, k: 185, pieceGrams: 130, aliases: ["бедро куриное", "куриная ножка", "голень куриная", "окорочок"] },
    "ветчина": { b: 14, f: 11, u: 1, k: 159, pieceGrams: 25, alwaysPieces: true, aliases: ["буженина", "бекон", "грудинка"] },
    "свинина (мякоть)": { b: 16, f: 20, u: 0, k: 244, pieceGrams: 150, aliases: ["свинина"] },
    "говядина": { b: 19, f: 12, u: 0, k: 187, pieceGrams: 150, aliases: ["телятина", "говяжье мясо"] },
    "индейка": { b: 21, f: 2.5, u: 0, k: 115, pieceGrams: 150, aliases: ["филе индейки", "индюшка"] },
    "фарш (свино-говяжий)": { b: 16, f: 21, u: 0, k: 260, pieceGrams: 150, aliases: ["фарш"] },
    "свиной язык": { b: 16, f: 16, u: 0, k: 208, pieceGrams: 150, aliases: ["язык"] },
    "печень": { b: 19, f: 6, u: 1, k: 140, pieceGrams: 150, aliases: ["жареная печень", "куриная печень", "свиная печень"] },
    "рыба (хек / минтай)": { b: 17, f: 1, u: 0, k: 82, pieceGrams: 150, aliases: ["рыба", "хек", "минтай", "треска", "судак"] },
    "скумбрия / сельдь": { b: 18, f: 14, u: 0, k: 205, pieceGrams: 150, aliases: ["скумбрия", "сельдь", "селедка", "лосось", "семга"] },
    "тунец": { b: 24, f: 1, u: 0, k: 115, pieceGrams: 140, aliases: ["тунец консервированный"] },
    "сосиска": { b: 11, f: 23, u: 1, k: 255, pieceGrams: 55, alwaysPieces: true, aliases: ["сосиски", "сарделька"] },
    "сало": { b: 2.4, f: 89, u: 0, k: 797, pieceGrams: 25, aliases: ["сало свиное", "шпик"] },
    "творог": { b: 16, f: 5, u: 3, k: 121, pieceGrams: 200, aliases: [] },
    "молоко": { b: 3, f: 2.5, u: 4.7, k: 52, pieceGrams: 250, aliases: [] },
    "сливки 10%": { b: 3, f: 10, u: 4.5, k: 118, pieceGrams: 50, aliases: ["сливки"] },
    "кефир 2.5%": { b: 3, f: 2.5, u: 4, k: 51, pieceGrams: 250, aliases: ["кефир"] },
    "ряженка 4%": { b: 3, f: 4, u: 4.2, k: 65, pieceGrams: 250, aliases: ["ряженка"] },
    "йогурт питьевой": { b: 2.8, f: 2.5, u: 10, k: 74, pieceGrams: 250, aliases: ["йогурт"] },
    "сметана 20%": { b: 2.5, f: 20, u: 3.4, k: 206, pieceGrams: 25, aliases: ["сметана"] },
    "сыр": { b: 25, f: 28, u: 0, k: 350, pieceGrams: 30, aliases: ["твердый сыр"] },
    "батон": { b: 8, f: 3, u: 51, k: 265, pieceGrams: 35, aliases: ["булка", "бутерброд"] },
    "хлеб": { b: 7, f: 1.5, u: 40, k: 210, pieceGrams: 35, aliases: ["черный хлеб", "ржаной хлеб", "тост"] },
    "лаваш": { b: 8, f: 1, u: 50, k: 240, pieceGrams: 100, aliases: ["лаваш армянский", "тортилья"] },
    "колбаса": { b: 12, f: 22, u: 1, k: 250, pieceGrams: 40, aliases: ["варёнка", "вареная колбаса", "салями", "докторская"] },
    "овощи": { b: 2, f: 0, u: 6, k: 30, pieceGrams: 150, aliases: ["салат", "огурец", "помидор", "капуста", "перец"] },
    "лук репчатый": { b: 1.4, f: 0, u: 8.2, k: 41, pieceGrams: 80, aliases: ["лук", "зеленый лук"] },
    "морковь": { b: 1.3, f: 0.1, u: 6.9, k: 35, pieceGrams: 80, aliases: ["морковка"] },
    "грибы": { b: 3, f: 0.5, u: 3, k: 27, pieceGrams: 100, aliases: ["шампиньоны", "вешенки", "белые грибы", "опята", "лисички"] },
    "изюм": { b: 3, f: 0.5, u: 71, k: 299, pieceGrams: 30, aliases: [] },
    "банан": { b: 1.5, f: 0.1, u: 22, k: 89, pieceGrams: 120, alwaysPieces: true, aliases: [] },
    "яблоко": { b: 0.4, f: 0.4, u: 11, k: 52, pieceGrams: 180, alwaysPieces: true, aliases: [] },
    "груша": { b: 0.4, f: 0.1, u: 10.7, k: 47, pieceGrams: 160, alwaysPieces: true, aliases: ["груши"] },
    "апельсин": { b: 0.9, f: 0.2, u: 8.1, k: 43, pieceGrams: 180, alwaysPieces: true, aliases: ["апельсины"] },
    "мандарин": { b: 0.8, f: 0.2, u: 7.5, k: 40, pieceGrams: 70, alwaysPieces: true, aliases: ["мандарины"] },
    "киви": { b: 1.0, f: 0.5, u: 10.0, k: 48, pieceGrams: 75, alwaysPieces: true, aliases: [] },
    "ягоды / клубника": { b: 0.8, f: 0.4, u: 7.5, k: 35, pieceGrams: 150, aliases: ["клубника", "малина", "черника", "смородина", "вишня", "ягода"] },
    "виноград": { b: 0.6, f: 0.2, u: 16.0, k: 67, pieceGrams: 150, aliases: [] },
    "орехи": { b: 15, f: 65, u: 7, k: 654, pieceGrams: 30, aliases: ["грецкий орех", "арахис", "миндаль", "фундук"] },
    "мёд": { b: 0.8, f: 0, u: 81, k: 329, pieceGrams: 20, aliases: ["мед"] },
    "медовая смесь (суперфуд)": { b: 8, f: 15, u: 55, k: 395, pieceGrams: 30, aliases: ["медовая смесь", "суперфуд"] },
    "трутневое молочко": { b: 10, f: 2, u: 5, k: 78, pieceGrams: 10, aliases: ["гомогенат"] },
    "протеин (сывороточный)": { b: 78, f: 5, u: 6, k: 380, pieceGrams: 30, aliases: ["протеин", "изолят", "прот"] },
    "шоколад": { b: 6, f: 32, u: 54, k: 540, pieceGrams: 20, aliases: ["черный шоколад", "молочный шоколад", "шоколадка"] },
    "печенье": { b: 7, f: 15, u: 66, k: 430, pieceGrams: 15, alwaysPieces: true, aliases: ["галеты", "крекер"] },
    "сахар": { b: 0, f: 0, u: 99.8, k: 398, pieceGrams: 5, aliases: [] },
    "компот": { b: 0.2, f: 0, u: 11, k: 45, pieceGrams: 250, alwaysPieces: true, cookedOnly: true, aliases: ["компотик", "узвар", "морс"] },
    "сок": { b: 0.4, f: 0.1, u: 11, k: 46, pieceGrams: 250, alwaysPieces: true, cookedOnly: true, aliases: ["яблочный сок", "апельсиновый сок"] },
    "чай / кофе с сахаром": { b: 0.1, f: 0, u: 6, k: 24, pieceGrams: 250, alwaysPieces: true, cookedOnly: true, aliases: ["чай с сахаром", "сладкий чай", "кофе с сахаром"] },
    "масло": { b: 0.5, f: 82, u: 0.8, k: 748, pieceGrams: 10, aliases: ["сливочное масло", "масло растительное", "подсолнечное масло", "оливковое масло"] },

    // Популярные готовые домашние блюда и напитки
    "борщ": { b: 2.2, f: 3.1, u: 6.2, k: 62, pieceGrams: 350, alwaysPieces: true, cookedOnly: true, aliases: ["борщ красный", "борщик", "тарелка борща"] },
    "суп куриный": { b: 3.0, f: 1.8, u: 4.5, k: 46, pieceGrams: 350, alwaysPieces: true, cookedOnly: true, aliases: ["куриный суп", "суп с курицей", "бульон с курицей"] },
    "суп овощной": { b: 1.4, f: 1.2, u: 5.5, k: 38, pieceGrams: 350, alwaysPieces: true, cookedOnly: true, aliases: ["овощной суп", "суп", "супчик"] },
    "котлета свино-говяжья": { b: 14, f: 17, u: 8, k: 240, pieceGrams: 90, alwaysPieces: true, cookedOnly: true, aliases: ["котлета", "котлеты", "домашняя котлета", "котлета жареная"] },
    "котлета куриная": { b: 17, f: 8, u: 7, k: 170, pieceGrams: 90, alwaysPieces: true, cookedOnly: true, aliases: ["куриная котлета", "котлета из курицы", "куриные котлеты"] },
    "пельмени": { b: 11, f: 12, u: 25, k: 250, pieceGrams: 250, cookedOnly: true, aliases: ["пельмени вареные", "порция пельменей"] },
    "вареники с картошкой": { b: 5.5, f: 4.5, u: 30, k: 185, pieceGrams: 250, cookedOnly: true, aliases: ["вареники", "вареники с картофелем"] },
    "сырники": { b: 13.5, f: 8.5, u: 16, k: 195, pieceGrams: 60, alwaysPieces: true, cookedOnly: true, aliases: ["сырник", "творожники"] },
    "блины": { b: 5.8, f: 6.5, u: 28, k: 195, pieceGrams: 50, alwaysPieces: true, cookedOnly: true, aliases: ["блин", "блинчики", "оладьи"] },
    "драники": { b: 3.2, f: 8.0, u: 18, k: 158, pieceGrams: 50, alwaysPieces: true, cookedOnly: true, aliases: ["деруны", "картофельные оладьи"] },
    "какао": { b: 3.2, f: 2.8, u: 9.5, k: 76, pieceGrams: 250, alwaysPieces: true, cookedOnly: true, aliases: ["какао на молоке", "кружка какао"] },
    "кофе с молоком": { b: 1.5, f: 1.3, u: 2.4, k: 27, pieceGrams: 250, alwaysPieces: true, cookedOnly: true, aliases: ["латте", "капучино", "кофе на молоке"] },
    "тушеная капуста": { b: 2.0, f: 3.5, u: 6.8, k: 66, pieceGrams: 200, cookedOnly: true, aliases: ["капуста тушеная", "бигус"] },
    "винегрет": { b: 1.5, f: 6.2, u: 8.2, k: 95, pieceGrams: 200, cookedOnly: true, aliases: ["салат винегрет"] },
    "оливье": { b: 5.5, f: 14, u: 7.5, k: 178, pieceGrams: 200, cookedOnly: true, aliases: ["салат оливье"] },
    "омлет": { b: 10.5, f: 12.5, u: 2.0, k: 162, pieceGrams: 180, alwaysPieces: true, cookedOnly: true, aliases: ["омлет с молоком"] },
    "запеканка творожная": { b: 14, f: 6, u: 16, k: 174, pieceGrams: 180, cookedOnly: true, aliases: ["творожная запеканка", "запеканка"] },
    "мюсли": { b: 9.5, f: 7.0, u: 64, k: 365, pieceGrams: 60, aliases: ["гранола", "хлопья"] },
    "арахисовая паста": { b: 25, f: 50, u: 16, k: 595, pieceGrams: 20, aliases: ["ореховая паста"] }
};

const LEGACY_POT_DRY_MAP = {
    "гречка": "гречка сухая",
    "гречка вареная": "гречка сухая",
    "гречка зеленая (вареная)": "гречка зеленая (сухая)",
    "булгур": "булгур сухой",
    "булгур вареный": "булгур сухой",
    "кукурузная каша (вареная)": "кукурузная крупа (сухая)",
    "ячневая каша (вареная)": "ячневая крупа (сухая)",
    "кускус": "кускус сухой",
    "кускус вареный": "кускус сухой",
    "киноа": "киноа сухая",
    "киноа вареная": "киноа сухая",
    "рис бурый (вареный)": "рис бурый (сухой)",
    "овсянка": "овсянка сухая",
    "горох": "горох сухой",
    "фасоль": "фасоль сухая",
    "фасоль вареная": "фасоль сухая",
    "нут": "нут сухой",
    "нут вареный": "нут сухой",
    "пшеничка": "крупа пшеничная (сухая)",
    "пшеничка сухая": "крупа пшеничная (сухая)",
    "пшеничка вареная": "крупа пшеничная (сухая)",
    "перловка": "перловка сухая",
    "пшенка": "пшено (сухая крупа)",
    "пшенка сухая": "пшено (сухая крупа)",
    "пшенка вареная": "пшено (сухая крупа)",
    "манка": "манка сухая",
    "чечевица": "чечевица сухая",
    "рис вареный": "рис сухой",
    "макароны": "макароны вареные"
};

function estimateCookedPotWeight(usedEntries, dishType = "custom") {
    let total = 0;
    let hasDryGrain = false;
    (usedEntries || []).forEach(e => {
        const g = Math.max(0, Number(e.grams) || 0);
        if (e.isGrain) {
            hasDryGrain = true;
            const info = window.FOOD_CATALOG_BASE?.[e.key];
            const baseFactor = Number(info?.cookFactor) || 2.9;
            const effFactor = (dishType === "milk" && baseFactor < 3.2) ? 3.2 : baseFactor;
            total += g * effFactor;
        } else {
            total += g;
        }
    });
    return {
        weight: Math.round(total),
        hasDryGrain
    };
}

function isLikelyDryWeightCookedPot(pot) {
    if (!pot) return false;
    const k100 = Number(pot.k100) || 0;
    const nm = String(pot.name || "").toLowerCase();
    const sum = String(pot.ingredientsSummary || "").toLowerCase();
    const looksLikePorridge = /(каша|греч|овсян|рис|пшен|перлов|булгур|кукуруз|ячн|манк|киноа|кускус|чечевиц|горох|фасоль|нут)/.test(nm + " " + sum);
    return looksLikePorridge && k100 >= 250;
}

window.recalcActivePotAsCooked = (type) => {
    if (!window.assertVaultUnlocked()) return;
    const pot = AppState.activePots?.[type];
    if (!pot || !isLikelyDryWeightCookedPot(pot)) return;
    const factor = 3.0;
    pot.totalWeight = Math.round((Number(pot.totalWeight) || 0) * factor);
    pot.remainingWeight = Math.round((Number(pot.remainingWeight) || 0) * factor);
    pot.k100 = (Number(pot.k100) || 0) / factor;
    pot.b100 = (Number(pot.b100) || 0) / factor;
    pot.f100 = (Number(pot.f100) || 0) / factor;
    pot.u100 = (Number(pot.u100) || 0) / factor;
    pot.cookedEstimateApplied = true;
    saveUIState();
    window.renderActivePotsQuickBar();
    if (document.getElementById("potCalculator")?.style.display === "block" && currentPotType === type) {
        window.renderActivePot(type);
    }
    window.renderQuickFoodCatalog();
    showToast(`✅ Пересчитано как готовая каша: ${Math.round(pot.k100)} ккал/100г!`);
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
        "стл": 18, "чл": 5, "скуп": 30, "черпак": 150, "половник": 150,
        "порц": null, "шт": null, "кусоч": null, "куск": null, "ломтик": null,
        "пачк": null, "банк": null, "стакан": 220, "кружк": 250
    };

    const NUM_WORDS = {
        "один": 1, "одна": 1, "одно": 1, "одним": 1, "одной": 1, "одну": 1,
        "два": 2, "две": 2, "двумя": 2, "двух": 2, "пару": 2, "пара": 2, "парой": 2,
        "три": 3, "тремя": 3, "трех": 3, "четыре": 4, "четырьмя": 4, "четырех": 4,
        "пять": 5, "пятью": 5, "пяти": 5, "шесть": 6, "семь": 7, "восемь": 8, "девять": 9, "десять": 10,
        "пол": 0.5, "половина": 0.5, "половину": 0.5, "полтора": 1.5, "треть": 0.33, "четверть": 0.25
    };

    const RU_SUFFIX_RE = /(иями|ями|ами|его|ого|ему|ому|ыми|ими|ей|ой|ий|ый|ая|яя|ое|ее|ые|ие|ую|юю|ов|ев|ам|ям|ах|ях|ом|ем|ью|ия|ья|ье|а|я|о|е|ы|и|у|ю|ь)$/;

    const STEM_OVERRIDES = {
        "яйца": "яйц", "яиц": "яйц", "яйцо": "яйц",
        "яблоко": "яблок", "яблоки": "яблок", "яблок": "яблок", "яблока": "яблок",
        "груша": "груш", "груши": "груш", "груш": "груш", "грушу": "груш",
        "банан": "банан", "банана": "банан", "бананов": "банан", "бананы": "банан", "бананами": "банан", "бананах": "банан",
        "апельсин": "апельсин", "апельсины": "апельсин", "апельсинов": "апельсин",
        "мандарин": "мандарин", "мандарины": "мандарин", "мандаринов": "мандарин",
        "грибы": "гриб", "грибов": "гриб", "гриб": "гриб", "грибами": "гриб",
        "ветчина": "ветчин", "ветчины": "ветчин", "ветчиной": "ветчин", "ветчину": "ветчин",
        "компот": "компот", "компотик": "компот", "компота": "компот", "компотика": "компот", "компотом": "компот",
        "овсянка": "овсян", "овсянки": "овсян", "овсянку": "овсян", "овсяная": "овсян", "овсяной": "овсян", "овсяную": "овсян", "овсяные": "овсян",
        "гречка": "греч", "гречки": "греч", "гречку": "греч", "гречневая": "греч", "гречневой": "греч",
        "пшеничка": "пшенич", "пшеничная": "пшенич", "пшенички": "пшенич",
        "перловка": "перлов", "перловая": "перлов", "перловки": "перлов",
        "пшено": "пшен", "пшенка": "пшен", "пшенки": "пшен", "пшенная": "пшен",
        "манка": "ман", "манки": "ман", "манная": "ман",
        "сосиска": "сосиск", "сосиски": "сосиск", "сосисок": "сосиск",
        "молоко": "молок", "молока": "молок", "молоком": "молок", "молоке": "молок",
        "масло": "масл", "масла": "масл", "маслом": "масл", "масле": "масл",
        "мед": "мед", "меда": "мед", "медом": "мед",
        "печень": "печен", "печени": "печен",
        "каша": "каш", "каши": "каш", "кашу": "каш", "кашей": "каш",
        "филе": "филе", "киви": "киви",
        "сырок": "сырк", "сырка": "сырк", "сырком": "сырк", "сырков": "сырк",
        "бутерброд": "бутерброд", "бутерброда": "бутерброд", "бутербродов": "бутерброд",
        "бутер": "бутер", "бутера": "бутер", "бутеров": "бутер",
        "колбаса": "колбас", "колбасы": "колбас", "колбасой": "колбас",
        "сыр": "сыр", "сыра": "сыр", "сыром": "сыр",
        "лук": "лук", "лука": "лук", "тунец": "тунец", "тунца": "тунец",
        "вареное": "варен", "вареный": "варен", "вареная": "варен", "вареные": "варен", "вареных": "варен",
        "кастрюля": "кастрюл", "кастрюли": "кастрюл", "кастрюлю": "кастрюл", "кастрюле": "кастрюл",
        "мультиварка": "мультиварк", "мультиварки": "мультиварк", "мультиварке": "мультиварк", "мультиварку": "мультиварк"
    };

    const STOP_WORDS = new Set([
        "с", "со", "из", "в", "во", "на", "по", "под", "над", "без", "для", "от", "к", "до",
        "я", "мы", "мне", "себе", "мой", "моя", "там", "тут", "уже", "очень", "просто", "так", "короче", "типа", "допустим",
        "сегодня", "вчера", "утром", "днем", "вечером", "ночью", "завтрак", "обед", "ужин", "перекус",
        "около", "примерно", "приблизительно", "немного", "чуть", "поверх", "внутри", "между", "рядом",
        "была", "был", "было", "были", "готова", "приготовлена", "сварена", "сделана",
        "сделал", "сделала", "приготовил", "намазал", "добавил", "положил", "насыпал", "наложил",
        "взял", "нарезал", "порезал", "отварил", "пожарил", "запек", "съел", "скушал", "выпил", "запил",
        "тоже", "дальше"
    ]);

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
            .replace(/\d+(?:[.,]\d+)?\s*%/g, " ")
            .replace(/[^a-zа-я0-9\s-]/g, " ")
            .split(/\s+/)
            .filter(t => t.length > 0 && !STOP_WORDS.has(t))
            .map(stemWord);
    }

    const POT_GRAIN_ALIASES = [
        ["греч", ["гречка", "гречневая каша", "гречка каша"]],
        ["овсян", ["овсянка", "овсяная каша", "овсянка каша", "овсянка на молоке"]],
        ["рис", ["рис", "рисовая каша"]],
        ["пшен", ["пшено", "пшенка", "пшенная каша"]],
        ["пшенич", ["пшеничка", "пшеничная каша"]],
        ["перлов", ["перловка", "перловая каша"]],
        ["ман", ["манка", "манная каша"]],
        ["горох", ["горох", "гороховая каша"]],
        ["чечевиц", ["чечевица", "каша чечевица"]]
    ];

    function buildPotShortAliases(t, pot) {
        const out = new Set([
            t === "green" ? "зеленая кастрюля" : "белая кастрюля",
            t === "green" ? "зеленая мультиварка" : "белая мультиварка",
            "мультиварка",
            "кастрюля",
            "каша",
            "каша из мультиварки"
        ]);
        if (Array.isArray(pot.searchAliases)) {
            pot.searchAliases.forEach(a => { if (a) out.add(String(a).toLowerCase()); });
        }
        const hay = `${pot.name || ""} ${pot.ingredientsSummary || ""}`.toLowerCase().replace(/ё/g, "е");
        if (/(молоч|молок|кефир|сливк|сметан|творог|сладк|изюм|банан)/.test(hay)) {
            out.add("молочная каша");
            out.add("каша на молоке");
        }
        if (/(мясн|куриц|бедро|свинин|говядин|индейк|фарш|печен|сосис)/.test(hay)) {
            out.add("мясная каша");
            out.add("каша с мясом");
        }
        POT_GRAIN_ALIASES.forEach(([stem, phrases]) => {
            if (hay.includes(stem)) {
                phrases.forEach(p => out.add(p));
            }
        });
        const ingTokens = String(pot.ingredientsSummary || "")
            .replace(/\([^)]*\)/g, " ")
            .split(",")
            .map(s => s.trim().toLowerCase())
            .filter(Boolean)
            .slice(0, 5);
        ingTokens.forEach(ing => {
            if (ing.length >= 3) {
                out.add(ing);
                out.add(`каша ${ing}`);
            }
        });
        return Array.from(out);
    }

    function buildCatalogIndex() {
        const catalog = [];
        ["green", "white"].forEach(t => {
            const pot = AppState.activePots && AppState.activePots[t];
            if (pot && Number(pot.remainingWeight) > 0) {
                catalog.push({
                    name: pot.name,
                    potType: t,
                    batchId: pot.batchId || "",
                    remainingWeight: pot.remainingWeight,
                    b100: pot.b100, f100: pot.f100, u100: pot.u100, k100: pot.k100,
                    pieceGrams: 250,
                    ladleGrams: 150,
                    alwaysPieces: false,
                    aliases: buildPotShortAliases(t, pot)
                });
            }
        });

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

        return catalog.map(item => ({
            item,
            stemSets: [item.name, ...item.aliases].map(n => tokenizeStems(n))
        }));
    }

    function normalizeUnitAliases(text) {
        return text
            .replace(/ст\.?\s*лож[а-яё]*|ст\.?\s*л\.?/g, " стл ")
            .replace(/ч\.?\s*лож[а-яё]*|ч\.?\s*л\.?/g, " чл ")
            .replace(/(?:^|\s)пол-([а-яё]{2,})/gi, " пол $1")
            .replace(/(?:^|\s)пол(?=(?:литра|литр|банан|яблок|груш|порци|тарелк|стакан|кружк|кастрюл|сырк|батон|куск|яйц|ложки|ложк|кило|гр))/gi, " пол ");
    }

    function getDefaultActivePotItem(indexedCatalog) {
        const pots = indexedCatalog
            .map(e => e.item)
            .filter(it => Boolean(it.potType));
        if (pots.length === 0) return null;
        if (pots.length === 1) return pots[0];
        return pots.slice().sort((a, b) => String(b.batchId || "").localeCompare(String(a.batchId || "")))[0];
    }

    // Разделяет длинную фразу без запятых (и числа, и словесные числительные) + отсоединяет "бутерброд с двумя кусочками ветчины"
    function splitClauseByQuantities(rawClause) {
        const norm = normalizeUnitAliases(rawClause.toLowerCase().replace(/ё/g, "е")).trim();
        if (!norm) return [];

        const numWordsReStr = Object.keys(NUM_WORDS).join("|");
        const prepSplits = norm
            .split(new RegExp(`\\s+(?:с|со)\\s+(?=(?:\\d+|${numWordsReStr})(?=\\s|$))`, "i"))
            .map(s => s.trim())
            .filter(Boolean);

        const out = [];
        prepSplits.forEach(part => {
            const noPct = part.replace(/\d+(?:[.,]\d+)?\s*%/g, (m) => " ".repeat(m.length));
            const numWordAlt = Object.keys(NUM_WORDS).join("|");
            const qtyTokenRe = new RegExp(
                `(?:^|\\s)(?:(\\d+(?:[.,]\\d+)?)\\s*(кг|кило|гр|грамм[а-яё]*|г|мл|литр[а-яё]*|л|стл|чл|скуп[а-яё]*|черпак[а-яё]*|половник[а-яё]*|порц[а-яё]*|шт[а-яё]*|кусоч[а-яё]*|куск[а-яё]*|ломтик[а-яё]*|пачк[а-яё]*|банк[а-яё]*|стакан[а-яё]*|кружк[а-яё]*)?|(${numWordAlt}))(?=\\s|$)`,
                "gi"
            );
            const matches = [];
            let m;
            while ((m = qtyTokenRe.exec(noPct)) !== null) {
                const start = m.index + (m[0].startsWith(" ") ? 1 : 0);
                const end = m.index + m[0].length;
                const isWordNum = Boolean(m[3]);
                matches.push({ start, end, isWordNum });
            }

            if (matches.length <= 1) {
                out.push(part);
                return;
            }

            const prefixWords = tokenizeStems(part.slice(0, matches[0].start).replace(/\d+/g, ""));
            if (prefixWords.length > 0 && !matches[0].isWordNum) {
                let prev = 0;
                for (let i = 0; i < matches.length; i++) {
                    const slice = part.slice(prev, matches[i].end).trim();
                    if (slice) out.push(slice);
                    prev = matches[i].end;
                }
                const tail = part.slice(prev).trim();
                if (tail && tokenizeStems(tail).length > 0) out.push(tail);
            } else {
                const lead = part.slice(0, matches[0].start).trim();
                const leadStems = tokenizeStems(lead);
                for (let i = 0; i < matches.length; i++) {
                    const nextStart = i + 1 < matches.length ? matches[i + 1].start : part.length;
                    let slice = part.slice(matches[i].start, nextStart).trim();
                    if (i === 0 && leadStems.length > 0) slice = `${lead} ${slice}`.trim();
                    if (slice) out.push(slice);
                }
            }
        });
        return out.length > 0 ? out : [norm];
    }

    function parseSegment(rawSeg, indexedCatalog) {
        let s = normalizeUnitAliases(rawSeg.toLowerCase().replace(/ё/g, "е")).trim();
        if (!s) return null;

        let qty = null;
        let unit = null;

        const cleanForQty = s.replace(/\d+(?:[.,]\d+)?\s*%/g, (m) => " ".repeat(m.length));
        const unitPattern = "(кг|кило|гр|грамм[а-яё]*|г|мл|литр[а-яё]*|л|стл|чл|скуп[а-яё]*|черпак[а-яё]*|половник[а-яё]*|порц[а-яё]*|шт[а-яё]*|кусоч[а-яё]*|куск[а-яё]*|ломтик[а-яё]*|пачк[а-яё]*|банк[а-яё]*|стакан[а-яё]*|кружк[а-яё]*)";
        const numUnitRe = new RegExp(`(?:^|\\s)(\\d+(?:[.,]\\d+)?)\\s*${unitPattern}?(?=\\s|$)`, "i");
        const match = cleanForQty.match(numUnitRe);

        const resolveUnit = (uRaw) => {
            if (!uRaw) return null;
            return Object.keys(UNIT_TO_GRAMS).find(k => uRaw === k || (k.length >= 2 && uRaw.startsWith(k))) || "шт";
        };

        if (match) {
            qty = parseFloat(match[1].replace(",", "."));
            unit = resolveUnit(match[2]);
            const idx = match.index;
            s = s.slice(0, idx) + " " + s.slice(idx + match[0].length);
        } else {
            const wordUnitRe = new RegExp(`(?:^|\\s)(${Object.keys(NUM_WORDS).join("|")})(?:\\s+${unitPattern})?(?=\\s|$)`, "i");
            const wMatch = cleanForQty.match(wordUnitRe);
            if (wMatch) {
                qty = NUM_WORDS[wMatch[1].toLowerCase()];
                unit = resolveUnit(wMatch[2]);
                const idx = wMatch.index;
                s = s.slice(0, idx) + " " + s.slice(idx + wMatch[0].length);
            } else {
                const bareUnitRe = new RegExp(`(?:^|\\s)${unitPattern}(?=\\s|$)`, "i");
                const bMatch = cleanForQty.match(bareUnitRe);
                if (bMatch) {
                    qty = 1;
                    unit = resolveUnit(bMatch[1]);
                    const idx = bMatch.index;
                    s = s.slice(0, idx) + " " + s.slice(idx + bMatch[0].length);
                }
            }
        }

        // Если после вырезания количества осталась ещё единица (напр. "4 кусочка ветчины" не зацепило сразу) — подчистим вспомогательные слова-меры
        s = s.replace(/(?:^|\s)(?:кусоч[а-яё]*|куск[а-яё]*|ломтик[а-яё]*|шт[а-яё]*|порц[а-яё]*)(?=\s|$)/gi, " ");

        const MODIFIER_ONLY_STEMS = new Set([
            "зелен", "бел", "черн", "красн", "сух", "варен", "жарен",
            "молочн", "мясн", "сливочн", "растительн", "подсолнечн", "оливков",
            "плавлен", "тверд", "питьев", "домашн", "курин", "свин", "говяж",
            "грецк", "армянск", "сладк", "сывороточн", "консервирован"
        ]);

        const queryStems = tokenizeStems(s);
        let bestMatch = null;
        let bestScore = 0;

        if (queryStems.length === 0) {
            if (unit === "черпак" || unit === "половник") {
                bestMatch = getDefaultActivePotItem(indexedCatalog) ||
                    indexedCatalog.find(e => e.item.name === "каша овсяная (вареная)")?.item || null;
            }
            if (!bestMatch) return null;
        } else {
            const querySet = new Set(queryStems);
            for (const entry of indexedCatalog) {
                for (const targetStems of entry.stemSets) {
                    if (targetStems.length === 0) continue;
                    const matchedTarget = [];
                    for (const ts of targetStems) {
                        if (querySet.has(ts)) matchedTarget.push(ts);
                    }
                    const matchedCount = matchedTarget.length;
                    if (matchedCount === 0) continue;

                    // Запрещаем ложные совпадения только по прилагательному ("зеленая кастрюля" != "зеленый лук")
                    if (targetStems.length >= 2 && matchedTarget.every(st => MODIFIER_ONLY_STEMS.has(st))) {
                        continue;
                    }

                    const targetCoverage = matchedCount / targetStems.length;
                    const queryCoverage = matchedCount / querySet.size;
                    const potBoost = entry.item.potType ? 0.16 : 0;
                    const score = (targetCoverage * 0.65) + (queryCoverage * 0.35) + (matchedCount * 0.08) + potBoost;

                    if (targetCoverage >= 0.5 && score > bestScore) {
                        bestScore = score;
                        bestMatch = entry.item;
                    }
                }
            }
            if (!bestMatch && (querySet.has("кастрюл") || querySet.has("мультиварк") || unit === "черпак" || unit === "половник")) {
                bestMatch = getDefaultActivePotItem(indexedCatalog) ||
                    indexedCatalog.find(e => e.item.name === "каша овсяная (вареная)")?.item || null;
            }
        }

        if (!bestMatch) return null;

        let grams;
        const defaultPieceG = (unit === "черпак" || unit === "половник")
            ? (bestMatch.ladleGrams || 150)
            : (bestMatch.pieceGrams || 100);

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
            potType: bestMatch.potType || "",
            unitUsed: unit || (qty !== null ? "шт" : "порц"),
            qtyUsed: qty,
            hasExplicitQty: qty !== null,
            grams: Math.round(grams),
            b: bestMatch.b100 * factor,
            f: bestMatch.f100 * factor,
            u: bestMatch.u100 * factor,
            k: bestMatch.k100 * factor
        };
    }

    function parseMealText(input) {
        const indexed = buildCatalogIndex();
        const text = String(input || "");
        const colonIdx = text.indexOf(":");
        const headerPart = colonIdx > 0 ? text.slice(0, colonIdx) : "";
        const bodyPart = colonIdx > 0 ? text.slice(colonIdx + 1) : text;

        const parseRawList = (rawText) => {
            const rawClauses = String(rawText || "").split(/[:;,\n+/()—–]+|\.\s+|\s+(?:и|плюс|да|потом|сверху|еще|ещё|а также|также)\s+/i);
            const segments = [];
            rawClauses.forEach(cl => {
                splitClauseByQuantities(cl).forEach(seg => segments.push(seg));
            });
            const out = [];
            for (const seg of segments) {
                const res = parseSegment(seg, indexed);
                if (res) out.push(res);
            }
            return out;
        };

        const bodyResults = parseRawList(bodyPart);
        const headerResults = headerPart ? parseRawList(headerPart) : [];
        // Если до ":" написано общее название без веса (напр. "Сделал бутерброд: батон 40г..."), не дублируем его с составом
        const effectiveHeader = (bodyResults.length > 0)
            ? headerResults.filter(r => r.hasExplicitQty)
            : headerResults;
        const combined = [...effectiveHeader, ...bodyResults];

        let totalB = 0, totalF = 0, totalU = 0, totalK = 0, totalGrams = 0, count = 0;
        const items = [];
        for (const res of combined) {
            totalB += res.b;
            totalF += res.f;
            totalU += res.u;
            totalK += res.k;
            totalGrams += res.grams;
            count++;
            items.push({
                name: res.name,
                potType: res.potType || "",
                grams: res.grams,
                b: Math.round(res.b * 10) / 10,
                f: Math.round(res.f * 10) / 10,
                u: Math.round(res.u * 10) / 10,
                k: Math.round(res.k)
            });
        }
        return { totalB, totalF, totalU, totalK, totalGrams, count, items };
    }

    return { parseMealText };
})();

window.OfflineFoodParser = OfflineFoodParser;

window.autoParseFood = () => {
    const text = (document.getElementById("smartFoodInput")?.value || "").trim();
    const previewEl = document.getElementById("smartFoodPreview");
    if (!text) {
        window.lastOfflineParsedFoodMeta = null;
        if (previewEl) {
            previewEl.style.display = "none";
            previewEl.innerHTML = "";
        }
        return null;
    }
    const parsed = OfflineFoodParser.parseMealText(text);
    if (parsed.count > 0) {
        const cleanTitle = parsed.items.length === 1
            ? `${parsed.items[0].name} [${parsed.items[0].grams}г]`
            : text.replace(/\s+/g, " ").substring(0, 60);
        document.getElementById("foodName").value = cleanTitle;
        document.getElementById("foodB").value = Math.round(parsed.totalB);
        document.getElementById("foodF").value = Math.round(parsed.totalF);
        document.getElementById("foodU").value = Math.round(parsed.totalU);
        document.getElementById("foodKcal").value = Math.round(parsed.totalK);
        const potDeductions = parsed.items
            .filter(it => it.potType && it.grams > 0)
            .map(it => ({ potType: it.potType, grams: it.grams }));
        window.lastOfflineParsedFoodMeta = {
            source: "offline_parser",
            gramsEst: parsed.totalGrams,
            potDeductions
        };
        if (previewEl) {
            const rowsHtml = parsed.items.map(it => {
                const potTag = it.potType
                    ? ` <span class="badge-pill" style="border-color:var(--success); color:var(--success);">🫕 кастрюля (${it.potType === "green" ? "3л" : "2л"})</span>`
                    : "";
                return `<div>• <b>${escapeHtml(it.name)}</b> — ${it.grams}г · <b>${it.k} ккал</b> (Б${Math.round(it.b)} Ж${Math.round(it.f)} У${Math.round(it.u)})${potTag}</div>`;
            }).join("");
            previewEl.style.display = "block";
            previewEl.innerHTML = `
                <div class="font-bold text-success mb-1">✅ Разобрано (0 токенов): ${parsed.count} поз.</div>
                <div class="flex-col gap-1 mb-1">${rowsHtml}</div>
                <div>ИТОГО: <b>${Math.round(parsed.totalGrams)}г</b> · <b>${Math.round(parsed.totalK)} ккал</b> (Б:${Math.round(parsed.totalB)}г Ж:${Math.round(parsed.totalF)}г У:${Math.round(parsed.totalU)}г)</div>
            `;
        }
        return parsed;
    } else {
        window.lastOfflineParsedFoodMeta = null;
        if (previewEl) {
            previewEl.style.display = "block";
            previewEl.innerHTML = `<span class="text-muted">❓ Оффлайн пока не узнал продукты — напиши проще (напр. «два банана, 4 яйца, компот, два черпака каши» или «батон 40г сырок 45г»).</span>`;
        }
        return parsed;
    }
};

window.saveSmartFoodDirect = () => {
    if (!window.assertVaultUnlocked()) return;
    const text = (document.getElementById("smartFoodInput")?.value || "").trim();
    if (!text) return showToast("Напиши или надиктуй что съел!");
    const parsed = window.autoParseFood();
    if (!parsed || parsed.count <= 0) {
        return showToast("❓ Не распознано — проверь текст или нажми на продукт ниже");
    }
    if (window.saveHybridFood) {
        window.saveHybridFood();
    }
};

window.clearSmartFoodInput = () => {
    const inp = document.getElementById("smartFoodInput");
    if (inp) inp.value = "";
    window.lastOfflineParsedFoodMeta = null;
    const previewEl = document.getElementById("smartFoodPreview");
    if (previewEl) {
        previewEl.style.display = "none";
        previewEl.innerHTML = "";
    }
};

// --- Quick Single-Food Search & Dual-Unit (г / шт) Calculator ---
let selectedQuickFoodKey = "";

function getQuickFoodEntryMap() {
    const map = {};
    ["green", "white"].forEach(t => {
        const pot = AppState.activePots && AppState.activePots[t];
        if (pot && Number(pot.remainingWeight) > 0) {
            const key = `${t === "green" ? "🟢" : "🌼"} ${pot.name}`;
            map[key] = {
                b: pot.b100,
                f: pot.f100,
                u: pot.u100,
                k: pot.k100,
                pieceGrams: 300,
                potType: t,
                remainingWeight: pot.remainingWeight,
                aliases: [t === "green" ? "зеленая кастрюля" : "белая кастрюля", ...(pot.searchAliases || [])]
            };
        }
    });
    const base = window.getPotIngredients(false);
    Object.keys(base).forEach(k => {
        if (!base[k]?.dryGrain) map[k] = base[k];
    });
    Object.keys(base).forEach(k => {
        if (!map[k]) map[k] = base[k];
    });
    return map;
}

window.renderQuickFoodUnitChips = (item = null) => {
    const box = document.getElementById("quickFoodUnitChips");
    if (!box) return;
    if (!item) {
        box.innerHTML = "";
        return;
    }
    const unitSel = document.getElementById("quickFoodUnitSelect");
    const unit = unitSel?.value || "g";
    const pieceG = Number(item.pieceGrams) || 100;
    if (unit === "pcs") {
        box.innerHTML = [1, 2, 3, 4].map(cnt => {
            const gEq = Math.round(cnt * pieceG);
            return `<button type="button" class="preset-chip" onclick="setQuickFoodQtyPreset(${cnt}, 'pcs')">${cnt} шт (~${gEq}г)</button>`;
        }).join("");
    } else {
        const vals = item.potType ? [150, 250, 300, 400] : [50, 100, 150, 200];
        if (pieceG && !vals.includes(pieceG) && pieceG >= 15 && pieceG <= 350) {
            vals.unshift(pieceG);
        }
        const uniq = vals.slice(0, 4);
        box.innerHTML = uniq.map(g =>
            `<button type="button" class="preset-chip" onclick="setQuickFoodQtyPreset(${g}, 'g')">${g}г</button>`
        ).join("");
    }
};

window.setQuickFoodQtyPreset = (qty, unit) => {
    const gEl = document.getElementById("quickFoodGramsInput");
    const uEl = document.getElementById("quickFoodUnitSelect");
    if (uEl && unit) uEl.value = unit;
    if (gEl) gEl.value = String(qty);
    window.recalcQuickFoodPreview(true);
};

window.onQuickFoodUnitChanged = (newUnit) => {
    const catalog = getQuickFoodEntryMap();
    const item = selectedQuickFoodKey ? catalog[selectedQuickFoodKey] : null;
    const gEl = document.getElementById("quickFoodGramsInput");
    if (item && gEl) {
        const pieceG = Number(item.pieceGrams) || 100;
        const cur = parseFloat(gEl.value);
        if (newUnit === "pcs") {
            const nextQty = (!isNaN(cur) && cur > 10) ? Math.max(1, Math.round((cur / pieceG) * 2) / 2) : 1;
            gEl.value = String(nextQty);
            gEl.placeholder = "Штук";
        } else {
            const nextG = (!isNaN(cur) && cur > 0 && cur <= 15) ? Math.round(cur * pieceG) : pieceG;
            gEl.value = String(nextG);
            gEl.placeholder = "Грамм";
        }
    }
    window.renderQuickFoodUnitChips(item);
    window.recalcQuickFoodPreview(true);
};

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
        if (!qRaw && item.dryGrain) return false;
        if (!qRaw) return true;
        const hay = [k, ...(item.aliases || [])].join(" ").toLowerCase().replace(/ё/g, "е");
        return qRaw.split(/\s+/).every(tok => hay.includes(tok));
    });

    const sorted = keys.sort((a, b) => {
        const ia = catalog[a], ib = catalog[b];
        if (Boolean(ia.potType) !== Boolean(ib.potType)) return ia.potType ? -1 : 1;
        return a.localeCompare(b, "ru");
    }).slice(0, 18);

    if (sorted.length === 0) {
        listBox.innerHTML = `<div class="text-xs text-muted p-2">Ничего не найдено. Добавь свой продукт через «⚙️ Свой продукт» в Кастрюле или вбей КБЖУ ниже.</div>`;
        return;
    }

    listBox.innerHTML = sorted.map(k => {
        const d = catalog[k];
        const isSel = selectedQuickFoodKey === k;
        const label = k.charAt(0).toUpperCase() + k.slice(1);
        const unitHint = d.potType
            ? ` · ост. ${d.remainingWeight}г`
            : (d.pieceGrams ? ` · ${d.alwaysPieces ? "1 шт" : "порц"} ~${d.pieceGrams}г` : "");
        const stateTag = d.dryGrain
            ? `<span class="badge-pill" style="border-color:rgba(245,158,11,0.65); color:#f59e0b; font-size:10px;">сухая крупа</span>`
            : (d.cookedOnly ? `<span class="badge-pill" style="border-color:rgba(16,185,129,0.5); color:#34d399; font-size:10px;">готовая</span>` : "");
        return `
            <button type="button" class="city-result-item" style="height:auto; min-height:54px; padding:9px 10px; align-items:flex-start; ${isSel ? "border-color:var(--primary); background:rgba(187,134,252,0.16);" : ""}" data-food-key="${escapeHtml(k)}">
                <div style="flex:1; min-width:0; line-height:1.35;">
                    <div class="text-xs font-bold flex align-center gap-1 flex-wrap" style="line-height:1.35; word-break:normal; overflow-wrap:break-word;"><span>${escapeHtml(label)}</span>${stateTag}</div>
                    <div class="text-xs text-muted" style="line-height:1.35; margin-top:2px; word-break:normal; overflow-wrap:break-word;">${Math.round(d.k)} ккал/100г · Б${d.b.toFixed ? d.b.toFixed(1) : d.b} Ж${d.f.toFixed ? d.f.toFixed(1) : d.f} У${d.u.toFixed ? d.u.toFixed(1) : d.u}${escapeHtml(unitHint)}</div>
                </div>
                <span class="badge-pill" style="flex-shrink:0; align-self:center;">${isSel ? "✓" : "+"}</span>
            </button>
        `;
    }).join("");
    if (!listBox.dataset.boundQuickFood) {
        listBox.dataset.boundQuickFood = "1";
        listBox.addEventListener("click", (e) => {
            const btn = e.target.closest("[data-food-key]");
            if (btn) window.selectQuickFoodProduct(btn.dataset.foodKey || "");
        });
    }
};

window.selectQuickFoodProduct = (key) => {
    const catalog = getQuickFoodEntryMap();
    if (!catalog[key]) return;
    selectedQuickFoodKey = key;
    const item = catalog[key];
    const gramsEl = document.getElementById("quickFoodGramsInput");
    const unitSel = document.getElementById("quickFoodUnitSelect");
    const preferPcs = Boolean(item.alwaysPieces);
    if (unitSel) unitSel.value = preferPcs ? "pcs" : "g";
    if (gramsEl) {
        gramsEl.value = preferPcs ? "1" : String(item.pieceGrams || 100);
        gramsEl.placeholder = preferPcs ? "Штук" : "Грамм";
    }
    window.renderQuickFoodCatalog();
    window.renderQuickFoodUnitChips(item);
    window.recalcQuickFoodPreview(true);
};

window.recalcQuickFoodPreview = (syncFormInputs = true) => {
    const prevEl = document.getElementById("quickFoodCalcPreview");
    const gramsEl = document.getElementById("quickFoodGramsInput");
    const unitSel = document.getElementById("quickFoodUnitSelect");
    const catalog = getQuickFoodEntryMap();
    const item = selectedQuickFoodKey ? catalog[selectedQuickFoodKey] : null;
    if (!item) {
        if (prevEl) prevEl.innerText = "Выбери продукт выше и укажи граммы или штуки.";
        return null;
    }
    const unit = unitSel?.value || (item.alwaysPieces ? "pcs" : "g");
    const pieceG = Number(item.pieceGrams) || 100;
    const rawQty = parseFloat(gramsEl?.value);
    const qty = (!isNaN(rawQty) && rawQty > 0) ? Math.min(5000, rawQty) : (unit === "pcs" ? 1 : pieceG);
    const g = Math.max(1, Math.min(10000, unit === "pcs" ? qty * pieceG : qty));
    const factor = g / 100;
    const b = Math.round(item.b * factor);
    const f = Math.round(item.f * factor);
    const u = Math.round(item.u * factor);
    const k = Math.round(item.k * factor);
    const qtyTag = unit === "pcs"
        ? `${Number.isInteger(qty) ? qty : qty.toFixed(1)} шт · ~${Math.round(g)}г`
        : `${Math.round(g)}г`;
    const baseLabel = selectedQuickFoodKey.charAt(0).toUpperCase() + selectedQuickFoodKey.slice(1);
    const title = `${baseLabel} (${qtyTag})`;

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
        window.lastOfflineParsedFoodMeta = item.potType
            ? { source: "quick_food", potType: item.potType, gramsEst: Math.round(g) }
            : { source: "quick_food", gramsEst: Math.round(g) };
    }
    return {
        name: title,
        b,
        f,
        u,
        kcal: k,
        extraMeta: item.potType ? { source: "quick_food", potType: item.potType, gramsEst: Math.round(g) } : { source: "quick_food", gramsEst: Math.round(g) }
    };
};

window.addQuickFoodToLog = () => {
    const calc = window.recalcQuickFoodPreview(false);
    if (!calc) return showToast("Сначала выбери продукт из поиска!");
    if (!window.commitFoodEntry) return;
    const ok = window.commitFoodEntry(calc);
    if (!ok) return;
    selectedQuickFoodKey = "";
    window.lastOfflineParsedFoodMeta = null;
    const sEl = document.getElementById("quickFoodSearchInput");
    const gEl = document.getElementById("quickFoodGramsInput");
    if (sEl) sEl.value = "";
    if (gEl) gEl.value = "";
    window.renderQuickFoodUnitChips(null);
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
    recognition.lang = (window.TankI18n && window.TankI18n.getSpeechLocale)
        ? window.TankI18n.getSpeechLocale()
        : "ru-RU";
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
        if (window.openAccordionsForElement) window.openAccordionsForElement(el);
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

window.startVoicePhotoFollowUp = () => {
    launchUnifiedVoiceInput("Надиктуй уточнение к блюду (масло, соус, вес, половина порции)...", {
        inputId: "photoFollowUpInput",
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

window.startVoiceDailyComment = () => {
    launchUnifiedVoiceInput("Надиктуй, что уже сделал сегодня (во сколько встал, упражнения, коллаген)...", {
        inputId: "dailyUserCommentInput",
        append: true,
        onAfter: () => { if (window.saveDailyCommentUI) window.saveDailyCommentUI(true); }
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
    if (window.hasAnyConfiguredAiRoute && window.hasAnyConfiguredAiRoute("vision")) {
        return true;
    }
    const keys = AppState.apiKeys || {};
    const fallbackOk = Boolean(
        keys.hasVisionKey || keys.hasTrainerKey || (keys.visionKey || "").trim() || (keys.trainerKey || "").trim() ||
        (keys.visionCustomUrl && keys.visionCustomModel) ||
        (keys.trainerCustomUrl && keys.trainerCustomModel && !String(keys.trainerCustomUrl).toLowerCase().includes("api.groq.com"))
    );
    if (!fallbackOk) {
        showToast("🔑 Сначала настрой Gemini ключ, OpenAI-резерв или Пул AI в ⚙️ Настройки!");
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

// --- Pot Builder (Мега-Варка) 4-Step Porridge Constructor with Dual Units (г/шт) & Smart Auto-Naming ---
let currentPotType = "";
let currentPotDishType = "meat";
let currentPotGrainKey = "гречка сухая";
let currentPotGrainGrams = "";
let currentPotRows = [];
let potRowCounter = 0;
let potIngredientFilter = "";
let potCustomNameDraft = "";
let potRowsTouched = false;

const POT_DISH_TYPES = [
    { id: "meat", label: "🍖 Мясная каша / блюдо" },
    { id: "milk", label: "🥛 Молочная каша / сладкая" },
    { id: "water", label: "🌾 На воде / Постная" },
    { id: "custom", label: "🍲 Свой вариант" }
];

function resolvePotRowGrams(row, item) {
    const q = parseFloat(row?.grams);
    if (isNaN(q) || q <= 0) return 0;
    if (row?.unit === "pcs") {
        const pg = Number(item?.pieceGrams) || 100;
        return q * pg;
    }
    return q;
}

function defaultPotUnitForKey(key, ingredientsMap) {
    const item = key ? ingredientsMap[key] : null;
    return item?.alwaysPieces ? "pcs" : "g";
}

function buildStarterExtrasForDishType(dishType, ingredients) {
    const pick = (k) => ({
        id: potRowCounter++,
        ingredientKey: k,
        grams: "",
        unit: defaultPotUnitForKey(k, ingredients)
    });
    if (dishType === "meat") return [pick("курица"), pick("грибы"), pick("овощи")];
    if (dishType === "milk") return [pick("молоко"), pick("изюм"), pick("банан")];
    if (dishType === "water") return [pick("грибы"), pick("лук репчатый"), pick("масло")];
    return [pick("курица"), pick("грибы")];
}

function collectAllPotEntries(ingredients) {
    const entries = [];
    const mappedGrain = LEGACY_POT_DRY_MAP[currentPotGrainKey] || currentPotGrainKey;
    const grainData = mappedGrain ? ingredients[mappedGrain] : null;
    const grainG = parseFloat(currentPotGrainGrams);
    if (grainData && !isNaN(grainG) && grainG > 0) {
        entries.push({
            key: mappedGrain,
            grams: grainG,
            unit: "g",
            isGrain: true,
            b: (grainData.b * grainG) / 100,
            f: (grainData.f * grainG) / 100,
            u: (grainData.u * grainG) / 100,
            k: (grainData.k * grainG) / 100
        });
    }
    currentPotRows.forEach(row => {
        const resolvedKey = LEGACY_POT_DRY_MAP[row.ingredientKey] || row.ingredientKey;
        const data = resolvedKey ? ingredients[resolvedKey] : null;
        const g = resolvePotRowGrams(row, data);
        if (data && g > 0) {
            entries.push({
                key: resolvedKey,
                grams: g,
                unit: row.unit || "g",
                isGrain: Boolean(data.dryGrain),
                b: (data.b * g) / 100,
                f: (data.f * g) / 100,
                u: (data.u * g) / 100,
                k: (data.k * g) / 100
            });
        }
    });
    return entries;
}

function detectSmartPotDishName(usedEntries, potType, customTitle = "", dishType = "custom") {
    const potTag = potType === "green" ? "Зелёная 3л" : "Белая 2л";
    const cleanCustom = String(customTitle || "").trim();
    if (cleanCustom) {
        return {
            name: `${cleanCustom} · ${potTag}`,
            ingredientsSummary: usedEntries.map(e => `${e.key} (${Math.round(e.grams)}г)`).join(", "),
            aliases: [cleanCustom.toLowerCase(), ...usedEntries.map(e => e.key.toLowerCase())]
        };
    }

    const joined = usedEntries.map(e => e.key.toLowerCase()).join(" ");
    const hasMeat = /(куриц|бедро|свинин|говядин|язык|печен|индейк|мяс|фарш|рыб|скумбр|тунец|сосис|сало|колбас|ветчин)/i.test(joined);
    const hasDairy = /(молок|кефир|ряженк|йогурт|сметан|творог|сливк)/i.test(joined);
    const hasSweet = /(банан|яблок|груш|изюм|мед|мёд|ягод|клубник|шоколад|сахар)/i.test(joined);
    const hasGrain = usedEntries.some(e => e.isGrain) || /(овсян|греч|рис|пшен|перлов|манк|горох|чечевиц|макарон|картоф)/i.test(joined);

    let category = "Блюдо";
    if (hasMeat && !hasDairy) {
        category = hasGrain ? "Мясная каша" : "Мясное блюдо";
    } else if (hasDairy && !hasMeat) {
        category = hasGrain ? "Молочная каша" : "Молочное блюдо";
    } else if (hasMeat && hasDairy) {
        category = hasGrain ? "Мясная каша" : "Мясное блюдо";
    } else if (hasSweet) {
        category = hasGrain ? "Сладкая каша" : "Сладкое блюдо";
    } else if (dishType === "water") {
        category = hasGrain ? "Каша на воде" : "Блюдо на воде";
    } else if (hasGrain) {
        category = "Каша";
    }

    const shortIng = (k) => {
        const cleaned = k.replace(/\s*\([^)]*\)/g, "").replace(/\s+сух[а-яё]*/gi, "").trim();
        return cleaned.charAt(0).toUpperCase() + cleaned.slice(1);
    };
    const topNames = usedEntries
        .slice()
        .sort((a, b) => (b.isGrain ? 1 : 0) - (a.isGrain ? 1 : 0) || b.grams - a.grams)
        .slice(0, 2)
        .map(e => shortIng(e.key));
    const core = topNames.length > 0 ? topNames.join(", ") : "Своя";

    return {
        name: `${category} (${core}) · ${potTag}`,
        ingredientsSummary: usedEntries.map(e => `${e.key} (${Math.round(e.grams)}г)`).join(", "),
        aliases: [
            category.toLowerCase(),
            `${category.toLowerCase()} ${topNames.join(" ").toLowerCase()}`.trim()
        ]
    };
}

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
        else if (action === "eat-pot-preset") window.eatActivePotAmount(type, Number(btn.dataset.potGrams) || 0);
        else if (action === "new-pot") window.startNewPot(type);
        else if (action === "load-recipe") window.loadPotRecipe(type);
        else if (action === "save-recipe") window.savePotRecipe(type);
        else if (action === "remove-row") window.removePotRow(safeParseInt(btn.dataset.rowId, -1));
        else if (action === "add-row") window.addPotRow();
        else if (action === "quick-add-pot-ing") window.quickAddPotIngredient(btn.dataset.ingKey || "");
        else if (action === "set-grain-grams") window.setPotGrainGramsPreset(btn.dataset.grams || "");
        else if (action === "open-custom-ing") window.openCustomIngredientModal();
        else if (action === "apply-tare") window.applyTareToGross();
        else if (action === "calc-pot") window.calcPot();
    });

    container.addEventListener("change", (e) => {
        if (e.target && e.target.id === "potDishTypeSelect") {
            currentPotDishType = e.target.value || "custom";
            const ingredients = window.getPotIngredients(true);
            if (!potRowsTouched && !currentPotRows.some(r => parseFloat(r.grams) > 0)) {
                currentPotRows = buildStarterExtrasForDishType(currentPotDishType, ingredients);
                window.renderPotRowsOnly();
            }
            window.renderPotQuickPickChips();
            window.updatePotLivePreview();
            return;
        }
        if (e.target && e.target.id === "potGrainSelect") {
            currentPotGrainKey = e.target.value || "";
            const gInp = document.getElementById("potGrainGramsInput");
            if (gInp) gInp.disabled = !currentPotGrainKey;
            window.updatePotLivePreview();
            return;
        }
        const sel = e.target.closest("[data-row-field='ingredientKey']");
        if (sel) {
            const rowId = safeParseInt(sel.dataset.rowId, -1);
            const key = sel.value;
            const ingredients = window.getPotIngredients(true);
            potRowsTouched = true;
            window.updatePotRow(rowId, "ingredientKey", key);
            window.updatePotRow(rowId, "unit", defaultPotUnitForKey(key, ingredients));
            window.renderPotRowsOnly();
            window.updatePotLivePreview();
            return;
        }
        const unitSel = e.target.closest("[data-row-field='unit']");
        if (unitSel) {
            const rowId = safeParseInt(unitSel.dataset.rowId, -1);
            const row = currentPotRows.find(r => r.id === rowId);
            const ingredients = window.getPotIngredients(true);
            const item = row?.ingredientKey ? ingredients[row.ingredientKey] : null;
            const pieceG = Number(item?.pieceGrams) || 100;
            const curVal = parseFloat(row?.grams);
            const newU = unitSel.value;
            potRowsTouched = true;
            if (row && !isNaN(curVal) && curVal > 0 && row.unit !== newU) {
                row.grams = newU === "pcs"
                    ? String(Math.max(0.5, Math.round((curVal / pieceG) * 2) / 2))
                    : String(Math.round(curVal * pieceG));
            }
            window.updatePotRow(rowId, "unit", newU);
            window.renderPotRowsOnly();
            window.updatePotLivePreview();
            return;
        }
        const tareInp = e.target.closest("#potTareWeight");
        if (tareInp) {
            window.updatePotTare(currentPotType, tareInp.value);
        }
    });

    container.addEventListener("input", (e) => {
        if (e.target && e.target.id === "potGrainGramsInput") {
            currentPotGrainGrams = e.target.value || "";
            window.updatePotLivePreview();
            return;
        }
        const gInp = e.target.closest("[data-row-field='grams']");
        if (gInp) {
            potRowsTouched = true;
            window.updatePotRow(safeParseInt(gInp.dataset.rowId, -1), "grams", gInp.value);
            window.updatePotLivePreview();
            return;
        }
        if (e.target && e.target.id === "potCustomNameInput") {
            potCustomNameDraft = e.target.value || "";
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

window.setPotGrainGramsPreset = (gramsStr) => {
    if (!currentPotGrainKey) {
        currentPotGrainKey = currentPotType === "green" ? "гречка сухая" : "овсянка сухая";
        const gSel = document.getElementById("potGrainSelect");
        if (gSel) gSel.value = currentPotGrainKey;
    }
    currentPotGrainGrams = String(gramsStr || "");
    const inp = document.getElementById("potGrainGramsInput");
    if (inp) {
        inp.disabled = false;
        inp.value = currentPotGrainGrams;
    }
    window.updatePotLivePreview();
};

window.renderActivePotsQuickBar = () => {
    const bar = document.getElementById("activePotsQuickBar");
    if (!bar) return;
    const pots = AppState.activePots || {};
    const activeTypes = ["green", "white"].filter(t => pots[t] && Number(pots[t].remainingWeight) > 0);
    if (activeTypes.length === 0) {
        bar.innerHTML = `
            <div class="pot-quick-card text-xs text-muted" style="border-style:dashed; line-height:1.4;">
                <div class="font-bold text-primary mb-1">🍲 Кастрюли сейчас пусты</div>
                Жми <b>«🟢 Зеленая (3л)»</b> или <b>«🌼 Белая (2л)»</b> выше → вбей сухую крупу/мясо и итоговый вес готовой кастрюли. Появятся быстрые кнопки порций <b>+200г / +300г / +400г</b>, а остаток будет вычитаться сам (даже из чата с Викой!).
            </div>
        `;
        return;
    }

    bar.innerHTML = activeTypes.map(t => {
        const pot = pots[t];
        const rem = Math.round(Number(pot.remainingWeight) || 0);
        const tot = Math.round(Number(pot.totalWeight) || rem);
        const borderCol = t === "green" ? "#2ecc71" : "#f1c40f";
        const badgeIcon = t === "green" ? "🟢" : "🌼";
        const presets = [200, 300, 400].filter(g => g <= rem);
        if (rem > 0 && rem < 200) presets.push(rem);

        const dryWarn = isLikelyDryWeightCookedPot(pot);
        const btnsHtml = presets.map(g => {
            const kEst = Math.round(((pot.k100 || 0) * g) / 100);
            if (dryWarn) {
                const lbl = (g === rem && g < 200) ? `⚠ +Остаток ${g}г (сух.!)` : `⚠ +${g}г (${kEst} ккал? Сухая!)`;
                return `<button type="button" class="preset-chip" style="border-color:var(--warning); color:var(--warning);" data-eat-pot-type="${escapeHtml(t)}" data-eat-pot-grams="${g}">${escapeHtml(lbl)}</button>`;
            }
            const lbl = (g === rem && g < 200) ? `+Остаток ${g}г` : `+${g}г (${kEst}ккал)`;
            return `<button type="button" class="preset-chip" data-eat-pot-type="${escapeHtml(t)}" data-eat-pot-grams="${g}">${escapeHtml(lbl)}</button>`;
        }).join("");

        const safeCookedGrams = presets[0] || Math.min(200, rem);
        const safeCookedKcal = Math.round((((pot.k100 || 0) / 3) * safeCookedGrams) / 100);
        const dryWarnHtml = dryWarn
            ? `<div class="text-xs text-warning mt-1 mb-1">⚠️ Похоже на сухую крупу (${Math.round(pot.k100)} ккал/100г без воды). <button type="button" class="preset-chip" style="border-color:var(--success); color:var(--success); font-weight:700;" data-recalc-pot-type="${escapeHtml(t)}">Добавить как варёную (~${safeCookedKcal} ккал за ${safeCookedGrams}г, ÷3)</button></div>`
            : "";

        return `
            <div class="pot-quick-card" style="border-color:${borderCol};">
                <div class="flex justify-between align-center gap-2 mb-1">
                    <span class="text-xs font-bold" style="color:${borderCol}; flex:1; min-width:0; overflow-wrap:anywhere; line-height:1.3;">${badgeIcon} ${escapeHtml(pot.name)}</span>
                    <span class="badge-pill" style="flex-shrink:0; white-space:nowrap;">${rem} / ${tot} г</span>
                </div>
                <div class="text-xs text-muted mb-1">На 100г (${dryWarn ? "проверь вес!" : "готовая"}): <b>${Math.round(pot.k100 || 0)} ккал</b> · Б${(pot.b100 || 0).toFixed(1)} Ж${(pot.f100 || 0).toFixed(1)} У${(pot.u100 || 0).toFixed(1)}</div>
                ${dryWarnHtml}
                <div class="flex justify-between align-center gap-1 flex-wrap">
                    <div class="preset-chip-row" style="flex:1;">${btnsHtml}</div>
                    <button type="button" class="btn btn-outline btn-sm" style="width:auto; min-width:48px; min-height:48px; padding:4px 10px;" data-open-pot-type="${escapeHtml(t)}">Откр.</button>
                </div>
            </div>
        `;
    }).join("");
    if (!bar.dataset.boundQuickBar) {
        bar.dataset.boundQuickBar = "1";
        bar.addEventListener("click", (e) => {
            const eatBtn = e.target.closest("[data-eat-pot-type]");
            if (eatBtn) {
                window.eatActivePotAmount(eatBtn.dataset.eatPotType || "", Number(eatBtn.dataset.eatPotGrams) || 0);
                return;
            }
            const recalcBtn = e.target.closest("[data-recalc-pot-type]");
            if (recalcBtn) {
                window.recalcActivePotAsCooked(recalcBtn.dataset.recalcPotType || "");
                return;
            }
            const openBtn = e.target.closest("[data-open-pot-type]");
            if (openBtn) {
                window.openPotModal(openBtn.dataset.openPotType || "green");
            }
        });
    }
};

window.syncPotConstructorToggleBtn = () => {
    const btn = document.getElementById("btnTogglePotConstructor");
    const box = document.getElementById("potCalculator");
    if (!btn || !box) return;
    const opened = box.style.display !== "none" && box.innerHTML.trim().length > 0;
    btn.textContent = opened ? "🔼 Свернуть конструктор кастрюли" : "🍲 Конструктор ингредиентов / списать граммы";
};

window.toggleActivePotConstructorUI = () => {
    bindPotEvents();
    const container = document.getElementById("potCalculator");
    if (!container) return;
    if (container.style.display === "block" && container.innerHTML.trim().length > 0) {
        container.style.display = "none";
        window.syncPotConstructorToggleBtn();
        return;
    }
    const targetType = (AppState.activePots?.green && Number(AppState.activePots.green.remainingWeight) > 0)
        ? "green"
        : ((AppState.activePots?.white && Number(AppState.activePots.white.remainingWeight) > 0)
            ? "white"
            : (currentPotType || "green"));
    window.openPotModal(targetType);
};

window.openPotModal = (type) => {
    bindPotEvents();
    currentPotType = type;
    const container = document.getElementById("potCalculator");
    container.style.display = "block";
    if (AppState.activePots && AppState.activePots[type] && Number(AppState.activePots[type].remainingWeight) > 0) {
        window.renderActivePot(type);
    } else {
        window.startNewPot(type);
    }
    window.syncPotConstructorToggleBtn();
};

window.renderActivePot = (type) => {
    bindPotEvents();
    const container = document.getElementById("potCalculator");
    const pot = AppState.activePots[type];
    if (!pot || Number(pot.remainingWeight) <= 0) return window.startNewPot(type);

    const rem = Math.round(Number(pot.remainingWeight) || 0);
    const quickBtns = [200, 300, 400].filter(g => g <= rem).map(g =>
        `<button type="button" class="preset-chip" data-action="eat-pot-preset" data-pot-type="${escapeHtml(type)}" data-pot-grams="${g}">+${g}г</button>`
    ).join("");

    const dryWarn = isLikelyDryWeightCookedPot(pot);
    const dryWarnBlock = dryWarn
        ? `<div class="card bg-dark text-xs text-warning mb-2" style="padding:8px; border-color:var(--warning);">⚠️ Похоже, кастрюля сохранена по весу <b>сухой крупы</b> (${Math.round(pot.k100)} ккал/100г). Для готовой каши нажми:<br><button type="button" class="btn btn-outline btn-sm mt-1" style="border-color:var(--warning); color:var(--warning);" onclick="recalcActivePotAsCooked('${escapeHtml(type)}')">🔧 Пересчитать как варёную (×3 вес, ÷3 ккал)</button></div>`
        : "";

    container.innerHTML = `
        <h4 class="${type === "green" ? "text-success" : "text-warning"} mb-1 text-center">
            ${type === "green" ? "🟢 Зеленая (3л)" : "🌼 Белая (2л)"} — Активная!
        </h4>
        <div class="card" style="border-color:${type === "green" ? "#2ecc71" : "#f1c40f"};">
            <p class="font-bold mb-1">${escapeHtml(pot.name)}</p>
            <p class="text-sm mb-1">Осталось: <span class="text-primary font-bold">${pot.remainingWeight}</span> г (из ${pot.totalWeight} г)</p>
            <p class="text-xs text-muted mb-2">На 100г (готовая): ${Math.round(pot.k100)} ккал | Б:${pot.b100.toFixed(1)} Ж:${pot.f100.toFixed(1)} У:${pot.u100.toFixed(1)}</p>
            ${dryWarnBlock}
            ${pot.ingredientsSummary ? `<p class="text-xs text-muted mb-2">Состав: ${escapeHtml(pot.ingredientsSummary)}</p>` : ""}
            <hr class="border-gray">
            <p class="text-xs mb-1 font-bold">Сколько грамм ты сейчас съел?</p>
            ${quickBtns ? `<div class="preset-chip-row mb-2">${quickBtns}</div>` : ""}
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
    potCustomNameDraft = "";
    potRowsTouched = false;
    potRowCounter = 0;
    const ingredients = window.getPotIngredients(true);
    currentPotDishType = type === "green" ? "meat" : "milk";
    currentPotGrainKey = type === "green" ? "гречка сухая" : "овсянка сухая";
    currentPotGrainGrams = "";
    currentPotRows = buildStarterExtrasForDishType(currentPotDishType, ingredients);
    window.renderPotBuilder();
};

window.addPotRow = (defaultKey = "", defaultGrams = "") => {
    const ingredients = window.getPotIngredients(true);
    potRowsTouched = true;
    currentPotRows.push({
        id: potRowCounter++,
        ingredientKey: defaultKey,
        grams: defaultGrams,
        unit: defaultPotUnitForKey(defaultKey, ingredients)
    });
    window.renderPotRowsOnly();
    window.updatePotLivePreview();
};

window.quickAddPotIngredient = (key) => {
    if (!key) return;
    const ingredients = window.getPotIngredients(true);
    if (ingredients[key]?.dryGrain) {
        currentPotGrainKey = key;
        const gSel = document.getElementById("potGrainSelect");
        const gInp = document.getElementById("potGrainGramsInput");
        if (gSel) gSel.value = key;
        if (gInp) {
            if (window.openAccordionsForElement) window.openAccordionsForElement(gInp);
            gInp.disabled = false;
            gInp.focus();
        }
        window.updatePotLivePreview();
        showToast(`🌾 Выбрана крупа: ${key}`);
        return;
    }
    potRowsTouched = true;
    const unit = defaultPotUnitForKey(key, ingredients);
    const emptyRow = currentPotRows.find(r => !r.ingredientKey);
    if (emptyRow) {
        emptyRow.ingredientKey = key;
        emptyRow.unit = unit;
    } else {
        currentPotRows.push({ id: potRowCounter++, ingredientKey: key, grams: "", unit });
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
    potRowsTouched = true;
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
    const allKeys = Object.keys(ingredients)
        .filter(k => k === selectedKey || !ingredients[k]?.dryGrain || Boolean(q))
        .sort((a, b) => a.localeCompare(b, "ru"));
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
    const presetByType = {
        meat: ["грибы", "курица", "свинина (мякоть)", "говядина", "индейка", "фарш (свино-говяжий)", "лук репчатый", "морковь", "овощи", "масло"],
        milk: ["молоко", "сливки 10%", "банан", "ягоды / клубника", "изюм", "творог", "яйцо", "мёд", "масло"],
        water: ["грибы", "лук репчатый", "морковь", "овощи", "сосиска", "курица", "масло", "изюм", "банан"],
        custom: ["грибы", "курица", "свинина (мякоть)", "молоко", "яйцо", "банан", "творог", "сыр", "овощи", "масло"]
    };
    const showList = potIngredientFilter.trim()
        ? keys.slice(0, 12)
        : (presetByType[currentPotDishType] || presetByType.custom).filter(k => ingredients[k]);
    if (showList.length === 0) {
        box.innerHTML = `<span class="text-xs text-muted">Не найдено в базе кастрюли</span>`;
        return;
    }
    box.innerHTML = showList.map(k => {
        const label = k.charAt(0).toUpperCase() + k.slice(1);
        const unitTag = ingredients[k]?.alwaysPieces ? " (шт)" : "";
        return `<button type="button" class="preset-chip" data-action="quick-add-pot-ing" data-ing-key="${escapeHtml(k)}">+ ${escapeHtml(label)}${unitTag}</button>`;
    }).join("");
};

window.renderPotRowsOnly = () => {
    const wrap = document.getElementById("potBuilderRowsWrap");
    if (!wrap) return;
    const ingredients = window.getPotIngredients(true);
    if (currentPotRows.length === 0) {
        wrap.innerHTML = `<div class="text-xs text-muted text-center" style="padding:4px 0;">Доп. ингредиенты не добавлены — нажми «+ Ингредиент» или выбери чипсы выше.</div>`;
        return;
    }
    wrap.innerHTML = currentPotRows.map(row => {
        const mappedSelected = LEGACY_POT_DRY_MAP[row.ingredientKey] || row.ingredientKey;
        row.ingredientKey = mappedSelected;
        const item = mappedSelected ? ingredients[mappedSelected] : null;
        if (!row.unit) row.unit = defaultPotUnitForKey(mappedSelected, ingredients);
        const unit = row.unit === "pcs" ? "pcs" : "g";
        const pieceG = Number(item?.pieceGrams) || 100;
        const ph = unit === "pcs" ? `шт (~${pieceG}г)` : "г";
        const keys = getFilteredPotIngredientKeys(ingredients, mappedSelected);
        const options = keys.map(k =>
            `<option value="${escapeHtml(k)}" ${mappedSelected === k ? "selected" : ""}>${escapeHtml(k.charAt(0).toUpperCase() + k.slice(1))}</option>`
        ).join("");
        const eqGrams = resolvePotRowGrams(row, item);
        const pcsHint = (unit === "pcs" && eqGrams > 0)
            ? `<span class="text-xs text-muted" style="flex-shrink:0;">≈${Math.round(eqGrams)}г</span>`
            : "";
        return `
            <div class="card bg-dark flex-col gap-1" style="padding:8px;">
                <div class="flex gap-1 align-center">
                    <select style="flex:1; min-width:0;" data-row-id="${row.id}" data-row-field="ingredientKey">
                        <option value="" disabled ${!mappedSelected ? "selected" : ""}>Выбери продукт...</option>
                        ${options}
                    </select>
                    <button type="button" class="btn btn-danger btn-sm compact-icon-btn" data-action="remove-row" data-row-id="${row.id}" aria-label="Удалить ингредиент">✖</button>
                </div>
                <div class="flex gap-1 align-center">
                    <input type="number" step="0.5" min="0" style="flex:1; min-width:0;" placeholder="${escapeHtml(ph)}" value="${escapeHtml(row.grams)}" data-row-id="${row.id}" data-row-field="grams">
                    <select class="pot-unit-select" style="width:74px; flex-shrink:0; padding:6px 4px;" data-row-id="${row.id}" data-row-field="unit">
                        <option value="g" ${unit === "g" ? "selected" : ""}>г</option>
                        <option value="pcs" ${unit === "pcs" ? "selected" : ""}>шт</option>
                    </select>
                    ${pcsHint}
                </div>
            </div>
        `;
    }).join("");
};

window.updatePotLivePreview = () => {
    const box = document.getElementById("potLivePreview");
    if (!box) return;
    const ingredients = window.getPotIngredients(true);
    const usedEntries = collectAllPotEntries(ingredients);
    let b = 0, f = 0, u = 0, k = 0, rawWeight = 0;
    usedEntries.forEach(e => {
        b += e.b;
        f += e.f;
        u += e.u;
        k += e.k;
        rawWeight += e.grams;
    });

    if (rawWeight <= 0) {
        box.innerHTML = `<span class="text-muted">Укажи вес крупы (г) и доп. ингредиенты (в <b>г</b> или <b>шт</b>) — кастрюля посчитает весь котёл и КБЖУ на 100г.</span>`;
        return;
    }
    const netEl = document.getElementById("potNetWeight");
    const netVal = parseFloat(netEl?.value);
    const hasExplicitNet = !isNaN(netVal) && netVal >= 10;
    const est = estimateCookedPotWeight(usedEntries, currentPotDishType);
    const finalW = hasExplicitNet ? netVal : (est.hasDryGrain ? est.weight : rawWeight);
    const autoCookNote = (!hasExplicitNet && est.hasDryGrain)
        ? `<div class="text-warning mt-1">≈ Вес готовой каши не введён — авто-учёт развара (×${(est.weight / Math.max(1, rawWeight)).toFixed(1)}). Взвесь готовую кастрюлю ниже для точности!</div>`
        : "";
    const k100 = Math.round((k / finalW) * 100);
    const b100 = ((b / finalW) * 100).toFixed(1);
    const f100 = ((f / finalW) * 100).toFixed(1);
    const u100 = ((u / finalW) * 100).toFixed(1);
    const customName = document.getElementById("potCustomNameInput")?.value ?? potCustomNameDraft;
    const autoMeta = detectSmartPotDishName(usedEntries, currentPotType, customName, currentPotDishType);
    box.innerHTML = `
        <div class="font-bold text-success mb-1">🍲 Блюдо: ${escapeHtml(autoMeta.name)}</div>
        <div>Сухой/сырой вес: <b>${Math.round(rawWeight)}г</b> · Готовая каша: <b>${hasExplicitNet ? "" : (est.hasDryGrain ? "≈" : "")}${Math.round(finalW)}г</b></div>
        <div class="text-primary">Весь котёл: <b>${Math.round(k)} ккал</b> (Б:${Math.round(b)} Ж:${Math.round(f)} У:${Math.round(u)}) · На 100г готовой: <b>${k100} ккал</b> (Б${b100} Ж${f100} У${u100})</div>
        ${autoCookNote}
    `;
};

window.renderPotBuilder = () => {
    bindPotEvents();
    const container = document.getElementById("potCalculator");
    const ingredients = window.getPotIngredients(true);
    const grainKeys = Object.keys(ingredients)
        .filter(k => ingredients[k]?.dryGrain)
        .sort((a, b) => a.localeCompare(b, "ru"));
    const dishTypeOptions = POT_DISH_TYPES.map(t =>
        `<option value="${t.id}" ${currentPotDishType === t.id ? "selected" : ""}>${t.label}</option>`
    ).join("");
    const grainOptions = grainKeys.map(k =>
        `<option value="${escapeHtml(k)}" ${currentPotGrainKey === k ? "selected" : ""}>${escapeHtml(k.charAt(0).toUpperCase() + k.slice(1))} (${ingredients[k].k} ккал/100г)</option>`
    ).join("");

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

        <div class="card bg-dark flex-col gap-2 mb-2" style="padding:8px 10px; border-color:rgba(0,229,255,0.28);">
            <div class="input-group" style="margin:0;">
                <label class="text-xs font-bold text-primary">1️⃣ Тип каши / блюда</label>
                <select id="potDishTypeSelect">${dishTypeOptions}</select>
            </div>
            <div class="input-group" style="margin:0;">
                <label class="text-xs font-bold text-primary">2️⃣ Крупа (сухая, на 100г)</label>
                <select id="potGrainSelect">
                    <option value="" ${!currentPotGrainKey ? "selected" : ""}>— Без крупы (только доп. ингредиенты) —</option>
                    ${grainOptions}
                </select>
            </div>
            <div class="input-group" style="margin:0;">
                <label class="text-xs font-bold text-primary">3️⃣ Вес сухой крупы (граммы)</label>
                <div class="flex gap-2 align-center flex-wrap">
                    <input type="number" id="potGrainGramsInput" step="5" min="0" value="${escapeHtml(currentPotGrainGrams)}" placeholder="Вес крупы (г), напр. 300" style="flex:1; min-width:120px;" ${!currentPotGrainKey ? "disabled" : ""}>
                    <div class="preset-chip-row">
                        <button type="button" class="preset-chip" data-action="set-grain-grams" data-grams="200">200г</button>
                        <button type="button" class="preset-chip" data-action="set-grain-grams" data-grams="300">300г</button>
                        <button type="button" class="preset-chip" data-action="set-grain-grams" data-grams="400">400г</button>
                    </div>
                </div>
            </div>
        </div>

        <div class="input-group mb-2">
            <label class="text-xs font-bold text-primary">4️⃣ Доп. ингредиенты (мясо, грибы, овощи, молочка — в <b>г</b> или <b>шт</b>)</label>
            <input type="text" id="potIngSearchInput" value="${escapeHtml(potIngredientFilter)}" placeholder="🔍 Поиск: грибы, свинина, курица, банан, молоко...">
        </div>
        <div id="potQuickAddRow" class="preset-chip-row mb-2"></div>
        <div id="potBuilderRowsWrap" class="flex-col gap-2 mb-2"></div>
        <div class="grid-2 gap-2 mb-2">
            <button class="btn btn-outline btn-sm" data-action="add-row">+ Ингредиент (г / шт)</button>
            <button class="btn btn-outline btn-sm" data-action="open-custom-ing">⚙️ Свой продукт</button>
        </div>

        <div class="input-group mb-2">
            <input type="text" id="potCustomNameInput" value="${escapeHtml(potCustomNameDraft)}" placeholder="Своё название кастрюли (опц., иначе определится само)">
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
    const validRows = currentPotRows.filter(r => r.ingredientKey && parseFloat(r.grams) > 0);
    const hasGrain = Boolean(currentPotGrainKey && parseFloat(currentPotGrainGrams) > 0);
    if (!hasGrain && validRows.length === 0) return showToast("Нет ингредиентов для сохранения!");
    AppState.potRecipes[type] = {
        v: 2,
        dishType: currentPotDishType || "custom",
        grainKey: currentPotGrainKey || "",
        grainGrams: hasGrain ? String(currentPotGrainGrams) : "",
        customName: (document.getElementById("potCustomNameInput")?.value ?? potCustomNameDraft).trim(),
        rows: validRows.map(r => ({ k: r.ingredientKey, g: r.grams, u: r.unit || "g" }))
    };
    saveUIState();
    showToast("💾 Рецепт сохранён!");
};

window.loadPotRecipe = (type) => {
    const rec = AppState.potRecipes && AppState.potRecipes[type];
    if (!rec) return showToast("Нет сохранённого рецепта!");
    const ingredients = window.getPotIngredients(true);
    currentPotRows = [];
    potRowCounter = 0;

    if (Array.isArray(rec)) {
        if (rec.length === 0) return showToast("Нет сохранённого рецепта!");
        let grainSet = false;
        currentPotGrainKey = "";
        currentPotGrainGrams = "";
        rec.forEach(r => {
            const mappedKey = LEGACY_POT_DRY_MAP[r.k] || r.k;
            if (!grainSet && ingredients[mappedKey]?.dryGrain) {
                currentPotGrainKey = mappedKey;
                currentPotGrainGrams = String(r.g || "");
                grainSet = true;
            } else {
                currentPotRows.push({
                    id: potRowCounter++,
                    ingredientKey: mappedKey,
                    grams: r.g,
                    unit: r.u || defaultPotUnitForKey(mappedKey, ingredients)
                });
            }
        });
        currentPotDishType = type === "green" ? "meat" : "milk";
        potCustomNameDraft = "";
    } else if (typeof rec === "object") {
        currentPotDishType = rec.dishType || (type === "green" ? "meat" : "milk");
        currentPotGrainKey = LEGACY_POT_DRY_MAP[rec.grainKey] || rec.grainKey || "";
        currentPotGrainGrams = String(rec.grainGrams || "");
        potCustomNameDraft = String(rec.customName || "");
        (Array.isArray(rec.rows) ? rec.rows : []).forEach(r => {
            const mappedKey = LEGACY_POT_DRY_MAP[r.k] || r.k;
            currentPotRows.push({
                id: potRowCounter++,
                ingredientKey: mappedKey,
                grams: r.g,
                unit: r.u || defaultPotUnitForKey(mappedKey, ingredients)
            });
        });
    }
    potRowsTouched = true;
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
            <input type="number" id="custIngPieceG" placeholder="Вес 1 шт / порции (г, опц.)">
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
    const pieceRaw = parseFloat(document.getElementById("custIngPieceG")?.value);
    const pieceGrams = (!isNaN(pieceRaw) && pieceRaw >= 1) ? Math.round(pieceRaw) : 100;
    if (!name || isNaN(k) || isNaN(b) || isNaN(f) || isNaN(u) || k < 0 || b < 0 || f < 0 || u < 0) {
        return showToast("❌ Заполни все поля корректно (значения >= 0)");
    }
    AppState.customPotIngredients[name] = {
        b, f, u, k,
        pieceGrams,
        alwaysPieces: !isNaN(pieceRaw) && pieceRaw > 0 && pieceRaw !== 100,
        aliases: []
    };
    saveUIState();
    window.closeAppModal();
    window.renderQuickFoodCatalog();
    if (document.getElementById("potCalculator")?.style.display === "block") {
        window.renderPotBuilder();
    }
    showToast(`✅ Добавлен продукт: ${name}`);
};

window.calcPot = () => {
    if (!window.assertVaultUnlocked()) return;
    const ingredients = window.getPotIngredients(true);
    const usedEntries = collectAllPotEntries(ingredients);
    let b = 0, f = 0, u = 0, k = 0, rawWeight = 0;
    usedEntries.forEach(e => {
        b += e.b;
        f += e.f;
        u += e.u;
        k += e.k;
        rawWeight += e.grams;
    });

    if (rawWeight === 0) return showToast("Введи вес крупы или добавь ингредиенты (г / шт)!");

    const est = estimateCookedPotWeight(usedEntries, currentPotDishType);
    const netVal = parseFloat(document.getElementById("potNetWeight").value);
    const hasExplicitNet = !isNaN(netVal) && netVal > 0;
    const usedAutoCookFactor = !hasExplicitNet && est.hasDryGrain;
    let finalWeight = hasExplicitNet ? netVal : (est.hasDryGrain ? est.weight : rawWeight);
    if (!Number.isFinite(finalWeight) || finalWeight < 10) {
        return showToast("Вес готовой кастрюли должен быть не менее 10 г!");
    }

    const customName = (document.getElementById("potCustomNameInput")?.value ?? potCustomNameDraft).trim();
    const autoMeta = detectSmartPotDishName(usedEntries, currentPotType, customName, currentPotDishType);

    const potData = {
        batchId: "BATCH_" + Date.now().toString(36).toUpperCase(),
        potType: currentPotType,
        name: autoMeta.name,
        ingredientsSummary: usedAutoCookFactor
            ? `${autoMeta.ingredientsSummary} [≈авто-развар]`
            : autoMeta.ingredientsSummary,
        searchAliases: autoMeta.aliases,
        totalWeight: Math.round(finalWeight),
        remainingWeight: Math.round(finalWeight),
        cookedEstimateApplied: usedAutoCookFactor,
        k100: (k / finalWeight) * 100,
        b100: (b / finalWeight) * 100,
        f100: (f / finalWeight) * 100,
        u100: (u / finalWeight) * 100
    };

    AppState.activePots[currentPotType] = potData;
    window.logEvent("pot_batch_created", potData);
    saveUIState();
    showToast(usedAutoCookFactor
        ? `✅ Кастрюля сварена (≈${potData.totalWeight} г готовой · ${Math.round(potData.k100)} ккал/100г)!`
        : `✅ Кастрюля сварена (${potData.totalWeight} г · ${Math.round(potData.k100)} ккал/100г)!`);
    window.renderActivePot(currentPotType);
    window.renderActivePotsQuickBar();
    window.renderQuickFoodCatalog();
};

window.deductActivePotByType = (type, eatenGrams, notify = false) => {
    const pot = AppState.activePots?.[type];
    const g = Math.round(Number(eatenGrams) || 0);
    if (!pot || g <= 0) return 0;
    const actualDeducted = Math.min(g, Math.max(0, Math.round(Number(pot.remainingWeight) || 0)));
    if (actualDeducted <= 0) return 0;
    pot.remainingWeight = Math.max(0, Math.round((pot.remainingWeight || 0) - actualDeducted));
    if (pot.remainingWeight <= 0) {
        AppState.activePots[type] = null;
        const calcBox = document.getElementById("potCalculator");
        if (calcBox && currentPotType === type) calcBox.style.display = "none";
        if (notify) showToast(`✅ Съедено ${actualDeducted}г! Кастрюля доедена.`);
    } else if (currentPotType === type && document.getElementById("potCalculator")?.style.display === "block") {
        window.renderActivePot(type);
    }
    window.renderActivePotsQuickBar();
    window.renderQuickFoodCatalog();
    return actualDeducted;
};

window.deductActivePotMatchingFood = (foodName, explicitGrams = 0, explicitKcal = 0) => {
    const q = String(foodName || "").toLowerCase().replace(/ё/g, "е").trim();
    if (!q || !AppState.activePots) return 0;
    const activeTypes = ["green", "white"].filter(t => AppState.activePots[t] && Number(AppState.activePots[t].remainingWeight) > 0);
    if (activeTypes.length === 0) return 0;

    let matchedType = "";
    if (/кастрюл/.test(q)) {
        if (/(зелен|3\s*л)/.test(q) && AppState.activePots.green) matchedType = "green";
        else if (/(бел|2\s*л)/.test(q) && AppState.activePots.white) matchedType = "white";
        else if (activeTypes.length === 1) matchedType = activeTypes[0];
    }
    if (!matchedType) {
        for (const t of activeTypes) {
            const p = AppState.activePots[t];
            const coreName = String(p.name || "").split("·")[0].toLowerCase().replace(/ё/g, "е").trim();
            if (coreName.length >= 4 && q.includes(coreName)) {
                matchedType = t;
                break;
            }
        }
    }
    if (!matchedType) return 0;

    const pot = AppState.activePots[matchedType];
    let grams = Math.round(Number(explicitGrams) || 0);
    if (grams <= 0) {
        const gMatch = q.match(/(\d+)\s*(?:г|гр)(?=[^а-яё]|$)/i);
        if (gMatch) grams = parseInt(gMatch[1], 10);
        else if (explicitKcal > 0 && pot.k100 > 0) grams = Math.round((explicitKcal / pot.k100) * 100);
    }
    if (grams <= 0) return 0;
    return window.deductActivePotByType(matchedType, grams, false);
};

window.eatActivePotAmount = (type, amountGrams) => {
    if (!window.assertVaultUnlocked()) return;
    if (window.checkDailyReset) window.checkDailyReset();
    const pot = AppState.activePots[type];
    if (!pot) return;
    const eaten = Math.round(Number(amountGrams) || 0);
    if (isNaN(eaten) || eaten <= 0) return showToast("Укажи сколько съел!");
    if (eaten > pot.remainingWeight) return showToast(`В кастрюле осталось только ${pot.remainingWeight} г!`);

    const k = Math.round((pot.k100 * eaten) / 100);
    const b = Math.round((pot.b100 * eaten) / 100);
    const f = Math.round((pot.f100 * eaten) / 100);
    const u = Math.round((pot.u100 * eaten) / 100);
    const label = `${pot.name} [${eaten}г]`;
    const timeStr = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });

    pot.remainingWeight = Math.max(0, Math.round(pot.remainingWeight - eaten));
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
        if (currentPotType === type) {
            const calcBox = document.getElementById("potCalculator");
            if (calcBox) calcBox.style.display = "none";
        }
        showToast(`✅ Съедено ${eaten}г! Кастрюля доедена.`);
    } else {
        if (currentPotType === type && document.getElementById("potCalculator")?.style.display === "block") {
            window.renderActivePot(type);
        }
        showToast(`✅ +${k} ккал. Осталось в кастрюле: ${pot.remainingWeight}г`);
    }
    if (window.recomputeDay) window.recomputeDay(window.todayKey());
    window.updateFoodUI();
    window.renderQuickFoodCatalog();
    saveUIState();
};

window.eatActivePotGrams = (type) => {
    const eaten = parseFloat(document.getElementById("eatenPotGramsActive")?.value);
    window.eatActivePotAmount(type, eaten);
};

document.addEventListener("DOMContentLoaded", () => {
    bindPotEvents();
    window.initVoiceFoodButton();
    window.renderQuickFoodCatalog();
    window.renderActivePotsQuickBar();
});
