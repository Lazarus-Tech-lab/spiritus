import { useEffect, useState } from 'react';
import { api, errorText } from './lib/api.js';

// Переключатель «Что нового от @spiritus» (#697). Включён = не отписан.
export default function ReleaseNotesToggle({ onToast }) {
  const [enabled, setEnabled] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let cancelled = false;
    api.getNotificationSettings().then(
      (s) => {
        if (cancelled) return;
        setEnabled(!s?.releaseNotesOptOut);
        setLoaded(true);
      },
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, []);

  const toggle = async () => {
    if (busy || !loaded) return;
    const prev = enabled;
    setEnabled(!prev);
    setBusy(true);
    try {
      const s = await api.patchNotificationSettings({ releaseNotesOptOut: prev });
      if (s && typeof s.releaseNotesOptOut === 'boolean') setEnabled(!s.releaseNotesOptOut);
    } catch (err) {
      setEnabled(prev);
      onToast?.(errorText(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <button type="button" className="settings-row" role="switch" aria-checked={enabled} disabled={!loaded || busy} onClick={toggle}>
      <span>Что нового от @spiritus</span>
      <span className="muted">{enabled ? 'Вкл' : 'Выкл'}</span>
    </button>
  );
}
