// #641: минимальная ширина layout viewport — 320 CSS-пикселей.
// У meta viewport нет атрибута min-width, поэтому на экране уже 320
// подменяем width=device-width на фиксированные 320 и масштаб вписания:
// вёрстка остаётся той же, что на 320px-телефоне, но помещается на экран.
export const MIN_VIEWPORT_WIDTH = 320;
export const BASE_VIEWPORT = 'width=device-width, initial-scale=1.0, viewport-fit=cover';

export function viewportContent(screenWidth) {
  const width = Number(screenWidth);
  if (!width || !Number.isFinite(width) || width >= MIN_VIEWPORT_WIDTH) return BASE_VIEWPORT;
  const scale = Number((width / MIN_VIEWPORT_WIDTH).toFixed(4));
  return `width=${MIN_VIEWPORT_WIDTH}, initial-scale=${scale}, viewport-fit=cover`;
}
