package com.bdaniel.loyscan.domain

import java.time.Instant

/** How often a card was used and when last (#292): what a reset clears and its Undo puts back. */
data class CardUsage(val useCount: Int, val lastUsedAt: Instant?)
