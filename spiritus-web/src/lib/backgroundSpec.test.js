// node --test src/lib/ — чистая логика обоев чатов (#544).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  TYPE_COLOR,
  TYPE_GRADIENT,
  TYPE_IMAGE,
  DEFAULT_COLOR,
  DEFAULT_ANGLE,
  MAX_BLUR_PX,
  PRESET_COLORS,
  PRESET_GRADIENTS,
  parseColorHex,
  hexToCss,
  blurPx,
  parseBackgroundSpec,
  specToString,
  gradientCss,
  resolveChatBackground,
  backgroundStyle,
} from './backgroundSpec.js';

test('parseColorHex: #RRGGBB (альфа FF) и #AARRGGBB, мусор → null', () => {
  assert.deepEqual(parseColorHex('#FFDDE3EC'), { r: 0xDD, g: 0xE3, b: 0xEC, a: 1 });
  assert.deepEqual(parseColorHex('#DDE3EC'), { r: 0xDD, g: 0xE3, b: 0xEC, a: 1 }); // 6 символов — альфа FF
  assert.deepEqual(parseColorHex('#80000000'), { r: 0, g: 0, b: 0, a: 128 / 255 }); // полупрозрачный чёрный
  assert.equal(parseColorHex('red'), null);
  assert.equal(parseColorHex('#12345'), null);
  assert.equal(parseColorHex(null), null);
  assert.equal(parseColorHex(''), null);
});

test('hexToCss: AARRGGBB → rgba, некорректный → дефолт #FFDDE3EC', () => {
  assert.equal(hexToCss('#FF000000'), 'rgba(0, 0, 0, 1)');
  assert.equal(hexToCss('#80FF0000'), 'rgba(255, 0, 0, 0.502)');
  assert.equal(hexToCss('мусор'), hexToCss(DEFAULT_COLOR));
  assert.equal(hexToCss(DEFAULT_COLOR), 'rgba(221, 227, 236, 1)');
});

test('blurPx: 0..1 → пиксели с максимумом MAX_BLUR_PX, мусор → 0', () => {
  assert.equal(blurPx(0), 0);
  assert.equal(blurPx(1), MAX_BLUR_PX);
  assert.equal(blurPx(0.5), 10);
  assert.equal(blurPx(5), MAX_BLUR_PX); // за границы — зажим
  assert.equal(blurPx(-1), 0);
  assert.equal(blurPx(null), 0);
  assert.equal(blurPx('abc'), 0);
});

test('parseBackgroundSpec: строка и объект, дефолты как на Android', () => {
  const spec = parseBackgroundSpec(JSON.stringify({ type: 'color' }));
  assert.equal(spec.type, TYPE_COLOR);
  assert.equal(spec.color, DEFAULT_COLOR);
  assert.equal(spec.color2, null);
  assert.equal(spec.angle, DEFAULT_ANGLE);
  assert.equal(spec.attachmentId, null);
  assert.equal(spec.blur, 0);
  assert.equal(spec.dim, 0);
  assert.equal(spec.fixed, false);

  const fromObject = parseBackgroundSpec({ type: 'gradient', color: '#FF112233', color2: '#44AABBCC', angle: 45 });
  assert.equal(fromObject.color, '#FF112233');
  assert.equal(fromObject.color2, '#44AABBCC');
  assert.equal(fromObject.angle, 45);

  // blur/dim зажимаются в 0..1
  const clamped = parseBackgroundSpec({ type: 'color', blur: 3, dim: -2 });
  assert.equal(clamped.blur, 1);
  assert.equal(clamped.dim, 0);
});

test('parseBackgroundSpec: невалидное → null (мусор, неизвестный type, image без картинки)', () => {
  assert.equal(parseBackgroundSpec(null), null);
  assert.equal(parseBackgroundSpec(''), null);
  assert.equal(parseBackgroundSpec('не json'), null);
  assert.equal(parseBackgroundSpec('[1,2]'), null); // массив — не объект
  assert.equal(parseBackgroundSpec(JSON.stringify({ type: 'video' })), null);
  assert.equal(parseBackgroundSpec(JSON.stringify({ type: 'image' })), null); // image без attachmentId
  assert.equal(parseBackgroundSpec(JSON.stringify({ type: 'image', attachmentId: '  ' })), null);
  assert.equal(parseBackgroundSpec(JSON.stringify({ type: 'image', attachmentId: 'abc-123' })).attachmentId, 'abc-123');
});

