export default function ReactionBlock({ message, onToggle }) {
  if (!message.reactions || message.reactions.length === 0) return null;
  return (
    <div className="message-reactions">
      {message.reactions.map((r) => (
        <button type="button" key={r.emoji} className="reaction-chip" onClick={() => onToggle(r.emoji)}>
          {r.emoji} {r.count}
        </button>
      ))}
    </div>
  );
}
