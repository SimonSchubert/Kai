package com.inspiredandroid.kai.sandbox

import com.inspiredandroid.kai.linux.directorySizeBytes
import com.inspiredandroid.kai.linux.makeDirectoriesWritable
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SandboxDiskUsageTest {

    private val megabyte = 1024L * 1024

    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("kai-disk-usage").toFile()
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `link to a sibling directory does not re-count it`() {
        val a = directory("a")
        val b = directory("b")
        writeMegabyte(File(a, "payload.bin"))
        link(File(a, "to-b"), "../b")
        link(File(b, "to-a"), "../a")

        // A single link per directory only lengthens the path, so a walk that
        // followed it would return after ~41 visits — with the payload counted
        // once per visit. This is the value regression guard; the branching test
        // below is the one that stalls.
        assertEquals(megabyte, sizeWithin(10))
    }

    @Test
    fun `branching symlink loops do not stall the walk`() {
        // The shape of Debian's /usr/share/doc node packages: every directory
        // links to every other, so each level doubles the frontier instead of
        // just adding a link to the path — a walk that followed them would need
        // on the order of 2^40 visits before the kernel's symlink limit helps.
        branchingLoopTree()

        assertEquals(0L, sizeWithin(10))
    }

    @Test
    fun `symlinked file is counted where it lives`() {
        writeMegabyte(File(root, "real.bin"))
        link(File(root, "alias.bin"), "real.bin")

        assertEquals(megabyte, sizeWithin(10))
    }

    @Test
    fun `symlink pointing outside the tree adds nothing`() {
        val outside = Files.createTempDirectory("kai-disk-usage-outside").toFile()
        try {
            writeMegabyte(File(outside, "elsewhere.bin"))
            link(File(root, "outside"), outside.absolutePath)

            assertEquals(0L, sizeWithin(10))
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun `real files nested in directories are still counted`() {
        val nested = directory("a/b/c")
        writeMegabyte(File(nested, "one.bin"))
        writeMegabyte(File(nested, "two.bin"))

        assertEquals(2 * megabyte, sizeWithin(10))
    }

    @Test
    fun `giving write access terminates on a link loop`() {
        val (x, y, _) = branchingLoopTree()
        x.setWritable(false, false)
        y.setWritable(false, false)

        val worker = thread(isDaemon = true) { makeDirectoriesWritable(root) }
        worker.join(TimeUnit.SECONDS.toMillis(10))

        assertFalse(worker.isAlive, "makeDirectoriesWritable did not finish within 10s")
        assertTrue(Files.isWritable(x.toPath()))
        assertTrue(Files.isWritable(y.toPath()))
    }

    private fun sizeWithin(seconds: Long): Long {
        var size = -1L
        val worker = thread(isDaemon = true) { size = directorySizeBytes(root) }
        worker.join(TimeUnit.SECONDS.toMillis(seconds))
        assertFalse(worker.isAlive, "walk did not finish within ${seconds}s")
        return size
    }

    /** Three directories that each link to the other two. */
    private fun branchingLoopTree(): Triple<File, File, File> {
        val x = directory("x")
        val y = directory("y")
        val z = directory("z")
        link(File(x, "to-y"), "../y")
        link(File(x, "to-z"), "../z")
        link(File(y, "to-x"), "../x")
        link(File(y, "to-z"), "../z")
        link(File(z, "to-x"), "../x")
        link(File(z, "to-y"), "../y")
        return Triple(x, y, z)
    }

    private fun directory(name: String): File = File(root, name).apply { mkdirs() }

    private fun writeMegabyte(file: File) {
        file.writeBytes(ByteArray(megabyte.toInt()))
    }

    private fun link(link: File, target: String) {
        Files.createSymbolicLink(link.toPath(), File(target).toPath())
    }
}
