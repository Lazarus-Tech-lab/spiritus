"""Data transfer objects mirroring the Spiritus API (see postman collection)."""

from dataclasses import dataclass, field
from typing import List, Optional


@dataclass
class Attachment:
    id: str = ""
    message_id: str = ""
    kind: str = ""
    file_name: str = ""
    content_type: str = ""
    size_bytes: int = 0
    sticker_id: str = ""
    sticker_pack_id: str = ""
    processing_status: str = ""
    created_at: str = ""

    @property
    def is_image(self) -> bool:
        return self.kind == "IMAGE" or self.content_type.startswith("image/")

    @property
    def content_url(self, base: str) -> str:
        return f"{base}/api/attachments/{self.id}/content" if self.id else ""

    @classmethod
    def from_json(cls, o: dict) -> "Attachment":
        return cls(
            id=o.get("id", ""),
            message_id=o.get("messageId", ""),
            kind=o.get("kind", ""),
            file_name=o.get("fileName", ""),
            content_type=o.get("contentType", ""),
            size_bytes=int(o.get("sizeBytes", 0) or 0),
            sticker_id=o.get("stickerId", ""),
            sticker_pack_id=o.get("stickerPackId", ""),
            processing_status=o.get("processingStatus", ""),
            created_at=o.get("createdAt", ""),
        )


@dataclass
class Reaction:
    emoji: str = ""
    count: int = 0
    mine: bool = False

    @classmethod
    def from_json(cls, o: dict) -> "Reaction":
        return cls(
            emoji=o.get("emoji", ""),
            count=int(o.get("count", 0) or 0),
            mine=bool(o.get("mine", False)),
        )


@dataclass
class Message:
    id: str = ""
    chat_id: str = ""
    sender_id: str = ""
    sender_name: str = ""
    body: str = ""
    created_at: str = ""
    edited_at: str = ""
    deleted: bool = False
    attachments: List[Attachment] = field(default_factory=list)
    reactions: List[Reaction] = field(default_factory=list)
    my_reaction: Optional[str] = None

    @classmethod
    def from_json(cls, o: dict, self_id: str) -> "Message":
        reactions = [Reaction.from_json(r) for r in o.get("reactions", []) or []]
        mine = next((r.emoji for r in reactions if r.mine), None)
        return cls(
            id=o.get("id", ""),
            chat_id=o.get("chatId", ""),
            sender_id=o.get("senderId", ""),
            body=o.get("body", ""),
            created_at=o.get("createdAt", ""),
            edited_at=o.get("editedAt", ""),
            deleted=bool(o.get("deleted", False)),
            attachments=[Attachment.from_json(a) for a in o.get("attachments", []) or []],
            reactions=reactions,
            my_reaction=mine,
        )

    @property
    def is_self(self) -> bool:
        return bool(self.sender_id) and self.sender_id == self_id  # set by view model


@dataclass
class Participant:
    user_id: str = ""
    username: str = ""
    display_name: str = ""
    avatar_url: str = ""
    online: bool = False

    @classmethod
    def from_json(cls, o: dict) -> "Participant":
        return cls(
            user_id=o.get("userId", ""),
            username=o.get("username", ""),
            display_name=o.get("displayName", ""),
            avatar_url=o.get("avatarUrl", ""),
            online=bool(o.get("online", False)),
        )


@dataclass
class Chat:
    id: str = ""
    type: str = ""
    title: str = ""
    participants: List[Participant] = field(default_factory=list)
    last_message: Optional[Message] = None
    unread_count: int = 0
    role: str = ""
    allow_comments: bool = False

    @classmethod
    def from_json(cls, o: dict, self_id: str) -> "Chat":
        lm = o.get("lastMessage")
        return cls(
            id=o.get("id", ""),
            type=o.get("type", ""),
            title=o.get("title", ""),
            participants=[Participant.from_json(p) for p in o.get("participants", []) or []],
            last_message=Message.from_json(lm, self_id) if isinstance(lm, dict) else None,
            unread_count=int(o.get("unreadCount", 0) or 0),
            role=o.get("role", ""),
            allow_comments=bool(o.get("allowComments", False)),
        )

    def display_title(self, self_id: str) -> str:
        if self.type in ("DIRECT", "SECRET"):
            for p in self.participants:
                if p.user_id != self_id:
                    return p.display_name or p.username
        if self.title:
            return self.title
        if self.participants:
            return self.participants[0].display_name or self.participants[0].username
        return self.title

    def other(self, self_id: str) -> Optional[Participant]:
        for p in self.participants:
            if p.user_id != self_id:
                return p
        return None


@dataclass
class Auth:
    id: str = ""
    username: str = ""
    display_name: str = ""
    access_token: str = ""
    token_type: str = ""

    @classmethod
    def from_json(cls, o: dict) -> "Auth":
        return cls(
            id=o.get("id", ""),
            username=o.get("username", ""),
            display_name=o.get("displayName", ""),
            access_token=o.get("accessToken", ""),
            token_type=o.get("tokenType", ""),
        )
