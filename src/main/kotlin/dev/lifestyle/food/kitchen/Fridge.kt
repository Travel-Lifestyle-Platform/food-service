package dev.lifestyle.food.kitchen

/** The hypothetical fridge: what is probably at home, from purchases alone (shown as "AI", but these rules). Pure. */
object Fridge {

	enum class Level { PLENTY, LITTLE, OUT }

	// Bought for a recipe before the rhythm is known: counts as at home this many days.
	const val RECIPE_DAYS = 2

	/**
	 * Days since the purchase against the usual gap: under half → plenty, under the gap → a little left, else probably out.
	 * Each "cooked" since the purchase takes one more level down. Null = not in the fridge (nothing learned yet).
	 */
	fun level(rhythmDays: Int?, daysSince: Int?, boughtForRecipe: Boolean, timesUsed: Int): Level? {
		if (daysSince == null) return null
		val base = when {
			rhythmDays != null -> when {
				daysSince * 2 < rhythmDays -> Level.PLENTY
				daysSince < rhythmDays -> Level.LITTLE
				else -> Level.OUT
			}
			boughtForRecipe && daysSince <= RECIPE_DAYS -> Level.PLENTY
			else -> return null
		}
		return Level.entries[minOf(base.ordinal + timesUsed, Level.OUT.ordinal)]
	}
}
