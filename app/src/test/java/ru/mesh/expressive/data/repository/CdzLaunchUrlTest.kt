package ru.mesh.expressive.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URLEncoder

class CdzLaunchUrlTest {

    @Test
    fun unwrapsLauncherActivityUrlAndKeepsEncodedRegistrationForApiDecode() {
        val activity = "https://uchebnik.mos.ru/exam/challenge/123?registration=%7B%22id%22%3A1%7D&context=%7B%22group%22%3A2%7D"
        val launch = "https://school.mos.ru/api/launcher/v1/launch?activity_url=" +
            URLEncoder.encode(activity, "UTF-8")

        val page = CdzSolveClient.derivePageUrl(launch)

        assertEquals("123", CdzSolveClient.challengeOf(page.orEmpty()))
        assertEquals("{\"id\":1}", CdzSolveClient.queryParam(page.orEmpty(), "registration"))
        assertEquals("{\"group\":2}", CdzSolveClient.queryParam(page.orEmpty(), "context"))
    }

    @Test
    fun unwrapsDoubleEncodedActivityUrl() {
        val activity = "https://uchebnik.mos.ru/exam/challenge/456?registration=%7B%22id%22%3A3%7D"
        val onceEncoded = URLEncoder.encode(activity, "UTF-8")
        val twiceEncoded = URLEncoder.encode(onceEncoded, "UTF-8")
        val launch = "https://school.mos.ru/api/launcher/v1/launch?activity_url=$twiceEncoded"

        val page = CdzSolveClient.derivePageUrl(launch)

        assertEquals("456", CdzSolveClient.challengeOf(page.orEmpty()))
        assertEquals("{\"id\":3}", CdzSolveClient.queryParam(page.orEmpty(), "registration"))
    }

    @Test
    fun ordinaryMaterialLaunchIsNotMistakenForNativeChallenge() {
        val launch = "https://school.mos.ru/api/launcher/v1/launch?activity_url=" +
            URLEncoder.encode("https://uchebnik.mos.ru/cms/materials/abc/launch", "UTF-8")

        val page = CdzSolveClient.derivePageUrl(launch)

        assertNull(CdzSolveClient.challengeOf(page.orEmpty()))
    }
}
