package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.PromptChatMemoryAdvisor;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;

public class Solution {

    private final ChatClient chatClient;

    public Solution(ChatClient.Builder builder) {
        var repository = new InMemoryChatMemoryRepository();
        var memory = MessageWindowChatMemory.builder()
                .chatMemoryRepository(repository)
                .maxMessages(10)
                .build();
        var advisor = PromptChatMemoryAdvisor.builder(memory).build();
        this.chatClient = builder.defaultAdvisors(advisor).build();
    }

    public String reply(String conversationId, String userText) {
        return chatClient.prompt()
                .user(userText)
                .advisors(a -> a.param("conversationId", conversationId))
                .call()
                .content();
    }
}
