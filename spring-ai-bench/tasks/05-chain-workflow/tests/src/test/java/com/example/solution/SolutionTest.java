package com.example.solution;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SolutionTest {

    @Mock
    ChatModel chatModel;

    @Captor
    ArgumentCaptor<Prompt> promptCaptor;

    @BeforeEach
    void setup() {
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        given(chatModel.call(promptCaptor.capture()))
                .willReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("step-1")))))
                .willReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("step-2")))))
                .willReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("final")))));
    }

    @Test
    void runChainExecutesThreeStepFlow() {
        var solution = new Solution(org.springframework.ai.chat.client.ChatClient.builder(chatModel));
        var result = solution.runChain("plan crew rotation");
        assertThat(result).isEqualTo("final");
        assertThat(promptCaptor.getAllValues()).hasSize(3);
    }
}
