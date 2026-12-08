// «Еволюція-1» — стартові тварини (етап 5): справжні тварини зі списку Fij.
// Риси — наближено до реальних (маса, раціон, швидкість, групи, тривалість життя й вагітності, приплід).
// Далі вони живуть і змінюються самі.
//
// Шкала генів (див. genome.js): speed/vision/social/… — від 0 до 1; diet — 0 рослини … 1 м'ясо;
// brain — нейрони в голові (кандидати на розум мають більший мозок, рішення Fij);
// lifespan, gestation, childhood — у днях (рік = 360 днів).
// endothermy — теплокровність: 1 ссавці й птахи, 0 комахи, риби, плазуни, восьминіг (джміль трохи гріє себе сам).
  // herdKg — скільки кілограмів живої ваги в одній крапці-гурті (для дрібних — це рій чи колонія).
// Дощовий черв'як і криль — фонова чисельність (ресурси «черви» і «планктон і криль»), а не окремі крапки.
(function (root) {
  'use strict';
  const H = (o) => Object.assign({ endothermy: 1, spines: 0, poison: 0, upright: 0, dexterity: 0, tools: 0, language: 0 }, o);

  // [ключ, назва, основа для назв нових видів, жіночий рід, тіло, старт, кількість, геном]
  const GROUPS = [
    { id: 'candidate', name: 'Кандидати на розум', hue: [270, 330], list: [
      ['elephant', 'Слон', 'слон', false, 'quad', 'land', 60, H({ mass: 4000, speed: 0.35, legs: 1.6, vision: 0.4, diet: 0, tMin: 0, tMax: 45, spines: 0.2, social: 0.9, lifespan: 21600, gestation: 660, litter: 1, brain: 110, learning: 0.6, dexterity: 0.5, tools: 0.15, language: 0.3, childhood: 3600 })],
      ['raccoon', 'Єнот', 'єнот', false, 'quad', 'land', 60, H({ mass: 7, speed: 0.45, legs: 0.9, vision: 0.6, diet: 0.5, tMin: -25, tMax: 38, social: 0.3, lifespan: 2000, gestation: 63, litter: 3.5, brain: 60, learning: 0.6, upright: 0.1, dexterity: 0.7, tools: 0.1, language: 0.1, childhood: 300 })],
      ['rat', 'Щур', 'щур', false, 'quad', 'land', 60, H({ mass: 0.3, speed: 0.5, legs: 0.7, vision: 0.4, diet: 0.45, tMin: -15, tMax: 40, social: 0.7, lifespan: 800, gestation: 22, litter: 8, brain: 45, learning: 0.6, upright: 0.05, dexterity: 0.4, tools: 0.02, language: 0.15, childhood: 40 })],
      ['raven', 'Ворон', 'ворон', false, 'bird', 'land', 60, H({ mass: 1.2, speed: 0.6, legs: 0.8, vision: 0.8, diet: 0.6, tMin: -40, tMax: 40, social: 0.4, lifespan: 5400, gestation: 40, litter: 4, brain: 70, learning: 0.7, dexterity: 0.3, tools: 0.3, language: 0.35, childhood: 120 })],
      ['octopus', 'Восьминіг', 'восьминіг', false, 'octopus', 'water', 60, H({ endothermy: 0, mass: 5, speed: 0.5, legs: 1.2, vision: 0.8, diet: 0.9, tMin: 6, tMax: 30, poison: 0.2, social: 0.05, lifespan: 450, gestation: 60, litter: 20, brain: 80, learning: 0.7, dexterity: 0.9, tools: 0.2, childhood: 3 })],
      ['dolphin', 'Дельфін', 'дельфін', false, 'swimmer', 'water', 60, H({ mass: 200, speed: 0.8, legs: 0.2, vision: 0.6, diet: 0.95, tMin: 8, tMax: 32, social: 0.9, lifespan: 14000, gestation: 365, litter: 1, brain: 130, learning: 0.7, dexterity: 0.05, tools: 0.1, language: 0.6, childhood: 1100 })],
      ['chimp', 'Шимпанзе', 'шимпанзе', false, 'biped', 'land', 60, H({ mass: 45, speed: 0.55, legs: 0.8, vision: 0.7, diet: 0.25, tMin: 12, tMax: 40, social: 0.85, lifespan: 14000, gestation: 230, litter: 1, brain: 120, learning: 0.7, upright: 0.4, dexterity: 0.75, tools: 0.45, language: 0.3, childhood: 1800 })],
      ['orangutan', 'Орангутан', 'орангутан', false, 'biped', 'land', 60, H({ mass: 60, speed: 0.35, legs: 0.7, vision: 0.7, diet: 0.15, tMin: 15, tMax: 38, social: 0.2, lifespan: 16000, gestation: 260, litter: 1, brain: 110, learning: 0.7, upright: 0.35, dexterity: 0.75, tools: 0.4, language: 0.2, childhood: 2500 })],
      ['gorilla', 'Горила', 'горила', true, 'biped', 'land', 60, H({ mass: 140, speed: 0.4, legs: 0.75, vision: 0.6, diet: 0.05, tMin: 8, tMax: 38, social: 0.8, lifespan: 13000, gestation: 257, litter: 1, brain: 100, learning: 0.6, upright: 0.35, dexterity: 0.6, tools: 0.25, language: 0.25, childhood: 1500 })],
    ] },
    { id: 'small', name: 'Дрібна основа', hue: [40, 60], list: [
      ['mouse', 'Миша лісова', 'миша', true, 'quad', 'land', 150, H({ mass: 0.025, speed: 0.5, legs: 0.6, vision: 0.3, diet: 0.3, tMin: -25, tMax: 35, social: 0.5, lifespan: 500, gestation: 23, litter: 5, brain: 16, learning: 0.3, childhood: 21 }), true],   // розкидані по всьому світу (прохання Fij: інакше об'їдають один куток і гинуть)
      ['squirrel', 'Білка звичайна', 'білка', true, 'quad', 'land', 150, H({ mass: 0.3, speed: 0.55, legs: 0.8, vision: 0.6, diet: 0.15, tMin: -35, tMax: 32, social: 0.2, lifespan: 1800, gestation: 38, litter: 4, brain: 20, learning: 0.35, dexterity: 0.3, childhood: 60 })],
      ['hare', 'Заєць-русак', 'заєць', false, 'quad', 'land', 150, H({ mass: 4, speed: 0.85, legs: 1.2, vision: 0.6, diet: 0, tMin: -30, tMax: 38, social: 0.2, lifespan: 1800, gestation: 42, litter: 3, brain: 16, learning: 0.15, childhood: 30 }), true],
      ['ladybug', 'Божа корівка семикрапкова', 'божа корівка', true, 'insect', 'land', 150, H({ endothermy: 0, mass: 0.00003, speed: 0.4, legs: 0.3, vision: 0.2, diet: 0.85, tMin: -10, tMax: 35, poison: 0.5, social: 0.4, lifespan: 360, gestation: 7, litter: 20, brain: 5, learning: 0.02, childhood: 20 })],
      ['ant', 'Мураха руда лісова', 'мураха', true, 'insect', 'land', 150, H({ endothermy: 0, mass: 0.000008, speed: 0.35, legs: 0.4, vision: 0.2, diet: 0.5, tMin: -25, tMax: 35, spines: 0.1, poison: 0.3, social: 1, lifespan: 700, gestation: 10, litter: 20, brain: 6, learning: 0.05, childhood: 40 })],
      ['carp', 'Карась сріблястий', 'карась', false, 'fish', 'water', 150, H({ endothermy: 0, mass: 0.3, speed: 0.35, legs: 0.2, vision: 0.4, diet: 0.15, tMin: 0, tMax: 32, social: 0.7, lifespan: 3600, gestation: 7, litter: 20, brain: 10, learning: 0.05, childhood: 5 })],
      ['bumblebee', 'Джміль земляний', 'джміль', false, 'insect', 'land', 150, H({ endothermy: 0.3, mass: 0.0006, speed: 0.5, legs: 0.3, vision: 0.4, diet: 0, tMin: -5, tMax: 32, poison: 0.4, social: 0.9, lifespan: 360, gestation: 20, litter: 15, brain: 6, learning: 0.1, childhood: 25 })],
    ] },
    { id: 'predator', name: 'Хижі ссавці', hue: [355, 15], list: [
      ['lynx', 'Рись євразійська', 'рись', true, 'quad', 'land', 30, H({ mass: 20, speed: 0.7, legs: 1.2, vision: 0.85, diet: 0.97, tMin: -40, tMax: 30, social: 0.1, lifespan: 6000, gestation: 70, litter: 2.5, brain: 30, learning: 0.3, childhood: 300 })],
      ['wolverine', 'Росомаха', 'росомаха', true, 'quad', 'land', 30, H({ mass: 14, speed: 0.55, legs: 0.8, vision: 0.6, diet: 0.85, tMin: -50, tMax: 25, social: 0.05, lifespan: 4000, gestation: 50, litter: 2.5, brain: 28, learning: 0.3, childhood: 250 })],
      ['polecat', 'Степовий тхір', 'тхір', false, 'quad', 'land', 30, H({ mass: 1.2, speed: 0.6, legs: 0.5, vision: 0.5, diet: 0.95, tMin: -35, tMax: 38, poison: 0.1, social: 0.1, lifespan: 2000, gestation: 40, litter: 7, brain: 22, learning: 0.25, childhood: 90 })],
      ['fossa', 'Фоса', 'фоса', true, 'quad', 'land', 30, H({ mass: 8, speed: 0.65, legs: 0.9, vision: 0.7, diet: 0.97, tMin: 12, tMax: 40, social: 0.1, lifespan: 6000, gestation: 90, litter: 3, brain: 28, learning: 0.3, childhood: 360 })],
      ['wilddog', 'Гієновий собака', 'собака', false, 'quad', 'land', 30, H({ mass: 25, speed: 0.85, legs: 1.3, vision: 0.7, diet: 0.97, tMin: 5, tMax: 45, social: 0.95, lifespan: 4000, gestation: 70, litter: 8, brain: 32, learning: 0.35, language: 0.15, childhood: 360 })],
    ] },
    { id: 'ungulate', name: 'Копитні', hue: [25, 45], list: [
      ['saiga', 'Сайгак', 'сайгак', false, 'quad', 'land', 60, H({ mass: 40, speed: 0.75, legs: 1.2, vision: 0.6, diet: 0, tMin: -40, tMax: 45, social: 0.9, lifespan: 3600, gestation: 145, litter: 1.6, brain: 18, learning: 0.1, childhood: 180 })],
      ['roedeer', 'Сарна (козуля європейська)', 'сарна', true, 'quad', 'land', 60, H({ mass: 25, speed: 0.65, legs: 1.1, vision: 0.6, diet: 0, tMin: -30, tMax: 32, social: 0.3, lifespan: 4300, gestation: 290, litter: 2, brain: 20, learning: 0.15, childhood: 360 }), true],
      ['impala', 'Імпала', 'імпала', true, 'quad', 'land', 60, H({ mass: 55, speed: 0.8, legs: 1.25, vision: 0.65, diet: 0, tMin: 5, tMax: 42, social: 0.85, lifespan: 4300, gestation: 195, litter: 1, brain: 20, learning: 0.15, childhood: 360 }), true],
      ['tapir', 'Тапір рівнинний', 'тапір', false, 'quad', 'land', 60, H({ mass: 250, speed: 0.4, legs: 0.9, vision: 0.3, diet: 0, tMin: 15, tMax: 40, social: 0.1, lifespan: 9000, gestation: 395, litter: 1, brain: 20, learning: 0.1, childhood: 400 })],
      ['vicuna', 'Вікунья', 'вікунья', true, 'quad', 'land', 60, H({ mass: 45, speed: 0.7, legs: 1.3, vision: 0.6, diet: 0, tMin: -20, tMax: 25, social: 0.8, lifespan: 7000, gestation: 340, litter: 1, brain: 18, learning: 0.1, childhood: 300 })],
      ['muskdeer', 'Кабарга сибірська', 'кабарга', true, 'quad', 'land', 60, H({ mass: 12, speed: 0.7, legs: 1.1, vision: 0.5, diet: 0.02, tMin: -40, tMax: 28, social: 0.1, lifespan: 4000, gestation: 190, litter: 1.5, brain: 18, learning: 0.1, childhood: 200 })],
      ['okapi', 'Окапі', 'окапі', false, 'quad', 'land', 60, H({ mass: 250, speed: 0.5, legs: 1.4, vision: 0.5, diet: 0, tMin: 15, tMax: 38, social: 0.05, lifespan: 9000, gestation: 440, litter: 1, brain: 22, learning: 0.1, childhood: 400 })],
    ] },
    { id: 'fishes', name: 'Риби', hue: [185, 230], list: [
      ['manta', 'Манта гігантська', 'манта', true, 'fish', 'water', 60, H({ endothermy: 0, mass: 1300, speed: 0.5, legs: 0.3, vision: 0.5, diet: 0.1, tMin: 18, tMax: 32, social: 0.3, lifespan: 15000, gestation: 380, litter: 1, brain: 30, learning: 0.2, childhood: 5 })],
      ['eel', 'Вугор європейський', 'вугор', false, 'fish', 'water', 150, H({ endothermy: 0, mass: 1.5, speed: 0.45, legs: 0.2, vision: 0.3, diet: 0.8, tMin: 2, tMax: 30, social: 0.2, lifespan: 7000, gestation: 30, litter: 20, brain: 10, learning: 0.05, childhood: 5 })],
      ['seahorse', 'Морський коник довгорилий', 'морський коник', false, 'fish', 'water', 150, H({ endothermy: 0, mass: 0.01, speed: 0.1, legs: 0.2, vision: 0.6, diet: 0.7, tMin: 10, tMax: 30, spines: 0.4, social: 0.3, lifespan: 1500, gestation: 21, litter: 20, brain: 8, learning: 0.05, childhood: 3 })],
      ['pike', 'Щука', 'щука', true, 'fish', 'water', 30, H({ endothermy: 0, mass: 5, speed: 0.7, legs: 0.2, vision: 0.7, diet: 0.97, tMin: 0, tMax: 28, social: 0.05, lifespan: 5000, gestation: 14, litter: 20, brain: 12, learning: 0.1, childhood: 5 })],
      ['herring', 'Оселедець атлантичний', 'оселедець', false, 'fish', 'water', 150, H({ endothermy: 0, mass: 0.3, speed: 0.5, legs: 0.2, vision: 0.4, diet: 0.6, tMin: 0, tMax: 20, social: 0.98, lifespan: 4300, gestation: 20, litter: 20, brain: 10, learning: 0.05, childhood: 5 }), true],
      ['swordfish', 'Риба-меч', 'риба-меч', true, 'fish', 'water', 30, H({ endothermy: 0.2, mass: 300, speed: 0.95, legs: 0.2, vision: 0.8, diet: 0.95, tMin: 10, tMax: 30, social: 0.05, lifespan: 3600, gestation: 3, litter: 20, brain: 14, learning: 0.1, childhood: 3 })],
    ] },
    { id: 'birds', name: 'Птахи', hue: [90, 140], list: [
      ['barnowl', 'Сипуха', 'сипуха', true, 'bird', 'land', 30, H({ mass: 0.35, speed: 0.6, legs: 0.7, vision: 0.95, diet: 0.97, tMin: -15, tMax: 40, social: 0.05, lifespan: 1800, gestation: 45, litter: 5, brain: 18, learning: 0.2, childhood: 60 })],
      ['toucan', 'Тукан великий', 'тукан', false, 'bird', 'land', 60, H({ mass: 0.7, speed: 0.5, legs: 0.5, vision: 0.6, diet: 0.2, tMin: 15, tMax: 38, social: 0.5, lifespan: 7000, gestation: 30, litter: 3, brain: 18, learning: 0.2, childhood: 50 })],
      ['capercaillie', 'Глушець', 'глушець', false, 'bird', 'land', 60, H({ mass: 4, speed: 0.45, legs: 0.8, vision: 0.6, diet: 0.05, tMin: -40, tMax: 28, social: 0.3, lifespan: 3600, gestation: 30, litter: 8, brain: 14, learning: 0.1, childhood: 60 })],
      ['flamingo', 'Фламінго рожевий', 'фламінго', false, 'bird', 'land', 60, H({ mass: 3, speed: 0.55, legs: 2, vision: 0.5, diet: 0.4, tMin: -5, tMax: 45, social: 0.95, lifespan: 14000, gestation: 30, litter: 1, brain: 14, learning: 0.1, childhood: 80 })],
      // ківі не літає — тому двоногий
      ['kiwi', 'Ківі бурий', 'ківі', false, 'biped', 'land', 60, H({ mass: 2.5, speed: 0.4, legs: 0.7, vision: 0.1, diet: 0.75, tMin: 0, tMax: 30, social: 0.05, lifespan: 9000, gestation: 75, litter: 1, brain: 14, learning: 0.1, upright: 0.6, childhood: 60 })],
    ] },
    { id: 'reptiles', name: 'Плазуни й земноводні', hue: [140, 170], list: [
      ['salamander', 'Саламандра плямиста', 'саламандра', true, 'quad', 'land', 60, H({ endothermy: 0, mass: 0.04, speed: 0.1, legs: 0.4, vision: 0.3, diet: 0.9, tMin: 0, tMax: 25, poison: 0.8, social: 0.1, lifespan: 7000, gestation: 60, litter: 15, brain: 6, learning: 0.05, childhood: 3 })],
      ['chameleon', 'Хамелеон єменський', 'хамелеон', false, 'quad', 'land', 60, H({ endothermy: 0, mass: 0.15, speed: 0.1, legs: 0.6, vision: 0.9, diet: 0.9, tMin: 15, tMax: 40, social: 0.02, lifespan: 2000, gestation: 30, litter: 20, brain: 8, learning: 0.05, dexterity: 0.2, childhood: 3 })],
      ['gecko', 'Геккон токі', 'геккон', false, 'quad', 'land', 60, H({ endothermy: 0, mass: 0.2, speed: 0.4, legs: 0.4, vision: 0.7, diet: 0.95, tMin: 15, tMax: 38, social: 0.1, lifespan: 4000, gestation: 60, litter: 2, brain: 8, learning: 0.05, childhood: 3 })],
      ['turtle', 'Черепаха болотяна', 'черепаха', true, 'quad', 'land', 60, H({ endothermy: 0, mass: 0.8, speed: 0.1, legs: 0.4, vision: 0.4, diet: 0.7, tMin: -5, tMax: 35, spines: 0.9, social: 0.2, lifespan: 20000, gestation: 60, litter: 10, brain: 8, learning: 0.05, childhood: 3 })],
      ['grasssnake', 'Вуж', 'вуж', false, 'snake', 'land', 60, H({ endothermy: 0, mass: 0.2, speed: 0.35, legs: 0.2, vision: 0.5, diet: 0.97, tMin: -10, tMax: 35, social: 0.05, lifespan: 7000, gestation: 60, litter: 15, brain: 8, learning: 0.05, childhood: 3 })],
    ] },
    { id: 'inverts', name: 'Комахи й безхребетні', hue: [15, 35], list: [
      ['mantis', 'Богомол', 'богомол', false, 'insect', 'land', 150, H({ endothermy: 0, mass: 0.003, speed: 0.2, legs: 0.8, vision: 0.8, diet: 1, tMin: 5, tMax: 38, social: 0, lifespan: 300, gestation: 30, litter: 20, brain: 5, learning: 0.03, dexterity: 0.3, childhood: 5 })],
      ['stagbeetle', 'Жук-олень', 'жук-олень', false, 'insect', 'land', 150, H({ endothermy: 0, mass: 0.006, speed: 0.2, legs: 0.6, vision: 0.3, diet: 0.05, tMin: -5, tMax: 32, spines: 0.6, social: 0.05, lifespan: 1500, gestation: 20, litter: 20, brain: 5, learning: 0.02, childhood: 5 })],
      ['dragonfly', 'Бабка імператорська', 'бабка', true, 'insect', 'land', 150, H({ endothermy: 0, mass: 0.001, speed: 0.9, legs: 0.3, vision: 0.95, diet: 1, tMin: 5, tMax: 38, social: 0.05, lifespan: 400, gestation: 20, litter: 20, brain: 6, learning: 0.03, childhood: 5 })],
      ['snail', 'Виноградний слимак', 'слимак', false, 'snail', 'land', 150, H({ endothermy: 0, mass: 0.025, speed: 0.02, legs: 0.2, vision: 0.1, diet: 0, tMin: -10, tMax: 30, spines: 0.8, social: 0.1, lifespan: 2500, gestation: 25, litter: 20, brain: 4, learning: 0.01, childhood: 5 })],
      ['squid', 'Кальмар звичайний', 'кальмар', false, 'octopus', 'water', 150, H({ endothermy: 0, mass: 1.5, speed: 0.75, legs: 1, vision: 0.8, diet: 0.95, tMin: 8, tMax: 26, social: 0.6, lifespan: 540, gestation: 35, litter: 20, brain: 40, learning: 0.4, dexterity: 0.4, childhood: 3 }), true],
      // джміль земляний — у «Дрібній основі» (єдиний запилювач)
    ] },
  ];

  // Колір — у відтінку своєї групи, кожен вид трохи інший
  function hsl(h, s, l) {
    h = ((h % 360) + 360) % 360;
    const c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(((h / 60) % 2) - 1)), m = l - c / 2;
    const [r, g, b] = h < 60 ? [c, x, 0] : h < 120 ? [x, c, 0] : h < 180 ? [0, c, x] : h < 240 ? [0, x, c] : h < 300 ? [x, 0, c] : [c, 0, x];
    const t = (v) => Math.round((v + m) * 255).toString(16).padStart(2, '0');
    return '#' + t(r) + t(g) + t(b);
  }

  const ANIMALS = [];
  for (const gr of GROUPS) {
    const n = gr.list.length;
    let [h0, h1] = gr.hue; if (h1 < h0) h1 += 360;
    gr.list.forEach(([id, name, base, fem, body, start, count, genome, scatter], k) => {
      const t = n > 1 ? k / (n - 1) : 0.5;
      ANIMALS.push({ id, name, base, fem, group: gr.id, groupName: gr.name, count, start, scatter: !!scatter,
        color: hsl(h0 + (h1 - h0) * t, 0.75, 0.5 + 0.18 * ((k % 2) ? 1 : -0.3)),
        genome: Object.assign({ body }, genome) });
    });
  }

  // Особливий масштаб крапки: дельфін — теплокровний мисливець у морі, де здобич розріджена;
  // його крапка рахується як 20 кг (частина зграї), інакше один «гурт» потребує більше їжі, ніж дає океан навколо.
  // (Пробували робити крапку гієнових собак цілою зграєю, а імпал — стадом: у клітинці світу не вистачає їжі на гурт
  //  у 6–10 разів важчий, і вони вимирали. Тому собаки — по одному в крапці, але живуть зграями по ~5 крапок, див. sim.js.)
  const HERD_KG = { dolphin: 20 };
  // Де вид починає (смуга клімату), якщо він живе лише там: рись — у помірних лісах (там зайці, козулі, кабарга)
  const START_BAND = { lynx: 'помірна' };
  for (const a of ANIMALS) if (START_BAND[a.id]) a.band = START_BAND[a.id];
  for (const a of ANIMALS) if (HERD_KG[a.id]) a.herdKg = HERD_KG[a.id];

  // СПРАВЖНЄ МЕНЮ: кого з тварин Садочка цей вид їсть у природі (або дуже схожу здобич там, де живе:
  // гієновий собака в Африці ловить імпал, а сайгак чи вікунья — така сама середня антилопа).
  // Це «знає змалку»: інстинкт і те, чого вчить мама. Усе інше хижак може СПРОБУВАТИ, коли голодний, —
  // і кинути, якщо не вдається вполювати, не варте зусиль або отруйне (див. sim.js, «ДОСВІД У ЇЖІ»).
  // Хто не має списку — не мисливець (рослиноїдні, фільтратори): живе з рослин, планктону, комах-фону.
  const MENU = {
    lynx:      ['hare', 'roedeer', 'muskdeer', 'capercaillie', 'squirrel', 'mouse', 'rat', 'raccoon', 'saiga'],   // зайці й козулі — основа
    wolverine: ['hare', 'roedeer', 'muskdeer', 'capercaillie', 'squirrel', 'mouse', 'rat', 'saiga'],             // + падаль (окремо)
    polecat:   ['mouse', 'rat', 'squirrel', 'hare', 'salamander', 'gecko', 'grasssnake', 'capercaillie'],       // ховрахи, миші, ящірки, яйця птахів
    fossa:     ['chameleon', 'gecko', 'rat', 'mouse', 'toucan', 'raven', 'squirrel', 'muskdeer'],                // лемурів нема — дрібні звірі, птахи, плазуни
    wilddog:   ['impala', 'saiga', 'vicuna', 'roedeer', 'muskdeer', 'hare', 'rat'],                              // середні антилопи — основа
    barnowl:   ['mouse', 'rat', 'squirrel', 'salamander', 'gecko', 'stagbeetle'],                                // миші й полівки — основа
    raven:     ['mouse', 'rat', 'snail', 'stagbeetle', 'salamander', 'gecko', 'chameleon', 'mantis', 'hare'],    // усеїдний: дрібнота, зайченята
    raccoon:   ['mouse', 'rat', 'squirrel', 'snail', 'stagbeetle', 'salamander', 'carp', 'turtle'],              // раки, жаби, риба, гнізда
    rat:       ['snail', 'stagbeetle', 'mouse', 'salamander', 'mantis', 'ant'],
    mouse:     ['snail', 'stagbeetle', 'mantis', 'ladybug', 'ant'],                                              // комахи й слимачки
    squirrel:  ['stagbeetle'],                                                                                    // зрідка комахи (і пташині яйця)
    chimp:     ['ant', 'squirrel', 'rat', 'muskdeer', 'mouse', 'stagbeetle'],                                    // терміти й мурахи, дрібні звірі, дукери
    orangutan: ['ant', 'stagbeetle'],
    gorilla:   ['ant'],                                                                                           // мурахи й терміти
    kiwi:      ['snail', 'stagbeetle', 'mantis', 'ladybug', 'ant'],                                              // безхребетні з землі
    toucan:    ['gecko', 'chameleon', 'mantis', 'stagbeetle'],                                                   // фрукти + ящірки, комахи
    capercaillie: ['ant'],                                                                                        // пташенята їдять мурах
    salamander: ['snail', 'ant', 'ladybug', 'mantis'],                                                           // слимаки, черви, дрібні комахи
    chameleon: ['mantis', 'dragonfly', 'stagbeetle', 'bumblebee'],                                              // ловить язиком комах
    gecko:     ['mantis', 'dragonfly', 'stagbeetle', 'bumblebee', 'mouse', 'chameleon'],                        // токі — великий: ловить і мишей
    turtle:    ['snail', 'dragonfly', 'carp', 'salamander'],                                                     // болотяна: равлики, личинки, риба
    grasssnake: ['salamander', 'carp', 'mouse'],                                                                 // жаби, тритони, риба
    mantis:    ['bumblebee', 'dragonfly', 'ladybug'],
    dragonfly: ['ant', 'ladybug', 'bumblebee'],                                                                  // ловить у повітрі (крилаті мурахи)
    ant:       ['ladybug', 'stagbeetle'],                                                                        // руді мурахи полюють на комах
    ladybug:   [],                                                                                                // попелиці (фон «дрібнота»)
    // вода
    dolphin:   ['herring', 'squid', 'octopus', 'eel'],
    swordfish: ['squid', 'herring', 'octopus', 'eel'],                                                           // кальмари — основа
    octopus:   ['herring', 'seahorse', 'squid'],                                                                 // краби (фон) + риба
    squid:     ['herring', 'seahorse'],
    pike:      ['carp', 'eel'],                                                                                  // карасі — основа
    eel:       ['carp', 'herring', 'seahorse'],
    herring:   [], seahorse: [], manta: [], carp: [], flamingo: [],                                              // планктон, рачки, водорості
  };

  const Animals = { GROUPS, ANIMALS, MENU };
  if (typeof module !== 'undefined' && module.exports) module.exports = Animals; else root.Animals = Animals;
})(typeof self !== 'undefined' ? self : this);
