package org.ratelog.user.login

import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam

@Controller
class LoginController {

    @GetMapping("/login")
    fun loginPage(
        // Fork (share links, 2026-12-06): the page to return to after signing in; the form posts it back.
        @RequestParam(LoginNext.PARAMETER, required = false) next: String?,
        model: Model,
    ): String {
        model.addAttribute("loginNext", LoginNext.safe(next))
        return "login"
    }
}
