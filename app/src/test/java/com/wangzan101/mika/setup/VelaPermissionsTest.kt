package com.wangzan101.mika.setup

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VelaPermissionsTest {
    @Test
    fun notificationsAreOnlyAskedFromAndroid13() {
        assertFalse(VelaPermissions.Item.Notifications in VelaPermissions.items(32))
        assertTrue(VelaPermissions.Item.Notifications in VelaPermissions.items(33))
    }

    @Test
    fun missingListsEachPermissionOnceAndSkipsGrantedOnes() {
        val granted = setOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val missing = VelaPermissions.missing(34) { it in granted }
        assertFalse(Manifest.permission.RECORD_AUDIO in missing)
        assertTrue(Manifest.permission.READ_CONTACTS in missing)
        assertEquals(missing.distinct(), missing)
    }

    @Test
    fun anItemIsGrantedOnlyWhenAllItsPermissionsAre() {
        val has = { p: String -> p == Manifest.permission.READ_SMS }
        assertFalse(VelaPermissions.granted(VelaPermissions.Item.Sms, 34, has))
        assertTrue(VelaPermissions.granted(VelaPermissions.Item.Sms, 34) { true })
    }

    @Test
    fun askWhileTheSystemStillShowsItsDialog() {
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.READ_SMS)
        assertEquals(VelaPermissions.Next.Ask(missing), VelaPermissions.next(missing, emptySet()) { false })
        // 问过一项,另一项还没问过:照样弹窗
        assertEquals(VelaPermissions.Next.Ask(missing), VelaPermissions.next(missing, setOf(Manifest.permission.CAMERA)) { false })
    }

    @Test
    fun goToAppInfoWhenEverythingLeftWasRefusedForGood() {
        val missing = listOf(Manifest.permission.CAMERA)
        assertEquals(VelaPermissions.Next.OpenAppInfo, VelaPermissions.next(missing, missing.toSet()) { false })
        assertEquals(VelaPermissions.Next.Ask(missing), VelaPermissions.next(missing, missing.toSet()) { true })
        assertEquals(VelaPermissions.Next.Nothing, VelaPermissions.next(emptyList(), emptySet()) { false })
    }
}
