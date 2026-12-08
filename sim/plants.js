// «Еволюція-1» — рослини Садочка (етап 5): 85 видів зі списку Fij (17 груп по 5) + проста рослина-предок.
//
// Рослини рахуються як ресурс, а не поодинці: у кожній клітинці суші (і на мілководді) живуть до 4 рослин,
// у кожної — частка площі, яку вона вкриває (0…1). Звірі їдять цю зелень (захищені рослини — менше).
//
// Запилення — як у природі (рішення Fij):
//   • «джміль» — квітам потрібен джміль земляний (єдиний запилювач Садочка);
//   • «вітер»   — хвойні, злаки, береза, тополя, ліщина, кропива…  запилюються самі;
//   • «сама»    — самозапилення або насіння без запилення (кульбаба, інжир, виноград…);
//   • «частинами» — кореневища, вуса, відростки (ряска, хлорофітум, м'ята, бамбук…).
// Незапилена квітка живе, де росте, але не засіває нові місця і поволі слабне; за кілька років без джмеля зникає.
// Коли джміль (чи його нащадки) приходить — знову квітне й поширюється.
//
// Рослини теж еволюціонують: під час засівання іноді з'являється «сорт» зі зміненими рисами
// (морозостійкість, улюблене тепло, вологість, нектар, захист, швидкість росту).
// Коли сорт досить відійшов від свого виду й поширився — це новий вид рослини (пишеться в літопис).
// Нектар коштує рослині сил, але приваблює джмеля; джмелю нектар — їжа. Так джміль і квіти підлаштовуються одне під одного.
(function (root) {
  'use strict';
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  // ---------- Групи ----------
  const GROUPS = [
    ['leafy', 'Листяні дерева', '#4f9a3a'], ['conifer', 'Хвойні дерева', '#1f6a45'],
    ['meadow', 'Лучні та степові трави', '#b5d55a'], ['forestherb', 'Лісові та вологолюбні трави', '#5f9e57'],
    ['foliage', 'Декоративно-листяні кімнатні', '#2a9d8f'], ['bloom', 'Квітучі кімнатні', '#e76f51'],
    ['aroma', 'Ароматні лікарські', '#b392ac'], ['medic', 'Інші лікарські', '#f4a261'],
    ['shrub', 'Кущі та напівкущі', '#8d6346'], ['succ', 'Сукуленти й кактуси', '#c9b458'],
    ['aquatic', 'Водні рослини', '#3a86ff'], ['vine', 'Ліани та виткі', '#86c232'],
    ['carniv', 'Хижі рослини', '#d62828'], ['veg', 'Овочеві культури', '#ff9f1c'],
    ['fruit', 'Фруктові дерева', '#ffbe0b'], ['berry', 'Ягідні рослини', '#c1121f'],
    ['cereal', 'Злакові рослини', '#e9c46a'], ['ancestor', 'Прості предки', '#9ccc65'],
  ];
  const POLL = { insect: 'джміль', wind: 'вітер', self: 'сама', veg: 'частинами' };
  // Форма: висота (хто кого затінює), природна смертність за день
  const FORMS = {
    tree: { name: 'дерево', h: 3, die: 0.0005 }, shrub: { name: 'кущ', h: 2, die: 0.0008 },
    vine: { name: 'ліана', h: 2, die: 0.0008 }, herb: { name: 'трава', h: 1, die: 0.0015 },
    succ: { name: 'сукулент', h: 1, die: 0.0006 }, water: { name: 'водна', h: 1, die: 0.0015 },
  };

  // Список Fij. Стовпці:
  // група, назва, латинська, рід (f/m/n/p — для назв нових видів), форма, запилення,
  // tMin (найлютіший мороз, який переживає; однорічні переживають зиму насінням),
  // tBest (найкраща температура росту), moist (улюблена вологість 0…1), nectar (нектар 0…1),
  // def (захист від поїдання: отрута, колючки, смола, деревина 0…1), grow (швидкість росту),
  // fruit (плоди й насіння як їжа 0…1), ann (однорічна), aq (0 суша, 1 вода, 2 і те й те)
  const L = [
    ['leafy', 'Береза повисла', 'Betula pendula', 'f', 'tree', 'wind', -45, 16, 0.6, 0, 0.3, 0.45, 0.1],
    ['leafy', 'Клен гостролистий', 'Acer platanoides', 'm', 'tree', 'insect', -35, 18, 0.6, 0.5, 0.3, 0.35, 0.15],
    ['leafy', 'Липа серцелиста', 'Tilia cordata', 'f', 'tree', 'insect', -38, 18, 0.6, 0.9, 0.25, 0.3, 0.1],
    ['leafy', 'Тополя чорна', 'Populus nigra', 'f', 'tree', 'wind', -40, 18, 0.8, 0, 0.3, 0.5, 0.05],
    ['leafy', 'Бук лісовий', 'Fagus sylvatica', 'm', 'tree', 'wind', -25, 16, 0.65, 0, 0.35, 0.25, 0.3],
    ['conifer', 'Модрина європейська', 'Larix decidua', 'f', 'tree', 'wind', -50, 13, 0.5, 0, 0.5, 0.3, 0.15],
    ['conifer', 'Сосна звичайна', 'Pinus sylvestris', 'f', 'tree', 'wind', -50, 15, 0.35, 0, 0.55, 0.3, 0.2],
    ['conifer', 'Ялина європейська', 'Picea abies', 'f', 'tree', 'wind', -45, 13, 0.6, 0, 0.55, 0.28, 0.15],
    ['conifer', 'Ялиця біла', 'Abies alba', 'f', 'tree', 'wind', -30, 14, 0.7, 0, 0.5, 0.25, 0.15],
    ['conifer', 'Кедр ліванський', 'Cedrus libani', 'm', 'tree', 'wind', -25, 18, 0.35, 0, 0.55, 0.2, 0.2],
    ['meadow', 'Кульбаба лікарська', 'Taraxacum officinale', 'f', 'herb', 'self', -40, 18, 0.5, 0.5, 0.1, 0.9, 0.4],
    ['meadow', 'Подорожник великий', 'Plantago major', 'm', 'herb', 'wind', -40, 18, 0.55, 0, 0.15, 0.8, 0.3],
    ['meadow', 'Конюшина лучна', 'Trifolium pratense', 'f', 'herb', 'insect', -35, 18, 0.55, 0.9, 0.05, 0.85, 0.3],
    ['meadow', 'Ковила пірчаста', 'Stipa pennata', 'f', 'herb', 'wind', -35, 22, 0.25, 0, 0.2, 0.6, 0.3],
    ['meadow', 'Цикорій дикий', 'Cichorium intybus', 'm', 'herb', 'insect', -35, 20, 0.4, 0.5, 0.15, 0.7, 0.2],
    ['forestherb', 'Кропива дводомна', 'Urtica dioica', 'f', 'herb', 'wind', -40, 17, 0.75, 0, 0.6, 0.85, 0.15],
    ['forestherb', 'Конвалія звичайна', 'Convallaria majalis', 'f', 'herb', 'insect', -40, 15, 0.6, 0.6, 0.9, 0.4, 0.2],
    ['forestherb', 'Медунка темна', 'Pulmonaria obscura', 'f', 'herb', 'insect', -35, 14, 0.65, 0.85, 0.15, 0.5, 0.1],
    ['forestherb', 'Кислиця звичайна', 'Oxalis acetosella', 'f', 'herb', 'self', -35, 14, 0.75, 0.2, 0.3, 0.6, 0.1],
    ['forestherb', 'Копитняк європейський', 'Asarum europaeum', 'm', 'herb', 'self', -35, 14, 0.7, 0, 0.6, 0.4, 0.05],
    ['foliage', 'Сансевієрія трисмугова', 'Sansevieria trifasciata', 'f', 'succ', 'veg', 8, 28, 0.3, 0.2, 0.5, 0.4, 0.05],
    ['foliage', 'Монстера делікатесна', 'Monstera deliciosa', 'f', 'vine', 'insect', 10, 26, 0.85, 0.3, 0.5, 0.6, 0.3],
    ['foliage', 'Заміокулькас замиселний', 'Zamioculcas zamiifolia', 'm', 'succ', 'insect', 10, 27, 0.35, 0.2, 0.6, 0.35, 0.05],
    ['foliage', 'Хлорофітум чубатий', 'Chlorophytum comosum', 'm', 'herb', 'veg', 5, 24, 0.6, 0.2, 0.05, 0.8, 0.05],
    ['foliage', 'Фікус каучуконосний', 'Ficus elastica', 'm', 'tree', 'insect', 5, 27, 0.75, 0.2, 0.5, 0.45, 0.2],
    ['bloom', 'Спатифілум рясний', 'Spathiphyllum floribundum', 'm', 'herb', 'insect', 12, 26, 0.85, 0.5, 0.5, 0.55, 0.05],
    ['bloom', 'Сенполія (узамбарська фіалка)', 'Saintpaulia ionantha', 'f', 'herb', 'insect', 12, 24, 0.75, 0.4, 0.1, 0.5, 0.05],
    ['bloom', 'Фаленопсис приємний', 'Phalaenopsis amabilis', 'm', 'herb', 'insect', 14, 27, 0.85, 0.5, 0.1, 0.25, 0.02],
    ['bloom', 'Антуріум Андре', 'Anthurium andraeanum', 'm', 'herb', 'insect', 14, 27, 0.85, 0.5, 0.5, 0.4, 0.1],
    ['bloom', 'Гібіскус китайський', 'Hibiscus rosa-sinensis', 'm', 'shrub', 'insect', 8, 27, 0.65, 0.8, 0.1, 0.55, 0.1],
    ['aroma', 'Ромашка лікарська', 'Matricaria chamomilla', 'f', 'herb', 'insect', -45, 18, 0.5, 0.6, 0.3, 0.85, 0.3, 1],
    ['aroma', 'М\'ята перцева', 'Mentha piperita', 'f', 'herb', 'veg', -30, 20, 0.75, 0.7, 0.35, 0.8, 0.1],
    ['aroma', 'Меліса лікарська', 'Melissa officinalis', 'f', 'herb', 'insect', -25, 20, 0.6, 0.9, 0.3, 0.7, 0.1],
    ['aroma', 'Чебрець повзучий', 'Thymus serpyllum', 'm', 'herb', 'insect', -35, 20, 0.3, 0.85, 0.3, 0.5, 0.1],
    ['aroma', 'Шавлія лікарська', 'Salvia officinalis', 'f', 'shrub', 'insect', -20, 22, 0.3, 0.85, 0.35, 0.5, 0.1],
    ['medic', 'Календула лікарська', 'Calendula officinalis', 'f', 'herb', 'insect', -45, 20, 0.5, 0.6, 0.2, 0.85, 0.3, 1],
    ['medic', 'Валеріана лікарська', 'Valeriana officinalis', 'f', 'herb', 'insect', -35, 17, 0.7, 0.6, 0.2, 0.6, 0.1],
    ['medic', 'Алое деревоподібне', 'Aloe arborescens', 'n', 'succ', 'insect', 2, 26, 0.2, 0.7, 0.4, 0.4, 0.05],
    ['medic', 'Звіробій звичайний', 'Hypericum perforatum', 'm', 'herb', 'self', -35, 20, 0.45, 0.3, 0.45, 0.6, 0.15],
    ['medic', 'Ехінацея пурпурова', 'Echinacea purpurea', 'f', 'herb', 'insect', -35, 21, 0.45, 0.8, 0.2, 0.6, 0.25],
    ['shrub', 'Калина звичайна', 'Viburnum opulus', 'f', 'shrub', 'insect', -40, 16, 0.75, 0.6, 0.35, 0.45, 0.45],
    ['shrub', 'Шипшина собача', 'Rosa canina', 'f', 'shrub', 'insect', -35, 18, 0.45, 0.6, 0.45, 0.5, 0.5],
    ['shrub', 'Ліщина звичайна', 'Corylus avellana', 'f', 'shrub', 'wind', -35, 16, 0.6, 0, 0.2, 0.5, 0.6],
    ['shrub', 'Бузок звичайний', 'Syringa vulgaris', 'm', 'shrub', 'insect', -35, 18, 0.45, 0.7, 0.35, 0.45, 0.1],
    ['shrub', 'Ялівець звичайний', 'Juniperus communis', 'm', 'shrub', 'wind', -50, 12, 0.35, 0, 0.55, 0.25, 0.3],
    ['succ', 'Опунція індійська', 'Opuntia ficus-indica', 'f', 'succ', 'insect', -5, 30, 0.12, 0.6, 0.6, 0.35, 0.5],
    ['succ', 'Ехеверія витончена', 'Echeveria elegans', 'f', 'succ', 'insect', -3, 24, 0.15, 0.5, 0.2, 0.35, 0.05],
    ['succ', 'Товстянка яйцеподібна', 'Crassula ovata', 'f', 'succ', 'veg', 2, 24, 0.15, 0.3, 0.3, 0.35, 0.02],
    ['succ', 'Агава американська', 'Agave americana', 'f', 'succ', 'insect', -8, 28, 0.1, 0.6, 0.7, 0.25, 0.2],
    ['succ', 'Літопс (живий камінь)', 'Lithops pseudotruncatella', 'm', 'succ', 'insect', -2, 26, 0.05, 0.4, 0.1, 0.15, 0.05],
    ['aquatic', 'Латаття біле', 'Nymphaea alba', 'n', 'water', 'insect', -40, 20, 1, 0.6, 0.4, 0.5, 0.2, 0, 1],
    ['aquatic', 'Ряска мала', 'Lemna minor', 'f', 'water', 'veg', -40, 22, 1, 0, 0.05, 1, 0.1, 0, 1],
    ['aquatic', 'Очерет звичайний', 'Phragmites australis', 'm', 'herb', 'wind', -45, 20, 0.95, 0, 0.35, 0.8, 0.15, 0, 2],
    ['aquatic', 'Роголисник занурений', 'Ceratophyllum demersum', 'm', 'water', 'self', -40, 18, 1, 0, 0.2, 0.8, 0.05, 0, 1],
    ['aquatic', 'Лотос горіхоносний', 'Nelumbo nucifera', 'm', 'water', 'insect', 0, 26, 1, 0.7, 0.3, 0.5, 0.4, 0, 1],
    ['vine', 'Плющ звичайний', 'Hedera helix', 'm', 'vine', 'insect', -25, 16, 0.6, 0.6, 0.7, 0.45, 0.3],
    ['vine', 'Виноград культурний', 'Vitis vinifera', 'm', 'vine', 'self', -20, 24, 0.45, 0.3, 0.2, 0.5, 0.7],
    ['vine', 'Хміль звичайний', 'Humulus lupulus', 'm', 'vine', 'wind', -35, 18, 0.65, 0, 0.3, 0.75, 0.1],
    ['vine', 'Гліцинія китайська', 'Wisteria sinensis', 'f', 'vine', 'insect', -25, 22, 0.55, 0.8, 0.8, 0.5, 0.1],
    ['vine', 'Дівочий виноград п\'ятилисточковий', 'Parthenocissus quinquefolia', 'm', 'vine', 'insect', -35, 18, 0.55, 0.6, 0.5, 0.6, 0.3],
    ['carniv', 'Венерина мухоловка', 'Dionaea muscipula', 'f', 'herb', 'insect', -10, 24, 0.9, 0.4, 0.3, 0.25, 0.02],
    ['carniv', 'Росичка круглолиста', 'Drosera rotundifolia', 'f', 'herb', 'self', -45, 15, 0.95, 0.2, 0.3, 0.25, 0.02],
    ['carniv', 'Непентес (глечик)', 'Nepenthes alata', 'm', 'vine', 'insect', 12, 27, 0.9, 0.6, 0.3, 0.35, 0.02],
    ['carniv', 'Сарраценія пурпурова', 'Sarracenia purpurea', 'f', 'herb', 'insect', -35, 20, 0.95, 0.6, 0.3, 0.3, 0.02],
    ['carniv', 'Жирянка звичайна', 'Pinguicula vulgaris', 'f', 'herb', 'insect', -40, 15, 0.9, 0.4, 0.3, 0.25, 0.02],
    ['veg', 'Редис посівний', 'Raphanus sativus', 'm', 'herb', 'insect', -45, 16, 0.6, 0.5, 0.1, 1, 0.4, 1],
    ['veg', 'Баклажан', 'Solanum melongena', 'm', 'herb', 'self', -45, 26, 0.6, 0.3, 0.4, 0.75, 0.6, 1],
    ['veg', 'Шпинат городній', 'Spinacia oleracea', 'm', 'herb', 'wind', -45, 14, 0.65, 0, 0.05, 1, 0.3, 1],
    ['veg', 'Цибуля порей', 'Allium porrum', 'f', 'herb', 'insect', -15, 16, 0.6, 0.6, 0.3, 0.6, 0.3],
    ['veg', 'Брюква', 'Brassica napobrassica', 'f', 'herb', 'self', -20, 14, 0.6, 0.3, 0.1, 0.8, 0.4],
    ['fruit', 'Абрикос звичайний', 'Prunus armeniaca', 'm', 'tree', 'insect', -30, 22, 0.4, 0.8, 0.2, 0.35, 0.8],
    ['fruit', 'Манго індійське', 'Mangifera indica', 'n', 'tree', 'insect', 3, 28, 0.6, 0.6, 0.25, 0.4, 0.9],
    ['fruit', 'Гранат звичайний', 'Punica granatum', 'm', 'shrub', 'insect', -12, 26, 0.35, 0.6, 0.25, 0.35, 0.8],
    ['fruit', 'Лимон', 'Citrus limon', 'm', 'tree', 'self', -3, 25, 0.55, 0.6, 0.3, 0.35, 0.7],
    ['fruit', 'Горіх волоський', 'Juglans regia', 'm', 'tree', 'wind', -28, 20, 0.55, 0, 0.4, 0.3, 0.7],
    ['fruit', 'Інжир (фігове дерево)', 'Ficus carica', 'm', 'tree', 'self', -12, 25, 0.4, 0, 0.3, 0.4, 0.8],
    ['berry', 'Ожина сиза', 'Rubus caesius', 'f', 'shrub', 'insect', -35, 18, 0.6, 0.7, 0.4, 0.7, 0.7],
    ['berry', 'Журавлина болотна', 'Vaccinium oxycoccos', 'f', 'shrub', 'insect', -45, 14, 0.95, 0.7, 0.2, 0.35, 0.6],
    ['berry', 'Брусниця', 'Vaccinium vitis-idaea', 'f', 'shrub', 'insect', -50, 12, 0.5, 0.7, 0.25, 0.35, 0.6],
    ['berry', 'Кавун звичайний', 'Citrullus lanatus', 'm', 'herb', 'insect', -45, 28, 0.35, 0.6, 0.1, 0.8, 0.9, 1],
    ['berry', 'Порічки червоні', 'Ribes rubrum', 'p', 'shrub', 'self', -40, 17, 0.6, 0.4, 0.2, 0.45, 0.7],
    ['cereal', 'Бамбук', 'Bambusoideae', 'm', 'tree', 'veg', 0, 24, 0.75, 0, 0.2, 1, 0.2],
    ['cereal', 'Цукрова тростина', 'Saccharum officinarum', 'f', 'herb', 'veg', 5, 28, 0.75, 0, 0.15, 0.9, 0.3],
    ['cereal', 'Тонконіг однорічний', 'Poa annua', 'm', 'herb', 'self', -45, 16, 0.55, 0, 0.05, 0.9, 0.4, 1],
    ['cereal', 'Пирій повзучий', 'Elytrigia repens', 'm', 'herb', 'wind', -40, 17, 0.5, 0, 0.05, 0.95, 0.35],
    ['cereal', 'Пшениця м\'яка', 'Triticum aestivum', 'f', 'herb', 'self', -30, 20, 0.45, 0, 0.05, 0.85, 0.8, 1],
    ['cereal', 'Фоніо', 'Digitaria exilis', 'n', 'herb', 'self', -45, 28, 0.35, 0, 0.05, 0.85, 0.5, 1],
    // «Проста рослина» (предок з етапу 2) прибрана на прохання Fij — лишились справжні рослини
  ];
  const PLANTS = L.map(([group, name, latin, gen, form, poll, tMin, tBest, moist, nectar, def, grow, fruit, ann, aq], k) => ({
    id: k, group, name, latin, gen, form, poll, ann: !!ann, aq: aq || 0,
    genes: { tMin, tBest, moist, nectar, def, grow }, fruit,
  }));

  // Швидкі таблиці за номером рослини (щоб не шукати в об'єктах щодня)
  const P_H = Uint8Array.from(PLANTS, (p) => FORMS[p.form].h), P_DIE = Float32Array.from(PLANTS, (p) => FORMS[p.form].die);
  const P_INS = Uint8Array.from(PLANTS, (p) => (p.poll === 'insect' ? 1 : 0)), P_FRUIT = Float32Array.from(PLANTS, (p) => p.fruit);
  const P_EAT = Float32Array.from(PLANTS, (p) => (FORMS[p.form].h === 3 ? 0.7 : 1));   // з дерева звірі дістають лише частину

  // ---------- Гени рослини (усі еволюціонують) ----------
  const GENES = [
    { key: 'tMin', name: 'Морозостійкість (найлютіший мороз)', unit: '°', step: 2.5, lo: -60, hi: 20, norm: 30 },
    { key: 'tBest', name: 'Улюблене тепло', unit: '°', step: 1.2, lo: 2, hi: 40, norm: 15 },
    { key: 'moist', name: 'Улюблена вологість', unit: '', step: 0.05, lo: 0, hi: 1, norm: 0.5 },
    { key: 'nectar', name: 'Нектар (приваблює джмеля)', unit: '', step: 0.06, lo: 0, hi: 1, norm: 0.5 },
    { key: 'def', name: 'Захист від поїдання', unit: '', step: 0.05, lo: 0, hi: 1, norm: 0.5 },
    { key: 'grow', name: 'Швидкість росту', unit: '', step: 0.05, lo: 0.05, hi: 1.3, norm: 0.5 },
  ];
  // Прикметник для назви нового виду: [менше, більше] (основа + закінчення за родом)
  const ADJ = { tMin: ['Морозостійк', 'Ніжн'], tBest: ['Холодолюбн', 'Жаролюбн'], moist: ['Посухостійк', 'Вологолюбн'],
    nectar: ['Безмедн', 'Медоносн'], def: ['Їстівн', 'Отруйн'], grow: ['Повільноросл', 'Швидкоросл'] };
  const END = { f: 'а', m: 'ий', n: 'е', p: 'і' };

  const SLOTS = 4;          // рослин у клітинці
  const MAXVAR = 1 << 16;   // сортів одночасно

  const DEFAULTS = {
    growth: 0.1,            // швидкість росту (частка площі за день у найкращих умовах)
    seedChance: 0.3,        // імовірність засіяти сусіднє місце (раз на 5 днів, при густому рості)
    mutation: 0.004,        // імовірність нового сорту при засіванні (за швидкості еволюції ×7)
    weakenDays: 800,        // теплих днів без запилення, за які квітка вичерпується
    newSpeciesDistance: 0.3,
    newSpeciesCells: 25,
  };

  // ---------- Створення ----------
  function init(t, opts) {
    const cfg = Object.assign({}, DEFAULTS, opts || {});
    const N = t.N, rng = t.rng;
    const F = t.flora = {
      cfg, species: [], vars: [],
      slotVar: new Int32Array(N * SLOTS).fill(-1), slotB: new Float32Array(N * SLOTS), root: new Float32Array(N * SLOTS), vigor: new Float32Array(N * SLOTS),
      varCells: new Int32Array(MAXVAR), free: [],
      // риси сортів у масивах (швидко)
      vTMin: new Float32Array(MAXVAR), vTBest: new Float32Array(MAXVAR), vMoist: new Float32Array(MAXVAR),
      vNectar: new Float32Array(MAXVAR), vDef: new Float32Array(MAXVAR), vGrow: new Float32Array(MAXVAR),
      vSp: new Int32Array(MAXVAR), vPlant: new Int32Array(MAXVAR),
      habitat: new Uint8Array(N),    // 0 немає (море), 1 суша, 2 прісна вода (озеро), 3 суша з річкою (ростуть і наземні, і водні)
      bee: new Float32Array(N),      // скільки джмелів навідується (0…1)
      prev: new Float32Array(N),     // скільки зелені було після минулого дня (щоб знати, скільки з'їли)
      events: [],
    };
    // водні рослини зі списку (латаття, ряска, роголисник, лотос, очерет) — прісноводні: ростуть в озерах і річках, не в морі
    for (let i = 0; i < N; i++) F.habitat[i] = t.land[i] ? (t.river && t.river[i] ? 3 : 1) : (t.fresh ? t.fresh[i] : t.coast[i] <= 2) ? 2 : 0;
    t.seedTarget = new Float32Array(N);
    t.nectar = new Float32Array(N);   // нектар квітів — їжа джмеля (лише крихітним, до 10 г)
    for (const p of PLANTS) {
      const g = GROUPS.find((x) => x[0] === p.group);
      const sp = { id: F.species.length, plant: p.id, name: p.name, latin: p.latin, base: p.name, gen: p.gen, group: p.group,
        groupName: g[1], color: g[2], form: p.form, poll: p.poll, ann: p.ann, aq: p.aq, fruit: p.fruit,
        founder: Object.assign({}, p.genes), parent: null, born: t.tick, extinct: null, why: 'предок', cells: 0, peak: 0,
        children: [], eatenBy: {}, mean: Object.assign({}, p.genes), range: null };
      F.species.push(sp);
      sp.rootVar = newVar(F, sp.id, p.genes, null);
    }
    // Розселення: у кожну клітинку — до 4 видів, яким тут найкраще (з випадковістю)
    const score = new Float32Array(PLANTS.length);
    for (let i = 0; i < N; i++) {
      const hab = F.habitat[i]; if (!hab) continue;
      let tot = 0;
      for (let s = 0; s < PLANTS.length; s++) { score[s] = suit(t, F, s, i); tot += score[s]; }
      if (tot <= 0) continue;
      const cap = capOf(t, i), base = hab !== 2 ? t.plants[i] : cap * 0.6;
      for (let k = 0; k < SLOTS; k++) {
        let r = rng() * tot, s = 0;
        for (; s < PLANTS.length - 1; s++) { r -= score[s]; if (r <= 0) break; }
        if (score[s] <= 0) continue;
        tot -= score[s]; score[s] = 0;
        put(F, i * SLOTS + k, s, base / SLOTS * (0.5 + rng()));
        if (tot <= 0) break;
      }
    }
    syncFood(t);
    census(t);
    return F;
  }
  function capOf(t, i) { return t.land[i] ? t.plantCap[i] : 0.6; }
  // Наскільки місце підходить виду (для стартового розселення)
  function suit(t, F, v, i) {
    const p = PLANTS[F.vPlant[v]], hab = F.habitat[i];
    if (hab === 1 && p.aq === 1) return 0;
    if (hab === 2 && p.aq === 0) return 0;
    if (!p.ann && t.tWinter[i] < F.vTMin[v] + 2) return 0;
    const grow = t.tSummer[i] - 3;
    if (grow < 6) return 0;
    const fT = clamp(1 - Math.abs(grow - F.vTBest[v]) / 14, 0, 1);
    const fW = hab === 2 || (hab === 3 && p.aq) ? 1 : clamp(1 - Math.abs(t.moisture[i] - F.vMoist[v]) * 1.6, 0, 1);
    const s = fT * fW;
    return s > 0.15 ? s * s * s : 0;
  }

  function newVar(F, sp, genes, parentVar) {
    const v = F.free.length ? F.free.pop() : F.vars.length;
    if (v >= MAXVAR) return -1;
    F.vars[v] = { sp, parent: parentVar };
    F.vTMin[v] = genes.tMin; F.vTBest[v] = genes.tBest; F.vMoist[v] = genes.moist;
    F.vNectar[v] = genes.nectar; F.vDef[v] = genes.def; F.vGrow[v] = genes.grow;
    F.vSp[v] = sp; F.vPlant[v] = F.species[sp].plant; F.varCells[v] = 0;
    return v;
  }
  const genesOf = (F, v) => ({ tMin: F.vTMin[v], tBest: F.vTBest[v], moist: F.vMoist[v], nectar: F.vNectar[v], def: F.vDef[v], grow: F.vGrow[v] });
  function put(F, s, v, b) {
    if (F.slotVar[s] >= 0) drop(F, s);
    F.slotVar[s] = v; F.slotB[s] = b; F.root[s] = b; F.vigor[s] = 1; F.varCells[v]++;
  }
  function drop(F, s) {
    const v = F.slotVar[s]; if (v < 0) return;
    F.slotVar[s] = -1; F.slotB[s] = 0;
    if (--F.varCells[v] <= 0) { F.varCells[v] = 0; if (F.species[F.vSp[v]].rootVar !== v) { F.vars[v] = null; F.free.push(v); } }
  }

  // Їстівна частина: захищене й дерев'яне звірам дістається менше
  const edibleOf = (F, v) => (1 - 0.6 * F.vDef[v]) * P_EAT[F.vPlant[v]];

  // Зелень, доступна звірам, і квіти/плоди/насіння (для дрібних і джмеля)
  function syncFood(t) {
    const F = t.flora, N = t.N, plants = t.plants, prev = F.prev, warm = t.temp;
    for (let i = 0; i < N; i++) {
      if (!F.habitat[i]) continue;
      let e = 0, fl = 0, nec = 0;
      for (let k = 0; k < SLOTS; k++) {
        const s = i * SLOTS + k, v = F.slotVar[s]; if (v < 0) continue;
        const b = F.slotB[s];
        e += b * edibleOf(F, v);
        fl += b * (0.6 * P_FRUIT[F.vPlant[v]] + 0.3 * F.vNectar[v]);
        if (F.vigor[s] > 0) nec += b * F.vNectar[v];
      }
      plants[i] = e; prev[i] = e;
      t.seedTarget[i] = clamp(fl * 3, 0, 1);
      // квіти відновлюють нектар за кілька днів; квітнуть лише в теплу пору
      const tgt = warm[i] > 8 ? clamp(nec * 2, 0, 1) : 0;
      t.nectar[i] += (tgt - t.nectar[i]) * 0.25;
    }
  }

  // ---------- Один день ----------
  function step(t, evoSpeed) {
    const F = t.flora, cfg = F.cfg, N = t.N, rng = t.rng, temp = t.temp, plants = t.plants;
    const tick = t.tick, batch = tick % 5;
    const mut = cfg.mutation * (evoSpeed || 7) / 7;
    for (let i = 0; i < N; i++) {
      const hab = F.habitat[i]; if (!hab) continue;
      const T = temp[i], base = i * SLOTS;
      // 1) що з'їли звірі — забираємо з їстівної частини кожної рослини порівну
      const before = F.prev[i];
      if (before > 1e-6 && plants[i] < before) {
        const r = 1 - plants[i] / before;
        for (let k = 0; k < SLOTS; k++) { const s = base + k, v = F.slotVar[s]; if (v >= 0) F.slotB[s] -= F.slotB[s] * edibleOf(F, v) * r; }
      }
      // 2) ріст, тінь, мороз, посуха, запилення
      const cap = capOf(t, i), soil = hab !== 2 ? t.soil[i] : 1, moist = hab !== 2 ? t.moisture[i] : 1;
      let nIns = 0, nectarSum = 0;
      for (let k = 0; k < SLOTS; k++) { const v = F.slotVar[base + k]; if (v >= 0 && P_INS[F.vPlant[v]]) { nIns++; nectarSum += F.vNectar[v]; } }
      for (let k = 0; k < SLOTS; k++) {
        const s = base + k, v = F.slotVar[s]; if (v < 0) continue;
        const pid = F.vPlant[v], p = PLANTS[pid], h = P_H[pid];
        let b = F.slotB[s];
        // тінь: вищі сусіди затінюють повністю, нижчі — трохи
        let crowd = 0;
        for (let j = 0; j < SLOTS; j++) { const u = F.slotVar[base + j]; if (u >= 0) crowd += F.slotB[base + j] * (P_H[F.vPlant[u]] >= h ? 1 : 0.35); }
        const tMin = F.vTMin[v], tBest = F.vTBest[v];
        let g = 0;
        if (T > 3 && T > tBest - 20) {
          const fT = clamp(1 - Math.abs(T - tBest) / 18, 0, 1);
          const fW = hab === 2 || (hab === 3 && p.aq) || p.aq === 2 && moist > 0.8 ? 1 : clamp(1 - Math.abs(moist - F.vMoist[v]) * 1.5, 0.05, 1) * (F.vMoist[v] < 0.25 ? 1 : clamp(soil / 0.35, 0, 1));
          // ціна рис: захист, нектар і морозостійкість забирають сили в росту
          const cost = (1 - 0.35 * F.vDef[v]) * (1 - 0.3 * F.vNectar[v]) * (p.ann ? 1 : 1 - 0.005 * Math.max(0, 5 - tMin));
          g = cfg.growth * F.vGrow[v] * cost * fT * fW * (p.poll === 'insect' ? 0.4 + 0.6 * F.vigor[s] : 1);
        }
        // відростає від коріння: обгризена рослина швидко відновлюється, а сходи ростуть повільно
        const rt = F.root[s] = Math.max(F.root[s] * 0.9995, b);
        b += g * (b + rt + 0.01) * (1 - crowd / cap) - P_DIE[pid] * b;
        if (p.ann) { if (T < -2) b = Math.max(b * 0.98, Math.min(b, 0.01)); }        // однорічні: зимують насінням
        else if (T < tMin) b *= 0.95;                                              // мороз убиває
        if (T < 0 && crowd > cap * 0.25) b *= 0.998;                               // зимою надземна частина в'яне
        if (hab !== 2 && !(hab === 3 && p.aq) && soil < 0.08 && F.vMoist[v] >= 0.25) b *= 0.99;             // посуха (сукулентам байдуже)
        // запилення квітів джмелем
        if (p.poll === 'insect' && T > 10) {
          const pp = F.bee[i] * 0.25 * (F.vNectar[v] + 0.05) / (nectarSum / nIns + 0.05) * Math.min(1, F.vNectar[v] * 2 + 0.1);
          if (rng() < pp) F.vigor[s] = 1;
          else F.vigor[s] = Math.max(0, F.vigor[s] - 1 / cfg.weakenDays);
          if (F.vigor[s] <= 0) b *= 0.99;                                          // вичерпалась без запилення
        }
        if (b < 0.002) { drop(F, s); continue; }
        F.slotB[s] = Math.min(b, cap);
        // 3) засівання сусідніх місць (раз на 5 днів, у теплу пору; квітам — лише якщо запилені нещодавно)
        if (i % 5 === batch && T > 8 && b > 0.1 * cap && (p.poll !== 'insect' || F.vigor[s] > 0.97)) {
          if (rng() < cfg.seedChance * F.vGrow[v] * Math.min(1, b / cap * 2)) seed(t, F, i, v, p, rng, mut);
        }
      }
    }
    syncFood(t);
  }

  function seed(t, F, i, v, p, rng, mut) {
    const R = p.poll === 'veg' ? 1 : p.poll === 'wind' ? 3 : 2;
    const W = t.W, x = i % W, y = (i - x) / W;
    const yy = y + Math.round((rng() * 2 - 1) * R); if (yy < 0 || yy >= t.H) return;
    const xx = ((x + Math.round((rng() * 2 - 1) * R)) % W + W) % W, j = yy * W + xx;
    const hab = F.habitat[j];
    if (!hab || (hab === 1 && p.aq === 1) || (hab === 2 && p.aq === 0) || (hab === 1 && p.aq === 2 && t.moisture[j] < 0.6)) return;
    if (!p.ann && t.tWinter[j] < F.vTMin[v] - 6) return;    // насіння не переживе тутешньої зими
    let weak = -1, wb = 1e9;
    for (let k = 0; k < SLOTS; k++) {
      const s = j * SLOTS + k, u = F.slotVar[s];
      if (u === v) { F.slotB[s] += 0.005; return; }
      if (u < 0) { weak = s; wb = -1; break; }
      if (F.slotB[s] < wb) { wb = F.slotB[s]; weak = s; }
    }
    if (wb > 0.05) return;                     // місце зайняте сильними рослинами
    let nv = v;
    if (rng() < mut) {                         // новий сорт
      const g = genesOf(F, v);
      for (const d of GENES) if (rng() < 0.5) {
        if (d.key === 'nectar' && p.poll !== 'insect') continue;
        g[d.key] = clamp(g[d.key] + gauss(rng) * d.step, d.lo, d.hi);
      }
      nv = newVar(F, F.vSp[v], g, v); if (nv < 0) nv = v;
    }
    put(F, weak, nv, 0.01);
  }
  function gauss(rng) { let u = 0; while (u === 0) u = rng(); return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * rng()); }

  // Де навідуються джмелі (кличе симулятор раз на кілька днів). spots — клітинки гуртів джмелів.
  function setBees(t, spots) {
    const F = t.flora, W = t.W, bee = F.bee; bee.fill(0);
    for (const i of spots) {
      const x = i % W, y = (i - x) / W;
      for (let oy = -2; oy <= 2; oy++) {
        const yy = y + oy; if (yy < 0 || yy >= t.H) continue;
        for (let ox = -2; ox <= 2; ox++) { const j = yy * W + ((x + ox + W) % W); bee[j] = Math.min(1, bee[j] + (ox * ox + oy * oy <= 2 ? 0.4 : 0.2)); }
      }
    }
  }

  // ---------- Перепис: скільки місць займає кожен вид, нові й вимерлі види ----------
  const vdist = (F, v, g) => Math.sqrt(GENES.reduce((s, d) => s + ((F['v' + d.key[0].toUpperCase() + d.key.slice(1)][v] - g[d.key]) / d.norm) ** 2, 0));
  function census(t) {
    const F = t.flora, cfg = F.cfg;
    for (const sp of F.species) sp.cells = 0;
    for (let v = 0; v < F.vars.length; v++) if (F.vars[v] && F.varCells[v] > 0) F.species[F.vSp[v]].cells += F.varCells[v];
    // нові види: сорт далеко відійшов від свого виду і поширився
    for (let v = 0; v < F.vars.length; v++) {
      if (!F.vars[v] || F.varCells[v] < cfg.newSpeciesCells) continue;
      const sp = F.species[F.vSp[v]];
      if (sp.rootVar === v) continue;
      const d = vdist(F, v, sp.founder);
      if (d < cfg.newSpeciesDistance) continue;
      const g = genesOf(F, v);
      // головна відмінність → назва
      let best = null, bv = 0;
      for (const gd of GENES) { const x = (g[gd.key] - sp.founder[gd.key]) / gd.norm; if (Math.abs(x) > Math.abs(bv)) { bv = x; best = gd.key; } }
      const adj = ADJ[best][bv < 0 ? 0 : 1] + END[sp.gen];
      let name = adj + ' ' + sp.base.charAt(0).toLowerCase() + sp.base.slice(1), n = 2;
      while (F.species.some((q) => q.name === name)) name = `${adj} ${sp.base.charAt(0).toLowerCase() + sp.base.slice(1)} ${n++}`;
      const ns = Object.assign({}, sp, { id: F.species.length, name, founder: g, parent: sp.id, born: t.tick, extinct: null,
        why: GENES.find((x) => x.key === best).name.toLowerCase() + (bv < 0 ? ' — менше' : ' — більше'), cells: 0, peak: 0, rootVar: v,
        children: [], eatenBy: {}, mean: Object.assign({}, g), parentMean: Object.assign({}, sp.mean), range: null, rgb: null,
        color: shift(sp.color, t.rng) });
      F.species.push(ns); sp.children.push(ns.id);
      // цей сорт і всі його нащадки-сорти тепер — новий вид
      const isDesc = (u) => { for (let w = u, guard = 0; w !== null && w !== undefined && guard < 200; w = F.vars[w] ? F.vars[w].parent : null, guard++) if (w === v) return true; return false; };
      for (let u = 0; u < F.vars.length; u++) if (F.vars[u] && F.vSp[u] === sp.id && isDesc(u)) { F.vSp[u] = ns.id; F.vars[u].sp = ns.id; ns.cells += F.varCells[u]; sp.cells -= F.varCells[u]; }
      F.events.push({ tick: t.tick, type: 'нова рослина', plant: ns.id, parent: sp.id, cells: ns.cells });
    }
    // середні риси (зважено за кількістю місць) і де росте
    const sum = F.species.map(() => null), wsum = new Float64Array(F.species.length);
    for (let v = 0; v < F.vars.length; v++) {
      if (!F.vars[v] || F.varCells[v] <= 0) continue;
      const k = F.vSp[v], n = F.varCells[v], g = genesOf(F, v);
      if (!sum[k]) sum[k] = { tMin: 0, tBest: 0, moist: 0, nectar: 0, def: 0, grow: 0 };
      for (const d of GENES) sum[k][d.key] += g[d.key] * n;
      wsum[k] += n;
    }
    const bandCells = F.species.map(() => null), water = new Int32Array(F.species.length), samp = F.species.map(() => []);
    for (let i = 0; i < t.N; i++) {
      if (!F.habitat[i]) continue;
      for (let k = 0; k < SLOTS; k++) {
        const v = F.slotVar[i * SLOTS + k]; if (v < 0) continue;
        const sid = F.vSp[v], b = bandCells[sid] || (bandCells[sid] = {});
        const name = t.bandOf[i % t.W] === 0 ? 'холодна' : t.bandOf[i % t.W] === 1 ? 'помірна' : 'жарка';
        b[name] = (b[name] || 0) + 1;
        if (F.habitat[i] === 2 || (F.habitat[i] === 3 && PLANTS[F.vPlant[v]].aq)) water[sid]++;
        if (samp[sid].length < 400 ? true : t.rng() < 0.02) { if (samp[sid].length < 400) samp[sid].push(i); else samp[sid][Math.floor(t.rng() * 400)] = i; }
      }
    }
    F.species.forEach((sp, k) => {
      if (sum[k]) { for (const d of GENES) sum[k][d.key] /= wsum[k]; sp.mean = sum[k]; }
      if (bandCells[k]) sp.range = { cells: sp.cells, bands: bandCells[k], water: water[k] / Math.max(1, sp.cells), sample: samp[k], tick: t.tick };
    });
    for (const sp of F.species) {
      sp.peak = Math.max(sp.peak, sp.cells);
      if (sp.cells === 0 && sp.extinct === null) { sp.extinct = t.tick; F.events.push({ tick: t.tick, type: 'вимерла рослина', plant: sp.id }); }
    }
  }
  function shift(hex, rng) {
    const n = parseInt(hex.slice(1), 16), c = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((x) => clamp(Math.round(x + (rng() - 0.5) * 90), 30, 240));
    return '#' + c.map((x) => x.toString(16).padStart(2, '0')).join('');
  }

  // Хто їсть які рослини (для енциклопедії): з'їдене ділимо між рослинами клітинки за їхньою їстівною часткою
  function creditEaters(t, i, animalSp, amount) {
    const F = t.flora; if (!F || i < 0 || !F.habitat[i]) return;
    let tot = 0;
    for (let k = 0; k < SLOTS; k++) { const v = F.slotVar[i * SLOTS + k]; if (v >= 0) tot += F.slotB[i * SLOTS + k] * edibleOf(F, v); }
    if (tot <= 0) return;
    for (let k = 0; k < SLOTS; k++) {
      const v = F.slotVar[i * SLOTS + k]; if (v < 0) continue;
      const e = F.species[F.vSp[v]].eatenBy;
      e[animalSp] = (e[animalSp] || 0) + amount * F.slotB[i * SLOTS + k] * edibleOf(F, v) / tot;
    }
  }

  // Отруйні рослини клітинки (захист ≥ 0.65: конвалія, плющ, гліцинія, агава): яка частка зелені — це вони (для досвіду тварин у sim.js)
  const NO_TOX = [];
  function toxicIn(t, i) {
    const F = t.flora; if (!F || i < 0 || !F.habitat[i]) return NO_TOX;
    let tot = 0, out = null;
    for (let k = 0; k < SLOTS; k++) { const v = F.slotVar[i * SLOTS + k]; if (v >= 0) tot += F.slotB[i * SLOTS + k]; }
    if (tot <= 0) return NO_TOX;
    for (let k = 0; k < SLOTS; k++) {
      const v = F.slotVar[i * SLOTS + k]; if (v < 0 || F.vDef[v] < 0.65) continue;
      (out || (out = [])).push({ id: F.vSp[v], share: F.slotB[i * SLOTS + k] / tot, def: F.vDef[v] });
    }
    return out || NO_TOX;
  }

  // Що росте в клітинці (для картки клітинки)
  function cellInfo(t, i) {
    const F = t.flora, out = [];
    if (!F || !F.habitat[i]) return out;
    for (let k = 0; k < SLOTS; k++) {
      const s = i * SLOTS + k, v = F.slotVar[s]; if (v < 0) continue;
      const sp = F.species[F.vSp[v]];
      out.push({ species: sp, cover: F.slotB[s], vigor: F.vigor[s], poll: sp.poll, genes: genesOf(F, v) });
    }
    return out.sort((a, b) => b.cover - a.cover);
  }
  // Головна рослина клітинки (для шару карти)
  function dominant(t, i) {
    const F = t.flora; if (!F || !F.habitat[i]) return null;
    let best = -1, bb = 0;
    for (let k = 0; k < SLOTS; k++) { const s = i * SLOTS + k; if (F.slotVar[s] >= 0 && F.slotB[s] > bb) { bb = F.slotB[s]; best = F.slotVar[s]; } }
    return best < 0 ? null : F.species[F.vSp[best]];
  }
  function counts(t) { return t.flora.species.map((sp) => sp.cells); }
  // На кожен вид рахуємо кількість клітинок лише під час перепису; для графіків — частіше
  function quickCounts(t) {
    const F = t.flora, c = new Int32Array(F.species.length);
    for (let v = 0; v < F.vars.length; v++) if (F.vars[v] && F.varCells[v] > 0) c[F.vSp[v]] += F.varCells[v];
    return c;
  }

  const Plants = { creditEaters, toxicIn, GROUPS, PLANTS, GENES, POLL, FORMS, SLOTS, DEFAULTS, init, step, setBees, census, cellInfo, dominant, counts, quickCounts, genesOf };
  if (typeof module !== 'undefined' && module.exports) module.exports = Plants; else root.Plants = Plants;
})(typeof self !== 'undefined' ? self : this);
