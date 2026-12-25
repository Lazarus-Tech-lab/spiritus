package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TabletLayoutTest {
    @Test fun noSidePanelKeepsUserChoice() {
        assertEquals(ListColumnMode.FULL, TabletLayout.listMode(800, false, false))
        assertEquals(ListColumnMode.COLLAPSED, TabletLayout.listMode(800, false, true))
    }

    @Test fun landscapeFitsEverything() {
        assertEquals(ListColumnMode.FULL, TabletLayout.listMode(1280, true, false))
    }

    @Test fun portraitCollapsesList() {
        assertEquals(ListColumnMode.COLLAPSED, TabletLayout.listMode(900, true, false))
    }

    @Test fun narrowHidesList() {
        assertEquals(ListColumnMode.HIDDEN, TabletLayout.listMode(700, true, false))
        assertEquals(ListColumnMode.HIDDEN, TabletLayout.listMode(700, true, true))
    }
}
