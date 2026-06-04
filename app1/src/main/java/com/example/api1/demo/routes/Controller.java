package com.example.api1.demo.routes;

import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import jakarta.servlet.http.HttpServletRequest;

@RequestMapping("/")
@RestController
public class Controller{

    @GetMapping
    public String hello(HttpServletRequest request, @RequestParam(required = false) String name){
        String clientIp = request.getRemoteAddr();
        String forwardedIp = request.getHeader("X-Forwarded-For");
        return """
        <html>
            <body>
                <h1>Default home (app1)</h1>
                <p>Client IP: %s</p>
                <p>Forwarded IP: %s</p>
                <p>%s</p>
            </body>
        </html>
            """.formatted(clientIp, forwardedIp, name != null ? "Name: " + name : "");
    }
}