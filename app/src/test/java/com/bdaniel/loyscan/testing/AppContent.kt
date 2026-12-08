package com.bdaniel.loyscan.testing

/**
 * One of Play Console's App content answers in `play/app-content.md` (#75): its bullet [text] word for word, the
 * privacy policy bullets it rests on ([policyBullets], each the text of a [ListingClaim] of the policy), and tests of its
 * own beyond those bullets' ([extraTests]).
 */
data class AppContentAnswer(val text: String, val policyBullets: List<String>, val extraTests: List<String> = emptyList())

/** The tests behind this answer: those of the policy [claims] it cites, then its own, each once. */
fun AppContentAnswer.tests(claims: List<ListingClaim>): List<String> =
    (policyBullets.flatMap { bullet -> claims.filter { it.text == bullet }.flatMap { it.tests } } + extraTests).distinct()

/**
 * What is wrong with [document]'s answers: a `- ` bullet that is neither one of [answers] nor one of [readByHand]; an
 * answer or a hand-read line that is no bullet any more; a cited policy bullet that is no `- ` bullet of [policy], or no
 * claim of [claims]; an answer with no test.
 */
fun answerProblems(
    document: String,
    answers: List<AppContentAnswer>,
    readByHand: List<String>,
    policy: String,
    claims: List<ListingClaim>,
): List<String> {
    val bullets = bullets(document)
    val known = answers.map { it.text } + readByHand
    val unanswered = bullets.filterNot { it in known }.map { "no answer for the bullet: $it" }
    val gone = known.filterNot { it in bullets }.map { "not in the answers: $it" }
    val cited = answers.flatMap { it.policyBullets }.distinct()
    val notInPolicy = cited.filterNot { it in bullets(policy) }.map { "not a bullet of the policy: $it" }
    val noClaim = cited.filterNot { bullet -> claims.any { it.text == bullet } }.map { "no policy claim for: $it" }
    val untested = answers.filter { it.tests(claims).isEmpty() }.map { "no test for: ${it.text}" }
    return unanswered + gone + notInPolicy + noClaim + untested
}

private fun bullets(markdown: String): List<String> =
    markdown.lines().filter { it.startsWith(POLICY_BULLET) }.map { it.removePrefix(POLICY_BULLET) }
