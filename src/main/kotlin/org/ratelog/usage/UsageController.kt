package org.ratelog.usage

import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping

/** Fork (2026-12-07): Admin > Usage. the admin URL rule is ADMIN / SUPERADMIN only (SecurityConfig). */
@Controller
class UsageController(private val service: ApiUsageService) {

    @GetMapping("/admin/usage")
    fun usage(model: Model): String {
        val days = service.report(14)
        val today = days.first()
        val used = today[UsageSource.mdblist, UsageMetric.sent]
        val limit = service.mdblistDailyLimit
        model.addAttribute("today", today)
        model.addAttribute("history", days)
        model.addAttribute("mdblistLimit", limit)
        model.addAttribute("mdblistPercent", if (limit > 0) minOf(100L, used * 100 / limit) else 0L)
        model.addAttribute("mdblistNearLimit", limit > 0 && used * 100 >= limit * 80L)
        return "admin/usage"
    }
}
