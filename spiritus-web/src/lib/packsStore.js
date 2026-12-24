// #527: кэш паков с содержимым — один параллельный батч (список + все детали), обновление по возрасту/инвалидации.
import { isStale, PACKS_MAX_AGE_MS } from './stickerLogic.js';

/** apiLike: { listMyStickerPacks(kind), stickerPackDetail(id) }; now — источник времени (для тестов). */
export function createPacksStore(apiLike, now = () => Date.now()) {
  const entries = {}; // kind -> { at, data, promise }
  const listeners = new Set();

  async function fetchKind(kind) {
    const packs = await apiLike.listMyStickerPacks(kind); // порядок — как отдал сервер
    const details = await Promise.all(packs.map((p) => apiLike.stickerPackDetail(p.id).catch(() => null)));
    return packs.map((p, i) => ({ pack: p, stickers: details[i]?.stickers || [] }));
  }

  /**
   * Паки kind с кэшем. force — всегда с сервера; maxAge — перезагрузить, если кэш старше.
   * Параллельные вызовы делят один запрос.
   */
  function load(kind, { force = false, maxAge = PACKS_MAX_AGE_MS } = {}) {
    const e = entries[kind];
    if (e?.promise && !force) return e.promise;
    if (e?.data && !force && !isStale(e.at, now(), maxAge)) return Promise.resolve(e.data);
    const promise = fetchKind(kind).then((data) => {
      entries[kind] = { at: now(), data, promise: null };
      listeners.forEach((fn) => fn(kind, data));
      return data;
    }).catch((err) => {
      entries[kind] = entries[kind]?.data ? { ...entries[kind], promise: null } : undefined;
      throw err;
    });
    entries[kind] = { ...(e || {}), promise };
    return promise;
  }

  return {
    load,
    /** Последние загруженные данные (без запроса) или null. */
    peek: (kind) => entries[kind]?.data || null,
    /** Сбросить кэш (после создания/изменения паков); kind не задан — все. */
    invalidate(kind) { (kind ? [kind] : Object.keys(entries)).forEach((k) => { if (entries[k]) entries[k] = { ...entries[k], at: 0 }; }); },
    subscribe(fn) { listeners.add(fn); return () => listeners.delete(fn); },
  };
}
