package app.bdaniel.loyscan.testing

import java.io.File
import java.util.concurrent.TimeUnit

// The files git tracks, read by the tests that check the whole repo: PublicSafeRepoTest, WikiReferencesTest and
// OldAppIdTest. Unit tests run in the module directory, so the repo root is its parent.

/** The repo's root folder. */
val REPO_ROOT: File = File("..").canonicalFile

/** Every file `git ls-files` lists, repo-relative with `/`, that exists in the working tree. */
val TRACKED_FILES: List<String> by lazy {
    val process = ProcessBuilder("git", "ls-files", "-z").directory(REPO_ROOT).start()
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) { "git ls-files failed" }
    output.split('\u0000').filter { it.isNotEmpty() && File(REPO_ROOT, it).isFile }
}

/** A tracked file is text when it holds no NUL byte. */
fun String.isTrackedText(): Boolean = File(REPO_ROOT, this).readBytes().none { it == 0.toByte() }
