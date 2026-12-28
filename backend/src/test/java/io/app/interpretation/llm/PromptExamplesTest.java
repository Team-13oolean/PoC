package io.app.interpretation.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.app.interpretation.Classification;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Gli esempi nelle istruzioni devono rispettare le regole che insegnano al modello. */
class PromptExamplesTest {

    private static final Pattern EXAMPLE = Pattern.compile(
            "^<messaggio>\\n(.+)\\n</messaggio>\\n(\\{.+})$", Pattern.MULTILINE);

    @Test
    void classificationExamplesFollowTheSchema() throws Exception {
        assertThat(examples("classificazione")).hasSize(3).allSatisfy(example -> assertThat(
                new LlmTask<>("classificazione", Classification.class, "").parse(example.group(2))
                        .intents()).isNotEmpty());
    }

    @Test
    void orderExamplesCopyTheMessage() throws Exception {
        assertThat(examples("ordine")).hasSize(2).allSatisfy(example -> {
            ExtractedOrder order = new LlmTask<>("ordine", ExtractedOrder.class, "")
                    .parse(example.group(2));
            assertThat(order.lines()).isNotEmpty().allSatisfy(line -> assertCopied(example.group(1),
                    line.sourceText(), line.itemCodeText(), line.unitOfMeasure(), line.description()));
            assertCopied(example.group(1), order.shippingAddress());
        });
    }

    @Test
    void ticketExamplesCopyTheMessage() throws Exception {
        assertThat(examples("assistenza")).hasSize(2).allSatisfy(example -> {
            ExtractedTicket ticket = new LlmTask<>("assistenza", ExtractedTicket.class, "")
                    .parse(example.group(2));
            assertCopied(example.group(1), ticket.description(), ticket.orderReference(),
                    ticket.itemCodeText());
        });
    }

    private static void assertCopied(String message, String... values) {
        assertThat(Stream.of(values).filter(Objects::nonNull)).allSatisfy(
                value -> assertThat(message).contains(value));
    }

    private static List<MatchResult> examples(String name) throws Exception {
        String prompt = new ClassPathResource("prompts/" + name + ".txt")
                .getContentAsString(StandardCharsets.UTF_8);
        return EXAMPLE.matcher(prompt).results().toList();
    }
}
