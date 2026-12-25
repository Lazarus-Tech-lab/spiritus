// #540: папки чатов — чистая логика (порт ChatListState.visibleChats / renderTabs с Android).
// Состояние папок живёт на сервере (GET/POST /api/users/me/chat-folders), здесь — только
// сортировка, фильтр списка по выбранной папке и нормализация имени.

/** Псевдоключ вкладки «Без папки» (как ChatListState.NO_FOLDER на Android). */
export const NO_FOLDER = 'none';

/** Лимит имени папки — как @Size(max = 64) в ChatFolderRequest на бэке. */
export const FOLDER_TITLE_MAX = 64;

/** Максимум папок на пользователя — как на бэке (UserController: «максимум 10»). */
export const FOLDER_LIMIT = 10;

/** Папки по порядку вкладок: sortOrder, затем заголовок (null sortOrder — в конец). */
export function sortFolders(folders) {
  return [...(folders || [])].sort((a, b) => {
    const sa = a.sortOrder == null ? Number.MAX_SAFE_INTEGER : a.sortOrder;
    const sb = b.sortOrder == null ? Number.MAX_SAFE_INTEGER : b.sortOrder;
    if (sa !== sb) return sa - sb;
    return String(a.title || '').localeCompare(String(b.title || ''), 'ru');
  });
}

/** Чат проходит фильтр выбранной папки: null — «Все», NO_FOLDER — «Без папки», иначе id. */
export function matchesFolder(chat, selected) {
  if (selected == null) return true;
  if (selected === NO_FOLDER) return !chat?.chatFolderId;
  return chat?.chatFolderId === selected;
}

/** Список чатов выбранной папки (порядок сервера сохраняется: закреплённые уже сверху). */
export function filterChatsByFolder(chats, selected) {
  return (chats || []).filter((chat) => matchesFolder(chat, selected));
}

/** Выбранная вкладка после удаления папок: удалённая папка → «Все» (как Android loadHead). */
export function ensureSelectionAlive(folders, selected) {
  if (selected == null || selected === NO_FOLDER) return selected;
  return (folders || []).some((f) => f.id === selected) ? selected : null;
}

/** Имя папки для отправки: trim + обрезка до 64 символов (бэк отклонит пустое). */
export function normalizeFolderTitle(title) {
  return String(title ?? '').trim().slice(0, FOLDER_TITLE_MAX);
}