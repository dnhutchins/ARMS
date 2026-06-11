package edu.virginia.arms.controller.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Web controller for public and authenticated UI pages.
 */
@Controller
public class WebController {

    @Value("${spring.profiles.active:prod}")
    private String activeProfile;

    /**
     * Login page.
     * GET /login
     */
    @GetMapping("/login")
    public String login(Model model) {
        model.addAttribute("activeProfile", activeProfile);
        return "login";
    }
}
