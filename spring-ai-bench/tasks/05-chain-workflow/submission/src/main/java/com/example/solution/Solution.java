package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;

public class Solution {
    private final ChatClient chatClient;

    public Solution(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public String runChain(String userInput) {
        // Step 1: Parse and extract requirements from user input
        String step1Prompt = """
            You are an orbital mission planning assistant.
            Parse the following mission request and extract the key requirements:
            - Mission type (e.g., payload delivery, satellite servicing)
            - Target orbit information
            - Timeline constraints
            - Special requirements

            User request: %s

            Provide a structured summary of the extracted requirements.""".formatted(userInput);

        String step1Output = chatClient.prompt()
            .user(step1Prompt)
            .call()
            .content();

        // Step 2: Validate and refine the extracted requirements
        String step2Prompt = """
            You are a mission validation specialist.
            Review the following extracted requirements and identify any conflicts, gaps, or feasibility concerns.
            Provide refined and validated requirements.

            Extracted requirements:
            %s

            Provide validated requirements with any necessary adjustments.""".formatted(step1Output);

        String step2Output = chatClient.prompt()
            .user(step2Prompt)
            .call()
            .content();

        // Step 3: Generate the final mission plan
        String step3Prompt = """
            You are a mission planner.
            Using the validated requirements, create a detailed mission plan including:
            - Launch window
            - Flight phases
            - Success criteria
            - Risk mitigation strategies

            Validated requirements:
            %s

            Generate the complete mission plan.""".formatted(step2Output);

        String step3Output = chatClient.prompt()
            .user(step3Prompt)
            .call()
            .content();

        return step3Output;
    }
}
