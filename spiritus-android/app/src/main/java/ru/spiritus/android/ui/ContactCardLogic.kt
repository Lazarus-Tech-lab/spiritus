package ru.spiritus.android.ui

import ru.spiritus.android.data.ContactInfo

/** #586: что показать на карточке-контакте. */
data class ContactCardModel(
    val showWrite: Boolean,
    val showAdd: Boolean,
    val username: String,
)

/** «Добавить в контакты» — только если контакта ещё нет в моих и это не я; «Написать» — не себе. */
fun contactCardModel(info: ContactInfo, selfId: String?): ContactCardModel {
    val me = selfId != null && selfId == info.userId
    return ContactCardModel(showWrite = !me, showAdd = !me && !info.inContacts, username = "@" + info.username)
}
