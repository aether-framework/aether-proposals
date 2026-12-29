/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */


package de.splatgames.aether.proposals.server.proposal.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the stored form of proposal text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContentCodecTest {

    @Test
    @DisplayName("a full text reads back equal, including retired text and characters outside the BMP")
    void roundTrip() {
        final ProposalContent content = new ProposalContent("Emoji \uD83D\uDE00 and e\u0301", "bonsai",
                Map.of("target", "0.2.0"), Map.of("summary", "Line\r\nCRLF\ttab"),
                new RetiredContent(Map.of("issues", "#1"), Map.of("design~2", "old"), List.of("kanji")));

        assertThat(ContentCodec.read(ContentCodec.write(content), ContentCodec.FORMAT.current())).isEqualTo(content);
    }

    @Test
    @DisplayName("writing is deterministic: equal texts give equal bytes")
    void deterministic() {
        final ProposalContent first = new ProposalContent("T", null, Map.of("b", "2", "a", "1"),
                Map.of("z", "x", "y", "w"), null);
        final ProposalContent second = new ProposalContent("T", null, Map.of("a", "1", "b", "2"),
                Map.of("y", "w", "z", "x"), null);

        assertThat(ContentCodec.write(first)).isEqualTo(ContentCodec.write(second));
    }

    @Test
    @DisplayName("empty values are not stored, so an emptied section equals one never written")
    void emptyValues() {
        assertThat(new ProposalContent("T", "", Map.of("a", ""), Map.of("s", ""), null))
                .isEqualTo(ProposalContent.titled("T"));
    }

    @Test
    @DisplayName("a value that is not a string is refused")
    void wrongType() {
        assertThatIllegalArgumentException().isThrownBy(() -> ContentCodec.read(
                "{\"title\":\"T\",\"sections\":{\"a\":1}}", ContentCodec.FORMAT.current()));
    }
}
