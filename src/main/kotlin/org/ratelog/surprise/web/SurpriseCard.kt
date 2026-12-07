package org.ratelog.surprise.web

import org.ratelog.surprise.SurprisePick
import org.ratelog.surprise.SurpriseTitle
import org.springframework.ui.Model

/**
 * The model of the Surprise me card (`fragments/surprise :: card`): the pick, how many titles were in the draw, the
 * Pick again link (the same endpoint with this pick excluded) and what to say when there was nothing to pick from.
 */
data class SurpriseCard(
    val title: SurpriseTitle?,
    val count: Int,
    val againHref: String,
    val emptyKey: String,
) {
    /** Pick again only makes sense when another title can come up. */
    val canPickAgain: Boolean get() = title != null && count > 1

    fun addTo(model: Model) {
        model.addAttribute("surprise", this)
    }

    companion object {
        const val FRAGMENT = "fragments/surprise :: card"

        fun of(pick: SurprisePick, againHref: String, emptyKey: String) =
            SurpriseCard(pick.title, pick.count, againHref, emptyKey)
    }
}
