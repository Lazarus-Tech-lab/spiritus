package ru.spiritus.domain;

/** Роль участника. Канал: OWNER/ADMIN пишут, SUBSCRIBER только читает (комментарии — по allowComments). Группа: OWNER/MEMBER. */
public enum ParticipantRole {
    OWNER,
    ADMIN,
    POSTER,
    MEMBER,
    SUBSCRIBER;

    public boolean canWriteToChannel() {
        return this == OWNER || this == ADMIN || this == POSTER;
    }

    /** #253: «Комментарии канала» видят владелец и администраторы. */
    public boolean canModerateComments() {
        return this == OWNER || this == ADMIN;
    }

    public boolean isOwner() { return this == OWNER; }
}
