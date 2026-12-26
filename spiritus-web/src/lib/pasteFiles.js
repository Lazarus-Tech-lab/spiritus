// #634: файлы из буфера обмена. Формат вставки различается в браузерах:
// clipboardData.files есть не везде, Chrome для скриншотов даёт items kind=file.
export function pastedFiles(clipboardData) {
  const files = clipboardData?.files ? [...clipboardData.files] : [];
  if (files.length) return files;
  const items = clipboardData?.items ? [...clipboardData.items] : [];
  return items
    .filter((item) => item.kind === 'file')
    .map((item) => item.getAsFile?.())
    .filter(Boolean);
}
