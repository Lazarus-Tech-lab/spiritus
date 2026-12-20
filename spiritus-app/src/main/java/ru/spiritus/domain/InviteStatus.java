package ru.spiritus.domain;

/** Статус приглашения в канал (#53). */
public enum InviteStatus {
    PENDING,
    ACCEPTED,
    REJECTED;

    public boolean isPending() { return this == PENDING; }
}