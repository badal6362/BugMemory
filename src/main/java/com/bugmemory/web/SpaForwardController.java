package com.bugmemory.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Forwards React SPA client-side routes under {@code /app/**} to the static Vite bundle.
 */
@Controller
public class SpaForwardController {

    @GetMapping({
        "/app",
        "/app/",
        "/app/login",
        "/app/register",
        "/app/explorer",
        "/app/history",
        "/app/admin",
        "/app/bug/{id}"
    })
    public String forwardSpa() {
        return "forward:/app/index.html";
    }
}
