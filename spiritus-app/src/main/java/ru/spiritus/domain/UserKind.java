package ru.spiritus.domain;

/** #690: тип учётной записи. USER — человек; BOT — бот (username оканчивается на «bot»); SYSTEM — системный аккаунт. */
public enum UserKind {
    USER, BOT, SYSTEM
}
