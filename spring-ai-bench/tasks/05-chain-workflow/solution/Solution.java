package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;

public class Solution {

    private final ChatClient chatClient;

    public Solution(ChatClient.Builder builder) {
        this.chatClient = builder.defaultSystem("You are a workflow assistant.").build();
    }

    public String runChain(String userInput) {
        String step1 = chatClient.prompt()
                .user("Extract key goals: " + userInput)
                .call()
                .content();
        String step2 = chatClient.prompt()
                .user("Draft plan from goals: " + step1)
                .call()
                .content();
        return chatClient.prompt()
                .user("Return concise final answer from plan: " + step2)
                .call()
                .content();
    }
}
