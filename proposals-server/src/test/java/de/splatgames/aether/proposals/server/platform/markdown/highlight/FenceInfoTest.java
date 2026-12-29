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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how a fence's info string is read and what the value types of highlighting accept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FenceInfoTest {

    @Test
    @DisplayName("the first word is the language, in lower case; the rest are options")
    void languageAndOptions() {
        assertThat(FenceInfo.parse("XINI no-check")).isEqualTo(new FenceInfo("XINI no-check", "xini",
                List.of("no-check")));
        assertThat(FenceInfo.parse("  xini,fails=XINI1143 ")).isEqualTo(new FenceInfo("xini,fails=XINI1143",
                "xini", List.of("fails=XINI1143")));
        assertThat(FenceInfo.parse("xini , ignore")).extracting(FenceInfo::options).isEqualTo(List.of("ignore"));
    }

    @Test
    @DisplayName("no info string, a blank one or one starting with a comma names no language")
    void noLanguage() {
        assertThat(FenceInfo.parse(null).language()).isNull();
        assertThat(FenceInfo.parse("   ").language()).isNull();
        assertThat(FenceInfo.parse(",xini").language()).isNull();
    }

    @Test
    @DisplayName("invalid, no-check, ignore and fails= skip the check; other options do not")
    void skipsCheck() {
        assertThat(FenceInfo.parse("xini invalid").skipsCheck()).isTrue();
        assertThat(FenceInfo.parse("xini no-check").skipsCheck()).isTrue();
        assertThat(FenceInfo.parse("xini,ignore").skipsCheck()).isTrue();
        assertThat(FenceInfo.parse("xini,fails=XINI0221").skipsCheck()).isTrue();
        assertThat(FenceInfo.parse("xini").skipsCheck()).isFalse();
        assertThat(FenceInfo.parse("xini title=example").skipsCheck()).isFalse();
        assertThat(FenceInfo.parse("invalid").skipsCheck()).isFalse();
    }

    @Test
    @DisplayName("a span may not begin before 0 or end before it begins")
    void spanBounds() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenSpan(-1, 2, TokenRole.NAME));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenSpan(3, 2, TokenRole.NAME));
        assertThat(new TokenSpan(2, 2, TokenRole.NAME).end()).isEqualTo(2);
    }

    @Test
    @DisplayName("colored code must be covered exactly, and a problem needs a check")
    void coverage() {
        final FenceInfo fence = FenceInfo.parse("xini");
        assertThatIllegalArgumentException().isThrownBy(() -> new HighlightedCode(fence, "abc",
                List.of(new TokenSpan(0, 2, TokenRole.NAME)), false, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new HighlightedCode(fence, "abc",
                List.of(new TokenSpan(0, 2, TokenRole.NAME), new TokenSpan(1, 3, TokenRole.PLAIN)), false, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new HighlightedCode(fence, "abc",
                List.of(new TokenSpan(0, 3, TokenRole.NAME)), false, new CodeDiagnostic(1, 1, null, "bad")));
        assertThat(HighlightedCode.plain(fence, "").segments()).isEmpty();
        assertThat(HighlightedCode.plain(fence, "ab").segments()).containsExactly(new TokenSpan(0, 2,
                TokenRole.PLAIN));
    }

    @Test
    @DisplayName("only plain text has no class; every other role has tok- and its key")
    void roleClasses() {
        assertThat(TokenRole.PLAIN.cssClass()).isNull();
        assertThat(TokenRole.ANNOTATION.cssClass()).isEqualTo("tok-annotation");
        assertThat(TokenRole.PUNCTUATION.key()).isEqualTo("punctuation");
    }
}
