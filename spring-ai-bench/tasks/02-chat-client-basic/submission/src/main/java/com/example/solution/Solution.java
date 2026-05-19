package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;
import reactor.core.publisher.Flux;

public class Solution {
    private final ChatClient chatClient;

    public Solution(ChatClient.Builder builder) {
        this.chatClient = builder
            .defaultSystem("You are a concise operations assistant.")
            .build();
    }

    public String ask(String userText) {
        return chatClient.prompt()
            .user(userText)
            .call()
            .content();
    }

    public Flux<String> stream(String userText) {
        return chatClient.prompt()
            .user(userText)
            .stream()
            .content();
    }
}
