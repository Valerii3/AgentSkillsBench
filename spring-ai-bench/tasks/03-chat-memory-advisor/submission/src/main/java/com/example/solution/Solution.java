package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ChatMemoryAdvisor;
import org.springframework.ai.chat.memory.InMemoryChatMemoryStore;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;

public class Solution {
    private final ChatClient chatClient;
    private final InMemoryChatMemoryStore chatMemoryStore;

    public Solution(ChatClient.Builder builder) {
        this.chatMemoryStore = new InMemoryChatMemoryStore();

        this.chatClient = builder
            .defaultAdvisors(new ChatMemoryAdvisor(
                new MessageWindowChatMemory(
                    this.chatMemoryStore,
                    10,
                    "conversationId"
                )
            ))
            .build();
    }

    public String reply(String conversationId, String userText) {
        return chatClient.prompt()
            .user(userText)
            .param("conversationId", conversationId)
            .call()
            .content();
    }
}
