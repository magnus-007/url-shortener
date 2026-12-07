package com.example.urlshortener.url;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import com.example.urlshortener.TestFixtures;
import com.example.urlshortener.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeGeneratorTest {

    @Test
    void generatesBase62CodesOfConfiguredLength() {
        CodeGenerator generator = new CodeGenerator(TestFixtures.properties());
        for (int i = 0; i < 1000; i++) {
            assertThat(generator.next()).hasSize(7).matches("[0-9A-Za-z]{7}");
        }
    }

    @Test
    void codesAreEffectivelyUnique() {
        CodeGenerator generator = new CodeGenerator(TestFixtures.properties());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100_000; i++) {
            seen.add(generator.next());
        }
        assertThat(seen).hasSize(100_000);
    }

    @Test
    void rejectsUnreasonableLength() {
        AppProperties tooShort = new AppProperties("http://x", 2, Duration.ofHours(1), new AppProperties.Clicks(10, 10));
        assertThatThrownBy(() -> new CodeGenerator(tooShort)).isInstanceOf(IllegalArgumentException.class);
    }
}
