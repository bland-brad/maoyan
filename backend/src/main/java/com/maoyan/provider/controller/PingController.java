package com.maoyan.provider.controller;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
    public class PingController {

        @GetMapping("/ping")
        public Map<String, String> ping() {
            return Map.of("message", "影院开门了");
        }

        @GetMapping("/version")
        public Map<String, String> version() {
            return Map.of("chapter", "02");
        }
    }
