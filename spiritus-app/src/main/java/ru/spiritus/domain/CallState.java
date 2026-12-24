package ru.spiritus.domain;

/** Состояние звонка 1:1 (#465): RINGING → ACTIVE → ENDED (или RINGING → ENDED). */
public enum CallState { RINGING, ACTIVE, ENDED }
