package dev.spearhead.pluskey.backend.shizuku

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StaleListenerReaperTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val name = "dev.spearhead.pluskey:listener"

    private fun proc(root: File, pid: String, cmdline: String, uid: Int) {
        val dir = File(root, pid).apply { mkdirs() }
        // Real cmdline: name, then NUL padding.
        File(dir, "cmdline").writeBytes(cmdline.toByteArray() + ByteArray(8))
        File(dir, "status").writeText("Name:\tx\nUid:\t$uid\t$uid\t$uid\t$uid\nGid:\t$uid\n")
    }

    @Test
    fun findsOlderCopyWithSameNameAndUid() {
        val root = tmp.newFolder("proc")
        proc(root, "100", name, 2000)
        proc(root, "200", name, 2000)
        assertEquals(listOf(100), StaleListenerReaper.findStalePids(root, name, selfPid = 200, selfUid = 2000))
    }

    @Test
    fun skipsSelfOtherNamesOtherUidsAndNonPidEntries() {
        val root = tmp.newFolder("proc")
        proc(root, "200", name, 2000) // self
        proc(root, "300", "dev.spearhead.pluskey", 2000) // main app name
        proc(root, "400", "$name.evil", 2000) // prefix only
        proc(root, "500", name, 10640) // same name, other uid
        File(root, "self").mkdirs()
        File(root, "sys").mkdirs()
        assertEquals(emptyList<Int>(), StaleListenerReaper.findStalePids(root, name, selfPid = 200, selfUid = 2000))
    }

    @Test
    fun returnsAllStaleCopiesSorted() {
        val root = tmp.newFolder("proc")
        proc(root, "900", name, 2000)
        proc(root, "50", name, 2000)
        proc(root, "200", name, 2000)
        assertEquals(listOf(50, 900), StaleListenerReaper.findStalePids(root, name, selfPid = 200, selfUid = 2000))
    }

    @Test
    fun unreadableProcIsEmpty() {
        val missing = File(tmp.root, "nope")
        assertEquals(emptyList<Int>(), StaleListenerReaper.findStalePids(missing, name, 1, 2000))
    }
}
