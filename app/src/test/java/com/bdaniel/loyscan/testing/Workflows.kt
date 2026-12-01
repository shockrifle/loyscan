package com.bdaniel.loyscan.testing

// A GitHub Actions workflow's text, read as far as TestsWorkflowTest needs it (#199, #267). No YAML parser is on the
// test classpath, so a job is the block that starts with its "  <id>:" line under "jobs:", and its steps are the blocks
// that start with "      - " under its "    steps:" line.

/** One step of a job: its 0-based [index], the `name:` (or the `uses:` when it has no name), its `if:` and its text. */
data class WorkflowStep(val index: Int, val label: String, val condition: String?, val text: String)

private fun linesOf(text: String) = text.replace("\r\n", "\n").lines()

private val topLevelKey = Regex("""\S.*""")
private val jobKey = Regex("""  ([A-Za-z0-9_-]+):\s*""")

/** The ids of the jobs under `jobs:` in a workflow's [text], in order. */
fun jobIds(text: String): List<String> {
    val lines = linesOf(text)
    val start = lines.indexOf("jobs:").takeIf { it >= 0 } ?: return emptyList()
    return lines.drop(start + 1)
        .takeWhile { it.isBlank() || !it.matches(topLevelKey) }
        .mapNotNull { jobKey.matchEntire(it)?.groupValues?.get(1) }
}

/** The lines of the job [job], its `  <id>:` line included. Empty when the workflow has no such job. */
fun jobLines(text: String, job: String): List<String> {
    val lines = linesOf(text)
    val jobsAt = lines.indexOf("jobs:").takeIf { it >= 0 } ?: return emptyList()
    val start = (jobsAt + 1 until lines.size).firstOrNull { lines[it] == "  $job:" } ?: return emptyList()
    val end = (start + 1 until lines.size).firstOrNull {
        lines[it].matches(Regex("""  \S.*""")) || lines[it].matches(topLevelKey)
    } ?: lines.size
    return lines.subList(start, end)
}

/** The text of the job [job] (see [jobLines]). */
fun jobText(text: String, job: String): String = jobLines(text, job).joinToString("\n")

/** The steps of the job [job] in a workflow's [text], in order. Empty when the job or its steps aren't there. */
fun workflowSteps(text: String, job: String): List<WorkflowStep> {
    val jobLines = jobLines(text, job)
    val stepsAt = jobLines.indexOf("    steps:").takeIf { it >= 0 } ?: return emptyList()
    val blocks = mutableListOf<MutableList<String>>()
    for (line in jobLines.drop(stepsAt + 1)) {
        when {
            line.startsWith("      - ") -> blocks += mutableListOf("        " + line.removePrefix("      - "))
            line.isNotBlank() && !line.startsWith("      ") -> break // the job's next key after its steps
            else -> blocks.lastOrNull()?.add(line)
        }
    }
    return blocks.mapIndexed { index, block ->
        fun key(name: String) = block.firstOrNull { it.startsWith("        $name: ") }?.substringAfter(": ")?.trim()
        WorkflowStep(index, key("name") ?: key("uses") ?: "step ${index + 1}", key("if"), block.joinToString("\n"))
    }
}

/** The `if:` lines of the job [job] itself (indented 4 spaces), which would skip the whole job. */
fun jobConditions(text: String, job: String): List<String> =
    jobLines(text, job).drop(1).filter { it.startsWith("    if:") }

/** The jobs [job] needs: `needs: x`, `needs: [x, y]`, or a `- x` list under `needs:`. Empty when it has none. */
fun jobNeeds(text: String, job: String): List<String> {
    val lines = jobLines(text, job)
    val at = lines.indexOfFirst { it.startsWith("    needs:") }.takeIf { it >= 0 } ?: return emptyList()
    val inline = lines[at].substringAfter("needs:").trim()
    return when {
        inline.startsWith("[") -> inline.removePrefix("[").removeSuffix("]").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        inline.isNotEmpty() -> listOf(inline)
        else -> lines.drop(at + 1).takeWhile { it.startsWith("      - ") }.map { it.removePrefix("      - ").trim() }
    }
}

/** The job [job]'s `outputs:`, name to expression. Empty when it has none. */
fun jobOutputs(text: String, job: String): Map<String, String> {
    val lines = jobLines(text, job)
    val at = lines.indexOf("    outputs:").takeIf { it >= 0 } ?: return emptyMap()
    return lines.drop(at + 1)
        .takeWhile { it.startsWith("      ") && !it.startsWith("       ") }
        .filterNot { it.trim().startsWith("#") }
        .associate { it.trim().substringBefore(":") to it.substringAfter(": ").trim() }
}
