package red.elevated.phmobile.data

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.screens.PlaylistMarks
import java.io.File
import java.lang.reflect.Proxy

/** The files [accountFiles] names are the ones the stores really write: a rename has to find all of them. */
class AccountRenameTest {
    @get:Rule val temp = TemporaryFolder()
    private val name = "Some_Member"
    /** Sending to the site fails here, and telling the user about it needs Android: only the files count. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private val site = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SiteApi::class.java)) { _, m, _ -> error(m.name) } as SiteApi

    @After fun end() = scope.cancel()

    private fun written(store: (File) -> Unit): List<String> = runBlocking {
        val dir = temp.newFolder()
        store(dir)
        // Not until the store has finished: the one of the waiting changes never does.
        withTimeoutOrNull(10_000) { while (accountFiles(dir, name).none { it.exists() }) delay(5) }
        accountFiles(dir, name).filter { it.exists() }.map { it.relativeTo(dir).path.substringBefore('/').substringBefore('_') }
    }

    @Test fun everyStoreIsFound() {
        assertEquals(listOf("library"), written { LocalLibrary(it, scope, name).recordWatch(VideoSummary(1, "abc", "Sunset", null, null, 60, null, null)) })
        assertEquals(listOf("playlist-marks"), written { PlaylistMarks(it, scope, { name }, { true }, { site }).vote(1, true) })
        assertEquals(listOf("local"), written { SyncQueue(it, scope, { site }, { name }).mirrorFavourites(2, listOf(VideoSummary(1, "abc", "Sunset", null, null, 60, null, null))) })
    }

    @Test fun anotherNameHasOtherFiles() {
        val old = accountFiles(temp.root, name)
        val new = accountFiles(temp.root, "Another_Name")
        assertEquals(old.size, new.size)
        old.zip(new).forEach { (a, b) -> assertNotEquals(a, b) }
        // Capitals only change the name of one of them.
        assertTrue(accountFiles(temp.root, name.lowercase()).zip(old).count { (a, b) -> a != b } == 1)
    }
}
