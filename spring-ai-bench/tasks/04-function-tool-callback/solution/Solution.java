package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;

public class Solution {

    private final ChatClient chatClient;
    private final ToolCallback weatherTool;

    public Solution(ChatClient.Builder builder, ToolCallback weatherTool) {
        this.chatClient = builder.build();
        this.weatherTool = weatherTool;
    }

    public String answerWithTools(String question) {
        return chatClient.prompt()
                .user(question)
                .toolCallbacks(weatherTool)
                .toolNames("weatherByCity")
                .call()
                .content();
    }
}
