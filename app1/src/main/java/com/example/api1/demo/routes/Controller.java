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
            Application 1 is running 
            Client IP: %s
            Forwarded IP: %s
            %s
            """.formatted(clientIp, forwardedIp, name != null ? "Name: " + name : "");
    }
}