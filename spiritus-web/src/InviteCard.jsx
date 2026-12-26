import { useState } from 'react';
import { api, errorText } from './lib/api.js';

// #572: адресная карточка-приглашение в канал/группу. Кнопки видит только адресат при PENDING.
export default function InviteCard({ message, meId, onAccepted, onError, onRefresh }) {
  const inv = message.invite;
  const [busy, setBusy] = useState(false);
  const channel = inv.chatType === 'CHANNEL';
  const mine = !!meId && inv.inviteeId === meId;
  const expired = inv.status === 'PENDING' && inv.expiresAt && new Date(inv.expiresAt).getTime() < Date.now();
  const status = expired ? 'EXPIRED' : inv.status;

  const run = async (fn) => {
    setBusy(true);
    // После ответа (и после 404/409/410) перечитываем карточку сами, не дожидаясь SSE message.updated.
    try { await fn(); } catch (err) { onError(errorText(err)); } finally { setBusy(false); onRefresh?.(); }
  };
  const accept = () => run(async () => {
    const chat = await api.acceptInvite(inv.chatId);
    onAccepted(chat?.id || inv.chatId, chat);
  });
  const decline = () => run(async () => { await api.declineInvite(inv.chatId); });

  let note = null;
  if (status === 'ACCEPTED') note = !mine ? 'Принято' : channel ? 'Вы подписались' : 'Вы вступили';
  else if (status === 'DECLINED') note = 'Отклонено';
  else if (status === 'EXPIRED') note = 'Истекло';
  else if (!mine) note = 'Ожидает ответа';

  return (
    <div className="invite-card">
      <div className="invite-head">
        {inv.avatarUrl
          ? <img className="invite-avatar" src={inv.avatarUrl} alt="" />
          : <div className="invite-avatar invite-avatar-ph">{(inv.title || '?').slice(0, 1)}</div>}
        <div>
          <div className="invite-title">{inv.title}</div>
          <div className="invite-kind">{channel ? 'Канал' : 'Группа'}</div>
        </div>
      </div>
      {note ? <div className="invite-note">{note}</div> : (
        <div className="invite-actions">
          <button type="button" disabled={busy} onClick={(e) => { e.stopPropagation(); accept(); }}>{channel ? 'Подписаться' : 'Вступить'}</button>
          <button type="button" className="secondary" disabled={busy} onClick={(e) => { e.stopPropagation(); decline(); }}>Отклонить</button>
        </div>
      )}
    </div>
  );
}
