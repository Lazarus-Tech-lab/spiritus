package ru.spiritus.domain;

/** Роль участника. Канал: OWNER/ADMIN/POSTER пишут, SUBSCRIBER только читает (комментарии — по allowComments). Группа: OWNER/MEMBER. */
public enum ParticipantRole {
    OWNER,
    ADMIN,
    POSTER,
    MEMBER,
    SUBSCRIBER;

    public boolean canWriteToChannel() {
        return this == OWNER || this == ADMIN || this == POSTER;
    }

    public boolean isOwner() { return this == OWNER; }
}
