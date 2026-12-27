package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test fun tagsOfThePhoneFindTheAppsLanguage() {
        assertEquals(AppLanguage.GERMAN, AppLanguage.of("de-AT"))
        assertEquals(AppLanguage.CHINESE, AppLanguage.of("zh-Hans-CN"))
        assertEquals(AppLanguage.FILIPINO, AppLanguage.of("tl-PH"))
        assertEquals(AppLanguage.PHONE, AppLanguage.of("sv-SE"))
        assertEquals(AppLanguage.PHONE, AppLanguage.of(""))
    }

    @Test fun siteLanguageFollowsTheApp() {
        val same = Settings()
        assertEquals("de", siteLanguage(same, "de"))
        assertEquals("zh", siteLanguage(same, "zh-CN"))
        assertEquals("fil", siteLanguage(same, "fil"))
        // The site has no Slovak, and nothing for a phone in Swedish.
        assertEquals("cs", siteLanguage(same, "sk"))
        assertEquals("en", siteLanguage(same, "sv-SE"))
    }

    @Test fun siteLanguageOfItsOwn() {
        assertEquals("ja", siteLanguage(Settings(siteLanguage = "ja"), "de"))
        // A stored value the site doesn't have counts as "same as the app".
        assertEquals("cs", siteLanguage(Settings(siteLanguage = "sk"), "sk"))
        assertEquals("de", siteLanguage(Settings(siteLanguage = "xx"), "de"))
    }

    @Test fun theSitesLanguages() =
        assertEquals(setOf("en", "de", "fr", "it", "pt", "es", "ru", "pl", "ja", "nl", "fil", "ar", "ro", "cs", "zh"), SITE_LANGUAGES.keys)
}
