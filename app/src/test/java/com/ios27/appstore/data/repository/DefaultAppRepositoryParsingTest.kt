package com.ios27.appstore.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultAppRepositoryParsingTest {

    @Test
    fun parsesGithubOwnerAndRepoFormats() {
        assertEquals(
            "GrapheneOS" to "Apps",
            DefaultAppRepository.parseGithubRepo("https://github.com/GrapheneOS/Apps")
        )
        assertEquals(
            "TeamNewPipe" to "NewPipe",
            DefaultAppRepository.parseGithubRepo("https://github.com/TeamNewPipe/NewPipe.git")
        )
        assertEquals(
            "FooOrg" to "BarRepo",
            DefaultAppRepository.parseGithubRepo("https://github.com/FooOrg/BarRepo/tree/main")
        )
        assertEquals(
            "owner" to "repo",
            DefaultAppRepository.parseGithubRepo("http://github.com/owner/repo/")
        )
    }

    @Test
    fun ignoresNonGithubOrMalformedUrls() {
        assertNull(DefaultAppRepository.parseGithubRepo(null))
        assertNull(DefaultAppRepository.parseGithubRepo(""))
        assertNull(DefaultAppRepository.parseGithubRepo("https://gitlab.com/foo/bar"))
        assertNull(DefaultAppRepository.parseGithubRepo("https://github.com/onlyowner"))
    }
}
