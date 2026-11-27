package com.volkan.c2mblocker.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserBlockStateTest {

    @Test
    fun serviceOffWinsOverEverything() {
        assertEquals(BrowserBlock.ServiceOff, browserBlockState(serviceOn = false, switchOn = true, siteCount = 10))
        assertEquals(BrowserBlock.ServiceOff, browserBlockState(serviceOn = false, switchOn = false, siteCount = 0))
    }

    @Test
    fun switchAndListAreChecked() {
        assertEquals(BrowserBlock.SwitchOff, browserBlockState(serviceOn = true, switchOn = false, siteCount = 10))
        assertEquals(BrowserBlock.EmptyList, browserBlockState(serviceOn = true, switchOn = true, siteCount = 0))
        assertEquals(BrowserBlock.Active, browserBlockState(serviceOn = true, switchOn = true, siteCount = 1))
    }
}
