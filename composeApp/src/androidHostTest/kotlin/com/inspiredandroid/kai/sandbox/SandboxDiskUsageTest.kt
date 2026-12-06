package com.inspiredandroid.kai.sandbox

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SandboxDiskUsageTest {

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
    fun `directory symlink loops do not stall the walk`() {
        val a = directory("a")
        val b = directory("b")
        writeMegabyte(File(a, "payload.bin"))
        link(File(a, "to-b"), "../b")
        link(File(b, "to-a"), "../a")

        // Following the pair would re-list the same two directories until the
        // kernel's symlink limit cuts each path, so this only returns at all once
        // the walk stops resolving links.
        assertEquals(1L, measureWithin(10))
    }

    @Test
    fun `symlinked file is counted where it lives`() {
        writeMegabyte(File(root, "real.bin"))
        link(File(root, "alias.bin"), "real.bin")

        assertEquals(1L, measureWithin(10))
    }

    @Test
    fun `symlink pointing outside the tree adds nothing`() {
        val outside = Files.createTempDirectory("kai-disk-usage-outside").toFile()
        try {
            writeMegabyte(File(outside, "elsewhere.bin"))
            link(File(root, "outside"), outside.absolutePath)

            assertEquals(0L, measureWithin(10))
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun `real files nested in directories are still counted`() {
        val nested = directory("a/b/c")
        writeMegabyte(File(nested, "one.bin"))
        writeMegabyte(File(nested, "two.bin"))

        assertEquals(2L, measureWithin(10))
    }

    private fun measureWithin(seconds: Long): Long {
        var megabytes = -1L
        val worker = thread(isDaemon = true) { megabytes = diskUsageMB(root) }
        worker.join(TimeUnit.SECONDS.toMillis(seconds))
        assertFalse(worker.isAlive, "disk usage walk did not finish within ${seconds}s")
        return megabytes
    }

    private fun directory(name: String): File = File(root, name).apply { mkdirs() }

    private fun writeMegabyte(file: File) {
        file.writeBytes(ByteArray(1024 * 1024))
    }

    private fun link(link: File, target: String) {
        Files.createSymbolicLink(link.toPath(), File(target).toPath())
    }
}
