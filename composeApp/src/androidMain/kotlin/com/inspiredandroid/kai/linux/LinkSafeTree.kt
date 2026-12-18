package com.inspiredandroid.kai.linux

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Total size of the regular files under [root], in bytes.
 *
 * Symlinks are neither followed nor counted: they are aliases, and whatever they
 * point at is measured where it really lives. That matters twice. A merged-usr
 * rootfs aliases real content (`/bin -> usr/bin` in bookworm is the same bytes),
 * so following it counts files twice. And Debian's `/usr/share/doc` node packages
 * link to each other in a cycle, so a walk that resolved links would re-list the
 * same directories until the kernel's symlink limit cut the path, which can take
 * longer than the app will live.
 *
 * `walkFileTree` without `FOLLOW_LINKS` is already an `lstat` per entry, so
 * directory, regular-file and link checks all come from one attribute read.
 */
internal fun directorySizeBytes(root: File): Long {
    if (!root.exists()) return 0L
    var total = 0L
    try {
        Files.walkFileTree(
            root.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            },
        )
    } catch (_: IOException) {
        // Unreadable root: report what was measured.
    }
    return total
}

/**
 * Gives the app write access to every real directory under [root], which is what
 * makes a freshly extracted (root-owned, mode 0555 in places) rootfs usable.
 *
 * Links are not followed, for the same reason [directorySizeBytes] does not.
 */
internal fun makeDirectoriesWritable(root: File) {
    if (!root.isDirectory) return
    try {
        Files.walkFileTree(
            root.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!Files.isWritable(dir)) dir.toFile().setWritable(true, true)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            },
        )
    } catch (_: IOException) {
        // Unreadable root: nothing left to make writable.
    }
}