test('specToString: обратная сборка → parse даёт тот же spec', () => {
  const original = parseBackgroundSpec({ type: 'gradient', color: '#FF112233', color2: '#AABBCCDD', angle: 120, blur: 0.3 });
  const roundTrip = parseBackgroundSpec(specToString(original));
  assert.deepEqual(roundTrip, original);
});

test('gradientCss: два цвета и угол; color2 null = цвет', () => {
  assert.equal(
    gradientCss({ color: '#FFFF0000', color2: '#FF0000FF', angle: 90 }),
    'linear-gradient(90deg, rgba(255, 0, 0, 1), rgba(0, 0, 255, 1))',
  );
  assert.equal(
    gradientCss({ color: '#FF00FF00', color2: null, angle: 0 }),
    'linear-gradient(0deg, rgba(0, 255, 0, 1), rgba(0, 255, 0, 1))',
  );
});

test('resolveChatBackground: приоритет свой > админский > глобальный', () => {
  const personal = JSON.stringify({ type: 'color', color: '#FF111111' });
  const admin = JSON.stringify({ type: 'color', color: '#FF222222' });
  const global = JSON.stringify({ type: 'color', color: '#FF333333' });

  // всё есть — побеждает личный
  assert.equal(resolveChatBackground({ personalSpec: personal, adminSpec: admin, globalSpec: global }).color, '#FF111111');
  // личного нет — админский
  assert.equal(resolveChatBackground({ adminSpec: admin, globalSpec: global }).color, '#FF222222');
  // админский скрыт участником — глобальный
  assert.equal(
    resolveChatBackground({ adminSpec: admin, adminHidden: true, globalSpec: global }).color,
    '#FF333333',
  );
  // только глобальный
  assert.equal(resolveChatBackground({ globalSpec: global }).color, '#FF333333');
  // ничего — null
  assert.equal(resolveChatBackground({}), null);
  assert.equal(resolveChatBackground(), null);
  // невалидный spec игнорируется, берём следующий по приоритету
  assert.equal(resolveChatBackground({ personalSpec: 'мусор', globalSpec: global }).color, '#FF333333');
});

test('backgroundStyle: цвет/градиент/картинка (до загрузки картинки — null)', () => {
  const color = parseBackgroundSpec({ type: 'color', color: '#FFDDE3EC' });
  assert.deepEqual(backgroundStyle(color), { backgroundColor: 'rgba(221, 227, 236, 1)' });

  const gradient = parseBackgroundSpec({ type: 'gradient', color: '#FF8EC5FC', color2: '#FFE0C3FC', angle: 90 });
  assert.deepEqual(backgroundStyle(gradient), {
    backgroundImage: 'linear-gradient(90deg, rgba(142, 197, 252, 1), rgba(224, 195, 252, 1))',
  });

  const image = parseBackgroundSpec({ type: 'image', attachmentId: 'att-1' });
  assert.equal(backgroundStyle(image), null); // картинки ещё нет
  const style = backgroundStyle(image, 'blob:http://x/1');
  assert.equal(style.backgroundImage, 'url("blob:http://x/1")');
  assert.equal(style.backgroundSize, 'cover');
  assert.equal(style.backgroundPosition, 'center');
  assert.equal(style.backgroundRepeat, 'no-repeat');

  assert.equal(backgroundStyle(null), null);
});

test('пресеты совпадают с Android (12 цветов, 8 градиентов)', () => {
  assert.equal(PRESET_COLORS.length, 12);
  assert.equal(PRESET_GRADIENTS.length, 8);
  PRESET_COLORS.forEach((c) => assert.ok(parseColorHex(c), `цвет ${c} парсится`));
  PRESET_GRADIENTS.forEach(([a, b]) => {
    assert.ok(parseColorHex(a), `цвет ${a} парсится`);
    assert.ok(parseColorHex(b), `цвет ${b} парсится`);
  });
});