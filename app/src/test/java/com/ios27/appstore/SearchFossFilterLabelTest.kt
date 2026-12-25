package com.ios27.appstore

import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.ui.screens.FossFilterLabelKind
import com.ios27.appstore.ui.screens.resolveFossFilterLabelKind
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFossFilterLabelTest {

    @Test
    fun onlyFdroidOfficialEnabled_resolvesToFdroid() {
        val kind = resolveFossFilterLabelKind(
            listOf(FdroidRepositoryManager.FDROID_OFFICIAL_URL to FdroidRepositoryManager.FDROID_OFFICIAL_URL)
        )
        assertEquals(FossFilterLabelKind.FDROID, kind)
    }

    @Test
    fun onlyIzzyOnDroidEnabled_resolvesToIzzyOnDroid() {
        val kind = resolveFossFilterLabelKind(
            listOf(FdroidRepositoryManager.IZZYONDROID_URL to FdroidRepositoryManager.IZZYONDROID_URL)
        )
        assertEquals(FossFilterLabelKind.IZZYONDROID, kind)
    }

    @Test
    fun bothFdroidAndIzzyOnDroidEnabled_resolvesToFoss() {
        val kind = resolveFossFilterLabelKind(
            listOf(
                FdroidRepositoryManager.FDROID_OFFICIAL_URL to FdroidRepositoryManager.FDROID_OFFICIAL_URL,
                FdroidRepositoryManager.IZZYONDROID_URL to FdroidRepositoryManager.IZZYONDROID_URL
            )
        )
        assertEquals(FossFilterLabelKind.FOSS, kind)
    }

    @Test
    fun customRepoOnlyEnabled_resolvesToFoss() {
        val kind = resolveFossFilterLabelKind(
            listOf("https://repo.example.org/fdroid/repo" to "https://repo.example.org/fdroid/repo")
        )
        assertEquals(FossFilterLabelKind.FOSS, kind)
    }
}
