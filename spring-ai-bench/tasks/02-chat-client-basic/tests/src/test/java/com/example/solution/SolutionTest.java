package com.example.solution;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import reactor.core.publisher.Flux;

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
@MockitoSettings(strictness = Strictness.LENIENT)
class SolutionTest {

    @Mock
    ChatModel chatModel;

    @Captor
    ArgumentCaptor<Prompt> promptCaptor;

    @BeforeEach
    void setup() {
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        given(chatModel.call(promptCaptor.capture()))
                .willReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("sync-response")))));
        given(chatModel.stream(promptCaptor.capture()))
                .willReturn(Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("stream-response"))))));
    }

    @Test
    void askUsesSystemPromptAndReturnsContent() {
        var solution = new Solution(org.springframework.ai.chat.client.ChatClient.builder(chatModel));
        var content = solution.ask("hello");
        assertThat(content).isEqualTo("sync-response");
        assertThat(promptCaptor.getValue().getInstructions().get(0).getText())
                .contains("concise operations assistant");
    }

    @Test
    void streamReturnsFluxContent() {
        var solution = new Solution(org.springframework.ai.chat.client.ChatClient.builder(chatModel));
        var content = solution.stream("hello").collectList().block();
        assertThat(content).containsExactly("stream-response");
    }
}
