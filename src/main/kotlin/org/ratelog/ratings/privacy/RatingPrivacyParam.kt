package org.ratelog.ratings.privacy

/**
 * Fork (2026-12-19): the rate forms' "Private" box. An unticked checkbox sends nothing, so each form puts a hidden
 * `private=false` before the box (`fragments/rating-privacy :: box`): ticked, the request has `private=false,true`.
 * Null (no field at all: an older page, the "Rate it?" nudge) keeps the rating's privacy, and a new rating is public.
 */
object RatingPrivacyParam {
    fun parse(raw: String?): Boolean? {
        if (raw == null) return null
        val values = raw.split(',').map { it.trim().lowercase() }
        return when {
            values.any { it == "true" || it == "on" || it == "1" } -> true
            values.any { it == "false" || it == "off" || it == "0" || it.isEmpty() } -> false
            else -> null
        }
    }
}
