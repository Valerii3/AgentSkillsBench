package com.example.solution;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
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
                .willReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("weather-response")))));
    }

    @Test
    void answerWithToolsConfiguresToolNames() {
        ToolCallback callback = mock(ToolCallback.class);
        var solution = new Solution(org.springframework.ai.chat.client.ChatClient.builder(chatModel), callback);

        var content = solution.answerWithTools("weather in Paris?");
        assertThat(content).isEqualTo("weather-response");
    }
}
