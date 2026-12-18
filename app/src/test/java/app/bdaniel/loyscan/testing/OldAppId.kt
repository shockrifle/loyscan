package app.bdaniel.loyscan.testing

// The app's first ID used a domain the project doesn't hold; #323 moved it. OldAppIdTest checks the rule on snippets
// first, then on the files `git ls-files` lists. wiki/decisions/2026-12-18-app-id-from-our-own-domain.md

/** The old ID's two spellings, built from parts so no file holding this code matches them. */
private val OLD_SPELLINGS = listOf("com" + ".bdaniel", "com" + "/bdaniel")

/**
 * Where the file at [path], holding [text] (null for a binary file), names the old ID: "path" for its path, "line N"
 * for each line of its text.
 */
fun oldAppIdProblems(path: String, text: String?): List<String> {
    val inPath = if (OLD_SPELLINGS.any { it in path }) listOf("path") else emptyList()
    val inText = text.orEmpty().lines().withIndex()
        .filter { (_, line) -> OLD_SPELLINGS.any { it in line } }
        .map { (index, _) -> "line ${index + 1}" }
    return inPath + inText
}
